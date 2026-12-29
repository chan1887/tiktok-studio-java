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
                test("skipAlreadyDownloadedDeduplicatesByFileAndHistory", ControllerAndUiTest::testSkipAlreadyDownloadedDeduplicatesByFileAndHistory),
                test("voiceoverScriptInjectionSafetyAndSilentWavFallback", ControllerAndUiTest::testVoiceoverScriptInjectionSafetyAndSilentWavFallback),
                test("downloadDirectRetryAndDestinationPathParsing", ControllerAndUiTest::testDownloadDirectRetryAndDestinationPathParsing),
                test("resolveTempDownloadedFileSkipsFragmentsAndPrefersVideo", ControllerAndUiTest::testResolveTempDownloadedFileSkipsFragmentsAndPrefersVideo),
                test("fetchProfileStopEarlyAndBatchSelectionDeduplication", ControllerAndUiTest::testFetchProfileStopEarlyAndBatchSelectionDeduplication),
                test("succeededVideosAndVoiceoverOnlyStreamCopyBehavior", ControllerAndUiTest::testSucceededVideosAndVoiceoverOnlyStreamCopyBehavior),
                test("numericTableSortProgressResetAndProcessRunnerHelpers", ControllerAndUiTest::testNumericTableSortProgressResetAndProcessRunnerHelpers),
                test("swingCancelWaitsForCleanupAndStopsProgressBar", ControllerAndUiTest::testSwingCancelWaitsForCleanupAndStopsProgressBar),
                test("ytDlpUtf8InjectionAndNonMp4VoiceoverEvenDimensionGuard", ControllerAndUiTest::testYtDlpUtf8InjectionAndNonMp4VoiceoverEvenDimensionGuard),
                test("ttsPowerShellErrorHandlingIoFallbackAndZeroPcmRejection", ControllerAndUiTest::testTtsPowerShellErrorHandlingIoFallbackAndZeroPcmRejection),
                test("cancelDuringToolCheckAndDirectDownloadPhotoAndBlankUrlSkip", ControllerAndUiTest::testCancelDuringToolCheckAndDirectDownloadPhotoAndBlankUrlSkip),
                test("loadDownloadedIdsTrailingAnchorAndHashtagFilenameDedup", ControllerAndUiTest::testLoadDownloadedIdsTrailingAnchorAndHashtagFilenameDedup),
                test("sortedViewOrderSelectionAllInOneLimitAndAttributionCsvSafety", ControllerAndUiTest::testSortedViewOrderSelectionAllInOneLimitAndAttributionCsvSafety),
                test("partialBatchCancellationAttributionLogging", ControllerAndUiTest::testPartialBatchCancellationAttributionLogging),
                test("workerThreadVisibilityAndResidualInterruptCleanup", ControllerAndUiTest::testWorkerThreadVisibilityAndResidualInterruptCleanup),
                test("cancelResumeAttributionAndHistoryNewlineSafety", ControllerAndUiTest::testCancelResumeAttributionAndHistoryNewlineSafety),
                test("lockedAttributionCsvReportsCountWithoutAbortingDownloads", ControllerAndUiTest::testLockedAttributionCsvReportsCountWithoutAbortingDownloads),
                test("directDownloadCancelCleanupAndResumeAttribution", ControllerAndUiTest::testDirectDownloadCancelCleanupAndResumeAttribution),
                test("shutdownMidBatchPreservesAttributionAndToolCheckInterruptSafety", ControllerAndUiTest::testShutdownMidBatchPreservesAttributionAndToolCheckInterruptSafety)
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

    private static byte[] buildMinimalRiffWav(int declaredDataSize, int actualDataBytes) {
        byte[] wav = new byte[44 + actualDataBytes];
        // "RIFF"
        wav[0] = 'R'; wav[1] = 'I'; wav[2] = 'F'; wav[3] = 'F';
        int riffSize = 36 + actualDataBytes;
        wav[4] = (byte) (riffSize & 0xFF);
        wav[5] = (byte) ((riffSize >> 8) & 0xFF);
        wav[6] = (byte) ((riffSize >> 16) & 0xFF);
        wav[7] = (byte) ((riffSize >> 24) & 0xFF);
        // "WAVE"
        wav[8] = 'W'; wav[9] = 'A'; wav[10] = 'V'; wav[11] = 'E';
        // "fmt " chunk (16 bytes)
        wav[12] = 'f'; wav[13] = 'm'; wav[14] = 't'; wav[15] = ' ';
        wav[16] = 16;
        wav[20] = 1; // PCM
        wav[22] = 1; // mono
        // "data" chunk at offset 36
        wav[36] = 'd'; wav[37] = 'a'; wav[38] = 't'; wav[39] = 'a';
        wav[40] = (byte) (declaredDataSize & 0xFF);
        wav[41] = (byte) ((declaredDataSize >> 8) & 0xFF);
        wav[42] = (byte) ((declaredDataSize >> 16) & 0xFF);
        wav[43] = (byte) ((declaredDataSize >> 24) & 0xFF);
        for (int i = 0; i < actualDataBytes; i++) {
            wav[44 + i] = (byte) (i & 0x7F);
        }
        return wav;
    }

    private static void testVoiceoverScriptInjectionSafetyAndSilentWavFallback() throws Exception {
        Path tempDir = createTempDir();
        try {
            // 1. PowerShell script encodes spoken text via Base64 so curly quotes / injection payloads cannot break out
            Path normalWav = tempDir.resolve("voice.wav");
            String maliciousTitle = "It\u2019s awesome\u2019); Start-Process calc; # 'test'\u0000\nline2";
            String script = TikTokToolController.buildVoiceoverPowerShellScript(normalWav, maliciousTitle);
            assertFalse(script.contains("Start-Process"), "Payload must never appear literally in PowerShell script");
            assertFalse(script.contains("\u2019"), "Curly apostrophe must never appear literally in PowerShell script");
            assertTrue(script.contains("FromBase64String('"), "Spoken text is Base64-encoded inside PowerShell script");
            assertTrue(script.contains("SetOutputToWaveFile('"), "Normal path uses quoted SetOutputToWaveFile");

            // Path containing a Unicode smart quote also encodes safely via Base64
            Path curlyPath = tempDir.resolve("Bob\u2019s Folder").resolve("vo.wav");
            String curlyScript = TikTokToolController.buildVoiceoverPowerShellScript(curlyPath, "Hello");
            assertFalse(curlyScript.contains("\u2019"), "Smart quote in output path is safely Base64-encoded");

            // Control chars stripped and overly long text capped
            StringBuilder longText = new StringBuilder();
            for (int i = 0; i < 2500; i++) {
                longText.append('a');
            }
            assertEquals(2000, TikTokToolController.sanitizeTtsText(longText.toString()).length(),
                    "TTS text capped to 2000 code points");

            // 2. RIFF/WAVE silent-audio detection
            Path emptyFile = tempDir.resolve("empty.wav");
            Files.write(emptyFile, new byte[0]);
            assertFalse(TikTokToolController.hasUsableWavAudio(emptyFile), "0-byte WAV rejected");

            Path silentRiff = tempDir.resolve("silent_khmer.wav");
            Files.write(silentRiff, buildMinimalRiffWav(0, 0));
            assertFalse(TikTokToolController.hasUsableWavAudio(silentRiff), "44-byte zero-data RIFF WAV rejected");

            Path truncatedRiff = tempDir.resolve("truncated.wav");
            Files.write(truncatedRiff, buildMinimalRiffWav(1024, 0));
            assertFalse(TikTokToolController.hasUsableWavAudio(truncatedRiff), "Truncated RIFF WAV with 0 payload bytes rejected");

            Path validRiff = tempDir.resolve("valid.wav");
            Files.write(validRiff, buildMinimalRiffWav(128, 128));
            assertTrue(TikTokToolController.hasUsableWavAudio(validRiff), "Valid RIFF WAV with PCM samples accepted");

            // 3. End-to-end: silent Khmer WAV causes controller to keep original audio (no -map 1:a:0)
            VideoMetadata khmerVideo = sampleVideo(1, "kh1", "\u179F\u17BD\u179F\u17D2\u178F\u17B8", 15);
            List<List<String>> ffmpegCmds = new ArrayList<>();
            List<String> logs = new ArrayList<>();
            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                if ("yt-dlp".equals(cmd.get(0))) {
                    String tpl = extractArgAfter(cmd, "-o");
                    Files.write(tempDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2, 3});
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                if ("powershell".equals(cmd.get(0))) {
                    String encoded = cmd.get(cmd.size() - 1);
                    String decoded = new String(
                            java.util.Base64.getDecoder().decode(encoded),
                            StandardCharsets.UTF_16LE);
                    int s = decoded.indexOf("SetOutputToWaveFile('") + "SetOutputToWaveFile('".length();
                    int e = decoded.indexOf("')", s);
                    Files.write(Path.of(decoded.substring(s, e)), buildMinimalRiffWav(0, 0));
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                return new ProcessExecutor.ProcessResult(1, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                ffmpegCmds.add(cmd);
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{7, 8, 9});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            TikTokToolController controller = new TikTokToolController(exec);
            TikTokToolController.DownloadSummary summary = controller.downloadAndProcess(
                    Collections.singletonList(khmerVideo),
                    tempDir,
                    VisualEditSettings.defaults(),
                    true,
                    false,
                    null,
                    logs::add,
                    () -> false);

            assertEquals(1, summary.getOutputFiles().size(), "Khmer video still completes cleanly");
            assertEquals(1, ffmpegCmds.size(), "FFmpeg runs once");
            assertFalse(ffmpegCmds.get(0).contains("1:a:0"),
                    "Silent Khmer WAV must NOT replace original audio with -map 1:a:0");
            assertTrue(logs.stream().anyMatch(l -> l.contains("silent/empty audio")),
                    "Logs fallback to original audio for silent WAV");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testDownloadDirectRetryAndDestinationPathParsing() throws Exception {
        Path tempDir = createTempDir();
        try {
            Path expectedOut = tempDir.resolve("Clip [202].mp4");
            // Verify tryExtractDestinationPath handles Destination, Merger, and already-downloaded lines
            assertEquals(
                    expectedOut,
                    TikTokToolController.tryExtractDestinationPath("[download] Destination: " + expectedOut, tempDir),
                    "Extracts [download] Destination:");
            assertEquals(
                    expectedOut,
                    TikTokToolController.tryExtractDestinationPath("[Merger] Merging formats into \"" + expectedOut + "\"", tempDir),
                    "Extracts [Merger] Merging formats");
            assertEquals(
                    expectedOut,
                    TikTokToolController.tryExtractDestinationPath("[download] " + expectedOut + " has already been downloaded", tempDir),
                    "Extracts has already been downloaded path");

            // Verify downloadDirect retries with fallback format on initial non-zero exit
            final int[] attempts = {0};
            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                attempts[0]++;
                if (attempts[0] == 1) {
                    out.accept("ERROR: transient network failure");
                    return new ProcessExecutor.ProcessResult(1, false);
                }
                assertTrue(cmd.contains("--retries") && cmd.contains("bv*+ba/b"),
                        "Retry uses fallback command with retries and bv*+ba/b");
                out.accept("[download] " + expectedOut + " has already been downloaded");
                Files.write(expectedOut, new byte[]{1, 2});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            TikTokToolController controller = new TikTokToolController(exec);
            TikTokToolController.DownloadSummary summary = controller.downloadAndProcess(
                    Collections.singletonList(sampleVideo(1, "202", "Clip", 10)),
                    tempDir,
                    new VisualEditSettings(false, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0),
                    false,
                    false,
                    null,
                    null,
                    () -> false);

            assertEquals(2, attempts[0], "downloadDirect retried once after initial failure");
            assertEquals(Collections.singletonList(expectedOut), summary.getOutputFiles(),
                    "downloadDirect extracted output path on retry");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testResolveTempDownloadedFileSkipsFragmentsAndPrefersVideo() throws Exception {
        Path tempDir = createTempDir();
        try {
            String prefix = ".tiktok_tmp_1_999.";
            Files.write(tempDir.resolve(prefix + "mp4.part"), new byte[]{1});
            Files.write(tempDir.resolve(prefix + "mp4.part-Frag1"), new byte[]{1});
            Files.write(tempDir.resolve(prefix + "mp4.ytdl"), new byte[]{1});
            Files.write(tempDir.resolve(prefix + "voiceover.wav"), new byte[]{1});
            Path audio = tempDir.resolve(prefix + "m4a");
            Files.write(audio, new byte[]{1});

            // Only audio remains -> returns audio so audio-only detector can flag it
            assertEquals(audio, TikTokToolController.resolveTempDownloadedFile(tempDir, prefix),
                    "Ignores .part, .part-Frag1, .ytdl, voiceover.wav");

            // When video file is also present -> deterministically prefers video over audio
            Path video = tempDir.resolve(prefix + "mp4");
            Files.write(video, new byte[]{1, 2});
            assertEquals(video, TikTokToolController.resolveTempDownloadedFile(tempDir, prefix),
                    "Prefers video file over audio file");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testFetchProfileStopEarlyAndBatchSelectionDeduplication() throws Exception {
        // 1. fetchProfile stops early without throwing CancellationException
        StubProcessExecutor exec = new StubProcessExecutor();
        exec.splitHandler = (cmd, out, err, cancelled) -> {
            for (int i = 1; i <= 10; i++) {
                if (cancelled.getAsBoolean()) {
                    return new ProcessExecutor.ProcessResult(1, true);
                }
                out.accept("{\"id\":\"vid" + i + "\",\"title\":\"Video " + i
                        + "\",\"webpage_url\":\"https://www.tiktok.com/@u/video/vid" + i + "\"}");
            }
            return new ProcessExecutor.ProcessResult(0, false);
        };

        AtomicBoolean stopEarly = new AtomicBoolean(false);
        TikTokToolController controller = new TikTokToolController(exec);
        List<VideoMetadata> fetched = controller.fetchProfile(
                "@u",
                0,
                meta -> {
                    if ("vid3".equals(meta.getId())) {
                        stopEarly.set(true);
                    }
                },
                null,
                null,
                stopEarly::get,
                () -> false);

        assertEquals(3, fetched.size(), "stopEarly halts fetch cleanly at 3 items");

        // User cancellation takes precedence over stopEarly
        assertThrows(
                CancellationException.class,
                () -> controller.fetchProfile("@u", 0, null, null, null, () -> true, () -> true),
                "Explicit user cancel still throws CancellationException");

        // 2. selectDownloadBatch skips already-downloaded AND in-batch duplicates BEFORE applying limit
        VideoMetadata v1 = sampleVideo(1, "id1", "V1", 10);
        VideoMetadata v2 = sampleVideo(2, "id2", "V2", 10);
        VideoMetadata v2Dup = sampleVideo(3, "id2", "V2 Duplicate", 10);
        VideoMetadata v3 = sampleVideo(4, "id3", "V3", 10);
        VideoMetadata v4 = sampleVideo(5, "id4", "V4", 10);

        java.util.Set<String> alreadyDone = Collections.singleton("id1");
        TikTokToolController.BatchSelection batch = TikTokToolController.selectDownloadBatch(
                Arrays.asList(v1, v2, v2Dup, v3, v4), alreadyDone, true, 2);

        assertEquals(Arrays.asList(v2, v3), batch.getCandidates(),
                "Selects 2 unique new videos (skipping already-downloaded id1 and duplicate id2)");
        assertEquals(Arrays.asList(Integer.valueOf(1), Integer.valueOf(3)), batch.getSelectedIndices(),
                "Tracks exact model indices for table highlighting");
        assertEquals(2, batch.getPreSkippedCount(), "Counts both already-downloaded and in-batch duplicate as skipped");
    }

    private static void testSucceededVideosAndVoiceoverOnlyStreamCopyBehavior() throws Exception {
        Path tempDir = createTempDir();
        try {
            // 1. DownloadSummary.getSucceededVideos() excludes skipped duplicates and failed videos
            Files.write(tempDir.resolve("Old [dup1]_edited.mp4"), new byte[]{1});
            VideoMetadata vDup = sampleVideo(1, "dup1", "Old", 10);
            VideoMetadata vFail = sampleVideo(2, "fail2", "Broken", 10);
            VideoMetadata vOk = sampleVideo(3, "ok3", "Success", 10);

            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                String url = cmd.get(cmd.size() - 1);
                if (url.endsWith("/fail2")) {
                    out.accept("ERROR: Video unavailable");
                    return new ProcessExecutor.ProcessResult(1, false);
                }
                String tpl = extractArgAfter(cmd, "-o");
                Files.write(tempDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                return new ProcessExecutor.ProcessResult(0, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            TikTokToolController controller = new TikTokToolController(exec);
            TikTokToolController.DownloadSummary summary = controller.downloadAndProcess(
                    Arrays.asList(vDup, vFail, vOk),
                    tempDir,
                    VisualEditSettings.defaults(),
                    false,
                    true,
                    null,
                    null,
                    () -> false);

            assertEquals(Collections.singletonList(vOk), summary.getSucceededVideos(),
                    "succeededVideos contains ONLY videos that actually succeeded");

            // 2. enabled=true + hasActiveFilters=false + voiceover=true on MP4 uses -c:v copy (no wasted libx264 re-encode)
            List<List<String>> ffCmds = new ArrayList<>();
            StubProcessExecutor voExec = new StubProcessExecutor();
            voExec.mergedHandler = (cmd, out, err, cancelled) -> {
                if ("yt-dlp".equals(cmd.get(0))) {
                    String tpl = extractArgAfter(cmd, "-o");
                    Files.write(tempDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                if ("powershell".equals(cmd.get(0))) {
                    String encoded = cmd.get(cmd.size() - 1);
                    String decoded = new String(
                            java.util.Base64.getDecoder().decode(encoded),
                            StandardCharsets.UTF_16LE);
                    int s = decoded.indexOf("SetOutputToWaveFile('") + "SetOutputToWaveFile('".length();
                    int e = decoded.indexOf("')", s);
                    Files.write(Path.of(decoded.substring(s, e)), buildMinimalRiffWav(64, 64));
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                return new ProcessExecutor.ProcessResult(1, false);
            };
            voExec.splitHandler = (cmd, out, err, cancelled) -> {
                ffCmds.add(cmd);
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            VisualEditSettings neutralEnabled = new VisualEditSettings(true, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0);
            new TikTokToolController(voExec).downloadAndProcess(
                    Collections.singletonList(sampleVideo(1, "copy4", "Copy Clip", 10)),
                    tempDir,
                    neutralEnabled,
                    true,
                    false,
                    null,
                    null,
                    () -> false);

            assertEquals(1, ffCmds.size(), "FFmpeg ran once for voiceover-only MP4");
            int cvIdx = ffCmds.get(0).indexOf("-c:v");
            assertTrue(cvIdx > 0 && "copy".equals(ffCmds.get(0).get(cvIdx + 1)),
                    "Voiceover-only with neutral filters uses -c:v copy on MP4");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testNumericTableSortProgressResetAndProcessRunnerHelpers() throws Exception {
        // 1. Numeric formatted count comparison
        assertTrue(TikTokStudioApp.compareFormattedCounts("-", "0") < 0, "'-' sorts before '0'");
        assertTrue(TikTokStudioApp.compareFormattedCounts("900", "12,500") < 0, "'900' sorts numerically before '12,500'");
        assertTrue(TikTokStudioApp.compareFormattedCounts("12,500", "1,000,000") < 0, "'12,500' sorts before '1,000,000'");
        assertEquals(0, TikTokStudioApp.compareFormattedCounts("1,000", "1,000"), "Equal counts compare 0");

        // 2. formatCompletionSummary handles total == 0 cleanly
        assertEquals("Completed 0 video(s)", TikTokStudioApp.formatCompletionSummary(0, 0, 0, 0),
                "total=0 must not report 'All 0 video(s) already downloaded'");
        assertEquals("All 5 video(s) already downloaded (0 new)",
                TikTokStudioApp.formatCompletionSummary(0, 5, 5, 0),
                "All duplicates message");

        // 3. ProcessRunner single-dash version flag detection
        assertTrue(ProcessRunner.usesSingleDashVersion("ffmpeg"), "bare ffmpeg");
        assertTrue(ProcessRunner.usesSingleDashVersion("ffmpeg.exe"), "bare ffmpeg.exe");
        assertTrue(ProcessRunner.usesSingleDashVersion("C:\\tools\\bin\\ffmpeg.exe"), "Windows backslash ffmpeg.exe");
        assertTrue(ProcessRunner.usesSingleDashVersion("C:/tools/bin/ffmpeg.exe"), "Forward slash ffmpeg.exe");
        assertTrue(ProcessRunner.usesSingleDashVersion("/usr/bin/ffprobe"), "Unix ffprobe");
        assertFalse(ProcessRunner.usesSingleDashVersion("yt-dlp"), "yt-dlp uses --version");
        assertFalse(ProcessRunner.usesSingleDashVersion("C:\\bin\\yt-dlp.exe"), "yt-dlp.exe uses --version");

        // 4. AnimatedProgressBar resets displayedPercent to 0 on new run after completing at 100%
        runOnEdt(() -> {
            AnimatedProgressBar bar = new AnimatedProgressBar();
            try {
                bar.setProgressState(false, false, 100.0, "Done");
                assertDoubleEquals(100.0, bar.getDisplayedPercent(), 1e-9, "Completed bar sits at 100%");

                bar.setProgressState(true, false, 10.0, "New run 10%");
                assertDoubleEquals(0.0, bar.getDisplayedPercent(), 1e-9,
                        "Starting a new active run resets displayedPercent to 0 instead of easing backwards from 100%");
                bar.stepAnimation();
                assertTrue(bar.getDisplayedPercent() > 0.0 && bar.getDisplayedPercent() <= 10.0,
                        "New run animates forward toward 10%");
            } finally {
                bar.stopAnimation();
            }
        });

        // 5. JTable RowSorter sorts Likes numerically (not alphabetically)
        if (!GraphicsEnvironment.isHeadless()) {
            runOnEdt(() -> {
                TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(new StubProcessExecutor()));
                try {
                    app.getTableModel().addVideo(new VideoMetadata(1, "a", "A", "A", Collections.emptyList(), 900L, 0L, 0L, "https://www.tiktok.com/@u/video/a", "u", 5));
                    app.getTableModel().addVideo(new VideoMetadata(2, "b", "B", "B", Collections.emptyList(), 12500L, 0L, 0L, "https://www.tiktok.com/@u/video/b", "u", 5));
                    app.getTableModel().addVideo(new VideoMetadata(3, "c", "C", "C", Collections.emptyList(), null, 0L, 0L, "https://www.tiktok.com/@u/video/c", "u", 5));

                    app.getVideoTable().getRowSorter().toggleSortOrder(VideoTableModel.COL_LIKES);
                    // Ascending: "-" (null), "900", "12,500"
                    assertEquals("-", app.getVideoTable().getValueAt(0, VideoTableModel.COL_LIKES), "Row 0 ascending is '-'");
                    assertEquals("900", app.getVideoTable().getValueAt(1, VideoTableModel.COL_LIKES), "Row 1 ascending is 900");
                    assertEquals("12,500", app.getVideoTable().getValueAt(2, VideoTableModel.COL_LIKES), "Row 2 ascending is 12,500");

                    app.getVideoTable().getRowSorter().toggleSortOrder(VideoTableModel.COL_LIKES);
                    // Descending: "12,500", "900", "-"
                    assertEquals("12,500", app.getVideoTable().getValueAt(0, VideoTableModel.COL_LIKES), "Row 0 descending is 12,500");
                    assertEquals("900", app.getVideoTable().getValueAt(1, VideoTableModel.COL_LIKES), "Row 1 descending is 900");
                    assertEquals("-", app.getVideoTable().getValueAt(2, VideoTableModel.COL_LIKES), "Row 2 descending is '-'");
                } finally {
                    app.shutdownAndDispose();
                }
            });
        }
    }

    private static void testSwingCancelWaitsForCleanupAndStopsProgressBar() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        java.util.concurrent.CountDownLatch startedLatch = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseCleanupLatch = new java.util.concurrent.CountDownLatch(1);
        AtomicBoolean backgroundFinished = new AtomicBoolean(false);

        StubProcessExecutor exec = new StubProcessExecutor();
        exec.splitHandler = (cmd, out, err, cancelled) -> {
            startedLatch.countDown();
            // Emit one item so a publish chunk is in flight
            out.accept("{\"id\":\"900\",\"title\":\"In Flight\",\"webpage_url\":\"https://www.tiktok.com/@u/video/900\"}");
            try {
                releaseCleanupLatch.await(3, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                // Wait briefly even if interrupted to simulate cleanup before returning
                try {
                    releaseCleanupLatch.await(3, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException ignored2) {
                }
            }
            backgroundFinished.set(true);
            return new ProcessExecutor.ProcessResult(1, true);
        };

        AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
        runOnEdt(() -> {
            TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(exec));
            appRef.set(app);
            app.getUsernameField().setText("@creator");
            app.getFetchButton().doClick();
        });

        try {
            assertTrue(startedLatch.await(3, java.util.concurrent.TimeUnit.SECONDS), "Fetch worker started");

            runOnEdt(() -> {
                TikTokStudioApp app = appRef.get();
                app.getCancelButton().doClick();
                assertFalse(app.getCancelButton().isEnabled(), "Cancel button disabled while cancelling");
                assertFalse(app.getFetchButton().isEnabled(),
                        "Fetch button must stay disabled until background cleanup finishes");
            });

            // Release background cleanup
            releaseCleanupLatch.countDown();

            long deadline = System.currentTimeMillis() + 3000L;
            boolean unlocked = false;
            while (System.currentTimeMillis() < deadline) {
                AtomicBoolean ready = new AtomicBoolean(false);
                runOnEdt(() -> ready.set(appRef.get().getFetchButton().isEnabled()));
                if (ready.get()) {
                    unlocked = true;
                    break;
                }
                Thread.sleep(30L);
            }

            assertTrue(backgroundFinished.get(), "Background task finished cleanup before unlock");
            assertTrue(unlocked, "UI unlocked after background cancel completed");
            assertTrue(exec.cancelActiveCalled, "cancelActiveProcesses called on Cancel click");

            runOnEdt(() -> {
                TikTokStudioApp app = appRef.get();
                assertFalse(app.getAnimatedProgressBar().isActive(), "Progress bar inactive after cancel");
                assertFalse(app.getAnimatedProgressBar().isAnimating(), "Progress bar timer stopped after cancel");
                assertEquals("Cancelled", app.getAnimatedProgressBar().getStatusText(), "Progress bar shows Cancelled");
            });
        } finally {
            releaseCleanupLatch.countDown();
            TikTokStudioApp app = appRef.get();
            if (app != null) {
                runOnEdt(app::shutdownAndDispose);
            }
        }
    }

    private static void testYtDlpUtf8InjectionAndNonMp4VoiceoverEvenDimensionGuard() throws Exception {
        // 1. ProcessRunner.ensureUtf8OutputArgs injects --encoding utf-8 for yt-dlp commands only
        List<String> ytCmd = Arrays.asList("C:\\bin\\yt-dlp.exe", "--dump-json", "https://www.tiktok.com/@u");
        assertEquals(
                Arrays.asList("C:\\bin\\yt-dlp.exe", "--encoding", "utf-8", "--dump-json", "https://www.tiktok.com/@u"),
                ProcessRunner.ensureUtf8OutputArgs(ytCmd),
                "Injects --encoding utf-8 for yt-dlp.exe");

        List<String> alreadyEncoded = Arrays.asList("yt-dlp", "--encoding", "utf-8", "--dump-json", "https://www.tiktok.com/@u");
        assertEquals(alreadyEncoded, ProcessRunner.ensureUtf8OutputArgs(alreadyEncoded),
                "Does not duplicate --encoding when already present");

        List<String> versionCmd = Arrays.asList("yt-dlp", "--version");
        assertEquals(versionCmd, ProcessRunner.ensureUtf8OutputArgs(versionCmd),
                "Does not modify --version command");

        List<String> ffCmd = Arrays.asList("C:\\bin\\ffmpeg.exe", "-i", "in.mp4", "out.mp4");
        assertEquals(ffCmd, ProcessRunner.ensureUtf8OutputArgs(ffCmd),
                "Does not touch non-yt-dlp commands");

        // 2. Voiceover-only on non-MP4 (.webm) includes even-dimension crop guard so odd dimensions never crash libx264
        Path tempDir = createTempDir();
        try {
            List<List<String>> recordedFfmpeg = new ArrayList<>();
            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                if ("yt-dlp".equals(cmd.get(0))) {
                    String tpl = extractArgAfter(cmd, "-o");
                    Files.write(tempDir.resolve(tpl.replace("%(ext)s", "webm")), new byte[]{1, 2, 3});
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                if ("powershell".equals(cmd.get(0))) {
                    String encoded = cmd.get(cmd.size() - 1);
                    String decoded = new String(
                            java.util.Base64.getDecoder().decode(encoded),
                            StandardCharsets.UTF_16LE);
                    int s = decoded.indexOf("SetOutputToWaveFile('") + "SetOutputToWaveFile('".length();
                    int e = decoded.indexOf("')", s);
                    Files.write(Path.of(decoded.substring(s, e)), buildMinimalRiffWav(64, 64));
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                return new ProcessExecutor.ProcessResult(1, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                recordedFfmpeg.add(cmd);
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9, 9});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            TikTokToolController controller = new TikTokToolController(exec);
            controller.downloadAndProcess(
                    Collections.singletonList(sampleVideo(1, "oddwebm", "Odd Webm Clip", 10)),
                    tempDir,
                    new VisualEditSettings(false, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0),
                    true,
                    false,
                    null,
                    null,
                    () -> false);

            assertEquals(1, recordedFfmpeg.size(), "FFmpeg ran once for webm voiceover");
            List<String> actualFf = recordedFfmpeg.get(0);
            int vfIdx = actualFf.indexOf("-vf");
            assertTrue(vfIdx > 0, "Non-MP4 voiceover fallback must include -vf even-dimension guard");
            assertEquals("crop=trunc(iw/2)*2:trunc(ih/2)*2", actualFf.get(vfIdx + 1),
                    "Even-dimension crop guard applied for odd-dimension non-MP4 re-encode");
            int cvIdx = actualFf.indexOf("-c:v");
            assertTrue(cvIdx > 0 && "libx264".equals(actualFf.get(cvIdx + 1)),
                    "Non-MP4 voiceover fallback re-encodes with libx264");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testTtsPowerShellErrorHandlingIoFallbackAndZeroPcmRejection() throws Exception {
        Path tempDir = createTempDir();
        try {
            // 1. PowerShell script uses $ErrorActionPreference = 'Stop' and try/finally Dispose
            String script = TikTokToolController.buildVoiceoverPowerShellScript(tempDir.resolve("vo.wav"), "Hello");
            assertTrue(script.contains("$ErrorActionPreference = 'Stop'"),
                    "PowerShell TTS script sets ErrorActionPreference Stop so errors exit non-zero");
            assertTrue(script.contains("try {") && script.contains("} finally {") && script.contains("$s.Dispose()"),
                    "PowerShell TTS script disposes synthesizer in finally");

            // 2. All-zero PCM WAV (non-empty byte count, pure silence) is rejected
            byte[] allZeroWav = buildMinimalRiffWav(128, 128);
            for (int i = 44; i < allZeroWav.length; i++) {
                allZeroWav[i] = 0;
            }
            Path silentPcm = tempDir.resolve("all_zero.wav");
            Files.write(silentPcm, allZeroWav);
            assertFalse(TikTokToolController.hasUsableWavAudio(silentPcm),
                    "RIFF/WAVE with all-zero PCM samples must be rejected as silent");

            // 3. 2000 4-byte emojis capped to <= 6000 UTF-8 bytes so -EncodedCommand stays well under 32,767 chars
            StringBuilder emojiFlood = new StringBuilder();
            for (int i = 0; i < 2000; i++) {
                emojiFlood.append("\uD83D\uDD25");
            }
            String capped = TikTokToolController.sanitizeTtsText(emojiFlood.toString());
            int utf8Len = capped.getBytes(StandardCharsets.UTF_8).length;
            assertTrue(utf8Len <= 6000, "Sanitized TTS UTF-8 byte length <= 6000, got: " + utf8Len);
            String emojiScript = TikTokToolController.buildVoiceoverPowerShellScript(tempDir.resolve("e.wav"), capped);
            String encodedCmd = java.util.Base64.getEncoder()
                    .encodeToString(emojiScript.getBytes(StandardCharsets.UTF_16LE));
            assertTrue(encodedCmd.length() < 26000,
                    "EncodedCommand length stays safely below Windows 32,767 limit, got: " + encodedCmd.length());

            // 4. IOException launching powershell falls back cleanly to original audio instead of failing the video
            List<List<String>> ffCmds = new ArrayList<>();
            List<String> logs = new ArrayList<>();
            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                if ("yt-dlp".equals(cmd.get(0))) {
                    String tpl = extractArgAfter(cmd, "-o");
                    Files.write(tempDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2, 3});
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                if ("powershell".equals(cmd.get(0))) {
                    throw new IOException("Cannot run program \"powershell\": not found");
                }
                return new ProcessExecutor.ProcessResult(1, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                ffCmds.add(cmd);
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{7, 8});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            TikTokToolController controller = new TikTokToolController(exec);
            TikTokToolController.DownloadSummary summary = controller.downloadAndProcess(
                    Collections.singletonList(sampleVideo(1, "nops", "No PS Clip", 10)),
                    tempDir,
                    VisualEditSettings.defaults(),
                    true,
                    false,
                    null,
                    logs::add,
                    () -> false);

            assertEquals(1, summary.getOutputFiles().size(), "Video still succeeds when powershell cannot launch");
            assertEquals(1, ffCmds.size(), "FFmpeg still runs once");
            assertFalse(ffCmds.get(0).contains("1:a:0"), "Falls back to original video audio when powershell unavailable");
            assertTrue(logs.stream().anyMatch(l -> l.contains("TTS unavailable")),
                    "Logs TTS unavailable fallback");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testCancelDuringToolCheckAndDirectDownloadPhotoAndBlankUrlSkip() throws Exception {
        Path tempDir = createTempDir();
        try {
            // 1. Cancel occurring DURING checkExecutable throws CancellationException (not IllegalStateException)
            AtomicBoolean cancelDuringCheck = new AtomicBoolean(false);
            ProcessExecutor cancelCheckExec = new ProcessExecutor() {
                @Override
                public ToolStatus checkExecutable(String executable) {
                    cancelDuringCheck.set(true);
                    return new ToolStatus(false, "", executable + " check interrupted.");
                }

                @Override
                public ProcessResult executeSplit(List<String> cmd, Consumer<String> out, Consumer<String> err, BooleanSupplier cancelled) {
                    return new ProcessResult(0, false);
                }

                @Override
                public ProcessResult executeMerged(List<String> cmd, Consumer<String> out, BooleanSupplier cancelled) {
                    return new ProcessResult(0, false);
                }
            };

            TikTokToolController cancelController = new TikTokToolController(cancelCheckExec);
            List<TikTokToolController.ProgressUpdate> fetchProgress = new ArrayList<>();
            assertThrows(
                    CancellationException.class,
                    () -> cancelController.fetchProfile("@creator", 10, null, fetchProgress::add, null, cancelDuringCheck::get),
                    "Cancelling during checkExecutable in fetchProfile throws CancellationException");
            assertTrue(fetchProgress.stream().anyMatch(u -> u.getStage() == TikTokToolController.Stage.CANCELLED),
                    "Emits CANCELLED progress when cancelled during fetch preflight");

            cancelDuringCheck.set(false);
            List<TikTokToolController.ProgressUpdate> dlProgress = new ArrayList<>();
            assertThrows(
                    CancellationException.class,
                    () -> cancelController.downloadAndProcess(
                            Collections.singletonList(sampleVideo(1, "c1", "Clip", 10)),
                            tempDir,
                            VisualEditSettings.defaults(),
                            false,
                            false,
                            dlProgress::add,
                            null,
                            cancelDuringCheck::get),
                    "Cancelling during checkExecutable in downloadAndProcess throws CancellationException");
            assertTrue(dlProgress.stream().anyMatch(u -> u.getStage() == TikTokToolController.Stage.CANCELLED),
                    "Emits CANCELLED progress when cancelled during download preflight");

            // 2. Direct download mode skips photo/audio-only posts (deletes .m4a) and skips blank-URL items in a batch
            Path audioOut = tempDir.resolve("Photo [p1].m4a");
            Path videoOut = tempDir.resolve("Real [v1].mp4");
            StubProcessExecutor directExec = new StubProcessExecutor();
            directExec.mergedHandler = (cmd, out, err, cancelled) -> {
                String url = cmd.get(cmd.size() - 1);
                if (url.endsWith("/p1")) {
                    Files.write(audioOut, new byte[]{1, 2});
                    out.accept("[download] Destination: " + audioOut);
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                Files.write(videoOut, new byte[]{3, 4});
                out.accept("[download] Destination: " + videoOut);
                return new ProcessExecutor.ProcessResult(0, false);
            };

            VideoMetadata blankUrl = new VideoMetadata(1, "b1", "Missing URL", "desc", Collections.emptyList(), 0L, 0L, 0L, "", "u", 5);
            VideoMetadata audioPost = sampleVideo(2, "p1", "Photo Post", 5);
            VideoMetadata goodVideo = sampleVideo(3, "v1", "Real Video", 10);

            TikTokToolController directController = new TikTokToolController(directExec);
            TikTokToolController.DownloadSummary batchSummary = directController.downloadAndProcess(
                    Arrays.asList(blankUrl, audioPost, goodVideo),
                    tempDir,
                    new VisualEditSettings(false, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0),
                    false,
                    false,
                    null,
                    null,
                    () -> false);

            assertEquals(3, batchSummary.getTotalAttempted(), "3 items attempted in direct batch");
            assertEquals(2, batchSummary.getFailedCount(), "Blank URL and audio-only post skipped as failed");
            assertEquals(Collections.singletonList(goodVideo), batchSummary.getSucceededVideos(), "Only real video succeeded");
            assertFalse(Files.exists(audioOut), "Stray audio-only .m4a deleted when skipped in direct mode");
            assertTrue(Files.exists(videoOut), "Real video kept");

            // Single video with blank URL still throws IllegalArgumentException
            assertThrows(
                    IllegalArgumentException.class,
                    () -> directController.downloadAndProcess(
                            Collections.singletonList(blankUrl),
                            tempDir,
                            new VisualEditSettings(false, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0),
                            false,
                            false,
                            null,
                            null,
                            () -> false),
                    "Single blank-URL video throws IllegalArgumentException");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testLoadDownloadedIdsTrailingAnchorAndHashtagFilenameDedup() throws Exception {
        Path tempDir = createTempDir();
        try {
            // 1. loadDownloadedIds extracts only the trailing video ID and supports non-MP4 direct downloads
            Files.write(tempDir.resolve("Best [2026] Highlights [731001]_edited.mp4"), new byte[]{1});
            Files.write(tempDir.resolve("Clip [1080p] [731002]_edited_2.mp4"), new byte[]{1});
            Files.write(tempDir.resolve("Direct WebM [731003].webm"), new byte[]{1});
            Files.write(tempDir.resolve("Direct MKV [731004].mkv"), new byte[]{1});

            java.util.Set<String> ids = TikTokToolController.loadDownloadedIds(tempDir);
            assertTrue(ids.contains("731001"), "Extracts trailing ID 731001");
            assertTrue(ids.contains("731002"), "Extracts trailing ID 731002 with _edited_2 suffix");
            assertTrue(ids.contains("731003"), "Extracts ID 731003 from .webm");
            assertTrue(ids.contains("731004"), "Extracts ID 731004 from .mkv");
            assertFalse(ids.contains("2026"), "Must NOT add bracketed title tag [2026] as a video ID");
            assertFalse(ids.contains("1080p"), "Must NOT add bracketed title tag [1080p] as a video ID");

            // 2. Scattered hashtags in title/description are NOT duplicated at end of edited filename
            VideoMetadata scattered = new VideoMetadata(
                    1,
                    "9999",
                    "Check #fyp out #dance",
                    "Check #fyp out #dance",
                    Arrays.asList("#fyp", "#dance"),
                    10L, 1L, 100L,
                    "https://www.tiktok.com/@u/video/9999",
                    "u",
                    10);
            Path out = TikTokToolController.resolveUniqueEditedOutput(tempDir, scattered);
            assertEquals("Check #fyp out #dance [9999]_edited.mp4", out.getFileName().toString(),
                    "Scattered hashtags already in title must not be duplicated");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testSortedViewOrderSelectionAllInOneLimitAndAttributionCsvSafety() throws Exception {
        // 1. computeAllInOneFetchLimit
        assertEquals(0, TikTokStudioApp.computeAllInOneFetchLimit(0, false), "All (0) always fetches unlimited (0)");
        assertEquals(0, TikTokStudioApp.computeAllInOneFetchLimit(0, true), "All (0) with skipDownloaded fetches unlimited (0)");
        assertEquals(10, TikTokStudioApp.computeAllInOneFetchLimit(10, false), "Limit 10 without skip caps yt-dlp at 10");
        assertEquals(0, TikTokStudioApp.computeAllInOneFetchLimit(10, true), "Limit 10 with skip streams until 10 new found");
        assertEquals(0, TikTokStudioApp.computeAllInOneFetchLimit(1500, false), "Limit > 1000 streams with stopEarly");

        // 2. csvEscape neutralizes spreadsheet formula injection
        assertEquals("\"'=HYPERLINK(\"\"http://evil\"\",\"\"x\"\")\"",
                TikTokStudioApp.csvEscape("=HYPERLINK(\"http://evil\",\"x\")"),
                "Formula starting with '=' prefixed with apostrophe");
        assertEquals("\"'+1+2\"", TikTokStudioApp.csvEscape("+1+2"), "Leading '+' neutralized");
        assertEquals("\"'-cmd\"", TikTokStudioApp.csvEscape("-cmd"), "Leading '-' neutralized");
        assertEquals("\"'@SUM(A1)\"", TikTokStudioApp.csvEscape("@SUM(A1)"), "Leading '@' neutralized");
        assertEquals("\"Normal Title\"", TikTokStudioApp.csvEscape("Normal Title"), "Normal title unchanged");

        // 3. writeAttributionLog writes UTF-8 BOM + header on new and 0-byte CSV, and view-order selection respects table sort
        if (!GraphicsEnvironment.isHeadless()) {
            Path tempDir = createTempDir();
            try {
                runOnEdt(() -> {
                    TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(new StubProcessExecutor()));
                    try {
                        VideoMetadata low = new VideoMetadata(1, "low", "Low", "Low", Collections.emptyList(), 50L, 0L, 0L, "https://www.tiktok.com/@u/video/low", "u", 5);
                        VideoMetadata high = new VideoMetadata(2, "high", "High", "High", Collections.emptyList(), 50000L, 0L, 0L, "https://www.tiktok.com/@u/video/high", "u", 5);
                        VideoMetadata mid = new VideoMetadata(3, "mid", "Mid", "Mid", Collections.emptyList(), 900L, 0L, 0L, "https://www.tiktok.com/@u/video/mid", "u", 5);
                        app.getTableModel().setVideos(Arrays.asList(low, high, mid));
                        app.getTableModel().selectAll();

                        // Sort Likes ascending then descending -> high (50,000), mid (900), low (50)
                        app.getVideoTable().getRowSorter().toggleSortOrder(VideoTableModel.COL_LIKES);
                        app.getVideoTable().getRowSorter().toggleSortOrder(VideoTableModel.COL_LIKES);

                        List<VideoMetadata> ordered = app.getSelectedVideosInViewOrder();
                        assertEquals(Arrays.asList(high, mid, low), ordered,
                                "Selected videos follow visible sorted table order");

                        // Test attribution.csv on pre-existing 0-byte empty file
                        Path csvPath = tempDir.resolve("attribution.csv");
                        Files.write(csvPath, new byte[0]);
                        VideoMetadata khmerAndFormula = new VideoMetadata(
                                1, "kf1", "=Khmer \u179F\u17BD\u179F\u17D2\u178F\u17B8", "desc",
                                Collections.singletonList("#fyp"), 1L, 0L, 0L,
                                "https://www.tiktok.com/@u/video/kf1", "u", 5);
                        app.writeAttributionLog(tempDir, Collections.singletonList(khmerAndFormula));

                        String content = Files.readString(csvPath, StandardCharsets.UTF_8);
                        assertTrue(content.startsWith("\uFEFFtimestamp,title,url,hashtags,permission_status\n"),
                                "0-byte attribution.csv gets UTF-8 BOM + header row");
                        assertTrue(content.contains("\"'=Khmer \u179F\u17BD\u179F\u17D2\u178F\u17B8\""),
                                "Formula prefix neutralized and Khmer preserved");
                    } finally {
                        app.shutdownAndDispose();
                    }
                });
            } finally {
                deleteRecursively(tempDir);
            }
        }
    }

    private static void testPartialBatchCancellationAttributionLogging() throws Exception {
        // 1. Headless-safe: controller onVideoSucceeded callback + interrupt-safe metadata writes
        Path ctrlDir = createTempDir();
        try {
            VideoMetadata v1 = sampleVideo(1, "pb1", "First Completed", 10);
            VideoMetadata v2 = sampleVideo(2, "pb2", "Second Cancelled", 10);
            VideoMetadata v3 = sampleVideo(3, "pb3", "Third Never Started", 10);

            AtomicBoolean cancelFlag = new AtomicBoolean(false);
            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                String url = cmd.get(cmd.size() - 1);
                String tpl = extractArgAfter(cmd, "-o");
                if (url.endsWith("/pb2")) {
                    cancelFlag.set(true);
                    return new ProcessExecutor.ProcessResult(1, true);
                }
                Files.write(ctrlDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                return new ProcessExecutor.ProcessResult(0, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{7, 8});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            List<VideoMetadata> incrementallySucceeded = new ArrayList<>();
            TikTokToolController controller = new TikTokToolController(exec);
            assertThrows(
                    CancellationException.class,
                    () -> controller.downloadAndProcess(
                            Arrays.asList(v1, v2, v3),
                            ctrlDir,
                            VisualEditSettings.defaults(),
                            false,
                            true,
                            incrementallySucceeded::add,
                            null,
                            null,
                            cancelFlag::get),
                    "Mid-batch cancellation throws CancellationException");

            assertEquals(Collections.singletonList(v1), incrementallySucceeded,
                    "onVideoSucceeded fires only for completed video v1 before cancellation");
            assertTrue(TikTokToolController.loadDownloadedIds(ctrlDir).contains("pb1"),
                    "pb1 recorded in download history");
            assertFalse(TikTokToolController.loadDownloadedIds(ctrlDir).contains("pb2"),
                    "Cancelled pb2 not recorded in download history");

            // Interrupt-safe persistence: recordDownloadedId & appendAttributionLog succeed even if interrupted
            Thread.currentThread().interrupt();
            try {
                TikTokToolController.recordDownloadedId(ctrlDir, "int_id", null);
                TikTokStudioApp.appendAttributionLog(ctrlDir, Collections.singletonList(v1));
                assertTrue(Thread.currentThread().isInterrupted(),
                        "Interrupt status preserved after interrupt-safe metadata writes");
            } finally {
                Thread.interrupted();
            }
            assertTrue(TikTokToolController.loadDownloadedIds(ctrlDir).contains("int_id"),
                    "recordDownloadedId persisted despite pre-existing thread interrupt");
            String csv = Files.readString(ctrlDir.resolve("attribution.csv"), StandardCharsets.UTF_8);
            assertTrue(csv.contains("\"First Completed\""),
                    "appendAttributionLog persisted despite pre-existing thread interrupt");
        } finally {
            deleteRecursively(ctrlDir);
        }

        if (GraphicsEnvironment.isHeadless()) {
            return;
        }

        // 2. Full Swing startDownloadingWithLimit mid-batch cancellation writes attribution.csv for completed items
        Path dlDir = createTempDir();
        Path dlNoAttrDir = createTempDir();
        Path aioDir = createTempDir();
        try {
            // 2a. startDownloadingWithLimit with Track Attribution enabled
            {
                java.util.concurrent.CountDownLatch secondStarted = new java.util.concurrent.CountDownLatch(1);
                StubProcessExecutor dlExec = new StubProcessExecutor();
                dlExec.mergedHandler = (cmd, out, err, cancelled) -> {
                    String url = cmd.get(cmd.size() - 1);
                    String tpl = extractArgAfter(cmd, "-o");
                    if (url.endsWith("/dl2")) {
                        secondStarted.countDown();
                        long deadline = System.currentTimeMillis() + 3000L;
                        while (!cancelled.getAsBoolean() && System.currentTimeMillis() < deadline) {
                            try {
                                Thread.sleep(20L);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                return new ProcessExecutor.ProcessResult(1, true);
                            }
                        }
                        return new ProcessExecutor.ProcessResult(1, true);
                    }
                    Files.write(dlDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                    return new ProcessExecutor.ProcessResult(0, false);
                };
                dlExec.splitHandler = (cmd, out, err, cancelled) -> {
                    Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9, 9});
                    return new ProcessExecutor.ProcessResult(0, false);
                };

                VideoMetadata d1 = sampleVideo(1, "dl1", "Download One", 10);
                VideoMetadata d2 = sampleVideo(2, "dl2", "Download Two", 10);
                VideoMetadata d3 = sampleVideo(3, "dl3", "Download Three", 10);

                AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
                runOnEdt(() -> {
                    TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(dlExec));
                    appRef.set(app);
                    app.getNarrationCheckBox().setSelected(false);
                    app.getTrackAttributionCheckBox().setSelected(true);
                    app.startDownloadingWithLimit(Arrays.asList(d1, d2, d3), dlDir, 3);
                });
                try {
                    assertTrue(secondStarted.await(3, java.util.concurrent.TimeUnit.SECONDS),
                            "Second download started after first completed");
                    runOnEdt(() -> appRef.get().getCancelButton().doClick());
                    assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                            "UI unlocked after partial-batch download cancel");

                    Path csvPath = dlDir.resolve("attribution.csv");
                    assertTrue(Files.isRegularFile(csvPath),
                            "attribution.csv must be created for completed video in cancelled download batch");
                    String content = Files.readString(csvPath, StandardCharsets.UTF_8);
                    String[] lines = content.split("\n");
                    assertEquals(2, lines.length, "attribution.csv has header + exactly 1 completed video");
                    assertTrue(content.startsWith("\uFEFFtimestamp,title,url,hashtags,permission_status\n"),
                            "attribution.csv starts with UTF-8 BOM + header");
                    assertTrue(content.contains("\"Download One\"") && content.contains("/video/dl1"),
                            "attribution.csv logs completed video dl1");
                    assertFalse(content.contains("Download Two") || content.contains("/video/dl2"),
                            "attribution.csv excludes cancelled video dl2");
                    assertFalse(content.contains("Download Three") || content.contains("/video/dl3"),
                            "attribution.csv excludes unstarted video dl3");

                    java.util.Set<String> ids = TikTokToolController.loadDownloadedIds(dlDir);
                    assertTrue(ids.contains("dl1"), "dl1 recorded in .downloaded_ids.txt");
                    assertFalse(ids.contains("dl2") || ids.contains("dl3"), "dl2/dl3 not in .downloaded_ids.txt");

                    AtomicReference<String> logRef = new AtomicReference<>();
                    runOnEdt(() -> logRef.set(appRef.get().getLogArea().getText()));
                    assertTrue(logRef.get().contains("[Attribution] Logged 1 clip(s) to"),
                            "Activity log reports partial attribution count on cancel");
                } finally {
                    TikTokStudioApp app = appRef.get();
                    if (app != null) {
                        runOnEdt(app::shutdownAndDispose);
                    }
                }
            }

            // 2b. startDownloadingWithLimit with Track Attribution DISABLED does NOT create attribution.csv
            {
                java.util.concurrent.CountDownLatch secondStarted = new java.util.concurrent.CountDownLatch(1);
                StubProcessExecutor noAttrExec = new StubProcessExecutor();
                noAttrExec.mergedHandler = (cmd, out, err, cancelled) -> {
                    String url = cmd.get(cmd.size() - 1);
                    String tpl = extractArgAfter(cmd, "-o");
                    if (url.endsWith("/na2")) {
                        secondStarted.countDown();
                        long deadline = System.currentTimeMillis() + 3000L;
                        while (!cancelled.getAsBoolean() && System.currentTimeMillis() < deadline) {
                            try {
                                Thread.sleep(20L);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                return new ProcessExecutor.ProcessResult(1, true);
                            }
                        }
                        return new ProcessExecutor.ProcessResult(1, true);
                    }
                    Files.write(dlNoAttrDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                    return new ProcessExecutor.ProcessResult(0, false);
                };
                noAttrExec.splitHandler = (cmd, out, err, cancelled) -> {
                    Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9, 9});
                    return new ProcessExecutor.ProcessResult(0, false);
                };

                AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
                runOnEdt(() -> {
                    TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(noAttrExec));
                    appRef.set(app);
                    app.getNarrationCheckBox().setSelected(false);
                    app.getTrackAttributionCheckBox().setSelected(false);
                    app.startDownloadingWithLimit(
                            Arrays.asList(sampleVideo(1, "na1", "No Attr One", 10), sampleVideo(2, "na2", "No Attr Two", 10)),
                            dlNoAttrDir,
                            2);
                });
                try {
                    assertTrue(secondStarted.await(3, java.util.concurrent.TimeUnit.SECONDS),
                            "Second video started in disabled-attribution batch");
                    runOnEdt(() -> appRef.get().getCancelButton().doClick());
                    assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                            "UI unlocked after disabled-attribution cancel");
                    assertFalse(Files.exists(dlNoAttrDir.resolve("attribution.csv")),
                            "attribution.csv must not be created when Track Attribution is unchecked");
                } finally {
                    TikTokStudioApp app = appRef.get();
                    if (app != null) {
                        runOnEdt(app::shutdownAndDispose);
                    }
                }
            }

            // 2c. startAllInOneWithLimit mid-batch cancellation writes attribution.csv for completed video only
            {
                java.util.concurrent.CountDownLatch secondStarted = new java.util.concurrent.CountDownLatch(1);
                StubProcessExecutor aioExec = new StubProcessExecutor();
                aioExec.splitHandler = (cmd, out, err, cancelled) -> {
                    if ("yt-dlp".equals(cmd.get(0))) {
                        out.accept("{\"id\":\"aio1\",\"title\":\"AllInOne One\",\"webpage_url\":\"https://www.tiktok.com/@u/video/aio1\",\"duration\":10}");
                        out.accept("{\"id\":\"aio2\",\"title\":\"AllInOne Two\",\"webpage_url\":\"https://www.tiktok.com/@u/video/aio2\",\"duration\":10}");
                        out.accept("{\"id\":\"aio3\",\"title\":\"AllInOne Three\",\"webpage_url\":\"https://www.tiktok.com/@u/video/aio3\",\"duration\":10}");
                        return new ProcessExecutor.ProcessResult(0, false);
                    }
                    // ffmpeg
                    Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9, 9});
                    return new ProcessExecutor.ProcessResult(0, false);
                };
                aioExec.mergedHandler = (cmd, out, err, cancelled) -> {
                    String url = cmd.get(cmd.size() - 1);
                    String tpl = extractArgAfter(cmd, "-o");
                    if (url.endsWith("/aio2")) {
                        secondStarted.countDown();
                        long deadline = System.currentTimeMillis() + 3000L;
                        while (!cancelled.getAsBoolean() && System.currentTimeMillis() < deadline) {
                            try {
                                Thread.sleep(20L);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                return new ProcessExecutor.ProcessResult(1, true);
                            }
                        }
                        return new ProcessExecutor.ProcessResult(1, true);
                    }
                    Files.write(aioDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                    return new ProcessExecutor.ProcessResult(0, false);
                };

                AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
                runOnEdt(() -> {
                    TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(aioExec));
                    appRef.set(app);
                    app.getNarrationCheckBox().setSelected(false);
                    app.getTrackAttributionCheckBox().setSelected(true);
                    app.startAllInOneWithLimit("@u", aioDir, 3);
                });
                try {
                    assertTrue(secondStarted.await(3, java.util.concurrent.TimeUnit.SECONDS),
                            "All-in-One reached second video after first completed");
                    runOnEdt(() -> appRef.get().getCancelButton().doClick());
                    assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                            "UI unlocked after All-in-One partial-batch cancel");

                    Path csvPath = aioDir.resolve("attribution.csv");
                    assertTrue(Files.isRegularFile(csvPath),
                            "attribution.csv must be written for completed video in cancelled All-in-One batch");
                    String content = Files.readString(csvPath, StandardCharsets.UTF_8);
                    String[] lines = content.split("\n");
                    assertEquals(2, lines.length, "All-in-One attribution.csv has header + exactly 1 completed video");
                    assertTrue(content.contains("\"AllInOne One\"") && content.contains("/video/aio1"),
                            "All-in-One attribution.csv logs completed aio1");
                    assertFalse(content.contains("AllInOne Two") || content.contains("/video/aio2"),
                            "All-in-One attribution.csv excludes cancelled aio2");
                    assertFalse(content.contains("AllInOne Three") || content.contains("/video/aio3"),
                            "All-in-One attribution.csv excludes unstarted aio3");

                    AtomicReference<String> logRef = new AtomicReference<>();
                    runOnEdt(() -> logRef.set(appRef.get().getLogArea().getText()));
                    assertTrue(logRef.get().contains("[Attribution] Logged 1 clip(s) to"),
                            "All-in-One activity log reports partial attribution count on cancel");
                } finally {
                    TikTokStudioApp app = appRef.get();
                    if (app != null) {
                        runOnEdt(app::shutdownAndDispose);
                    }
                }
            }
        } finally {
            deleteRecursively(dlDir);
            deleteRecursively(dlNoAttrDir);
            deleteRecursively(aioDir);
        }
    }

    private static void testWorkerThreadVisibilityAndResidualInterruptCleanup() throws Exception {
        // 1. Audit activeWorkerThread field is declared volatile
        java.lang.reflect.Field workerThreadField = TikTokStudioApp.class.getDeclaredField("activeWorkerThread");
        assertTrue(java.lang.reflect.Modifier.isVolatile(workerThreadField.getModifiers()),
                "activeWorkerThread must be volatile for cross-thread visibility");
        workerThreadField.setAccessible(true);

        if (GraphicsEnvironment.isHeadless()) {
            return;
        }

        // 2. Cancel interrupts a SwingWorker that returns with Thread.currentThread().isInterrupted() == true;
        //    doInBackground() finally must clear activeWorkerThread AND clear the pooled thread's interrupt flag.
        java.util.concurrent.CountDownLatch fetch1Started = new java.util.concurrent.CountDownLatch(1);
        AtomicReference<Thread> fetch1Thread = new AtomicReference<>();
        AtomicBoolean sawStaleInterruptOnNextRun = new AtomicBoolean(false);
        AtomicBoolean isFirstRun = new AtomicBoolean(true);

        StubProcessExecutor exec = new StubProcessExecutor();
        exec.splitHandler = (cmd, out, err, cancelled) -> {
            if (isFirstRun.get()) {
                fetch1Thread.set(Thread.currentThread());
                fetch1Started.countDown();
                try {
                    Thread.sleep(5000L);
                } catch (InterruptedException ex) {
                    // Simulate ProcessRunner restoring interrupt status before returning
                    Thread.currentThread().interrupt();
                }
                return new ProcessExecutor.ProcessResult(1, true);
            }
            if (Thread.currentThread().isInterrupted()) {
                sawStaleInterruptOnNextRun.set(true);
            }
            out.accept("{\"id\":\"clean1\",\"title\":\"Clean Next Fetch\",\"webpage_url\":\"https://www.tiktok.com/@u/video/clean1\"}");
            return new ProcessExecutor.ProcessResult(0, false);
        };

        AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
        runOnEdt(() -> {
            TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(exec));
            appRef.set(app);
            app.getUsernameField().setText("@u");
            app.getFetchButton().doClick();
        });
        try {
            assertTrue(fetch1Started.await(3, java.util.concurrent.TimeUnit.SECONDS), "First fetch worker started");
            runOnEdt(() -> appRef.get().getCancelButton().doClick());
            assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                    "UI unlocked after interrupted fetch cancel");

            Thread captured = fetch1Thread.get();
            assertNotNull(captured, "Captured SwingWorker background thread");
            assertFalse(captured.isInterrupted(),
                    "Pooled SwingWorker thread must not retain residual interrupt flag after cancel");
            assertTrue(workerThreadField.get(appRef.get()) == null,
                    "activeWorkerThread cleared to null after worker exit");

            // Immediately run a second fetch to verify the SwingWorker pool runs cleanly without stale interrupts
            isFirstRun.set(false);
            runOnEdt(() -> appRef.get().getFetchButton().doClick());
            assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                    "Second fetch completed cleanly");
            assertFalse(sawStaleInterruptOnNextRun.get(),
                    "Subsequent SwingWorker task must not observe a stale interrupt flag");
            AtomicReference<Integer> rowCountRef = new AtomicReference<>();
            runOnEdt(() -> rowCountRef.set(appRef.get().getTableModel().getRowCount()));
            assertEquals(Integer.valueOf(1), rowCountRef.get(), "Second fetch populated 1 video row");

            // 3. Also verify InterruptedException throw path in download worker clears interrupt flag
            Path tmpDir = createTempDir();
            try {
                java.util.concurrent.CountDownLatch dlStarted = new java.util.concurrent.CountDownLatch(1);
                AtomicReference<Thread> dlThread = new AtomicReference<>();
                exec.mergedHandler = (cmd, out, err, cancelled) -> {
                    dlThread.set(Thread.currentThread());
                    dlStarted.countDown();
                    try {
                        Thread.sleep(5000L);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw ex;
                    }
                    return new ProcessExecutor.ProcessResult(1, true);
                };

                runOnEdt(() -> {
                    TikTokStudioApp app = appRef.get();
                    app.getNarrationCheckBox().setSelected(false);
                    app.startDownloadingWithLimit(
                            Collections.singletonList(sampleVideo(1, "ie1", "Interrupt Clip", 10)),
                            tmpDir,
                            1);
                });
                assertTrue(dlStarted.await(3, java.util.concurrent.TimeUnit.SECONDS), "Download worker started");
                runOnEdt(() -> appRef.get().getCancelButton().doClick());
                assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                        "UI unlocked after InterruptedException cancel");
                assertNotNull(dlThread.get(), "Captured download SwingWorker thread");
                assertFalse(dlThread.get().isInterrupted(),
                        "Download SwingWorker thread interrupt flag cleared after InterruptedException");
                assertTrue(workerThreadField.get(appRef.get()) == null,
                        "activeWorkerThread cleared to null after download InterruptedException");
            } finally {
                deleteRecursively(tmpDir);
            }
        } finally {
            TikTokStudioApp app = appRef.get();
            if (app != null) {
                runOnEdt(app::shutdownAndDispose);
            }
        }
    }

    private static void testCancelResumeAttributionAndHistoryNewlineSafety() throws Exception {
        // 1. Headless-safe: missing trailing newline in attribution.csv & .downloaded_ids.txt never fuses rows/IDs
        Path nlDir = createTempDir();
        try {
            Path csvPath = nlDir.resolve("attribution.csv");
            Files.writeString(
                    csvPath,
                    "\uFEFFtimestamp,title,url,hashtags,permission_status\n"
                            + "\"2026-01-01T00:00:00Z\",\"Prev Clip\",\"https://www.tiktok.com/@u/video/prev1\",\"#a\",\"AUTHORIZED_PENDING_REVIEW\"",
                    StandardCharsets.UTF_8);
            VideoMetadata nextVid = sampleVideo(2, "next2", "Next Clip", 10);
            TikTokStudioApp.appendAttributionLog(nlDir, Collections.singletonList(nextVid));

            String csvText = Files.readString(csvPath, StandardCharsets.UTF_8);
            String[] lines = csvText.split("\n");
            assertEquals(3, lines.length, "Appending to CSV without trailing newline must produce 3 separate lines");
            assertTrue(lines[1].contains("\"Prev Clip\"") && !lines[1].contains("\"Next Clip\""),
                    "Previous CSV row remains intact");
            assertTrue(lines[2].contains("\"Next Clip\"") && lines[2].contains("/video/next2"),
                    "Appended CSV row starts cleanly on its own line");

            Path historyFile = nlDir.resolve(TikTokToolController.DOWNLOAD_HISTORY_FILE);
            Files.writeString(historyFile, "prev1", StandardCharsets.UTF_8);
            TikTokToolController.recordDownloadedId(nlDir, "next2", null);
            java.util.Set<String> ids = TikTokToolController.loadDownloadedIds(nlDir);
            assertTrue(ids.contains("prev1"), "Pre-existing ID without trailing newline preserved");
            assertTrue(ids.contains("next2"), "Newly appended ID preserved on its own line");
            assertEquals(2, ids.size(), "Exactly 2 separate IDs recorded (no prev1next2 merge)");
        } finally {
            deleteRecursively(nlDir);
        }

        if (GraphicsEnvironment.isHeadless()) {
            return;
        }

        // 2. writeAttributionLog(null, ...) must not falsely log success to "null"
        runOnEdt(() -> {
            TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(new StubProcessExecutor()));
            try {
                app.writeAttributionLog(null, Collections.singletonList(sampleVideo(1, "n1", "Null Dir", 5)));
                assertFalse(app.getLogArea().getText().contains("Logged 1 clip(s) to null"),
                        "writeAttributionLog(null, ...) must not claim it logged to null");
            } finally {
                app.shutdownAndDispose();
            }
        });

        // 3. Full Swing E2E cancel + resume on startDownloadingWithLimit and startAllInOneWithLimit
        Path dlDir = createTempDir();
        Path aioDir = createTempDir();
        try {
            // 3a. startDownloadingWithLimit: cancel during video 2 of 3, then resume to completion
            {
                AtomicBoolean cancelOnSecond = new AtomicBoolean(true);
                java.util.concurrent.CountDownLatch secondStarted = new java.util.concurrent.CountDownLatch(1);
                StubProcessExecutor exec = new StubProcessExecutor();
                exec.mergedHandler = (cmd, out, err, cancelled) -> {
                    String url = cmd.get(cmd.size() - 1);
                    String tpl = extractArgAfter(cmd, "-o");
                    if (cancelOnSecond.get() && url.endsWith("/cr2")) {
                        secondStarted.countDown();
                        long deadline = System.currentTimeMillis() + 3000L;
                        while (!cancelled.getAsBoolean() && System.currentTimeMillis() < deadline) {
                            try {
                                Thread.sleep(20L);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                return new ProcessExecutor.ProcessResult(1, true);
                            }
                        }
                        return new ProcessExecutor.ProcessResult(1, true);
                    }
                    Files.write(dlDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                    return new ProcessExecutor.ProcessResult(0, false);
                };
                exec.splitHandler = (cmd, out, err, cancelled) -> {
                    Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9, 9});
                    return new ProcessExecutor.ProcessResult(0, false);
                };

                List<VideoMetadata> batch = Arrays.asList(
                        sampleVideo(1, "cr1", "Clip One", 10),
                        sampleVideo(2, "cr2", "Clip Two", 10),
                        sampleVideo(3, "cr3", "Clip Three", 10));

                AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
                runOnEdt(() -> {
                    TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(exec));
                    appRef.set(app);
                    app.setShowCompletionDialogs(false);
                    app.getNarrationCheckBox().setSelected(false);
                    app.getSkipDownloadedCheckBox().setSelected(true);
                    app.getTrackAttributionCheckBox().setSelected(true);
                    app.startDownloadingWithLimit(batch, dlDir, 3);
                });
                try {
                    assertTrue(secondStarted.await(3, java.util.concurrent.TimeUnit.SECONDS),
                            "Run 1 reached video 2");
                    runOnEdt(() -> appRef.get().getCancelButton().doClick());
                    assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                            "UI unlocked after Run 1 cancel");

                    Path csvPath = dlDir.resolve("attribution.csv");
                    assertEquals(2, Files.readString(csvPath, StandardCharsets.UTF_8).split("\n").length,
                            "After cancel, attribution.csv has header + cr1");

                    // Immediately resume on the same 3 videos
                    cancelOnSecond.set(false);
                    runOnEdt(() -> appRef.get().startDownloadingWithLimit(batch, dlDir, 3));
                    assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                            "UI unlocked after Run 2 resume completion");

                    String finalCsv = Files.readString(csvPath, StandardCharsets.UTF_8);
                    assertEquals(1, countOccurrences(finalCsv, "\uFEFF"), "Exactly 1 UTF-8 BOM after cancel+resume");
                    assertEquals(1, countOccurrences(finalCsv, "timestamp,title,url,hashtags,permission_status"),
                            "Exactly 1 header row after cancel+resume");
                    String[] finalLines = finalCsv.split("\n");
                    assertEquals(4, finalLines.length, "Header + 3 unique video rows after cancel+resume");
                    assertEquals(1, countOccurrences(finalCsv, "/video/cr1"), "cr1 logged once");
                    assertEquals(1, countOccurrences(finalCsv, "/video/cr2"), "cr2 logged once");
                    assertEquals(1, countOccurrences(finalCsv, "/video/cr3"), "cr3 logged once");
                    java.util.Set<String> allIds = TikTokToolController.loadDownloadedIds(dlDir);
                    assertTrue(allIds.contains("cr1") && allIds.contains("cr2") && allIds.contains("cr3"),
                            "All 3 IDs persisted in download history after resume");

                    runOnEdt(() -> {
                        AnimatedProgressBar bar = appRef.get().getAnimatedProgressBar();
                        assertFalse(bar.isAnimating(), "Progress bar stopped animating after resume completion");
                        assertDoubleEquals(100.0, bar.getDisplayedPercent(), 1e-6, "Progress bar at 100%");
                    });
                } finally {
                    TikTokStudioApp app = appRef.get();
                    if (app != null) {
                        runOnEdt(app::shutdownAndDispose);
                    }
                }
            }

            // 3b. startAllInOneWithLimit: cancel during video 2 of 3, then resume to completion
            {
                AtomicBoolean cancelOnSecond = new AtomicBoolean(true);
                java.util.concurrent.CountDownLatch secondStarted = new java.util.concurrent.CountDownLatch(1);
                StubProcessExecutor exec = new StubProcessExecutor();
                exec.splitHandler = (cmd, out, err, cancelled) -> {
                    if ("yt-dlp".equals(cmd.get(0))) {
                        out.accept("{\"id\":\"ar1\",\"title\":\"AIO One\",\"webpage_url\":\"https://www.tiktok.com/@u/video/ar1\",\"duration\":10}");
                        out.accept("{\"id\":\"ar2\",\"title\":\"AIO Two\",\"webpage_url\":\"https://www.tiktok.com/@u/video/ar2\",\"duration\":10}");
                        out.accept("{\"id\":\"ar3\",\"title\":\"AIO Three\",\"webpage_url\":\"https://www.tiktok.com/@u/video/ar3\",\"duration\":10}");
                        return new ProcessExecutor.ProcessResult(0, false);
                    }
                    Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9, 9});
                    return new ProcessExecutor.ProcessResult(0, false);
                };
                exec.mergedHandler = (cmd, out, err, cancelled) -> {
                    String url = cmd.get(cmd.size() - 1);
                    String tpl = extractArgAfter(cmd, "-o");
                    if (cancelOnSecond.get() && url.endsWith("/ar2")) {
                        secondStarted.countDown();
                        long deadline = System.currentTimeMillis() + 3000L;
                        while (!cancelled.getAsBoolean() && System.currentTimeMillis() < deadline) {
                            try {
                                Thread.sleep(20L);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                return new ProcessExecutor.ProcessResult(1, true);
                            }
                        }
                        return new ProcessExecutor.ProcessResult(1, true);
                    }
                    Files.write(aioDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                    return new ProcessExecutor.ProcessResult(0, false);
                };

                AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
                runOnEdt(() -> {
                    TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(exec));
                    appRef.set(app);
                    app.setShowCompletionDialogs(false);
                    app.getNarrationCheckBox().setSelected(false);
                    app.getSkipDownloadedCheckBox().setSelected(true);
                    app.getTrackAttributionCheckBox().setSelected(true);
                    app.startAllInOneWithLimit("@u", aioDir, 3);
                });
                try {
                    assertTrue(secondStarted.await(3, java.util.concurrent.TimeUnit.SECONDS),
                            "All-in-One Run 1 reached ar2");
                    runOnEdt(() -> appRef.get().getCancelButton().doClick());
                    assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                            "UI unlocked after All-in-One Run 1 cancel");

                    cancelOnSecond.set(false);
                    runOnEdt(() -> appRef.get().startAllInOneWithLimit("@u", aioDir, 3));
                    assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                            "UI unlocked after All-in-One Run 2 resume completion");

                    String finalCsv = Files.readString(aioDir.resolve("attribution.csv"), StandardCharsets.UTF_8);
                    assertEquals(1, countOccurrences(finalCsv, "\uFEFF"), "All-in-One: 1 BOM after cancel+resume");
                    assertEquals(1, countOccurrences(finalCsv, "timestamp,title,url,hashtags,permission_status"),
                            "All-in-One: 1 header after cancel+resume");
                    assertEquals(4, finalCsv.split("\n").length,
                            "All-in-One: header + 3 unique rows after cancel+resume");
                    assertEquals(1, countOccurrences(finalCsv, "/video/ar1"), "ar1 logged once");
                    assertEquals(1, countOccurrences(finalCsv, "/video/ar2"), "ar2 logged once");
                    assertEquals(1, countOccurrences(finalCsv, "/video/ar3"), "ar3 logged once");
                } finally {
                    TikTokStudioApp app = appRef.get();
                    if (app != null) {
                        runOnEdt(app::shutdownAndDispose);
                    }
                }
            }
        } finally {
            deleteRecursively(dlDir);
            deleteRecursively(aioDir);
        }
    }

    private static void testLockedAttributionCsvReportsCountWithoutAbortingDownloads() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        Path lockedDir = createTempDir();
        Path transientDir = createTempDir();
        try {
            // 1. Directory colliding with attribution.csv (universally unwritable across OS/privilege levels):
            //    all 3 downloads succeed, .downloaded_ids.txt updated, Activity Log reports 3 failed clips & auto-focuses.
            Files.createDirectories(lockedDir.resolve("attribution.csv"));
            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                String tpl = extractArgAfter(cmd, "-o");
                Files.write(lockedDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                return new ProcessExecutor.ProcessResult(0, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{7, 8});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            List<VideoMetadata> three = Arrays.asList(
                    sampleVideo(1, "lk1", "Locked One", 10),
                    sampleVideo(2, "lk2", "Locked Two", 10),
                    sampleVideo(3, "lk3", "Locked Three", 10));

            AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
            runOnEdt(() -> {
                TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(exec));
                appRef.set(app);
                app.setShowCompletionDialogs(false);
                app.getNarrationCheckBox().setSelected(false);
                app.getTrackAttributionCheckBox().setSelected(true);
                app.startDownloadingWithLimit(three, lockedDir, 3);
            });
            try {
                assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                        "Batch completes even when attribution.csv is unwritable");
                java.util.Set<String> ids = TikTokToolController.loadDownloadedIds(lockedDir);
                assertTrue(ids.contains("lk1") && ids.contains("lk2") && ids.contains("lk3"),
                        "All 3 downloads succeeded and recorded IDs despite unwritable attribution.csv");

                AtomicReference<String> logRef = new AtomicReference<>();
                AtomicReference<Integer> tabRef = new AtomicReference<>();
                runOnEdt(() -> {
                    logRef.set(appRef.get().getLogArea().getText());
                    tabRef.set(appRef.get().getRightTabs().getSelectedIndex());
                });
                assertTrue(logRef.get().contains("[Attribution] Failed to write attribution.csv for 3 clip(s):"),
                        "Activity Log reports exact failed attribution count (3), got: " + logRef.get());
                assertEquals(Integer.valueOf(1), tabRef.get(),
                        "Activity Log tab auto-selected when attribution logging fails");
            } finally {
                TikTokStudioApp app = appRef.get();
                if (app != null) {
                    runOnEdt(app::shutdownAndDispose);
                }
            }

            // 2. Transient lock (video 1 fails while attribution.csv is a dir, then unlocked before videos 2 & 3):
            //    reports BOTH 2 logged AND 1 failed!
            Path transientCsv = transientDir.resolve("attribution.csv");
            Files.createDirectories(transientCsv);
            StubProcessExecutor transientExec = new StubProcessExecutor();
            transientExec.mergedHandler = (cmd, out, err, cancelled) -> {
                String url = cmd.get(cmd.size() - 1);
                if (url.endsWith("/tl2") && Files.isDirectory(transientCsv)) {
                    Files.deleteIfExists(transientCsv);
                }
                String tpl = extractArgAfter(cmd, "-o");
                Files.write(transientDir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                return new ProcessExecutor.ProcessResult(0, false);
            };
            transientExec.splitHandler = (cmd, out, err, cancelled) -> {
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{7, 8});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            List<VideoMetadata> transientBatch = Arrays.asList(
                    sampleVideo(1, "tl1", "Transient One", 10),
                    sampleVideo(2, "tl2", "Transient Two", 10),
                    sampleVideo(3, "tl3", "Transient Three", 10));

            AtomicReference<TikTokStudioApp> app2Ref = new AtomicReference<>();
            runOnEdt(() -> {
                TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(transientExec));
                app2Ref.set(app);
                app.setShowCompletionDialogs(false);
                app.getNarrationCheckBox().setSelected(false);
                app.getTrackAttributionCheckBox().setSelected(true);
                app.startDownloadingWithLimit(transientBatch, transientDir, 3);
            });
            try {
                assertTrue(waitUntilEnabled(app2Ref.get()::getFetchButton, 4000L),
                        "Transient-lock batch completed");
                String csv = Files.readString(transientCsv, StandardCharsets.UTF_8);
                assertEquals(3, csv.split("\n").length, "Header + 2 unlocked videos logged to attribution.csv");
                assertTrue(csv.contains("/video/tl2") && csv.contains("/video/tl3"),
                        "tl2 and tl3 written once lock cleared");
                AtomicReference<String> logRef = new AtomicReference<>();
                runOnEdt(() -> logRef.set(app2Ref.get().getLogArea().getText()));
                assertTrue(logRef.get().contains("[Attribution] Logged 2 clip(s) to"),
                        "Reports 2 clips logged");
                assertTrue(logRef.get().contains("[Attribution] Failed to write attribution.csv for 1 clip(s):"),
                        "Reports 1 clip failed");
            } finally {
                TikTokStudioApp app = app2Ref.get();
                if (app != null) {
                    runOnEdt(app::shutdownAndDispose);
                }
            }
        } finally {
            deleteRecursively(lockedDir);
            deleteRecursively(transientDir);
        }
    }

    private static void testDirectDownloadCancelCleanupAndResumeAttribution() throws Exception {
        // 1. Headless controller check: direct download cancel cleans up newly-created .mp4 + .part/.ytdl/.part-Frag,
        //    while preserving pre-existing files reported via "has already been downloaded".
        Path ctrlDir = createTempDir();
        try {
            Path v1Out = ctrlDir.resolve("Direct One [dd1].mp4");
            Path v2Out = ctrlDir.resolve("Direct Two [dd2].mp4");
            Path v2Part = ctrlDir.resolve("Direct Two [dd2].mp4.part");
            Path v2Ytdl = ctrlDir.resolve("Direct Two [dd2].mp4.ytdl");
            Path v2Frag = ctrlDir.resolve("Direct Two [dd2].mp4.part-Frag1");

            AtomicBoolean cancelFlag = new AtomicBoolean(false);
            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                String url = cmd.get(cmd.size() - 1);
                if (url.endsWith("/dd1")) {
                    out.accept("[download] Destination: " + v1Out);
                    Files.write(v1Out, new byte[]{1, 2});
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                out.accept("[download] Destination: " + v2Out);
                Files.write(v2Out, new byte[]{3, 4});
                Files.write(v2Part, new byte[]{5, 6});
                Files.write(v2Ytdl, new byte[]{7, 8});
                Files.write(v2Frag, new byte[]{9});
                cancelFlag.set(true);
                return new ProcessExecutor.ProcessResult(1, true);
            };

            List<VideoMetadata> succeeded = new ArrayList<>();
            TikTokToolController controller = new TikTokToolController(exec);
            assertThrows(
                    CancellationException.class,
                    () -> controller.downloadAndProcess(
                            Arrays.asList(sampleVideo(1, "dd1", "Direct One", 10), sampleVideo(2, "dd2", "Direct Two", 10)),
                            ctrlDir,
                            new VisualEditSettings(false, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0),
                            false,
                            true,
                            succeeded::add,
                            null,
                            null,
                            cancelFlag::get),
                    "Direct download cancel throws CancellationException");

            assertEquals(1, succeeded.size(), "dd1 succeeded before cancel");
            assertTrue(Files.exists(v1Out), "Completed dd1 file kept");
            assertFalse(Files.exists(v2Out), "Orphaned newly-created dd2.mp4 cleaned up on cancel");
            assertFalse(Files.exists(v2Part), "Partial dd2.mp4.part cleaned up on cancel");
            assertFalse(Files.exists(v2Ytdl), "Partial dd2.mp4.ytdl cleaned up on cancel");
            assertFalse(Files.exists(v2Frag), "Partial dd2.mp4.part-Frag1 cleaned up on cancel");

            // Pre-existing file ("has already been downloaded") must NEVER be deleted on cancel
            Path preExisting = ctrlDir.resolve("Pre Existing [pre9].mp4");
            Files.write(preExisting, new byte[]{4, 4, 4});
            AtomicBoolean preCancel = new AtomicBoolean(false);
            StubProcessExecutor preExec = new StubProcessExecutor();
            preExec.mergedHandler = (cmd, out, err, cancelled) -> {
                out.accept("[download] " + preExisting + " has already been downloaded");
                preCancel.set(true);
                return new ProcessExecutor.ProcessResult(1, true);
            };
            assertThrows(
                    CancellationException.class,
                    () -> new TikTokToolController(preExec).downloadAndProcess(
                            Collections.singletonList(sampleVideo(1, "pre9", "Pre Existing", 10)),
                            ctrlDir,
                            new VisualEditSettings(false, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0),
                            false,
                            false,
                            null,
                            null,
                            null,
                            preCancel::get),
                    "Cancelled pre-existing check throws CancellationException");
            assertTrue(Files.exists(preExisting), "Pre-existing file must NEVER be deleted on cancel");
        } finally {
            deleteRecursively(ctrlDir);
        }

        if (GraphicsEnvironment.isHeadless()) {
            return;
        }

        // 2. Full Swing Direct-Download mode (edits unchecked, narration unchecked) cancel + resume E2E
        Path uiDir = createTempDir();
        try {
            AtomicBoolean cancelOnSecond = new AtomicBoolean(true);
            java.util.concurrent.CountDownLatch secondStarted = new java.util.concurrent.CountDownLatch(1);
            Path d1Out = uiDir.resolve("Dir One [dir1].mp4");
            Path d2Out = uiDir.resolve("Dir Two [dir2].mp4");
            Path d2Part = uiDir.resolve("Dir Two [dir2].mp4.part");
            Path d3Out = uiDir.resolve("Dir Three [dir3].mp4");

            StubProcessExecutor uiExec = new StubProcessExecutor();
            uiExec.mergedHandler = (cmd, out, err, cancelled) -> {
                String url = cmd.get(cmd.size() - 1);
                if (url.endsWith("/dir1")) {
                    out.accept("[download] Destination: " + d1Out);
                    Files.write(d1Out, new byte[]{1, 2});
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                if (url.endsWith("/dir2")) {
                    out.accept("[download] Destination: " + d2Out);
                    if (cancelOnSecond.get()) {
                        Files.write(d2Out, new byte[]{3, 4});
                        Files.write(d2Part, new byte[]{5, 6});
                        secondStarted.countDown();
                        long deadline = System.currentTimeMillis() + 3000L;
                        while (!cancelled.getAsBoolean() && System.currentTimeMillis() < deadline) {
                            try {
                                Thread.sleep(20L);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                return new ProcessExecutor.ProcessResult(1, true);
                            }
                        }
                        return new ProcessExecutor.ProcessResult(1, true);
                    }
                    Files.write(d2Out, new byte[]{3, 4});
                    return new ProcessExecutor.ProcessResult(0, false);
                }
                out.accept("[download] Destination: " + d3Out);
                Files.write(d3Out, new byte[]{7, 8});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            List<VideoMetadata> batch = Arrays.asList(
                    sampleVideo(1, "dir1", "Dir One", 10),
                    sampleVideo(2, "dir2", "Dir Two", 10),
                    sampleVideo(3, "dir3", "Dir Three", 10));

            AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
            runOnEdt(() -> {
                TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(uiExec));
                appRef.set(app);
                app.setShowCompletionDialogs(false);
                app.getEditSettingsPanel().setEditsEnabled(false);
                app.getNarrationCheckBox().setSelected(false);
                app.getSkipDownloadedCheckBox().setSelected(true);
                app.getTrackAttributionCheckBox().setSelected(true);
                app.startDownloadingWithLimit(batch, uiDir, 3);
            });
            try {
                assertTrue(secondStarted.await(3, java.util.concurrent.TimeUnit.SECONDS),
                        "Direct mode reached video 2");
                runOnEdt(() -> appRef.get().getCancelButton().doClick());
                assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                        "Direct mode UI unlocked after cancel");

                assertTrue(Files.exists(d1Out), "dir1.mp4 exists after cancel");
                assertFalse(Files.exists(d2Out), "dir2.mp4 orphan removed on cancel");
                assertFalse(Files.exists(d2Part), "dir2.mp4.part removed on cancel");
                String midCsv = Files.readString(uiDir.resolve("attribution.csv"), StandardCharsets.UTF_8);
                assertEquals(2, midCsv.split("\n").length, "Direct mode attribution.csv has header + dir1 after cancel");

                // Resume direct-download batch
                cancelOnSecond.set(false);
                runOnEdt(() -> appRef.get().startDownloadingWithLimit(batch, uiDir, 3));
                assertTrue(waitUntilEnabled(appRef.get()::getFetchButton, 4000L),
                        "Direct mode UI unlocked after resume");

                assertTrue(Files.exists(d1Out) && Files.exists(d2Out) && Files.exists(d3Out),
                        "All 3 direct-download MP4s exist after resume");
                String finalCsv = Files.readString(uiDir.resolve("attribution.csv"), StandardCharsets.UTF_8);
                assertEquals(4, finalCsv.split("\n").length,
                        "Direct mode resume ends with header + 3 unique rows");
                assertEquals(1, countOccurrences(finalCsv, "/video/dir1"), "dir1 logged once");
                assertEquals(1, countOccurrences(finalCsv, "/video/dir2"), "dir2 logged once");
                assertEquals(1, countOccurrences(finalCsv, "/video/dir3"), "dir3 logged once");
            } finally {
                TikTokStudioApp app = appRef.get();
                if (app != null) {
                    runOnEdt(app::shutdownAndDispose);
                }
            }
        } finally {
            deleteRecursively(uiDir);
        }
    }

    private static void testShutdownMidBatchPreservesAttributionAndToolCheckInterruptSafety() throws Exception {
        // 1. ProcessRunner early-interrupt guards (headless-safe): does not spawn subprocess when already interrupted
        ProcessRunner runner = new ProcessRunner();
        Thread.currentThread().interrupt();
        try {
            ProcessExecutor.ToolStatus status = runner.checkExecutable("ffmpeg");
            assertFalse(status.isAvailable(), "Pre-interrupted checkExecutable returns available=false");
            assertTrue(status.getErrorMessage().contains("interrupted"),
                    "Pre-interrupted checkExecutable reports interrupted status");
            assertTrue(Thread.currentThread().isInterrupted(),
                    "Pre-interrupted checkExecutable preserves thread interrupt status");

            assertThrows(
                    InterruptedException.class,
                    () -> runner.executeMerged(Collections.singletonList("ffmpeg"), line -> {}, () -> false),
                    "Pre-interrupted executeMerged throws InterruptedException before starting process");
        } finally {
            Thread.interrupted();
        }

        // 2. Audit toolCheckWorkerThread field is declared volatile
        java.lang.reflect.Field toolThreadField = TikTokStudioApp.class.getDeclaredField("toolCheckWorkerThread");
        assertTrue(java.lang.reflect.Modifier.isVolatile(toolThreadField.getModifiers()),
                "toolCheckWorkerThread must be volatile for cross-thread visibility");
        toolThreadField.setAccessible(true);
        java.lang.reflect.Field activeThreadField = TikTokStudioApp.class.getDeclaredField("activeWorkerThread");
        activeThreadField.setAccessible(true);

        if (GraphicsEnvironment.isHeadless()) {
            return;
        }

        // 3. Close window (shutdownAndDispose) mid-batch after video 1 finishes and while video 2 is running
        Path dir = createTempDir();
        try {
            java.util.concurrent.CountDownLatch secondStarted = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch workerExited = new java.util.concurrent.CountDownLatch(1);
            AtomicReference<Thread> dlThread = new AtomicReference<>();

            StubProcessExecutor exec = new StubProcessExecutor();
            exec.mergedHandler = (cmd, out, err, cancelled) -> {
                String url = cmd.get(cmd.size() - 1);
                String tpl = extractArgAfter(cmd, "-o");
                if (url.endsWith("/sd2")) {
                    dlThread.set(Thread.currentThread());
                    secondStarted.countDown();
                    try {
                        Thread.sleep(5000L);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw ex;
                    } finally {
                        workerExited.countDown();
                    }
                    return new ProcessExecutor.ProcessResult(1, true);
                }
                Files.write(dir.resolve(tpl.replace("%(ext)s", "mp4")), new byte[]{1, 2});
                return new ProcessExecutor.ProcessResult(0, false);
            };
            exec.splitHandler = (cmd, out, err, cancelled) -> {
                Files.write(Path.of(cmd.get(cmd.size() - 1)), new byte[]{9, 9});
                return new ProcessExecutor.ProcessResult(0, false);
            };

            AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
            runOnEdt(() -> {
                TikTokStudioApp app = new TikTokStudioApp(new TikTokToolController(exec));
                appRef.set(app);
                app.setShowCompletionDialogs(false);
                app.getNarrationCheckBox().setSelected(false);
                app.getTrackAttributionCheckBox().setSelected(true);
                app.startDownloadingWithLimit(
                        Arrays.asList(sampleVideo(1, "sd1", "Shutdown One", 10), sampleVideo(2, "sd2", "Shutdown Two", 10)),
                        dir,
                        2);
            });

            assertTrue(secondStarted.await(3, java.util.concurrent.TimeUnit.SECONDS),
                    "Reached sd2 after sd1 completed");
            runOnEdt(() -> appRef.get().shutdownAndDispose());
            assertTrue(workerExited.await(3, java.util.concurrent.TimeUnit.SECONDS),
                    "Background download worker exited promptly after shutdownAndDispose");

            // Give finally block a brief moment to complete unregisterActiveWorkerThread()
            long deadline = System.currentTimeMillis() + 2000L;
            while (System.currentTimeMillis() < deadline && activeThreadField.get(appRef.get()) != null) {
                Thread.sleep(10L);
            }
            assertTrue(activeThreadField.get(appRef.get()) == null,
                    "activeWorkerThread cleared after shutdownAndDispose");
            assertFalse(dlThread.get().isInterrupted(),
                    "Pooled SwingWorker thread has no residual interrupt after shutdownAndDispose");

            Path csvPath = dir.resolve("attribution.csv");
            assertTrue(Files.isRegularFile(csvPath), "sd1 already persisted to attribution.csv on window close");
            String csv = Files.readString(csvPath, StandardCharsets.UTF_8);
            assertEquals(2, csv.split("\n").length, "attribution.csv has header + sd1 only");
            assertTrue(csv.contains("/video/sd1") && !csv.contains("/video/sd2"),
                    "sd1 logged and sd2 excluded on window close");
            assertTrue(TikTokToolController.loadDownloadedIds(dir).contains("sd1"),
                    "sd1 recorded in .downloaded_ids.txt on window close");
        } finally {
            deleteRecursively(dir);
        }

        // 4. Stress-test shutdownAndDispose racing with toolCheckWorker exit (no residual SwingWorker interrupts)
        java.util.concurrent.atomic.AtomicInteger staleOnNewWorker = new java.util.concurrent.atomic.AtomicInteger(0);
        for (int i = 0; i < 40; i++) {
            java.util.concurrent.CountDownLatch inCheck = new java.util.concurrent.CountDownLatch(1);
            ProcessExecutor checkExec = new ProcessExecutor() {
                @Override
                public ToolStatus checkExecutable(String executable) {
                    if ("yt-dlp".equals(executable) && Thread.currentThread().isInterrupted()) {
                        staleOnNewWorker.incrementAndGet();
                    }
                    inCheck.countDown();
                    return new ToolStatus(true, "1.0", "");
                }

                @Override
                public ProcessResult executeSplit(List<String> c, Consumer<String> o, Consumer<String> e, BooleanSupplier x) {
                    return new ProcessResult(0, false);
                }

                @Override
                public ProcessResult executeMerged(List<String> c, Consumer<String> o, BooleanSupplier x) {
                    return new ProcessResult(0, false);
                }
            };
            AtomicReference<TikTokStudioApp> appRef = new AtomicReference<>();
            runOnEdt(() -> appRef.set(new TikTokStudioApp(new TikTokToolController(checkExec))));
            inCheck.await(2, java.util.concurrent.TimeUnit.SECONDS);
            runOnEdt(() -> appRef.get().shutdownAndDispose());
        }
        assertEquals(0, staleOnNewWorker.get(),
                "Zero pooled SwingWorker threads may observe stale interrupts across repeated shutdownAndDispose races");
    }

    private static int countOccurrences(String text, String needle) {
        if (text == null || needle == null || needle.isEmpty()) {
            return 0;
        }
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    private static boolean waitUntilEnabled(java.util.function.Supplier<JButton> buttonSupplier, long timeoutMs)
            throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            AtomicBoolean ready = new AtomicBoolean(false);
            runOnEdt(() -> ready.set(buttonSupplier.get().isEnabled()));
            if (ready.get()) {
                return true;
            }
            Thread.sleep(25L);
        }
        return false;
    }
}
