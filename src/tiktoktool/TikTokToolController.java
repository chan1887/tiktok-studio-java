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
            java.util.regex.Pattern.compile(
                    "\\[([A-Za-z0-9_-]{4,})\\](?:_edited(?:_\\d+)?)?\\.(?:mp4|mkv|webm|mov)$",
                    java.util.regex.Pattern.CASE_INSENSITIVE);

    public static final class BatchSelection {
        private final List<VideoMetadata> candidates;
        private final List<Integer> selectedIndices;
        private final int preSkippedCount;

        public BatchSelection(List<VideoMetadata> candidates, List<Integer> selectedIndices, int preSkippedCount) {
            this.candidates = candidates == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(candidates));
            this.selectedIndices = selectedIndices == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(selectedIndices));
            this.preSkippedCount = Math.max(0, preSkippedCount);
        }

        public List<VideoMetadata> getCandidates() {
            return candidates;
        }

        public List<Integer> getSelectedIndices() {
            return selectedIndices;
        }

        public int getPreSkippedCount() {
            return preSkippedCount;
        }
    }

    public static final class DownloadSummary {
        private final List<Path> outputFiles;
        private final int totalAttempted;
        private final int failedCount;
        private final int skippedDuplicateCount;
        private final List<String> failureDetails;
        private final List<VideoMetadata> succeededVideos;

        public DownloadSummary(List<Path> outputFiles, int totalAttempted) {
            this(outputFiles, totalAttempted, 0, 0, Collections.emptyList(), Collections.emptyList());
        }

        public DownloadSummary(
                List<Path> outputFiles,
                int totalAttempted,
                int failedCount,
                List<String> failureDetails) {
            this(outputFiles, totalAttempted, failedCount, 0, failureDetails, Collections.emptyList());
        }

        public DownloadSummary(
                List<Path> outputFiles,
                int totalAttempted,
                int failedCount,
                int skippedDuplicateCount,
                List<String> failureDetails) {
            this(outputFiles, totalAttempted, failedCount, skippedDuplicateCount, failureDetails, Collections.emptyList());
        }

        public DownloadSummary(
                List<Path> outputFiles,
                int totalAttempted,
                int failedCount,
                int skippedDuplicateCount,
                List<String> failureDetails,
                List<VideoMetadata> succeededVideos) {
            this.outputFiles = outputFiles == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(outputFiles));
            this.totalAttempted = totalAttempted;
            this.failedCount = Math.max(0, failedCount);
            this.skippedDuplicateCount = Math.max(0, skippedDuplicateCount);
            this.failureDetails = failureDetails == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(failureDetails));
            this.succeededVideos = succeededVideos == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(succeededVideos));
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

        public List<VideoMetadata> getSucceededVideos() {
            return succeededVideos;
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
        return fetchProfile(rawInput, maxVideos, onVideoFound, onProgress, onLog, null, cancelled);
    }

    public List<VideoMetadata> fetchProfile(
            String rawInput,
            int maxVideos,
            Consumer<VideoMetadata> onVideoFound,
            Consumer<ProgressUpdate> onProgress,
            Consumer<String> onLog,
            BooleanSupplier stopEarly,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        String profileUrl = TikTokMetadataParser.normalizeProfileUrl(rawInput);

        if (isCancelled(cancelled)) {
            emitCancelled(onProgress, 0, maxVideos, "");
            throw new CancellationException("Fetch cancelled by user.");
        }

        ProcessExecutor.ToolStatus ytDlpStatus = executor.checkExecutable("yt-dlp");
        if (isCancelled(cancelled)) {
            emitCancelled(onProgress, 0, maxVideos, "");
            throw new CancellationException("Fetch cancelled by user.");
        }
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

        final List<VideoMetadata> results = Collections.synchronizedList(new ArrayList<VideoMetadata>());
        final AtomicInteger counter = new AtomicInteger(0);
        final List<String> stderrLines = Collections.synchronizedList(new ArrayList<String>());
        final BooleanSupplier processStop = new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return isCancelled(cancelled) || isCancelled(stopEarly);
            }
        };

        ProcessExecutor.ProcessResult result = executor.executeSplit(
                cmd,
                new Consumer<String>() {
                    @Override
                    public void accept(String line) {
                        if (isCancelled(cancelled) || isCancelled(stopEarly)) {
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
                processStop);

        List<VideoMetadata> snapshot;
        synchronized (results) {
            snapshot = new ArrayList<>(results);
        }

        if (isCancelled(cancelled) || (result.isCancelled() && !isCancelled(stopEarly))) {
            emitProgress(onProgress, new ProgressUpdate(
                    Stage.CANCELLED,
                    snapshot.size(),
                    maxVideos,
                    0.0,
                    0.0,
                    "",
                    "Fetch cancelled."));
            throw new CancellationException("Fetch cancelled by user.");
        }

        if (result.getExitCode() != 0 && snapshot.isEmpty()) {
            String errSummary = summarizeStderr(stderrLines);
            throw new IOException("yt-dlp failed to fetch videos (exit code " + result.getExitCode() + ")"
                    + (errSummary.isEmpty() ? "." : ": " + errSummary));
        }

        if (snapshot.isEmpty()) {
            throw new IllegalStateException(
                    "No videos were found for " + profileUrl
                            + ". The account may be private, have no public videos, or require an updated yt-dlp.");
        }

        emitProgress(onProgress, new ProgressUpdate(
                Stage.COMPLETED,
                snapshot.size(),
                snapshot.size(),
                100.0,
                100.0,
                "",
                "Loaded " + snapshot.size() + " video(s)."));
        return Collections.unmodifiableList(snapshot);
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
        return downloadAndProcess(
                videos, saveDir, editSettings, enableVoiceover, skipAlreadyDownloaded,
                null, onProgress, onLog, cancelled);
    }

    public DownloadSummary downloadAndProcess(
            List<VideoMetadata> videos,
            Path saveDir,
            VisualEditSettings editSettings,
            boolean enableVoiceover,
            boolean skipAlreadyDownloaded,
            Consumer<VideoMetadata> onVideoSucceeded,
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

        if (isCancelled(cancelled)) {
            emitCancelled(onProgress, 0, videos.size(), "");
            throw new CancellationException("Download cancelled by user.");
        }

        ProcessExecutor.ToolStatus ytDlpStatus = executor.checkExecutable("yt-dlp");
        if (isCancelled(cancelled)) {
            emitCancelled(onProgress, 0, videos.size(), "");
            throw new CancellationException("Download cancelled by user.");
        }
        if (!ytDlpStatus.isAvailable()) {
            throw new IllegalStateException(
                    "yt-dlp is required to download videos, but it was not found in PATH. "
                            + ytDlpStatus.getErrorMessage());
        }

        if (needsFfmpeg) {
            ProcessExecutor.ToolStatus ffmpegStatus = executor.checkExecutable("ffmpeg");
            if (isCancelled(cancelled)) {
                emitCancelled(onProgress, 0, videos.size(), "");
                throw new CancellationException("Download cancelled by user.");
            }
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
        List<VideoMetadata> succeededVideos = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        int skippedDuplicates = 0;

        for (int i = 0; i < total; i++) {
            if (isCancelled(cancelled)) {
                emitCancelled(onProgress, i + 1, total, "");
                throw new CancellationException("Download cancelled by user.");
            }

            VideoMetadata video = videos.get(i);
            if (video == null || video.getUrl().trim().isEmpty()) {
                String msg = "Selected video at index " + (i + 1) + " has no valid URL.";
                if (total == 1) {
                    throw new IllegalArgumentException(msg);
                }
                failures.add(msg);
                emitLog(onLog, "[SKIPPED " + (i + 1) + "/" + total + "] " + msg);
                continue;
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
                            video, i, total, validatedDir, effective, applyEdits, enableVoiceover, onProgress, onLog, cancelled);
                    savedFiles.add(edited);
                }
                succeededVideos.add(video);
                if (!videoKey.isEmpty()) {
                    downloadedIds.add(videoKey);
                    recordDownloadedId(validatedDir, videoKey, onLog);
                }
                if (onVideoSucceeded != null) {
                    onVideoSucceeded.accept(video);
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
        return new DownloadSummary(savedFiles, total, failures.size(), skippedDuplicates, failures, succeededVideos);
    }

    public static BatchSelection selectDownloadBatch(
            List<VideoMetadata> source,
            java.util.Set<String> alreadyDownloadedIds,
            boolean skipAlreadyDownloaded,
            int limit) {
        List<VideoMetadata> candidates = new ArrayList<>();
        List<Integer> selectedIndices = new ArrayList<>();
        int preSkipped = 0;
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        if (skipAlreadyDownloaded && alreadyDownloadedIds != null) {
            seen.addAll(alreadyDownloadedIds);
        }
        if (source != null) {
            for (int idx = 0; idx < source.size(); idx++) {
                VideoMetadata item = source.get(idx);
                if (item == null) {
                    continue;
                }
                String key = buildDedupKey(item);
                if (skipAlreadyDownloaded && !key.isEmpty() && seen.contains(key)) {
                    preSkipped++;
                    continue;
                }
                if (skipAlreadyDownloaded && !key.isEmpty()) {
                    seen.add(key);
                }
                candidates.add(item);
                selectedIndices.add(Integer.valueOf(idx));
                if (limit > 0 && candidates.size() >= limit) {
                    break;
                }
            }
        }
        return new BatchSelection(candidates, selectedIndices, preSkipped);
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
                java.util.regex.Matcher m = FILE_ID_PATTERN.matcher(name);
                if (m.find()) {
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
        boolean interrupted = Thread.interrupted();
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
                boolean prependNewline = needsLeadingNewline(historyFile);
                String entry = (prependNewline ? System.lineSeparator() : "") + cleanId + System.lineSeparator();
                Files.writeString(
                        historyFile,
                        entry,
                        java.nio.charset.StandardCharsets.UTF_8,
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.APPEND);
            }
        } catch (IOException ex) {
            emitLog(onLog, "[warn] Could not update download history: " + ex.getMessage());
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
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
        final java.util.Set<Path> newlyCreatedOutputs =
                Collections.synchronizedSet(new java.util.LinkedHashSet<Path>());
        final java.util.Set<Path> preExistingOutputs =
                Collections.synchronizedSet(new java.util.LinkedHashSet<Path>());
        final List<String> ytDlpLines = Collections.synchronizedList(new ArrayList<String>());
        Consumer<String> lineConsumer = new Consumer<String>() {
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
                        if (isAlreadyDownloadedLine(line)) {
                            preExistingOutputs.add(candidate);
                            newlyCreatedOutputs.remove(candidate);
                        } else if (!preExistingOutputs.contains(candidate)) {
                            newlyCreatedOutputs.add(candidate);
                        }
                    }
                }
            }
        };

        boolean directSucceeded = false;
        try {
            ProcessExecutor.ProcessResult result = executor.executeMerged(cmd, lineConsumer, cancelled);

            if (result.isCancelled() || isCancelled(cancelled)) {
                emitCancelled(onProgress, index + 1, total, video.getTitle());
                throw new CancellationException("Download cancelled by user.");
            }

            if (result.getExitCode() != 0) {
                emitLog(onLog, "[Retry] Initial download failed (exit " + result.getExitCode()
                        + "); retrying with fallback format and retries...");
                cleanupDirectPartialFiles(newlyCreatedOutputs, onLog);
                newlyCreatedOutputs.clear();
                ytDlpLines.clear();
                discoveredOutput[0] = null;
                List<String> retryCmd = buildFallbackDownloadCommand(
                        video.getUrl(), saveDir, CommandBuilder.DEFAULT_OUTPUT_TEMPLATE);
                emitLog(onLog, "> " + String.join(" ", retryCmd));
                result = executor.executeMerged(retryCmd, lineConsumer, cancelled);
                if (result.isCancelled() || isCancelled(cancelled)) {
                    emitCancelled(onProgress, index + 1, total, video.getTitle());
                    throw new CancellationException("Download cancelled by user.");
                }
                if (result.getExitCode() != 0) {
                    String errDetail = extractYtDlpError(ytDlpLines);
                    throw new IOException("yt-dlp download failed (exit code " + result.getExitCode()
                            + ") for " + video.getTitle() + (errDetail.isEmpty() ? "" : " — " + errDetail));
                }
            }

            if (discoveredOutput[0] != null && isAudioOnlyFile(discoveredOutput[0])) {
                try {
                    Files.deleteIfExists(discoveredOutput[0]);
                } catch (IOException ignored) {
                }
                throw new IOException("Photo/audio-only TikTok post (no video stream): " + video.getTitle());
            }

            directSucceeded = true;
            emitProgress(onProgress, new ProgressUpdate(
                    Stage.DOWNLOADING,
                    index + 1,
                    total,
                    100.0,
                    computeOverallPercent(index, total, Stage.DOWNLOADING, 100.0, false),
                    video.getTitle(),
                    "Download complete"));
            return discoveredOutput[0];
        } finally {
            if (!directSucceeded) {
                cleanupDirectPartialFiles(newlyCreatedOutputs, onLog);
            }
        }
    }

    private Path downloadAndEditSingle(
            final VideoMetadata video,
            final int index,
            final int total,
            final Path saveDir,
            final VisualEditSettings editSettings,
            final boolean applyEdits,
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
            VisualEditSettings ffmpegSettings = resolveEffectiveFfmpegSettings(editSettings, applyEdits, tempInput);
            boolean forceEvenDimensions = !applyEdits && ffmpegSettings.isEnabled();
            List<String> ffmpegCmd = CommandBuilder.buildFfmpegCommand(
                    tempInput, finalOutput, ffmpegSettings, voiceoverWav, forceEvenDimensions);
            emitLog(onLog, voiceoverWav != null
                    ? "[Step 2] Single-pass FFmpeg edit + voiceover -> " + finalOutput.getFileName()
                    : (applyEdits
                            ? "[Step 2] Applying FFmpeg visual edits -> " + finalOutput.getFileName()
                            : "[Step 2] Finalizing MP4 (preserving original audio) -> " + finalOutput.getFileName()));
            if (ffmpegSettings.isEnabled()) {
                String chain = CommandBuilder.buildFilterChain(ffmpegSettings);
                if (!chain.isEmpty()) {
                    emitLog(onLog, "Filter chain: " + chain);
                }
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

    private static VisualEditSettings resolveEffectiveFfmpegSettings(
            VisualEditSettings editSettings, boolean applyEdits, Path tempInput) {
        if (applyEdits) {
            return editSettings;
        }
        if (isMp4StreamCopySafe(tempInput)) {
            return new VisualEditSettings(false, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0);
        }
        return new VisualEditSettings(true, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0);
    }

    private static boolean isMp4StreamCopySafe(Path file) {
        if (file == null || file.getFileName() == null) {
            return true;
        }
        String lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".mp4") || lower.endsWith(".m4v") || lower.endsWith(".mov");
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
        String cleanedText = sanitizeTtsText(text);
        if (cleanedText.isEmpty()) {
            emitLog(onLog, "[Voiceover] Skipped (empty title/description); keeping original audio.");
            return null;
        }

        Path tempWav = saveDir.resolve(prefix + "voiceover.wav");
        String script = buildVoiceoverPowerShellScript(tempWav, cleanedText);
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
        final ProcessExecutor.ProcessResult ttsResult;
        try {
            ttsResult = executor.executeMerged(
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
        } catch (IOException ex) {
            try {
                Files.deleteIfExists(tempWav);
            } catch (IOException ignored) {
            }
            emitLog(onLog, "[Voiceover] TTS unavailable (" + ex.getMessage() + "); keeping original audio.");
            return null;
        }

        if (ttsResult.isCancelled() || isCancelled(cancelled)) {
            emitCancelled(onProgress, index + 1, total, video.getTitle());
            throw new CancellationException("Voiceover generation cancelled by user.");
        }
        if (ttsResult.getExitCode() == 0 && Files.isRegularFile(tempWav)) {
            if (hasUsableWavAudio(tempWav)) {
                emitLog(onLog, "[Voiceover] Ready for single-pass FFmpeg merge.");
                return tempWav;
            }
            try {
                Files.deleteIfExists(tempWav);
            } catch (IOException ignored) {
            }
            emitLog(onLog, "[Voiceover] TTS produced silent/empty audio (unsupported language/text); keeping original audio.");
            return null;
        }
        try {
            Files.deleteIfExists(tempWav);
        } catch (IOException ignored) {
        }
        emitLog(onLog, "[Voiceover] TTS failed (exit " + ttsResult.getExitCode() + "); keeping original audio.");
        return null;
    }

    static String sanitizeTtsText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        boolean lastWasSpace = true;
        int codePoints = 0;
        int utf8Bytes = 0;
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\r' || cp == '\n' || cp == '\t' || Character.isWhitespace(cp)) {
                if (!lastWasSpace) {
                    if (codePoints + 1 > 2000 || utf8Bytes + 1 > 6000) {
                        break;
                    }
                    sb.append(' ');
                    lastWasSpace = true;
                    codePoints++;
                    utf8Bytes++;
                }
            } else if (cp >= 0x20 && cp != 0x7F) {
                int cpUtf8Len = utf8ByteLength(cp);
                if (codePoints + 1 > 2000 || utf8Bytes + cpUtf8Len > 6000) {
                    break;
                }
                sb.appendCodePoint(cp);
                lastWasSpace = false;
                codePoints++;
                utf8Bytes += cpUtf8Len;
            }
        }
        return sb.toString().trim();
    }

    private static int utf8ByteLength(int codePoint) {
        if (codePoint <= 0x7F) {
            return 1;
        }
        if (codePoint <= 0x7FF) {
            return 2;
        }
        if (codePoint <= 0xFFFF) {
            return 3;
        }
        return 4;
    }

    static String buildVoiceoverPowerShellScript(Path tempWav, String spokenText) {
        String cleaned = sanitizeTtsText(spokenText);
        String textB64 = java.util.Base64.getEncoder()
                .encodeToString(cleaned.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String outExpr = buildPsStringExpression(tempWav.toAbsolutePath().toString());
        return "$ErrorActionPreference = 'Stop'; "
                + "Add-Type -AssemblyName System.Speech; "
                + "$s = $null; "
                + "try { "
                + "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                + "$t = [System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('" + textB64 + "')); "
                + "$s.SetOutputToWaveFile(" + outExpr + "); "
                + "$s.Speak($t); "
                + "} finally { if ($null -ne $s) { $s.Dispose() } }";
    }

    private static String buildPsStringExpression(String value) {
        if (containsPowerShellSmartQuote(value)) {
            String b64 = java.util.Base64.getEncoder()
                    .encodeToString(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "[System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('" + b64 + "'))";
        }
        return "'" + value.replace("'", "''") + "'";
    }

    private static boolean containsPowerShellSmartQuote(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\u2018' || c == '\u2019' || c == '\u201A' || c == '\u201B') {
                return true;
            }
        }
        return false;
    }

    static boolean hasUsableWavAudio(Path wavFile) {
        if (wavFile == null || !Files.isRegularFile(wavFile)) {
            return false;
        }
        try {
            long fileSize = Files.size(wavFile);
            if (fileSize <= 0L) {
                return false;
            }
            byte[] header = readPrefixBytes(wavFile, 256);
            if (header.length >= 12
                    && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                    && header[8] == 'W' && header[9] == 'A' && header[10] == 'V' && header[11] == 'E') {
                int pos = 12;
                while (pos + 8 <= header.length) {
                    boolean isData = header[pos] == 'd' && header[pos + 1] == 'a'
                            && header[pos + 2] == 't' && header[pos + 3] == 'a';
                    long chunkSize = ((long) (header[pos + 4] & 0xFF))
                            | (((long) (header[pos + 5] & 0xFF)) << 8)
                            | (((long) (header[pos + 6] & 0xFF)) << 16)
                            | (((long) (header[pos + 7] & 0xFF)) << 24);
                    if (isData) {
                        long remainingBytes = fileSize - (pos + 8L);
                        if (chunkSize <= 0L || remainingBytes <= 0L) {
                            return false;
                        }
                        return hasNonZeroDataBytes(wavFile, pos + 8L, Math.min(chunkSize, remainingBytes));
                    }
                    if (chunkSize < 0L || chunkSize > 10_000_000L) {
                        break;
                    }
                    long nextPos = pos + 8L + chunkSize + (chunkSize & 1L);
                    if (nextPos > header.length) {
                        return fileSize > 64L;
                    }
                    pos = (int) nextPos;
                }
                return fileSize > 64L;
            }
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private static byte[] readPrefixBytes(Path file, int maxBytes) throws IOException {
        byte[] buf = new byte[maxBytes];
        try (java.io.InputStream in = Files.newInputStream(file)) {
            int total = 0;
            while (total < maxBytes) {
                int read = in.read(buf, total, maxBytes - total);
                if (read < 0) {
                    break;
                }
                total += read;
            }
            return total == maxBytes ? buf : java.util.Arrays.copyOf(buf, total);
        }
    }

    private static boolean hasNonZeroDataBytes(Path file, long offset, long length) throws IOException {
        try (java.io.InputStream in = Files.newInputStream(file)) {
            long toSkip = offset;
            while (toSkip > 0L) {
                long skipped = in.skip(toSkip);
                if (skipped <= 0L) {
                    if (in.read() < 0) {
                        return false;
                    }
                    toSkip--;
                } else {
                    toSkip -= skipped;
                }
            }
            byte[] buf = new byte[8192];
            long remaining = length;
            while (remaining > 0L) {
                int read = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                if (read < 0) {
                    break;
                }
                for (int i = 0; i < read; i++) {
                    if (buf[i] != 0) {
                        return true;
                    }
                }
                remaining -= read;
            }
            return false;
        }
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
        String detail = String.format(Locale.US, "Elapsed %.1fs", elapsed);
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
                || lower.endsWith(".wav")
                || lower.endsWith(".flac")
                || lower.endsWith(".weba");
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

    static Path resolveTempDownloadedFile(Path saveDir, final String prefix) throws IOException {
        try (Stream<Path> stream = Files.list(saveDir)) {
            List<Path> candidates = new ArrayList<>();
            stream.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        String lower = name.toLowerCase(Locale.ROOT);
                        return name.startsWith(prefix)
                                && !lower.endsWith(".part")
                                && !lower.contains(".part-")
                                && !lower.contains(".part.")
                                && !lower.endsWith(".ytdl")
                                && !lower.endsWith(".tmp")
                                && !lower.equals((prefix + "voiceover.wav").toLowerCase(Locale.ROOT));
                    })
                    .forEach(candidates::add);
            if (candidates.isEmpty()) {
                return null;
            }
            candidates.sort((a, b) -> {
                boolean aAudio = isAudioOnlyFile(a);
                boolean bAudio = isAudioOnlyFile(b);
                if (aAudio != bAudio) {
                    return aAudio ? 1 : -1;
                }
                return a.getFileName().toString().compareTo(b.getFileName().toString());
            });
            return candidates.get(0);
        }
    }

    public static Path resolveUniqueEditedOutput(Path saveDir, VideoMetadata video) {
        String nameSource = "";
        if (video != null) {
            String title = video.getTitle() != null ? video.getTitle().trim() : "";
            String desc = video.getDescription() != null ? video.getDescription().trim() : "";
            StringBuilder sb = new StringBuilder();
            if (!title.isEmpty()) {
                sb.append(title);
            }
            if (!desc.isEmpty() && !desc.equals(title)) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(desc);
            }
            if (video.getHashtags() != null) {
                for (String tag : video.getHashtags()) {
                    if (tag != null) {
                        String trimmedTag = tag.trim();
                        if (!trimmedTag.isEmpty() && sb.indexOf(trimmedTag) < 0) {
                            if (sb.length() > 0) sb.append(' ');
                            sb.append(trimmedTag);
                        }
                    }
                }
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

    private static boolean needsLeadingNewline(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file) || Files.size(file) == 0L) {
            return false;
        }
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file.toFile(), "r")) {
            long len = raf.length();
            if (len <= 0L) {
                return false;
            }
            raf.seek(len - 1L);
            int lastByte = raf.read();
            return lastByte != '\n' && lastByte != '\r';
        }
    }

    private static boolean isAlreadyDownloadedLine(String line) {
        if (line == null) {
            return false;
        }
        String trimmed = line.trim();
        return trimmed.startsWith("[download] ") && trimmed.endsWith(" has already been downloaded");
    }

    private static void cleanupDirectPartialFiles(java.util.Set<Path> destinations, Consumer<String> onLog) {
        if (destinations == null || destinations.isEmpty()) {
            return;
        }
        List<Path> snapshot;
        synchronized (destinations) {
            snapshot = new ArrayList<>(destinations);
        }
        for (Path dest : snapshot) {
            if (dest == null || dest.getFileName() == null) {
                continue;
            }
            String fileName = dest.getFileName().toString();
            try {
                Files.deleteIfExists(dest);
            } catch (IOException ex) {
                emitLog(onLog, "[warn] Could not delete incomplete download " + fileName + ": " + ex.getMessage());
            }
            try {
                Files.deleteIfExists(dest.resolveSibling(fileName + ".part"));
            } catch (IOException ignored) {
            }
            try {
                Files.deleteIfExists(dest.resolveSibling(fileName + ".ytdl"));
            } catch (IOException ignored) {
            }
            Path parent = dest.getParent();
            if (parent != null && Files.isDirectory(parent)) {
                final String fragPrefix = fileName + ".part-";
                final String dotFragPrefix = fileName + ".part.";
                try (Stream<Path> stream = Files.list(parent)) {
                    List<Path> fragments = new ArrayList<>();
                    stream.filter(Files::isRegularFile)
                            .filter(p -> {
                                String n = p.getFileName().toString();
                                return n.startsWith(fragPrefix) || n.startsWith(dotFragPrefix);
                            })
                            .forEach(fragments::add);
                    for (Path frag : fragments) {
                        try {
                            Files.deleteIfExists(frag);
                        } catch (IOException ignored) {
                        }
                    }
                } catch (IOException ignored) {
                }
            }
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

    static Path tryExtractDestinationPath(String line, Path saveDir) {
        if (line == null) {
            return null;
        }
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
        String alreadyPrefix = "[download] ";
        String alreadySuffix = " has already been downloaded";
        if (trimmed.startsWith(alreadyPrefix) && trimmed.endsWith(alreadySuffix)) {
            String raw = trimmed.substring(
                    alreadyPrefix.length(), trimmed.length() - alreadySuffix.length()).trim();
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
            String diagnostic = "";
            for (int i = lines.size() - 1; i >= 0; i--) {
                String s = lines.get(i).trim();
                String lower = s.toLowerCase(Locale.ROOT);
                if (!s.isEmpty()
                        && !lower.equals("conversion failed!")
                        && (lower.contains("error")
                                || lower.contains("not divisible")
                                || lower.contains("invalid")
                                || lower.contains("no such")
                                || lower.contains("permission denied")
                                || lower.contains("unable to"))) {
                    diagnostic = s;
                    break;
                }
            }
            int start = Math.max(0, lines.size() - 3);
            List<String> tail = new ArrayList<>();
            if (!diagnostic.isEmpty()) {
                tail.add(diagnostic);
            }
            for (int i = start; i < lines.size(); i++) {
                String s = lines.get(i).trim();
                if (!s.isEmpty() && !s.equals(diagnostic)) {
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
