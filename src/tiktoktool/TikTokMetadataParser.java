package tiktoktool;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Normalizes TikTok usernames/URLs, extracts hashtags, and parses yt-dlp NDJSON metadata lines.
 */
public final class TikTokMetadataParser {

    private static final Pattern HASHTAG_PATTERN = Pattern.compile("#[\\p{L}\\p{N}_]+");

    private TikTokMetadataParser() {
    }

    public static String normalizeProfileUrl(String rawInput) {
        if (rawInput == null) {
            throw new IllegalArgumentException("Please enter a TikTok username or URL.");
        }
        String trimmed = rawInput.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Please enter a TikTok username or URL.");
        }

        String lower = trimmed.toLowerCase(Locale.ROOT);
        boolean hasHttpScheme = lower.startsWith("http://") || lower.startsWith("https://");
        if (hasHttpScheme || looksLikeSchemelessTikTokUrl(lower)) {
            String candidate = hasHttpScheme ? trimmed : ("https://" + trimmed);
            final URI uri;
            try {
                uri = URI.create(candidate);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Malformed TikTok URL: " + trimmed, ex);
            }
            String scheme = uri.getScheme();
            if (scheme == null) {
                throw new IllegalArgumentException("Malformed TikTok URL: " + trimmed);
            }
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            if (!lowerScheme.equals("http") && !lowerScheme.equals("https")) {
                throw new IllegalArgumentException("URL scheme must be http or https.");
            }
            if (uri.getUserInfo() != null) {
                throw new IllegalArgumentException("TikTok URL must not contain userinfo.");
            }
            String host = uri.getHost();
            if (host == null) {
                throw new IllegalArgumentException("TikTok URL is missing a valid host.");
            }
            String lowerHost = host.toLowerCase(Locale.ROOT);
            if (!lowerHost.equals("tiktok.com") && !lowerHost.endsWith(".tiktok.com")) {
                throw new IllegalArgumentException("URL host must be tiktok.com or a subdomain of tiktok.com: " + host);
            }
            return candidate;
        }

        String handle = trimmed;
        while (handle.startsWith("@")) {
            handle = handle.substring(1);
        }
        if (handle.isEmpty() || containsInvalidHandleChars(handle)) {
            throw new IllegalArgumentException(
                    "Invalid TikTok username. Enter a handle like @tiktok or a tiktok.com URL.");
        }
        return "https://www.tiktok.com/@" + handle;
    }

    private static boolean looksLikeSchemelessTikTokUrl(String lower) {
        int slash = lower.indexOf('/');
        if (slash <= 0) {
            return false;
        }
        String hostPart = lower.substring(0, slash);
        return hostPart.equals("tiktok.com") || hostPart.endsWith(".tiktok.com");
    }

    private static boolean containsInvalidHandleChars(String handle) {
        for (int i = 0; i < handle.length(); i++) {
            char c = handle.charAt(i);
            if (Character.isWhitespace(c)
                    || c == '/' || c == '\\' || c == '?' || c == '#' || c == '&' || c == ':' || c == '@') {
                return true;
            }
        }
        return false;
    }

    public static List<String> extractHashtags(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        Matcher matcher = HASHTAG_PATTERN.matcher(text);
        Set<String> tags = new LinkedHashSet<>();
        while (matcher.find()) {
            tags.add(matcher.group());
        }
        if (tags.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<>(tags));
    }

    public static Optional<VideoMetadata> parseJsonLine(String line, int index) {
        if (line == null) {
            return Optional.empty();
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty() || !trimmed.startsWith("{")) {
            return Optional.empty();
        }

        Map<String, Object> obj = JsonParser.parseObject(trimmed);
        String id = getString(obj, "id");
        String title = getString(obj, "title");
        String description = getString(obj, "description");
        if (description.isEmpty()) {
            description = title;
        }

        List<String> hashtags = extractHashtags(title + " " + description);

        Long likes = getLong(obj, "like_count");
        Long shares = getLong(obj, "repost_count");
        if (shares == null) {
            shares = getLong(obj, "share_count");
        }
        Long views = getLong(obj, "view_count");

        String url = getString(obj, "webpage_url");
        if (url.isEmpty()) {
            url = getString(obj, "original_url");
        }
        if (url.isEmpty()) {
            url = getString(obj, "url");
        }

        String uploader = getString(obj, "uploader");
        if (uploader.isEmpty()) {
            uploader = getString(obj, "channel");
        }
        if (uploader.isEmpty()) {
            uploader = getString(obj, "uploader_id");
        }

        Integer durationSeconds = getDurationSeconds(obj.get("duration"));

        return Optional.of(new VideoMetadata(
                index,
                id,
                title,
                description,
                hashtags,
                likes,
                shares,
                views,
                url,
                uploader,
                durationSeconds
        ));
    }

    private static String getString(Map<String, Object> obj, String key) {
        Object val = obj.get(key);
        if (val == null) {
            return "";
        }
        if (val instanceof String) {
            return ((String) val).trim();
        }
        return String.valueOf(val).trim();
    }

    private static Long getLong(Map<String, Object> obj, String key) {
        Object val = obj.get(key);
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return null;
    }

    private static Integer getDurationSeconds(Object val) {
        if (!(val instanceof Number)) {
            return null;
        }
        double seconds = ((Number) val).doubleValue();
        if (!Double.isFinite(seconds) || seconds <= 0.0) {
            return null;
        }
        long rounded = Math.round(seconds);
        if (rounded <= 0L) {
            return 1;
        }
        if (rounded > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) rounded;
    }
}
