package tiktoktool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Coordinates preflight checks, profile metadata fetching, video downloading,
 * optional FFmpeg visual editing, real-time progress reporting, cancellation, and temp cleanup.
 */
public class TikTokToolController {

    public enum Stage {
        FETCHING,
        DOWNLOADING,
        EDITING,
        COMPLETED,
        CANCELLED
    }

    public static final class ToolCheckResult {
        private final ProcessExecutor.ToolStatus ytDlpStatus;
        private final ProcessExecutor.ToolStatus ffmpegStatus;

        public ToolCheckResult(
                ProcessExecutor.ToolStatus ytDlpStatus,
                ProcessExecutor.ToolStatus ffmpegStatus) {
            this.ytDlpStatus = ytDlpStatus;
            this.ffmpegStatus = ffmpegStatus;
        }

        public ProcessExecutor.ToolStatus getYtDlpStatus() {
            return ytDlpStatus;
        }

        public ProcessExecutor.ToolStatus getFfmpegStatus() {
            return ffmpegStatus;
        }

        public boolean isYtDlpAvailable() {
            return ytDlpStatus != null && ytDlpStatus.isAvailable();
        }

        public boolean isFfmpegAvailable() {
            return ffmpegStatus != null && ffmpegStatus.isAvailable();
        }
    }

    public static final class ProgressUpdate {
        private final Stage stage;
        private final int currentItemIndex;
        private final int totalItems;
        private final double itemPercent;
        private final double overallPercent;
        private final String videoTitle;
        private final String detailText;

        public ProgressUpdate(
                Stage stage,
                int currentItemIndex,
                int totalItems,
                double itemPercent,
                double overallPercent,
                String videoTitle,
                String detailText) {
            this.stage = stage == null ? Stage.FETCHING : stage;
            this.currentItemIndex = currentItemIndex;
            this.totalItems = totalItems;
            this.itemPercent = itemPercent;
            this.overallPercent = overallPercent;
            this.videoTitle = videoTitle == null ? "" : videoTitle;
            this.detailText = detailText == null ? "" : detailText;
        }

        public Stage getStage() {
            return stage;
        }

        public int getCurrentItemIndex() {
            return currentItemIndex;
        }

        public int getTotalItems() {
            return totalItems;
        }

        public double getItemPercent() {
            return itemPercent;
        }

        public double getOverallPercent() {
            return overallPercent;
        }

        public String getVideoTitle() {
            return videoTitle;
        }

        public String getDetailText() {
            return detailText;
        }

        @Override
        public String toString() {
            return "ProgressUpdate{"
                    + "stage=" + stage
                    + ", currentItemIndex=" + currentItemIndex
                    + ", totalItems=" + totalItems
                    + ", itemPercent=" + itemPercent
                    + ", overallPercent=" + overallPercent
                    + ", videoTitle='" + videoTitle + '\''
                    + ", detailText='" + detailText + '\''
                    + '}';
        }
    }

    public static final String DOWNLOAD_HISTORY_FILE = ".downloaded_ids.txt";
    private static final java.util.regex.Pattern FILE_ID_PATTERN =
            java.util.regex.Pattern.compile("\\[([A-Za-z0-9_-]{4,})\\]");

    public static final class DownloadSummary {
        private final List<Path> outputFiles;
        private final int totalAttempted;
        private final int failedCount;
        private final int skippedDuplicateCount;
        private final List<String> failureDetails;

        public DownloadSummary(List<Path> outputFiles, int totalAttempted) {
            this(outputFiles, totalAttempted, 0, 0, Collections.emptyList());
        }

        public DownloadSummary(
                List<Path> outputFiles,
                int totalAttempted,
                int failedCount,
                List<String> failureDetails) {
            this(outputFiles, totalAttempted, failedCount, 0, failureDetails);
        }

        public DownloadSummary(
                List<Path> outputFiles,
                int totalAttempted,
                int failedCount,
                int skippedDuplicateCount,
                List<String> failureDetails) {
            this.outputFiles = outputFiles == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(outputFiles));
            this.totalAttempted = totalAttempted;
            this.failedCount = Math.max(0, failedCount);
            this.skippedDuplicateCount = Math.max(0, skippedDuplicateCount);
            this.failureDetails = failureDetails == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(failureDetails));
        }

        public List<Path> getOutputFiles() {
            return outputFiles;
        }

        public int getTotalAttempted() {
            return totalAttempted;
        }

        public int getFailedCount() {
            return failedCount;
        }

        public int getSkippedDuplicateCount() {
            return skippedDuplicateCount;
        }

        public List<String> getFailureDetails() {
            return failureDetails;
        }
    }

    private final ProcessExecutor executor;

    public TikTokToolController() {
        this(new ProcessRunner());
    }

    public TikTokToolController(ProcessExecutor executor) {
        if (executor == null) {
            throw new IllegalArgumentException("executor must not be null.");
        }
        this.executor = executor;
    }

    public ToolCheckResult checkTools() {
        ProcessExecutor.ToolStatus ytDlp = executor.checkExecutable("yt-dlp");
        ProcessExecutor.ToolStatus ffmpeg = executor.checkExecutable("ffmpeg");
        return new ToolCheckResult(ytDlp, ffmpeg);
    }

    public void cancelActiveProcesses() {
        executor.cancelActiveProcesses();
    }

    public Path validateSaveDirectory(Path saveDir) {
        if (saveDir == null) {
            throw new IllegalArgumentException("Please choose a valid save folder.");
        }
        if (Files.exists(saveDir)) {
            if (!Files.isDirectory(saveDir)) {
                throw new IllegalArgumentException(
                        "Save folder path points to an existing file instead of a directory: " + saveDir);
            }
        } else {
            try {
                Files.createDirectories(saveDir);
            } catch (IOException ex) {
                throw new IllegalStateException(
                        "Unable to create save folder: " + saveDir + " (" + ex.getMessage() + ")", ex);
            }
        }

        if (!Files.isDirectory(saveDir) || !Files.isWritable(saveDir)) {
            throw new IllegalArgumentException("Save folder is not writable: " + saveDir);
        }
        return saveDir;
    }

    public static double computeOverallPercent(
            int zeroBasedIndex,
            int totalItems,
            Stage stage,
            double itemPercent,
            boolean editsActive) {
        if (totalItems <= 0 || stage == null || stage == Stage.FETCHING) {
            return -1.0;
        }
        if (stage == Stage.COMPLETED) {
            return 100.0;
        }
        int safeIndex = Math.max(0, Math.min(zeroBasedIndex, totalItems - 1));
        double safeItem = (Double.isFinite(itemPercent) && itemPercent > 0.0)
                ? Math.min(100.0, itemPercent)
                : 0.0;

        double itemFraction;
        if (!editsActive) {
            itemFraction = safeItem / 100.0;
        } else if (stage == Stage.EDITING) {
            itemFraction = 0.5 + 0.5 * (safeItem / 100.0);
        } else {
            itemFraction = 0.5 * (safeItem / 100.0);
        }

        double overall = ((safeIndex + itemFraction) / totalItems) * 100.0;
        if (overall < 0.0) {
            return 0.0;
        }
        if (overall > 100.0) {
            return 100.0;
        }
        return overall;
    }

    public List<VideoMetadata> fetchProfile(
            String rawInput,
            int maxVideos,
            Consumer<VideoMetadata> onVideoFound,
            Consumer<ProgressUpdate> onProgress,
            Consumer<String> onLog,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        String profileUrl = TikTokMetadataParser.normalizeProfileUrl(rawInput);

        ProcessExecutor.ToolStatus ytDlpStatus = executor.checkExecutable("yt-dlp");
        if (!ytDlpStatus.isAvailable()) {
            throw new IllegalStateException(
                    "yt-dlp is required to fetch TikTok videos, but it was not found in PATH. "
                            + ytDlpStatus.getErrorMessage());
        }

        List<String> cmd = CommandBuilder.buildFetchCommand(profileUrl, maxVideos);
        emitLog(onLog, "> " + String.join(" ", cmd));
        emitProgress(onProgress, new ProgressUpdate(
                Stage.FETCHING,
                0,
                maxVideos,
                -1.0,
                -1.0,
                "",
                "Fetching videos from " + profileUrl + "..."));

        final List<VideoMetadata> results = new ArrayList<>();
        final AtomicInteger counter = new AtomicInteger(0);
        final List<String> stderrLines = Collections.synchronizedList(new ArrayList<String>());

        ProcessExecutor.ProcessResult result = executor.executeSplit(
                cmd,
                new Consumer<String>() {
                    @Override
                    public void accept(String line) {
                        if (isCancelled(cancelled)) {
                            return;
                        }
                        try {
                            int nextIndex = counter.get() + 1;
                            Optional<VideoMetadata> parsed = TikTokMetadataParser.parseJsonLine(line, nextIndex);
                            if (parsed.isPresent()) {
                                VideoMetadata meta = parsed.get();
                                counter.set(nextIndex);
                                results.add(meta);
                                if (onVideoFound != null) {
                                    onVideoFound.accept(meta);
                                }
                                emitProgress(onProgress, new ProgressUpdate(
                                        Stage.FETCHING,
                                        nextIndex,
                                        maxVideos,
                                        -1.0,
                                        -1.0,
                                        meta.getTitle(),
                                        "Loaded " + nextIndex + " video(s)..."));
                            } else if (line != null && !line.trim().isEmpty()) {
                                emitLog(onLog, line);
                            }
                        } catch (IllegalArgumentException ex) {
                            emitLog(onLog, "[warn] Skipped malformed JSON line: " + ex.getMessage());
                        }
                    }
                },
                new Consumer<String>() {
                    @Override
                    public void accept(String errLine) {
                        if (errLine != null && !errLine.trim().isEmpty()) {
                            stderrLines.add(errLine);
                            emitLog(onLog, "[yt-dlp] " + errLine);
                        }
                    }
                },
                cancelled);

        if (result.isCancelled() || isCancelled(cancelled)) {
            emitProgress(onProgress, new ProgressUpdate(
                    Stage.CANCELLED,
                    results.size(),
                    maxVideos,
                    0.0,
                    0.0,
                    "",
                    "Fetch cancelled."));
            throw new CancellationException("Fetch cancelled by user.");
        }

        if (result.getExitCode() != 0 && results.isEmpty()) {
            String errSummary = summarizeStderr(stderrLines);
            throw new IOException("yt-dlp failed to fetch videos (exit code " + result.getExitCode() + ")"
                    + (errSummary.isEmpty() ? "." : ": " + errSummary));
        }

        if (results.isEmpty()) {
            throw new IllegalStateException(
                    "No videos were found for " + profileUrl
                            + ". The account may be private, have no public videos, or require an updated yt-dlp.");
        }

        emitProgress(onProgress, new ProgressUpdate(
                Stage.COMPLETED,
                results.size(),
                results.size(),
                100.0,
                100.0,
                "",
                "Loaded " + results.size() + " video(s)."));
        return Collections.unmodifiableList(results);
    }

    public DownloadSummary downloadAndProcess(
            List<VideoMetadata> videos,
            Path saveDir,
            VisualEditSettings editSettings,
            Consumer<ProgressUpdate> onProgress,
            Consumer<String> onLog,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        return downloadAndProcess(videos, saveDir, editSettings, false, false, onProgress, onLog, cancelled);
    }

    public DownloadSummary downloadAndProcess(
            List<VideoMetadata> videos,
            Path saveDir,
            VisualEditSettings editSettings,
            boolean enableVoiceover,
            Consumer<ProgressUpdate> onProgress,
            Consumer<String> onLog,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        return downloadAndProcess(
                videos, saveDir, editSettings, enableVoiceover, false, onProgress, onLog, cancelled);
    }

    public DownloadSummary downloadAndProcess(
            List<VideoMetadata> videos,
            Path saveDir,
            VisualEditSettings editSettings,
            boolean enableVoiceover,
            boolean skipAlreadyDownloaded,
            Consumer<ProgressUpdate> onProgress,
            Consumer<String> onLog,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        if (videos == null || videos.isEmpty()) {
            throw new IllegalArgumentException("Please select at least one video to download.");
        }
        Path validatedDir = validateSaveDirectory(saveDir);
        VisualEditSettings effective = editSettings == null ? VisualEditSettings.defaults() : editSettings;
        boolean applyEdits = effective.isEnabled() && effective.hasActiveFilters();
        boolean needsFfmpeg = applyEdits || enableVoiceover;

        ProcessExecutor.ToolStatus ytDlpStatus = executor.checkExecutable("yt-dlp");
        if (!ytDlpStatus.isAvailable()) {
            throw new IllegalStateException(
                    "yt-dlp is required to download videos, but it was not found in PATH. "
                            + ytDlpStatus.getErrorMessage());
        }

        if (needsFfmpeg) {
            ProcessExecutor.ToolStatus ffmpegStatus = executor.checkExecutable("ffmpeg");
            if (!ffmpegStatus.isAvailable()) {
                throw new IllegalStateException(
                        "FFmpeg is required when visual edits or voiceover are enabled, but ffmpeg was not found in PATH. "
                                + ffmpegStatus.getErrorMessage());
            }
        }

        java.util.Set<String> downloadedIds = skipAlreadyDownloaded
                ? loadDownloadedIds(validatedDir)
                : new java.util.LinkedHashSet<String>();

        int total = videos.size();
        List<Path> savedFiles = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        int skippedDuplicates = 0;

        for (int i = 0; i < total; i++) {
            if (isCancelled(cancelled)) {
                emitCancelled(onProgress, i + 1, total, "");
                throw new CancellationException("Download cancelled by user.");
            }

            VideoMetadata video = videos.get(i);
            if (video == null || video.getUrl().trim().isEmpty()) {
                throw new IllegalArgumentException("Selected video at index " + (i + 1) + " has no valid URL.");
            }

            String videoKey = buildDedupKey(video);
            if (skipAlreadyDownloaded && !videoKey.isEmpty() && downloadedIds.contains(videoKey)) {
                skippedDuplicates++;
                emitLog(onLog, "[SKIPPED - ALREADY DOWNLOADED " + (i + 1) + "/" + total + "] "
                        + video.getTitle() + " [" + videoKey + "]");
                double overall = computeOverallPercent(indexOrZero(i), total, Stage.DOWNLOADING, 100.0, false);
                emitProgress(onProgress, new ProgressUpdate(
                        Stage.DOWNLOADING,
                        i + 1,
                        total,
                        100.0,
                        overall,
                        video.getTitle(),
                        "Already downloaded (skipped)"));
                continue;
            }

            try {
                if (!needsFfmpeg) {
                    Path downloaded = downloadDirect(video, i, total, validatedDir, onProgress, onLog, cancelled);
                    if (downloaded != null) {
                        savedFiles.add(downloaded);
                    }
                } else {
                    Path edited = downloadAndEditSingle(
                            video, i, total, validatedDir, effective, enableVoiceover, onProgress, onLog, cancelled);
                    savedFiles.add(edited);
                }
                if (!videoKey.isEmpty()) {
                    downloadedIds.add(videoKey);
                    recordDownloadedId(validatedDir, videoKey, onLog);
                }
            } catch (IOException ex) {
                if (total == 1) {
                    throw ex;
                }
                String reason = ex.getMessage() != null ? ex.getMessage() : ex.toString();
                failures.add(reason);
                emitLog(onLog, "[SKIPPED " + (i + 1) + "/" + total + "] " + reason);
            }
        }

        int attemptedNew = total - skippedDuplicates;
        if (attemptedNew > 0 && failures.size() == attemptedNew) {
            throw new IOException("All " + attemptedNew + " video(s) failed. Last error: "
                    + failures.get(failures.size() - 1));
        }

        int succeeded = total - skippedDuplicates - failures.size();
        String summaryMsg;
        if (skippedDuplicates == total) {
            summaryMsg = "All " + total + " video(s) already downloaded (0 new).";
        } else if (failures.isEmpty() && skippedDuplicates == 0) {
            summaryMsg = "Completed " + succeeded + " video(s).";
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append("Completed ").append(succeeded).append(" of ").append(total).append(" video(s)");
            List<String> notes = new ArrayList<>();
            if (skippedDuplicates > 0) {
                notes.add(skippedDuplicates + " already downloaded");
            }
            if (!failures.isEmpty()) {
                notes.add(failures.size() + " failed");
            }
            sb.append(" (").append(String.join(", ", notes)).append(").");
            summaryMsg = sb.toString();
        }

        emitProgress(onProgress, new ProgressUpdate(
                Stage.COMPLETED,
                total,
                total,
                100.0,
                100.0,
                "",
                summaryMsg));
        return new DownloadSummary(savedFiles, total, failures.size(), skippedDuplicates, failures);
    }

    private static int indexOrZero(int i) {
        return Math.max(0, i);
    }

    public static String buildDedupKey(VideoMetadata video) {
        if (video == null) {
            return "";
        }
        String id = video.getId() != null ? video.getId().trim() : "";
        if (!id.isEmpty()) {
            return id;
        }
        return video.getUrl() != null ? video.getUrl().trim() : "";
    }

    public static java.util.Set<String> loadDownloadedIds(Path saveDir) {
        java.util.Set<String> ids = new java.util.LinkedHashSet<>();
        if (saveDir == null || !Files.isDirectory(saveDir)) {
            return ids;
        }
        Path historyFile = saveDir.resolve(DOWNLOAD_HISTORY_FILE);
        if (Files.isRegularFile(historyFile)) {
            try {
                for (String line : Files.readAllLines(historyFile, java.nio.charset.StandardCharsets.UTF_8)) {
                    String trimmed = line != null ? line.trim() : "";
                    if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                        ids.add(trimmed);
                    }
                }
            } catch (IOException ignored) {
            }
        }
        try (Stream<Path> stream = Files.list(saveDir)) {
            stream.filter(Files::isRegularFile).forEach(p -> {
                String name = p.getFileName().toString();
                if (!name.toLowerCase(Locale.ROOT).endsWith(".mp4")) {
                    return;
                }
                java.util.regex.Matcher m = FILE_ID_PATTERN.matcher(name);
                while (m.find()) {
                    ids.add(m.group(1));
                }
            });
        } catch (IOException ignored) {
        }
        return ids;
    }

    public static void recordDownloadedId(Path saveDir, String videoId, Consumer<String> onLog) {
        if (saveDir == null || videoId == null || videoId.trim().isEmpty()) {
            return;
        }
        String cleanId = videoId.trim();
        Path historyFile = saveDir.resolve(DOWNLOAD_HISTORY_FILE);
        try {
            java.util.Set<String> existing = new java.util.LinkedHashSet<>();
            if (Files.isRegularFile(historyFile)) {
                for (String line : Files.readAllLines(historyFile, java.nio.charset.StandardCharsets.UTF_8)) {
                    String trimmed = line != null ? line.trim() : "";
                    if (!trimmed.isEmpty()) {
                        existing.add(trimmed);
                    }
                }
            }
            if (!existing.contains(cleanId)) {
                Files.writeString(
                        historyFile,
                        cleanId + System.lineSeparator(),
                        java.nio.charset.StandardCharsets.UTF_8,
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.APPEND);
            }
        } catch (IOException ex) {
            emitLog(onLog, "[warn] Could not update download history: " + ex.getMessage());
        }
    }

    private Path downloadDirect(
            final VideoMetadata video,
            final int index,
            final int total,
            final Path saveDir,
            final Consumer<ProgressUpdate> onProgress,
            final Consumer<String> onLog,
            final BooleanSupplier cancelled) throws IOException, InterruptedException {
        List<String> cmd = CommandBuilder.buildDownloadCommand(
                video.getUrl(), saveDir, CommandBuilder.DEFAULT_OUTPUT_TEMPLATE);
        emitLog(onLog, "=== Video " + (index + 1) + "/" + total + ": " + video.getTitle() + " ===");
        emitLog(onLog, "> " + String.join(" ", cmd));

        emitProgress(onProgress, new ProgressUpdate(
                Stage.DOWNLOADING,
                index + 1,
                total,
                0.0,
                computeOverallPercent(index, total, Stage.DOWNLOADING, 0.0, false),
                video.getTitle(),
                "Starting download..."));

        final Path[] discoveredOutput = new Path[1];
        final List<String> ytDlpLines = Collections.synchronizedList(new ArrayList<String>());
        ProcessExecutor.ProcessResult result = executor.executeMerged(
                cmd,
                new Consumer<String>() {
                    @Override
                    public void accept(String line) {
                        if (line == null) {
                            return;
                        }
                        Optional<ProgressParser.YtDlpProgress> progress = ProgressParser.parseYtDlpProgress(line);
                        if (progress.isPresent()) {
                            ProgressParser.YtDlpProgress p = progress.get();
                            double overall = computeOverallPercent(
                                    index, total, Stage.DOWNLOADING, p.getPercent(), false);
                            emitProgress(onProgress, new ProgressUpdate(
                                    Stage.DOWNLOADING,
                                    index + 1,
                                    total,
                                    p.getPercent(),
                                    overall,
                                    video.getTitle(),
                                    p.getDetail()));
                        } else {
                            ytDlpLines.add(line);
                            emitLog(onLog, line);
                            Path candidate = tryExtractDestinationPath(line, saveDir);
                            if (candidate != null) {
                                discoveredOutput[0] = candidate;
                            }
                        }
                    }
                },
                cancelled);

        if (result.isCancelled() || isCancelled(cancelled)) {
            emitCancelled(onProgress, index + 1, total, video.getTitle());
            throw new CancellationException("Download cancelled by user.");
        }

        if (result.getExitCode() != 0) {
            String errDetail = extractYtDlpError(ytDlpLines);
            throw new IOException("yt-dlp download failed (exit code " + result.getExitCode()
                    + ") for " + video.getTitle() + (errDetail.isEmpty() ? "" : " — " + errDetail));
        }

        emitProgress(onProgress, new ProgressUpdate(
                Stage.DOWNLOADING,
                index + 1,
                total,
                100.0,
                computeOverallPercent(index, total, Stage.DOWNLOADING, 100.0, false),
                video.getTitle(),
                "Download complete"));
        return discoveredOutput[0];
    }

    private Path downloadAndEditSingle(
            final VideoMetadata video,
            final int index,
            final int total,
            final Path saveDir,
            final VisualEditSettings editSettings,
            final boolean enableVoiceover,
            final Consumer<ProgressUpdate> onProgress,
            final Consumer<String> onLog,
            final BooleanSupplier cancelled) throws IOException, InterruptedException {
        final String prefix = ".tiktok_tmp_" + (index + 1) + "_" + System.currentTimeMillis() + ".";
        final String tempTemplate = prefix + "%(ext)s";
        Path finalOutput = null;
        boolean editSucceeded = false;

        try {
            List<String> dlCmd = CommandBuilder.buildDownloadCommand(video.getUrl(), saveDir, tempTemplate);
            emitLog(onLog, "=== Video " + (index + 1) + "/" + total + ": " + video.getTitle() + " ===");
            emitLog(onLog, "[Step 1] Downloading temporary source...");
            emitLog(onLog, "> " + String.join(" ", dlCmd));

            emitProgress(onProgress, new ProgressUpdate(
                    Stage.DOWNLOADING,
                    index + 1,
                    total,
                    0.0,
                    computeOverallPercent(index, total, Stage.DOWNLOADING, 0.0, true),
                    video.getTitle(),
                    "Starting download..."));

            final List<String> ytDlpLines = Collections.synchronizedList(new ArrayList<String>());
            Consumer<String> dlLineConsumer = new Consumer<String>() {
                @Override
                public void accept(String line) {
                    if (line == null) {
                        return;
                    }
                    Optional<ProgressParser.YtDlpProgress> progress = ProgressParser.parseYtDlpProgress(line);
                    if (progress.isPresent()) {
                        ProgressParser.YtDlpProgress p = progress.get();
                        double overall = computeOverallPercent(
                                index, total, Stage.DOWNLOADING, p.getPercent(), true);
                        emitProgress(onProgress, new ProgressUpdate(
                                Stage.DOWNLOADING,
                                index + 1,
                                total,
                                p.getPercent(),
                                overall,
                                video.getTitle(),
                                p.getDetail()));
                    } else {
                        ytDlpLines.add(line);
                        emitLog(onLog, line);
                    }
                }
            };

            ProcessExecutor.ProcessResult dlResult = executor.executeMerged(dlCmd, dlLineConsumer, cancelled);

            if (dlResult.isCancelled() || isCancelled(cancelled)) {
                emitCancelled(onProgress, index + 1, total, video.getTitle());
                throw new CancellationException("Download cancelled by user.");
            }
            if (dlResult.getExitCode() != 0) {
                emitLog(onLog, "[Retry] Initial download failed (exit " + dlResult.getExitCode()
                        + "); retrying with fallback format and retries...");
                cleanupTempFiles(saveDir, prefix, onLog);
                ytDlpLines.clear();
                List<String> retryCmd = buildFallbackDownloadCommand(video.getUrl(), saveDir, tempTemplate);
                emitLog(onLog, "> " + String.join(" ", retryCmd));
                dlResult = executor.executeMerged(retryCmd, dlLineConsumer, cancelled);
                if (dlResult.isCancelled() || isCancelled(cancelled)) {
                    emitCancelled(onProgress, index + 1, total, video.getTitle());
                    throw new CancellationException("Download cancelled by user.");
                }
                if (dlResult.getExitCode() != 0) {
                    String errDetail = extractYtDlpError(ytDlpLines);
                    throw new IOException("yt-dlp download failed (exit code " + dlResult.getExitCode()
                            + ") for " + video.getTitle() + (errDetail.isEmpty() ? "" : " — " + errDetail));
                }
            }

            Path tempInput = resolveTempDownloadedFile(saveDir, prefix);
            if (tempInput == null) {
                throw new IOException("Downloaded temporary file was not found in " + saveDir
                        + " for: " + video.getTitle());
            }
            if (isAudioOnlyFile(tempInput)) {
                throw new IOException("Photo/audio-only TikTok post (no video stream): " + video.getTitle());
            }

            Path voiceoverWav = null;
            if (enableVoiceover) {
                voiceoverWav = generateTempVoiceover(
                        video, index, total, saveDir, prefix, onProgress, onLog, cancelled);
            }

            finalOutput = resolveUniqueEditedOutput(saveDir, video);
            List<String> ffmpegCmd = CommandBuilder.buildFfmpegCommand(
                    tempInput, finalOutput, editSettings, voiceoverWav);
            emitLog(onLog, voiceoverWav != null
                    ? "[Step 2] Single-pass FFmpeg edit + voiceover -> " + finalOutput.getFileName()
                    : "[Step 2] Applying FFmpeg visual edits -> " + finalOutput.getFileName());
            if (editSettings.isEnabled()) {
                emitLog(onLog, "Filter chain: " + CommandBuilder.buildFilterChain(editSettings));
            }
            emitLog(onLog, "> " + String.join(" ", ffmpegCmd));

            Integer rawDuration = video.getDurationSeconds();
            final Integer effectiveDuration = (rawDuration != null && rawDuration > 0)
                    ? Integer.valueOf(Math.min(rawDuration.intValue(), CommandBuilder.MAX_DURATION_SECONDS))
                    : rawDuration;
            double initialEditPct = (effectiveDuration != null && effectiveDuration > 0) ? 0.0 : -1.0;
            emitProgress(onProgress, new ProgressUpdate(
                    Stage.EDITING,
                    index + 1,
                    total,
                    initialEditPct,
                    computeOverallPercent(index, total, Stage.EDITING, initialEditPct, true),
                    video.getTitle(),
                    voiceoverWav != null ? "Encoding video + voiceover..." : "Starting FFmpeg..."));

            final List<String> ffmpegStderr = Collections.synchronizedList(new ArrayList<String>());
            ProcessExecutor.ProcessResult ffResult = executor.executeSplit(
                    ffmpegCmd,
                    new Consumer<String>() {
                        @Override
                        public void accept(String stdoutLine) {
                            handleFfmpegProgressLine(
                                    stdoutLine, effectiveDuration, index, total, video.getTitle(), onProgress);
                        }
                    },
                    new Consumer<String>() {
                        @Override
                        public void accept(String stderrLine) {
                            if (stderrLine != null && !stderrLine.trim().isEmpty()) {
                                ffmpegStderr.add(stderrLine);
                                handleFfmpegProgressLine(
                                        stderrLine, effectiveDuration, index, total, video.getTitle(), onProgress);
                                emitLog(onLog, "[ffmpeg] " + stderrLine);
                            }
                        }
                    },
                    cancelled);

            if (ffResult.isCancelled() || isCancelled(cancelled)) {
                emitCancelled(onProgress, index + 1, total, video.getTitle());
                throw new CancellationException("FFmpeg processing cancelled by user.");
            }
            if (ffResult.getExitCode() != 0) {
                String errSummary = summarizeStderr(ffmpegStderr);
                throw new IOException("FFmpeg failed (exit code " + ffResult.getExitCode() + ") for "
                        + video.getTitle() + (errSummary.isEmpty() ? "" : ": " + errSummary));
            }

            editSucceeded = true;
            emitLog(onLog, "Saved complete video: " + finalOutput);
            emitProgress(onProgress, new ProgressUpdate(
                    Stage.EDITING,
                    index + 1,
                    total,
                    100.0,
                    computeOverallPercent(index, total, Stage.EDITING, 100.0, true),
                    video.getTitle(),
                    "Saved " + finalOutput.getFileName()));
            return finalOutput;
        } finally {
            if (!editSucceeded && finalOutput != null) {
                try {
                    Files.deleteIfExists(finalOutput);
                } catch (IOException ignored) {
                }
            }
            cleanupTempFiles(saveDir, prefix, onLog);
        }
    }

    private Path generateTempVoiceover(
            VideoMetadata video,
            int index,
            int total,
            Path saveDir,
            String prefix,
            Consumer<ProgressUpdate> onProgress,
            Consumer<String> onLog,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        String text = (video.getTitle() != null && !video.getTitle().trim().isEmpty())
                ? video.getTitle().trim()
                : (video.getDescription() != null ? video.getDescription().trim() : "");
        if (text.isEmpty()) {
            emitLog(onLog, "[Voiceover] Skipped (empty title/description); keeping original audio.");
            return null;
        }

        Path tempWav = saveDir.resolve(prefix + "voiceover.wav");
        String cleanedText = text.replace('\r', ' ').replace('\n', ' ').trim();
        String psText = cleanedText.replace("'", "''");
        String psOut = tempWav.toAbsolutePath().toString().replace("'", "''");
        String script = "Add-Type -AssemblyName System.Speech; "
                + "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                + "$s.SetOutputToWaveFile('" + psOut + "'); "
                + "$s.Speak('" + psText + "'); "
                + "$s.Dispose();";
        String encodedScript = java.util.Base64.getEncoder()
                .encodeToString(script.getBytes(java.nio.charset.StandardCharsets.UTF_16LE));

        emitLog(onLog, "[Voiceover] Generating TTS audio...");
        emitProgress(onProgress, new ProgressUpdate(
                Stage.EDITING,
                index + 1,
                total,
                -1.0,
                computeOverallPercent(index, total, Stage.EDITING, 0.0, true),
                video.getTitle(),
                "Generating voiceover..."));

        List<String> psCmd = java.util.Arrays.asList("powershell", "-NoProfile", "-EncodedCommand", encodedScript);
        ProcessExecutor.ProcessResult ttsResult = executor.executeMerged(
                psCmd,
                new Consumer<String>() {
                    @Override
                    public void accept(String line) {
                        if (line != null && !line.trim().isEmpty()) {
                            emitLog(onLog, "[tts] " + line);
                        }
                    }
                },
                cancelled);

        if (ttsResult.isCancelled() || isCancelled(cancelled)) {
            emitCancelled(onProgress, index + 1, total, video.getTitle());
            throw new CancellationException("Voiceover generation cancelled by user.");
        }
        if (ttsResult.getExitCode() == 0 && Files.isRegularFile(tempWav)) {
            emitLog(onLog, "[Voiceover] Ready for single-pass FFmpeg merge.");
            return tempWav;
        }
        emitLog(onLog, "[Voiceover] TTS failed (exit " + ttsResult.getExitCode() + "); keeping original audio.");
        return null;
    }

    private void handleFfmpegProgressLine(
            String line,
            Integer durationSeconds,
            int index,
            int total,
            String videoTitle,
            Consumer<ProgressUpdate> onProgress) {
        OptionalDouble elapsedOpt = ProgressParser.parseFfmpegElapsedSeconds(line);
        if (!elapsedOpt.isPresent()) {
            return;
        }
        double elapsed = elapsedOpt.getAsDouble();
        double itemPct = ProgressParser.computeFfmpegPercent(elapsed, durationSeconds);
        double overall = computeOverallPercent(index, total, Stage.EDITING, itemPct, true);
        String detail = itemPct >= 0.0
                ? String.format(Locale.US, "Elapsed %.1fs", elapsed)
                : String.format(Locale.US, "Elapsed %.1fs", elapsed);
        emitProgress(onProgress, new ProgressUpdate(
                Stage.EDITING,
                index + 1,
                total,
                itemPct,
                overall,
                videoTitle,
                detail));
    }

    private static List<String> buildFallbackDownloadCommand(String videoUrl, Path saveDir, String outputTemplate) {
        List<String> cmd = new ArrayList<>();
        cmd.add("yt-dlp");
        cmd.add("--progress");
        cmd.add("--newline");
        cmd.add("--retries");
        cmd.add("3");
        cmd.add("--fragment-retries");
        cmd.add("3");
        cmd.add("--extractor-retries");
        cmd.add("3");
        cmd.add("-f");
        cmd.add("bv*+ba/b");
        cmd.add("--merge-output-format");
        cmd.add("mp4");
        cmd.add("-P");
        cmd.add(saveDir.toString());
        cmd.add("-o");
        cmd.add(outputTemplate);
        cmd.add(videoUrl.trim());
        return Collections.unmodifiableList(cmd);
    }

    private static boolean isAudioOnlyFile(Path file) {
        if (file == null || file.getFileName() == null) {
            return false;
        }
        String lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".m4a")
                || lower.endsWith(".mp3")
                || lower.endsWith(".opus")
                || lower.endsWith(".ogg")
                || lower.endsWith(".aac")
                || lower.endsWith(".wav");
    }

    private static String extractYtDlpError(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        String best = "";
        synchronized (lines) {
            for (int i = lines.size() - 1; i >= 0; i--) {
                String line = lines.get(i);
                if (line != null && line.contains("ERROR:")) {
                    best = line.trim();
                    break;
                }
            }
            if (best.isEmpty()) {
                for (int i = lines.size() - 1; i >= 0; i--) {
                    String line = lines.get(i);
                    if (line != null && !line.trim().isEmpty()) {
                        best = line.trim();
                        break;
                    }
                }
            }
        }
        return best.length() > 240 ? best.substring(0, 240) + "..." : best;
    }

    private static Path resolveTempDownloadedFile(Path saveDir, final String prefix) throws IOException {
        try (Stream<Path> stream = Files.list(saveDir)) {
            Optional<Path> found = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        String lower = name.toLowerCase(Locale.ROOT);
                        return name.startsWith(prefix)
                                && !lower.endsWith(".part")
                                && !lower.endsWith(".ytdl");
                    })
                    .findFirst();
            return found.orElse(null);
        }
    }

    public static Path resolveUniqueEditedOutput(Path saveDir, VideoMetadata video) {
        String nameSource = "";
        if (video != null) {
            String title = video.getTitle() != null ? video.getTitle().trim() : "";
            String desc = video.getDescription() != null ? video.getDescription().trim() : "";
            String tags = video.getHashtags() != null ? String.join(" ", video.getHashtags()).trim() : "";
            StringBuilder sb = new StringBuilder();
            if (!title.isEmpty()) {
                sb.append(title);
            }
            if (!desc.isEmpty() && !desc.equals(title)) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(desc);
            }
            if (!tags.isEmpty() && !sb.toString().contains(tags)) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(tags);
            }
            nameSource = sb.toString();
        }
        String base = CommandBuilder.sanitizeFilename(
                nameSource,
                video != null ? video.getId() : "") + "_edited";
        Path candidate = saveDir.resolve(base + ".mp4");
        if (!Files.exists(candidate)) {
            return candidate;
        }
        int suffix = 1;
        while (true) {
            Path numbered = saveDir.resolve(base + "_" + suffix + ".mp4");
            if (!Files.exists(numbered)) {
                return numbered;
            }
            suffix++;
        }
    }

    private static void cleanupTempFiles(Path saveDir, final String prefix, Consumer<String> onLog) {
        if (saveDir == null || !Files.isDirectory(saveDir)) {
            return;
        }
        try (Stream<Path> stream = Files.list(saveDir)) {
            List<Path> matches = new ArrayList<>();
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().startsWith(prefix))
                    .forEach(matches::add);
            for (Path temp : matches) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ex) {
                    emitLog(onLog, "[warn] Could not delete temp file " + temp.getFileName() + ": " + ex.getMessage());
                }
            }
        } catch (IOException ex) {
            emitLog(onLog, "[warn] Failed to scan temp files for cleanup: " + ex.getMessage());
        }
    }

    private static Path tryExtractDestinationPath(String line, Path saveDir) {
        String trimmed = line.trim();
        String marker = "[download] Destination:";
        if (trimmed.startsWith(marker)) {
            String raw = trimmed.substring(marker.length()).trim();
            if (!raw.isEmpty()) {
                try {
                    return Paths.get(raw);
                } catch (Exception ignored) {
                }
            }
        }
        String mergePrefix = "[Merger] Merging formats into \"";
        if (trimmed.startsWith(mergePrefix) && trimmed.endsWith("\"")) {
            String raw = trimmed.substring(mergePrefix.length(), trimmed.length() - 1).trim();
            if (!raw.isEmpty()) {
                try {
                    return Paths.get(raw);
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private static String summarizeStderr(List<String> lines) {
        synchronized (lines) {
            if (lines.isEmpty()) {
                return "";
            }
            int start = Math.max(0, lines.size() - 3);
            List<String> tail = new ArrayList<>();
            for (int i = start; i < lines.size(); i++) {
                String s = lines.get(i).trim();
                if (!s.isEmpty()) {
                    tail.add(s);
                }
            }
            return String.join(" | ", tail);
        }
    }

    private static void emitCancelled(
            Consumer<ProgressUpdate> onProgress, int currentIndex, int total, String title) {
        emitProgress(onProgress, new ProgressUpdate(
                Stage.CANCELLED,
                currentIndex,
                total,
                0.0,
                0.0,
                title,
                "Cancelled"));
    }

    private static void emitProgress(Consumer<ProgressUpdate> onProgress, ProgressUpdate update) {
        if (onProgress != null && update != null) {
            onProgress.accept(update);
        }
    }

    private static void emitLog(Consumer<String> onLog, String line) {
        if (onLog != null && line != null) {
            onLog.accept(line);
        }
    }

    private static boolean isCancelled(BooleanSupplier cancelled) {
        return cancelled != null && cancelled.getAsBoolean();
    }
}
