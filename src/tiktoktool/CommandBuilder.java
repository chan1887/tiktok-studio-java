package tiktoktool;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic yt-dlp and ffmpeg command/filter builder and filename sanitizer.
 */
public final class CommandBuilder {

    public static final String DEFAULT_OUTPUT_TEMPLATE = "%(title).50B %(description).50B [%(id)s].%(ext)s";
    public static final int MAX_DURATION_SECONDS = 60;
    public static final int DEFAULT_CRF = 18;

    private static final int MAX_FILENAME_CODE_POINTS = 80;
    private static final Pattern ILLEGAL_FILENAME_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");
    private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");
    private static final Pattern TRAILING_DOTS_SPACES = Pattern.compile("[. ]+$");
    private static final Pattern WINDOWS_RESERVED_NAME =
            Pattern.compile("^(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?$");

    private CommandBuilder() {
    }

    public static List<String> buildFetchCommand(String profileUrl, int maxVideos) {
        if (profileUrl == null || profileUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("profileUrl must not be blank.");
        }
        if (maxVideos < 0 || maxVideos > 1000) {
            throw new IllegalArgumentException("maxVideos must be between 0 (all) and 1000, got: " + maxVideos);
        }
        List<String> cmd = new ArrayList<>();
        cmd.add("yt-dlp");
        cmd.add("--dump-json");
        cmd.add("--no-download");
        if (maxVideos > 0) {
            cmd.add("--playlist-end");
            cmd.add(String.valueOf(maxVideos));
        }
        cmd.add(profileUrl.trim());
        return Collections.unmodifiableList(cmd);
    }

    public static List<String> buildDownloadCommand(String videoUrl, Path saveDir, String outputFileNameTemplate) {
        if (videoUrl == null || videoUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("videoUrl must not be blank.");
        }
        if (saveDir == null) {
            throw new IllegalArgumentException("saveDir must not be null.");
        }
        if (outputFileNameTemplate == null || outputFileNameTemplate.trim().isEmpty()) {
            throw new IllegalArgumentException("outputFileNameTemplate must not be blank.");
        }
        List<String> cmd = new ArrayList<>();
        cmd.add("yt-dlp");
        cmd.add("--progress");
        cmd.add("--newline");
        cmd.add("-f");
        cmd.add("bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/b");
        cmd.add("--merge-output-format");
        cmd.add("mp4");
        cmd.add("-P");
        cmd.add(saveDir.toString());
        cmd.add("-o");
        cmd.add(outputFileNameTemplate.trim());
        cmd.add(videoUrl.trim());
        return Collections.unmodifiableList(cmd);
    }

    public static String buildFilterChain(VisualEditSettings settings) {
        if (settings == null) {
            throw new IllegalArgumentException("settings must not be null.");
        }
        List<String> filters = new ArrayList<>();

        String crop = settings.getCropRatio().getFilterExpression();
        if (crop != null && !crop.isEmpty()) {
            filters.add(crop);
        }

        if (settings.isUpscale1080p()) {
            if (settings.getCropRatio() == CropRatio.RATIO_1_5) {
                filters.add("scale=-2:1920:flags=lanczos");
            } else {
                filters.add("scale=1080:-2:flags=lanczos");
            }
        }

        if (settings.isDenoiseBeforeSharpen()) {
            filters.add("hqdn3d=1.5:1.5:6:6");
        }

        double sat = settings.getSaturation();
        double bright = settings.getBrightness();
        double contrast = settings.getContrast();
        if (Math.abs(contrast - 1.0) > 1e-6) {
            filters.add(String.format(
                    Locale.US, "eq=contrast=%.2f:saturation=%.2f:brightness=%.2f", contrast, sat, bright));
        } else if (Math.abs(sat - 1.0) > 1e-6 || Math.abs(bright) > 1e-6) {
            filters.add(String.format(Locale.US, "eq=saturation=%.2f:brightness=%.2f", sat, bright));
        }

        double sharp = settings.getSharpness();
        if (sharp > 1e-6) {
            filters.add(String.format(Locale.US, "unsharp=5:5:%.2f:5:5:0.0", sharp));
        }

        int grain = settings.getFilmGrain();
        if (grain > 0) {
            filters.add("noise=alls=" + grain + ":allf=t+u");
        }

        return String.join(",", filters);
    }

    public static List<String> buildFfmpegCommand(Path inputFile, Path outputFile, VisualEditSettings settings) {
        return buildFfmpegCommand(inputFile, outputFile, settings, null);
    }

    public static List<String> buildFfmpegCommand(
            Path inputFile,
            Path outputFile,
            VisualEditSettings settings,
            Path voiceoverAudioFile) {
        return buildFfmpegCommand(inputFile, outputFile, settings, voiceoverAudioFile, false);
    }

    static List<String> buildFfmpegCommand(
            Path inputFile,
            Path outputFile,
            VisualEditSettings settings,
            Path voiceoverAudioFile,
            boolean forceEvenDimensions) {
        if (inputFile == null) {
            throw new IllegalArgumentException("inputFile must not be null.");
        }
        if (outputFile == null) {
            throw new IllegalArgumentException("outputFile must not be null.");
        }
        if (settings == null) {
            throw new IllegalArgumentException("settings must not be null.");
        }

        List<String> cmd = new ArrayList<>();
        cmd.add("ffmpeg");
        cmd.add("-y");
        cmd.add("-i");
        cmd.add(inputFile.toString());
        if (voiceoverAudioFile != null) {
            cmd.add("-i");
            cmd.add(voiceoverAudioFile.toString());
        }
        cmd.add("-t");
        cmd.add(String.valueOf(MAX_DURATION_SECONDS));

        if (settings.isEnabled()) {
            String filterChain = buildFilterChain(settings);
            if (!filterChain.isEmpty()) {
                if (settings.getCropRatio() == CropRatio.ORIGINAL && !settings.isUpscale1080p()) {
                    filterChain = "crop=trunc(iw/2)*2:trunc(ih/2)*2," + filterChain;
                }
                cmd.add("-vf");
                cmd.add(filterChain);
            } else if (forceEvenDimensions) {
                cmd.add("-vf");
                cmd.add("crop=trunc(iw/2)*2:trunc(ih/2)*2");
            }

            cmd.add("-c:v");
            cmd.add("libx264");
            cmd.add("-preset");
            cmd.add("medium");
            cmd.add("-crf");
            cmd.add(String.valueOf(DEFAULT_CRF));
            cmd.add("-pix_fmt");
            cmd.add("yuv420p");
        } else {
            cmd.add("-c:v");
            cmd.add("copy");
        }

        if (voiceoverAudioFile != null) {
            cmd.add("-map");
            cmd.add("0:v:0");
            cmd.add("-map");
            cmd.add("1:a:0");
            cmd.add("-c:a");
            cmd.add("aac");
            cmd.add("-b:a");
            cmd.add("192k");
            cmd.add("-af");
            cmd.add("apad");
            cmd.add("-shortest");
        } else {
            cmd.add("-c:a");
            cmd.add("aac");
            cmd.add("-b:a");
            cmd.add("192k");
        }

        cmd.add("-movflags");
        cmd.add("+faststart");
        cmd.add("-progress");
        cmd.add("pipe:1");
        cmd.add(outputFile.toString());

        return Collections.unmodifiableList(cmd);
    }

    public static String sanitizeFilename(String title, String id) {
        String stem = sanitizeComponent(title);
        if (stem.codePointCount(0, stem.length()) > MAX_FILENAME_CODE_POINTS) {
            int endOffset = stem.offsetByCodePoints(0, MAX_FILENAME_CODE_POINTS);
            stem = stem.substring(0, endOffset);
        }
        stem = TRAILING_DOTS_SPACES.matcher(stem).replaceAll("").trim();
        if (stem.isEmpty()) {
            stem = "tiktok_video";
        }

        String sanitizedId = sanitizeComponent(id);
        if (sanitizedId.isEmpty()) {
            if (WINDOWS_RESERVED_NAME.matcher(stem).matches()) {
                stem = "_" + stem;
            }
            return stem;
        }
        return stem + " [" + sanitizedId + "]";
    }

    private static String sanitizeComponent(String raw) {
        if (raw == null) {
            return "";
        }
        String stripped = ILLEGAL_FILENAME_CHARS.matcher(raw).replaceAll("");
        String collapsed = WHITESPACE_RUN.matcher(stripped).replaceAll(" ").trim();
        return TRAILING_DOTS_SPACES.matcher(collapsed).replaceAll("");
    }
}
