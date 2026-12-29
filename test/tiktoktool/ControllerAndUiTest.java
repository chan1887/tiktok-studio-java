package tiktoktool;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static tiktoktool.TestRunner.assertDoubleEquals;
import static tiktoktool.TestRunner.assertEquals;
import static tiktoktool.TestRunner.assertFalse;
import static tiktoktool.TestRunner.assertNotNull;
import static tiktoktool.TestRunner.assertThrows;
import static tiktoktool.TestRunner.assertTrue;
import static tiktoktool.TestRunner.test;

/**
 * Offline automated tests for TikTokToolController, AnimatedProgressBar,
 * VideoTableModel, EditSettingsPanel, and TikTokStudioApp Swing UI layout.
 */
public final class ControllerAndUiTest {

    private ControllerAndUiTest() {
    }

    public static List<TestRunner.TestCase> tests() {
        return Arrays.asList(
                test("missingToolsPreflightValidation", ControllerAndUiTest::testMissingToolsPreflightValidation),
                test("saveDirectoryAndEmptyVideosValidation", ControllerAndUiTest::testSaveDirectoryAndEmptyVideosValidation),
                test("fetchProfileNdjsonAndEmptyHandling", ControllerAndUiTest::testFetchProfileNdjsonAndEmptyHandling),
                test("downloadOnlyAndRealTimeProgressUpdates", ControllerAndUiTest::testDownloadOnlyAndRealTimeProgressUpdates),
                test("downloadAndEditWorkflowCollisionAndCleanup", ControllerAndUiTest::testDownloadAndEditWorkflowCollisionAndCleanup),
                test("downloadAndEditCleanupOnFailureAndCancel", ControllerAndUiTest::testDownloadAndEditCleanupOnFailureAndCancel),
                test("computeOverallPercentCalculations", ControllerAndUiTest::testComputeOverallPercentCalculations),
                test("animatedProgressBarEasingIndeterminateAndStop", ControllerAndUiTest::testAnimatedProgressBarEasingIndeterminateAndStop),
                test("swingModelsAndUiLayoutSmokeTest", ControllerAndUiTest::testSwingModelsAndUiLayoutSmokeTest),
                test("processRunnerMissingToolAndActiveCancellation", ControllerAndUiTest::testProcessRunnerMissingToolAndActiveCancellation),
                test("processRunnerResolvesLocalBundledBinaries", ControllerAndUiTest::testProcessRunnerResolvesLocalBundledBinaries),
                test("unifiedSinglePassEditAndVoiceoverWorkflow", ControllerAndUiTest::testUnifiedSinglePassEditAndVoiceoverWorkflow),
                test("batchSkipsFailedAndAudioOnlyItemsAndContinues", ControllerAndUiTest::testBatchSkipsFailedAndAudioOnlyItemsAndContinues),
                test("skipAlreadyDownloadedDeduplicatesByFileAndHistory", ControllerAndUiTest::testSkipAlreadyDownloadedDeduplicatesByFileAndHistory)
        );
    }

    @FunctionalInterface
    private interface CommandHandler {
        ProcessExecutor.ProcessResult handle(
                List<String> command,
                Consumer<String> stdoutConsumer,
                Consumer<String> stderrConsumer,
                BooleanSupplier cancelled) throws IOException, InterruptedException;
    }

    private static final class StubProcessExecutor implements ProcessExecutor {
        private boolean ytDlpAvailable = true;
        private boolean ffmpegAvailable = true;
        private final List<List<String>> recordedCommands = new ArrayList<>();
        private CommandHandler splitHandler;
        private CommandHandler mergedHandler;
        private boolean cancelActiveCalled;

        @Override
        public ToolStatus checkExecutable(String executable) {
            if ("yt-dlp".equals(executable)) {
                return ytDlpAvailable
                        ? new ToolStatus(true, "2026.12.06", "")
                        : new ToolStatus(false, "", "yt-dlp not found");
            }
            if ("ffmpeg".equals(executable)) {
                return ffmpegAvailable
                        ? new ToolStatus(true, "ffmpeg version 9.0.2", "")
                        : new ToolStatus(false, "", "ffmpeg not found");
            }
            return new ToolStatus(false, "", "unknown executable: " + executable);
        }

        @Override
        public ProcessResult executeSplit(
                List<String> command,
                Consumer<String> stdoutLineConsumer,
                Consumer<String> stderrLineConsumer,
                BooleanSupplier cancelled) throws IOException, InterruptedException {
            recordedCommands.add(Collections.unmodifiableList(new ArrayList<>(command)));
            if (splitHandler != null) {
                return splitHandler.handle(command, stdoutLineConsumer, stderrLineConsumer, cancelled);
            }
            return new ProcessResult(0, false);
        }

        @Override
        public ProcessResult executeMerged(
                List<String> command,
                Consumer<String> outputLineConsumer,
                BooleanSupplier cancelled) throws IOException, InterruptedException {
            recordedCommands.add(Collections.unmodifiableList(new ArrayList<>(command)));
            if (mergedHandler != null) {
                return mergedHandler.handle(command, outputLineConsumer, outputLineConsumer, cancelled);
            }
            return new ProcessResult(0, false);
        }

        @Override
        public void cancelActiveProcesses() {
            cancelActiveCalled = true;
        }
    }

    private static VideoMetadata sampleVideo(int index, String id, String title, Integer durationSeconds) {
        return new VideoMetadata(
                index,
                id,
                title,
                title + " desc #fyp",
                Collections.singletonList("#fyp"),
                100L,
                10L,
                1000L,
                "https://www.tiktok.com/@creator/video/" + id,
                "creator",
                durationSeconds);
    }

    private static Path createTempDir() throws IOException {
        return Files.createTempDirectory("tiktoktool_test_");
    }

    private static void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            List<Path> paths = new ArrayList<>();
            walk.forEach(paths::add);
            Collections.reverse(paths);
            for (Path p : paths) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
        }
    }

    private static String extractArgAfter(List<String> command, String flag) {
        for (int i = 0; i < command.size() - 1; i++) {
            if (flag.equals(command.get(i))) {
                return command.get(i + 1);
            }
        }
        return null;
    }

    private static void testMissingToolsPreflightValidation() throws Exception {
        Path tempDir = createTempDir();
        try {
            StubProcessExecutor noYtDlp = new StubProcessExecutor();
            noYtDlp.ytDlpAvailable = false;
            TikTokToolController controllerNoYt = new TikTokToolController(noYtDlp);

            assertThrows(
                    IllegalStateException.class,
                    () -> controllerNoYt.fetchProfile("@creator", 5, null, null, null, () -> false),
                    "Missing yt-dlp must fail fetchProfile");

            List<VideoMetadata> videos = Collections.singletonList(sampleVideo(1, "101", "Clip", 10));
            assertThrows(
                    IllegalStateException.class,
                    () -> controllerNoYt.downloadAndProcess(
                            videos, tempDir, new VisualEditSettings(false, CropRatio.DEFAULT, 1.0, 0.0, 0.0, 0), null, null, () -> false),
                    "Missing yt-dlp must fail downloadAndProcess");

            // Missing ffmpeg: download-only succeeds, download+edit fails
            StubProcessExecutor noFfmpeg = new StubProcessExecutor();
            noFfmpeg.ffmpegAvailable = false;
            noFfmpeg.mergedHandler = (cmd, out, err, cancelled) -> {
                out.accept("[download] 100.0% of 1.00MiB at 1.00MiB/s ETA 00:00");
                return new ProcessExecutor.ProcessResult(0, false);
            };
            TikTokToolController controllerNoFf = new TikTokToolController(noFfmpeg);

            TikTokToolController.DownloadSummary directSummary = controllerNoFf.downloadAndProcess(
                    videos, tempDir, new VisualEditSettings(false, CropRatio.DEFAULT, 1.0, 0.0, 0.0, 0), null, null, () -> false);
            assertEquals(1, directSummary.getTotalAttempted(), "Download-only succeeds without ffmpeg");

            VisualEditSettings editsOn = new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 0.0, 0.0, 0);
            assertThrows(
                    IllegalStateException.class,
                    () -> controllerNoFf.downloadAndProcess(videos, tempDir, editsOn, null, null, () -> false),
                    "Missing ffmpeg must fail downloadAndProcess when edits enabled");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testSaveDirectoryAndEmptyVideosValidation() throws Exception {
        Path tempDir = createTempDir();
        try {
            TikTokToolController controller = new TikTokToolController(new StubProcessExecutor());
            List<VideoMetadata> videos = Collections.singletonList(sampleVideo(1, "101", "Clip", 10));

            assertThrows(
                    IllegalArgumentException.class,
                    () -> controller.downloadAndProcess(
                            Collections.emptyList(), tempDir, new VisualEditSettings(false, CropRatio.DEFAULT, 1.0, 0.0, 0.0, 0), null, null, () -> false),
                    "Empty video list rejected");

            assertThrows(
                    IllegalArgumentException.class,
                    () -> controller.validateSaveDirectory(null),
                    "Null saveDir rejected");

            Path existingFile = tempDir.resolve("not_a_dir.txt");
            Files.write(existingFile, "data".getBytes(StandardCharsets.UTF_8));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> controller.downloadAndProcess(
                            videos, existingFile, new VisualEditSettings(false, CropRatio.DEFAULT, 1.0, 0.0, 0.0, 0), null, null, () -> false),
                    "Regular file saveDir rejected");

            Path nestedNewDir = tempDir.resolve("nested/sub");
            Path validated = controller.validateSaveDirectory(nestedNewDir);
            assertTrue(Files.isDirectory(validated), "Missing saveDir is created and validated");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testFetchProfileNdjsonAndEmptyHandling() throws Exception {
        StubProcessExecutor exec = new StubProcessExecutor();
        exec.splitHandler = (cmd, out, err, cancelled) -> {
            assertEquals("yt-dlp", cmd.get(0), "Fetch uses yt-dlp");
            out.accept("[tiktok] Extracting URL: " + cmd.get(cmd.size() - 1));
            out.accept("{\"id\":\"11\",\"title\":\"First #java\",\"like_count\":50,\"repost_count\":5,\"view_count\":500,\"webpage_url\":\"https://www.tiktok.com/@a/video/11\",\"duration\":12}");
            out.accept("{malformed json line");
            out.accept("{\"id\":\"22\",\"title\":\"Second #swing\",\"like_count\":90,\"share_count\":9,\"view_count\":900,\"url\":\"https://www.tiktok.com/@a/video/22\",\"duration\":20}");
            return new ProcessExecutor.ProcessResult(0, false);
        };

        TikTokToolController controller = new TikTokToolController(exec);
        List<VideoMetadata> streamed = new ArrayList<>();
        List<TikTokToolController.ProgressUpdate> updates = new ArrayList<>();
        List<String> logs = new ArrayList<>();

        List<VideoMetadata> fetched = controller.fetchProfile(
                "@a", 10, streamed::add, updates::add, logs::add, () -> false);

        assertEquals(2, fetched.size(), "Two valid NDJSON lines parsed");
        assertEquals(2, streamed.size(), "Two videos streamed to onVideoFound");
        assertEquals("11", fetched.get(0).getId(), "First video id");
        assertEquals("22", fetched.get(1).getId(), "Second video id");
        assertEquals(TikTokToolController.Stage.FETCHING, updates.get(0).getStage(), "Starts with FETCHING");
        assertEquals(TikTokToolController.Stage.COMPLETED, updates.get(updates.size() - 1).getStage(), "Ends with COMPLETED");
        assertTrue(logs.stream().anyMatch(l -> l.contains("Skipped malformed JSON line")), "Logs malformed line warning");

        // Empty result (0 videos with exit code 0) -> IllegalStateException
        StubProcessExecutor emptyExec = new StubProcessExecutor();
        emptyExec.splitHandler = (cmd, out, err, cancelled) -> new ProcessExecutor.ProcessResult(0, false);
        assertThrows(
                IllegalStateException.class,
                () -> new TikTokToolController(emptyExec).fetchProfile("@empty", 5, null, null, null, () -> false),
                "0 fetched videos throws IllegalStateException");

        // Non-zero exit code with 0 videos -> IOException
        StubProcessExecutor failExec = new StubProcessExecutor();
        failExec.splitHandler = (cmd, out, err, cancelled) -> {
            err.accept("HTTP Error 404");
            return new ProcessExecutor.ProcessResult(1, false);
        };
        assertThrows(
                IOException.class,
                () -> new TikTokToolController(failExec).fetchProfile("@missing", 5, null, null, null, () -> false),
                "Non-zero exit with 0 videos throws IOException");
    }

    private static void testDownloadOnlyAndRealTimeProgressUpdates() throws Exception {
        Path tempDir = createTempDir();
        try {
            Path expectedOut = tempDir.resolve("Clip [101].mp4");
            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                assertEquals("yt-dlp", cmd.get(0), "Download uses yt-dlp");
                assertTrue(cmd.contains("--progress") && cmd.contains("--newline"), "Uses --progress --newline");
                out.accept("[download] Destination: " + expectedOut);
                out.accept("[download]  25.0% of ~ 10.00MiB at 1.50MiB/s ETA 00:05");
                out.accept("[download]  75.5% of ~ 10.00MiB at 2.00MiB/s ETA 00:02");
                out.accept("[download] 100.0% of 10.00MiB in 00:05");
                Files.write(expectedOut, new byte[]{1, 2, 3});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            TikTokToolController controller = new TikTokToolController(exec);
            List<TikTokToolController.ProgressUpdate> updates = new ArrayList<>();
            TikTokToolController.DownloadSummary summary = controller.downloadAndProcess(
                    Collections.singletonList(sampleVideo(1, "101", "Clip", 10)),
                    tempDir,
                    new VisualEditSettings(false, CropRatio.DEFAULT, 1.0, 0.0, 0.0, 0),
                    updates::add,
                    null,
                    () -> false);

            assertEquals(1, summary.getTotalAttempted(), "Total attempted");
            assertEquals(Collections.singletonList(expectedOut), summary.getOutputFiles(), "Discovered output path");
            assertEquals(1, exec.recordedCommands.size(), "Only yt-dlp executed when edits disabled");
            assertTrue(
                    updates.stream().anyMatch(u -> u.getStage() == TikTokToolController.Stage.DOWNLOADING
                            && Math.abs(u.getItemPercent() - 25.0) < 1e-6
                            && Math.abs(u.getOverallPercent() - 25.0) < 1e-6),
                    "Emitted 25% DOWNLOADING progress update");
            assertTrue(
                    updates.stream().anyMatch(u -> u.getStage() == TikTokToolController.Stage.DOWNLOADING
                            && Math.abs(u.getItemPercent() - 75.5) < 1e-6),
                    "Emitted 75.5% DOWNLOADING progress update");
            assertEquals(TikTokToolController.Stage.COMPLETED, updates.get(updates.size() - 1).getStage(), "Final stage COMPLETED");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testDownloadAndEditWorkflowCollisionAndCleanup() throws Exception {
        Path tempDir = createTempDir();
        try {
            VideoMetadata video = sampleVideo(1, "777", "My Clip", 10);

            // Collision avoidance: pre-create My Clip [777]_edited.mp4
            Path existingEdited = tempDir.resolve("My Clip My Clip desc #fyp [777]_edited.mp4");
            Files.write(existingEdited, new byte[]{0});
            Path unique1 = TikTokToolController.resolveUniqueEditedOutput(tempDir, video);
            assertEquals(tempDir.resolve("My Clip My Clip desc #fyp [777]_edited_1.mp4"), unique1, "Unique suffix _1 when _edited exists");
            Files.write(unique1, new byte[]{0});
            Path unique2 = TikTokToolController.resolveUniqueEditedOutput(tempDir, video);
            assertEquals(tempDir.resolve("My Clip My Clip desc #fyp [777]_edited_2.mp4"), unique2, "Unique suffix _2 when _edited_1 exists");

            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                String dirStr = extractArgAfter(cmd, "-P");
                String tmpl = extractArgAfter(cmd, "-o");
                assertNotNull(dirStr, "-P arg present");
                assertNotNull(tmpl, "-o arg present");
                assertTrue(tmpl.startsWith(".tiktok_tmp_1_") && tmpl.endsWith(".%(ext)s"), "Temp template uses .%(ext)s");

                String basePrefix = tmpl.replace(".%(ext)s", ".");
                Path tempMedia = java.nio.file.Paths.get(dirStr).resolve(basePrefix + "webm");
                Path tempPart = java.nio.file.Paths.get(dirStr).resolve(basePrefix + "webm.part");
                Files.write(tempMedia, new byte[]{1, 2, 3});
                Files.write(tempPart, new byte[]{4, 5});

                out.accept("[download]  50.0% of ~ 4.00MiB at 2.00MiB/s ETA 00:01");
                out.accept("[download] 100.0% of 4.00MiB in 00:02");
                return new ProcessExecutor.ProcessResult(0, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                assertEquals("ffmpeg", cmd.get(0), "Edit runs ffmpeg");
                assertTrue(cmd.contains("-vf"), "ffmpeg includes -vf");
                assertTrue(cmd.contains("libx264"), "ffmpeg encodes libx264");
                assertTrue(cmd.contains("aac") && cmd.contains("192k"), "ffmpeg encodes aac 192k");
                assertTrue(cmd.contains("-progress") && cmd.contains("pipe:1"), "ffmpeg uses -progress pipe:1");

                out.accept("out_time_us=5000000");
                out.accept("progress=continue");
                out.accept("out_time_us=10000000");
                out.accept("progress=end");

                Path finalOut = java.nio.file.Paths.get(cmd.get(cmd.size() - 1));
                Files.write(finalOut, new byte[]{9, 9, 9});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            VisualEditSettings edits = new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.2, 0.05, 0.4, 5);
            List<TikTokToolController.ProgressUpdate> updates = new ArrayList<>();
            TikTokToolController controller = new TikTokToolController(exec);

            TikTokToolController.DownloadSummary summary = controller.downloadAndProcess(
                    Collections.singletonList(video), tempDir, edits, updates::add, null, () -> false);

            assertEquals(Collections.singletonList(unique2), summary.getOutputFiles(), "Unique edited output created");
            assertTrue(Files.exists(unique2), "Edited mp4 file exists");

            // Verify real-time DOWNLOADING (50% -> 25% overall) and EDITING (50% -> 75% overall) updates
            assertTrue(
                    updates.stream().anyMatch(u -> u.getStage() == TikTokToolController.Stage.DOWNLOADING
                            && Math.abs(u.getItemPercent() - 50.0) < 1e-6
                            && Math.abs(u.getOverallPercent() - 25.0) < 1e-6),
                    "DOWNLOADING 50% maps to 25% overall when editsActive=true");
            assertTrue(
                    updates.stream().anyMatch(u -> u.getStage() == TikTokToolController.Stage.EDITING
                            && Math.abs(u.getItemPercent() - 50.0) < 1e-6
                            && Math.abs(u.getOverallPercent() - 75.0) < 1e-6),
                    "EDITING 50% maps to 75% overall when editsActive=true");

            // All .tiktok_tmp_* files (including .part) must be cleaned up
            try (Stream<Path> left = Files.list(tempDir)) {
                assertFalse(
                        left.anyMatch(p -> p.getFileName().toString().startsWith(".tiktok_tmp_")),
                        "All temp and .part files cleaned up on success");
            }
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testDownloadAndEditCleanupOnFailureAndCancel() throws Exception {
        Path tempDir = createTempDir();
        try {
            VideoMetadata video = sampleVideo(1, "888", "Fail Clip", 10);
            VisualEditSettings edits = new VisualEditSettings(true, CropRatio.RATIO_9_16, 1.0, 0.0, 0.0, 0);

            // 1. FFmpeg failure cleans up temp files and partial output
            StubProcessExecutor failExec = new StubProcessExecutor();
            failExec.mergedHandler = (cmd, out, err, cancelled) -> {
                String dirStr = extractArgAfter(cmd, "-P");
                String tmpl = extractArgAfter(cmd, "-o");
                String basePrefix = tmpl.replace(".%(ext)s", ".");
                Files.write(java.nio.file.Paths.get(dirStr).resolve(basePrefix + "mp4"), new byte[]{1});
                Files.write(java.nio.file.Paths.get(dirStr).resolve(basePrefix + "mp4.part"), new byte[]{2});
                return new ProcessExecutor.ProcessResult(0, false);
            };
            failExec.splitHandler = (cmd, out, err, cancelled) -> {
                Path partialOut = java.nio.file.Paths.get(cmd.get(cmd.size() - 1));
                Files.write(partialOut, new byte[]{0});
                err.accept("Simulated FFmpeg failure");
                return new ProcessExecutor.ProcessResult(1, false);
            };

            assertThrows(
                    IOException.class,
                    () -> new TikTokToolController(failExec).downloadAndProcess(
                            Collections.singletonList(video), tempDir, edits, null, null, () -> false),
                    "FFmpeg non-zero exit throws IOException");

            try (Stream<Path> left = Files.list(tempDir)) {
                assertEquals(0L, left.count(), "All temp, .part, and partial output files deleted on FFmpeg failure");
            }

            // 2. Cancellation during FFmpeg cleans up temp files and partial output
            AtomicBoolean cancelFlag = new AtomicBoolean(false);
            StubProcessExecutor cancelExec = new StubProcessExecutor();
            cancelExec.mergedHandler = failExec.mergedHandler;
            cancelExec.splitHandler = (cmd, out, err, cancelled) -> {
                Path partialOut = java.nio.file.Paths.get(cmd.get(cmd.size() - 1));
                Files.write(partialOut, new byte[]{0});
                cancelFlag.set(true);
                return new ProcessExecutor.ProcessResult(1, true);
            };

            assertThrows(
                    CancellationException.class,
                    () -> new TikTokToolController(cancelExec).downloadAndProcess(
                            Collections.singletonList(video), tempDir, edits, null, null, cancelFlag::get),
                    "Cancelled FFmpeg throws CancellationException");

            try (Stream<Path> left = Files.list(tempDir)) {
                assertEquals(0L, left.count(), "All temp, .part, and partial output files deleted on cancellation");
            }
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testComputeOverallPercentCalculations() {
        assertDoubleEquals(
                -1.0,
                TikTokToolController.computeOverallPercent(0, 0, TikTokToolController.Stage.DOWNLOADING, 50.0, false),
                1e-9,
                "totalItems <= 0 -> -1.0");
        assertDoubleEquals(
                -1.0,
                TikTokToolController.computeOverallPercent(0, 3, TikTokToolController.Stage.FETCHING, 50.0, false),
                1e-9,
                "FETCHING -> -1.0");
        assertDoubleEquals(
                100.0,
                TikTokToolController.computeOverallPercent(2, 3, TikTokToolController.Stage.COMPLETED, 0.0, true),
                1e-9,
                "COMPLETED -> 100.0");

        // editsActive = false
        assertDoubleEquals(
                25.0,
                TikTokToolController.computeOverallPercent(0, 2, TikTokToolController.Stage.DOWNLOADING, 50.0, false),
                1e-9,
                "item 0/2 at 50% (no edits) -> 25%");
        assertDoubleEquals(
                75.0,
                TikTokToolController.computeOverallPercent(1, 2, TikTokToolController.Stage.DOWNLOADING, 50.0, false),
                1e-9,
                "item 1/2 at 50% (no edits) -> 75%");

        // editsActive = true
        assertDoubleEquals(
                12.5,
                TikTokToolController.computeOverallPercent(0, 2, TikTokToolController.Stage.DOWNLOADING, 50.0, true),
                1e-9,
                "item 0/2 DOWNLOADING 50% (edits) -> 12.5%");
        assertDoubleEquals(
                37.5,
                TikTokToolController.computeOverallPercent(0, 2, TikTokToolController.Stage.EDITING, 50.0, true),
                1e-9,
                "item 0/2 EDITING 50% (edits) -> 37.5%");
        assertDoubleEquals(
                25.0,
                TikTokToolController.computeOverallPercent(0, 2, TikTokToolController.Stage.EDITING, -1.0, true),
                1e-9,
                "item 0/2 EDITING indeterminate (-1.0) holds at 25%");
    }

    private static void testAnimatedProgressBarEasingIndeterminateAndStop() throws Exception {
        TestRunner.ThrowingRunnable testBody = () -> {
            AnimatedProgressBar bar = new AnimatedProgressBar();
            try {
                bar.setProgressState(true, false, 80.0, "Downloading 80%");
                assertTrue(bar.isActive(), "bar active");
                assertTrue(bar.isAnimating(), "timer running while active");
                assertFalse(bar.isIndeterminateMode(), "determinate mode");
                assertDoubleEquals(80.0, bar.getTargetPercent(), 1e-9, "targetPercent=80");
                assertDoubleEquals(0.0, bar.getDisplayedPercent(), 1e-9, "initial displayedPercent=0");
                assertEquals("Downloading 80%", bar.getStatusText(), "statusText");

                double prev = bar.getDisplayedPercent();
                for (int i = 0; i < 40; i++) {
                    bar.stepAnimation();
                    double curr = bar.getDisplayedPercent();
                    assertTrue(curr >= prev && curr <= 80.0, "easing advances monotonically without overshoot");
                    prev = curr;
                }
                assertDoubleEquals(80.0, bar.getDisplayedPercent(), 1e-6, "displayedPercent converges to target");

                bar.setProgressState(true, true, -1.0, "Fetching...");
                assertTrue(bar.isIndeterminateMode(), "indeterminate mode");
                bar.stepAnimation();
                assertTrue(bar.isAnimating(), "still animating in indeterminate mode");

                bar.stopAnimation();
                assertFalse(bar.isActive(), "inactive after stopAnimation");
                assertFalse(bar.isAnimating(), "timer stopped after stopAnimation");
            } finally {
                bar.stopAnimation();
            }
        };

        if (SwingUtilities.isEventDispatchThread()) {
            testBody.run();
        } else {
            runOnEdt(testBody);
        }
    }

    private static void testSwingModelsAndUiLayoutSmokeTest() throws Exception {
        // VideoTableModel & EditSettingsPanel checks on EDT
        runOnEdt(() -> {
            VideoTableModel model = new VideoTableModel();
            VideoMetadata v1 = sampleVideo(1, "id1", "First", 10);
            VideoMetadata v2 = sampleVideo(2, "id2", "Second", 20);
            model.setVideos(Arrays.asList(v1, v2));
            assertEquals(2, model.getRowCount(), "2 rows loaded");
            assertEquals(0, model.getSelectedCount(), "0 selected initially");
            assertEquals("100", model.getValueAt(0, VideoTableModel.COL_LIKES), "Likes formatted");

            model.setSelected(0, true);
            assertTrue(model.isSelected(0), "row 0 selected");
            assertEquals(1, model.getSelectedCount(), "1 selected");
            assertEquals(Collections.singletonList(v1), model.getSelectedVideos(), "getSelectedVideos");

            model.selectAll();
            assertEquals(2, model.getSelectedCount(), "selectAll -> 2");
            model.deselectAll();
            assertEquals(0, model.getSelectedCount(), "deselectAll -> 0");

            EditSettingsPanel panel = new EditSettingsPanel();
            assertTrue(panel.isEditsEnabled(), "edits enabled by default");
            assertEquals(CropRatio.RATIO_4_5, panel.getSettings().getCropRatio(), "default crop ratio 4:5");
            panel.setEditsEnabled(true);
            panel.getCropComboBox().setSelectedItem(CropRatio.RATIO_16_9);
            panel.getSaturationSlider().setValue(180);
            panel.getBrightnessSlider().setValue(25);
            panel.getSharpnessSlider().setValue(50);
            panel.getFilmGrainSlider().setValue(15);

            VisualEditSettings modified = panel.getSettings();
            assertTrue(modified.isEnabled(), "edits enabled");
            assertEquals(CropRatio.RATIO_16_9, modified.getCropRatio(), "crop 16:9");
            assertDoubleEquals(1.80, modified.getSaturation(), 1e-6, "saturation 1.80");
            assertDoubleEquals(0.25, modified.getBrightness(), 1e-6, "brightness 0.25");
            assertDoubleEquals(1.00, modified.getSharpness(), 1e-6, "sharpness 1.00");
            assertEquals(15, modified.getFilmGrain(), "filmGrain 15");

            panel.resetDefaults();
            VisualEditSettings reset = panel.getSettings();
            assertEquals(CropRatio.RATIO_4_5, reset.getCropRatio(), "reset crop ratio 4:5");
            assertDoubleEquals(1.10, reset.getSaturation(), 1e-6, "reset saturation 1.10");
            assertDoubleEquals(0.03, reset.getBrightness(), 1e-6, "reset brightness 0.03");
            assertDoubleEquals(1.08, reset.getContrast(), 1e-6, "reset contrast 1.08");
            assertDoubleEquals(0.50, reset.getSharpness(), 1e-6, "reset sharpness 0.50");
            assertEquals(0, reset.getFilmGrain(), "reset filmGrain 0");
            assertTrue(reset.isDenoiseBeforeSharpen(), "reset denoise true");
            assertTrue(reset.isUpscale1080p(), "reset upscale1080p true");
        });

        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  [info] Headless environment detected; skipping JFrame instantiation.");
            return;
        }

        // Full JFrame UI layout & smoke check on EDT
        runOnEdt(() -> {
            TikTokToolController controller = new TikTokToolController(new StubProcessExecutor());
            TikTokStudioApp app = new TikTokStudioApp(controller);
            try {
                app.setSize(1060, 720);
                app.addNotify();
                app.validate();
                layoutRecursively(app.getContentPane());

                assertEquals(
                        CropRatio.RATIO_4_5,
                        app.getEditSettingsPanel().getSettings().getCropRatio(),
                        "App default crop ratio is 4:5");
                assertFalse(app.getDownloadButton().isEnabled(), "Download button disabled when 0 selected");
                assertFalse(app.getCancelButton().isEnabled(), "Cancel button disabled when idle");

                // Check core visible controls have positive non-clipped dimensions
                Component tableScroll = SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, app.getVideoTable());
                assertNotNull(tableScroll, "Video table wrapped in JScrollPane");
                assertTrue(tableScroll.getWidth() > 0 && tableScroll.getHeight() > 0,
                        "Video table JScrollPane has non-zero bounds");
                assertTrue(app.getVideoTable().getWidth() > 0, "Video table has positive width");

                List<JComponent> controls = Arrays.asList(
                        app.getUsernameField(),
                        app.getLimitSpinner(),
                        app.getFetchButton(),
                        app.getSaveFolderField(),
                        app.getEditSettingsPanel().getEnabledCheckBox(),
                        app.getEditSettingsPanel().getCropComboBox(),
                        app.getEditSettingsPanel().getSaturationSlider(),
                        app.getEditSettingsPanel().getBrightnessSlider(),
                        app.getEditSettingsPanel().getSharpnessSlider(),
                        app.getEditSettingsPanel().getFilmGrainSlider(),
                        app.getEditSettingsPanel().getResetButton(),
                        app.getDetailArea(),
                        app.getAnimatedProgressBar(),
                        app.getCancelButton(),
                        app.getDownloadButton());
                for (JComponent comp : controls) {
                    assertTrue(comp.getWidth() > 0 && comp.getHeight() > 0,
                            "Control has non-zero bounds: " + comp.getClass().getSimpleName());
                    assertNoSiblingOverlap(comp);
                }

                // Verify table selection enables download button & edit toggle updates label
                app.getTableModel().addVideo(sampleVideo(1, "ui1", "UI Video", 12));
                app.validate();
                layoutRecursively(app.getContentPane());
                assertTrue(app.getVideoTable().getWidth() > 0 && app.getVideoTable().getHeight() > 0,
                        "Video table has non-zero bounds with row populated");
                app.getTableModel().setSelected(0, true);
                assertTrue(app.getDownloadButton().isEnabled(), "Download button enabled after selecting video");
                app.getEditSettingsPanel().setEditsEnabled(false);
                assertEquals("Download Selected", app.getDownloadButton().getText(), "Label without edits");

                app.getEditSettingsPanel().setEditsEnabled(true);
                assertEquals("Download & Edit Selected", app.getDownloadButton().getText(), "Label with edits enabled");

                app.getEditSettingsPanel().resetDefaults();
                assertEquals(CropRatio.RATIO_4_5, app.getEditSettingsPanel().getSettings().getCropRatio(), "Reset crop 4:5");
            } finally {
                app.shutdownAndDispose();
            }
        });
    }

    private static void layoutRecursively(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof Container) {
                layoutRecursively((Container) child);
            }
        }
    }

    private static void assertNoSiblingOverlap(Component comp) {
        Container parent = comp.getParent();
        if (parent == null) {
            return;
        }
        Rectangle r = comp.getBounds();
        for (Component sibling : parent.getComponents()) {
            if (sibling != comp && sibling.isVisible() && sibling.getWidth() > 0 && sibling.getHeight() > 0) {
                Rectangle sr = sibling.getBounds();
                assertFalse(
                        r.intersects(sr),
                        "Components must not overlap inside " + parent.getClass().getSimpleName()
                                + ": " + r + " vs " + sr);
            }
        }
    }

    private static void runOnEdt(TestRunner.ThrowingRunnable action) throws Exception {
        final AtomicReference<Throwable> errorRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.run();
            } catch (Throwable ex) {
                errorRef.set(ex);
            }
        });
        Throwable thrown = errorRef.get();
        if (thrown != null) {
            if (thrown instanceof Exception) {
                throw (Exception) thrown;
            }
            if (thrown instanceof Error) {
                throw (Error) thrown;
            }
            throw new RuntimeException(thrown);
        }
    }

    private static void testProcessRunnerMissingToolAndActiveCancellation() throws Exception {
        ProcessRunner runner = new ProcessRunner();

        ProcessExecutor.ToolStatus missing = runner.checkExecutable("nonexistent-tiktoktool-exe-xyz-999");
        assertFalse(missing.isAvailable(), "Missing executable must report available=false");
        assertFalse(missing.getErrorMessage().isEmpty(), "Missing executable must provide errorMessage");

        boolean isWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        List<String> blockingCmd = isWindows
                ? Arrays.asList("ping", "-n", "10", "127.0.0.1")
                : Arrays.asList("sleep", "10");

        // Verify cancelActiveProcesses() promptly terminates both executeMerged and executeSplit
        for (int mode = 0; mode < 2; mode++) {
            final boolean useSplit = (mode == 1);
            AtomicBoolean cancelled = new AtomicBoolean(false);
            AtomicReference<ProcessExecutor.ProcessResult> resultRef = new AtomicReference<>();
            AtomicReference<Throwable> errorRef = new AtomicReference<>();

            Thread worker = new Thread(() -> {
                try {
                    if (useSplit) {
                        resultRef.set(runner.executeSplit(blockingCmd, line -> {}, err -> {}, cancelled::get));
                    } else {
                        resultRef.set(runner.executeMerged(blockingCmd, line -> {}, cancelled::get));
                    }
                } catch (Throwable ex) {
                    errorRef.set(ex);
                }
            });
            worker.start();
            Thread.sleep(250L);

            long t0 = System.nanoTime();
            cancelled.set(true);
            runner.cancelActiveProcesses();
            worker.join(3000L);
            long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

            assertFalse(worker.isAlive(), "ProcessRunner worker thread must finish after cancel (useSplit=" + useSplit + ")");
            if (errorRef.get() != null) {
                throw new AssertionError("Unexpected error during ProcessRunner cancel", errorRef.get());
            }
            assertNotNull(resultRef.get(), "ProcessResult present on cancel");
            assertTrue(resultRef.get().isCancelled(), "ProcessResult must report cancelled=true");
            assertTrue(elapsedMs < 2000L, "ProcessRunner cancel must finish in <2000ms, took " + elapsedMs + "ms");
        }
    }

    private static void testProcessRunnerResolvesLocalBundledBinaries() throws Exception {
        Path tempDir = createTempDir();
        try {
            Path binDir = tempDir.resolve("bin");
            Files.createDirectories(binDir);
            boolean isWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
            Path fakeFfmpeg = binDir.resolve(isWindows ? "ffmpeg.exe" : "ffmpeg");
            Files.write(fakeFfmpeg, new byte[]{1});

            String resolved = ProcessRunner.resolveExecutable("ffmpeg", Arrays.asList(binDir));
            assertEquals(fakeFfmpeg.toAbsolutePath().normalize().toString(), resolved,
                    "Resolves bundled ffmpeg in local bin directory");

            String fallback = ProcessRunner.resolveExecutable("missing-tool-abc", Arrays.asList(binDir));
            assertEquals("missing-tool-abc", fallback, "Falls back to bare executable name when not bundled");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testUnifiedSinglePassEditAndVoiceoverWorkflow() throws Exception {
        Path tempDir = createTempDir();
        try {
            VideoMetadata video = sampleVideo(1, "888", "Unified Clip", 90);
            StubProcessExecutor exec = new StubProcessExecutor();
            List<List<String>> allCommands = new ArrayList<>();

            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                allCommands.add(cmd);
                if ("yt-dlp".equals(cmd.get(0))) {
                    String tpl = cmd.get(cmd.indexOf("-o") + 1);
                    Path tmpFile = tempDir.resolve(tpl.replace("%(ext)s", "mp4"));
                    Files.write(tmpFile, new byte[]{1, 2, 3});
                    out.accept("[download] 100.0% of 2.00MiB at 4.00MiB/s ETA 00:00");
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                if ("powershell".equals(cmd.get(0))) {
                    String encoded = cmd.get(cmd.size() - 1);
                    String script = new String(
                            java.util.Base64.getDecoder().decode(encoded),
                            java.nio.charset.StandardCharsets.UTF_16LE);
                    int s = script.indexOf("SetOutputToWaveFile('") + "SetOutputToWaveFile('".length();
                    int e = script.indexOf("')", s);
                    Path wav = Path.of(script.substring(s, e));
                    Files.write(wav, new byte[]{4, 5, 6});
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                return new ProcessExecutor.ProcessResult(1, false);
            };

            exec.splitHandler = (cmd, out, err, cancelled) -> {
                allCommands.add(cmd);
                assertEquals("ffmpeg", cmd.get(0), "Split execution runs ffmpeg once");
                assertTrue(cmd.contains("-vf"), "Single-pass ffmpeg applies visual filters");
                assertTrue(cmd.contains("-af") && cmd.contains("apad"), "Single-pass ffmpeg applies voiceover apad");
                Path outFile = Path.of(cmd.get(cmd.size() - 1));
                Files.write(outFile, new byte[]{7, 8, 9});
                out.accept("out_time_us=60000000");
                return new ProcessExecutor.ProcessResult(0, false);
            };

            TikTokToolController controller = new TikTokToolController(exec);
            TikTokToolController.DownloadSummary summary = controller.downloadAndProcess(
                    Collections.singletonList(video),
                    tempDir,
                    VisualEditSettings.defaults(),
                    true,
                    null,
                    null,
                    () -> false);

            assertEquals(1, summary.getOutputFiles().size(), "Produces exactly 1 final output file");
            assertTrue(Files.isRegularFile(summary.getOutputFiles().get(0)), "Final output file exists");
            long ffmpegRuns = allCommands.stream().filter(c -> "ffmpeg".equals(c.get(0))).count();
            assertEquals(1L, ffmpegRuns, "FFmpeg runs exactly once per video (single-pass)");
            long remainingMediaOrTemp = Files.list(tempDir)
                    .filter(p -> !TikTokToolController.DOWNLOAD_HISTORY_FILE.equals(p.getFileName().toString()))
                    .count();
            assertEquals(1L, remainingMediaOrTemp, "Only 1 complete MP4 remains (no temp video or wav files)");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testBatchSkipsFailedAndAudioOnlyItemsAndContinues() throws Exception {
        Path tempDir = createTempDir();
        try {
            VideoMetadata failVid = sampleVideo(1, "101", "Broken Post", 15);
            VideoMetadata photoPost = sampleVideo(2, "102", "Photo Slideshow", 15);
            VideoMetadata goodVid = sampleVideo(3, "103", "Good Clip", 15);

            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                String url = cmd.get(cmd.size() - 1);
                String tpl = cmd.get(cmd.indexOf("-o") + 1);
                if (url.endsWith("/101")) {
                    out.accept("ERROR: [TikTok] 101: Video unavailable");
                    return new ProcessExecutor.ProcessResult(1, false);
                }
                if (url.endsWith("/102")) {
                    Files.write(tempDir.resolve(tpl.replace("%(ext)s", "m4a")), new byte[]{1, 2});
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                Files.write(tempDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2, 3});
                return new ProcessExecutor.ProcessResult(0, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9, 9});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            TikTokToolController controller = new TikTokToolController(exec);
            TikTokToolController.DownloadSummary summary = controller.downloadAndProcess(
                    Arrays.asList(failVid, photoPost, goodVid),
                    tempDir,
                    VisualEditSettings.defaults(),
                    false,
                    null,
                    null,
                    () -> false);

            assertEquals(3, summary.getTotalAttempted(), "3 videos attempted");
            assertEquals(2, summary.getFailedCount(), "2 items skipped (unavailable + photo/audio-only)");
            assertEquals(1, summary.getOutputFiles().size(), "1 valid video succeeded");
            assertTrue(summary.getFailureDetails().get(0).contains("Video unavailable"),
                    "Captures exact yt-dlp ERROR line");
            assertTrue(summary.getFailureDetails().get(1).contains("Photo/audio-only"),
                    "Identifies photo/audio-only post");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testSkipAlreadyDownloadedDeduplicatesByFileAndHistory() throws Exception {
        Path tempDir = createTempDir();
        try {
            // 1. Pre-existing MP4 with [1001] in filename
            Files.write(tempDir.resolve("Existing Video [1001]_edited.mp4"), new byte[]{1});
            // 2. Pre-existing ID in .downloaded_ids.txt
            Files.writeString(
                    tempDir.resolve(TikTokToolController.DOWNLOAD_HISTORY_FILE),
                    "1002\n",
                    java.nio.charset.StandardCharsets.UTF_8);

            VideoMetadata v1 = sampleVideo(1, "1001", "Existing Video", 12);
            VideoMetadata v2 = sampleVideo(2, "1002", "History Video", 12);
            VideoMetadata v3 = sampleVideo(3, "1003", "Brand New Video", 12);
            VideoMetadata v3Dup = sampleVideo(4, "1003", "Brand New Video", 12);

            List<String> downloadedUrls = new ArrayList<>();
            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                String url = cmd.get(cmd.size() - 1);
                downloadedUrls.add(url);
                String tpl = cmd.get(cmd.indexOf("-o") + 1);
                Files.write(tempDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2, 3});
                return new ProcessExecutor.ProcessResult(0, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9, 9});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            TikTokToolController controller = new TikTokToolController(exec);
            TikTokToolController.DownloadSummary firstRun = controller.downloadAndProcess(
                    Arrays.asList(v1, v2, v3, v3Dup),
                    tempDir,
                    VisualEditSettings.defaults(),
                    false,
                    true,
                    null,
                    null,
                    () -> false);

            assertEquals(4, firstRun.getTotalAttempted(), "4 videos checked");
            assertEquals(3, firstRun.getSkippedDuplicateCount(), "v1, v2, and duplicate v3 skipped");
            assertEquals(0, firstRun.getFailedCount(), "0 failures");
            assertEquals(1, firstRun.getOutputFiles().size(), "Only 1 new video saved");
            assertEquals(1, downloadedUrls.size(), "yt-dlp only called once for v3");
            assertTrue(TikTokToolController.loadDownloadedIds(tempDir).contains("1003"),
                    "1003 recorded into .downloaded_ids.txt");

            // Re-running v3 must now skip it as already downloaded
            TikTokToolController.DownloadSummary secondRun = controller.downloadAndProcess(
                    Collections.singletonList(v3),
                    tempDir,
                    VisualEditSettings.defaults(),
                    false,
                    true,
                    null,
                    null,
                    () -> false);
            assertEquals(1, secondRun.getSkippedDuplicateCount(), "v3 skipped on second run");
            assertEquals(1, downloadedUrls.size(), "yt-dlp not called again on second run");
        } finally {
            deleteRecursively(tempDir);
        }
    }
}
