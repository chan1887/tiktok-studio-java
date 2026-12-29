package tiktoktool;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parsers for real-time yt-dlp download percentage lines and FFmpeg progress lines.
 */
public final class ProgressParser {

    private static final Pattern YTDLP_PROGRESS_PATTERN =
            Pattern.compile("\\[download\\]\\s+(\\d+(?:\\.\\d+)?)%(.*)");
    private static final Pattern YTDLP_SPEED_AND_ETA_PATTERN =
            Pattern.compile("\\bat\\s+(\\S+)\\s+ETA\\s+(\\S+)");
    private static final Pattern YTDLP_SPEED_ONLY_PATTERN =
            Pattern.compile("\\bat\\s+(\\S+)");
    private static final Pattern YTDLP_ETA_ONLY_PATTERN =
            Pattern.compile("\\bETA\\s+(\\S+)");

    private static final Pattern FFMPEG_OUT_TIME_US_PATTERN =
            Pattern.compile("(?:^|\\s)out_time_us=(\\d+)(?:\\s|$)");
    private static final Pattern FFMPEG_TIME_HMS_PATTERN =
            Pattern.compile("(?:^|\\s)(?:out_time=|time=)(\\d+):(\\d{1,2}):(\\d+(?:\\.\\d+)?)(?:\\s|$)");

    private ProgressParser() {
    }

    public static final class YtDlpProgress {
        private final double percent;
        private final String detail;

        public YtDlpProgress(double percent, String detail) {
            this.percent = clampPercent(percent);
            this.detail = detail == null ? "" : detail.trim();
        }

        public double getPercent() {
            return percent;
        }

        public String getDetail() {
            return detail;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof YtDlpProgress)) return false;
            YtDlpProgress that = (YtDlpProgress) o;
            return Double.compare(that.percent, percent) == 0 && detail.equals(that.detail);
        }

        @Override
        public int hashCode() {
            return Objects.hash(percent, detail);
        }

        @Override
        public String toString() {
            return "YtDlpProgress{" + "percent=" + percent + ", detail='" + detail + '\'' + '}';
        }
    }

    public static Optional<YtDlpProgress> parseYtDlpProgress(String line) {
        if (line == null || line.isEmpty()) {
            return Optional.empty();
        }
        Matcher matcher = YTDLP_PROGRESS_PATTERN.matcher(line);
        if (!matcher.find()) {
            return Optional.empty();
        }
        final double percent;
        try {
            percent = clampPercent(Double.parseDouble(matcher.group(1)));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }

        String tail = matcher.group(2);
        String detail = extractYtDlpDetail(tail);
        return Optional.of(new YtDlpProgress(percent, detail));
    }

    private static String extractYtDlpDetail(String tail) {
        if (tail == null || tail.trim().isEmpty()) {
            return "";
        }
        Matcher speedAndEta = YTDLP_SPEED_AND_ETA_PATTERN.matcher(tail);
        if (speedAndEta.find()) {
            return speedAndEta.group(1) + " \u2022 ETA " + speedAndEta.group(2);
        }
        Matcher speedOnly = YTDLP_SPEED_ONLY_PATTERN.matcher(tail);
        if (speedOnly.find()) {
            return speedOnly.group(1);
        }
        Matcher etaOnly = YTDLP_ETA_ONLY_PATTERN.matcher(tail);
        if (etaOnly.find()) {
            return "ETA " + etaOnly.group(1);
        }
        return "";
    }

    public static OptionalDouble parseFfmpegElapsedSeconds(String line) {
        if (line == null || line.isEmpty()) {
            return OptionalDouble.empty();
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return OptionalDouble.empty();
        }

        Matcher usMatcher = FFMPEG_OUT_TIME_US_PATTERN.matcher(trimmed);
        if (usMatcher.find()) {
            try {
                long micros = Long.parseLong(usMatcher.group(1));
                return OptionalDouble.of(micros / 1_000_000.0);
            } catch (NumberFormatException ex) {
                return OptionalDouble.empty();
            }
        }

        Matcher hmsMatcher = FFMPEG_TIME_HMS_PATTERN.matcher(trimmed);
        if (hmsMatcher.find()) {
            try {
                long hours = Long.parseLong(hmsMatcher.group(1));
                long minutes = Long.parseLong(hmsMatcher.group(2));
                double seconds = Double.parseDouble(hmsMatcher.group(3));
                return OptionalDouble.of(hours * 3600.0 + minutes * 60.0 + seconds);
            } catch (NumberFormatException ex) {
                return OptionalDouble.empty();
            }
        }

        return OptionalDouble.empty();
    }

    public static double computeFfmpegPercent(double elapsedSeconds, Integer durationSeconds) {
        if (durationSeconds == null || durationSeconds <= 0) {
            return -1.0;
        }
        if (!Double.isFinite(elapsedSeconds) || elapsedSeconds <= 0.0) {
            return 0.0;
        }
        return clampPercent((elapsedSeconds / durationSeconds) * 100.0);
    }

    private static double clampPercent(double percent) {
        if (!Double.isFinite(percent)) {
            return 0.0;
        }
        if (percent < 0.0) {
            return 0.0;
        }
        if (percent > 100.0) {
            return 100.0;
        }
        return percent;
    }
}
