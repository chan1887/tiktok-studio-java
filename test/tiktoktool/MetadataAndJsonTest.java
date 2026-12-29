package tiktoktool;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static tiktoktool.TestRunner.assertDoubleEquals;
import static tiktoktool.TestRunner.assertEquals;
import static tiktoktool.TestRunner.assertFalse;
import static tiktoktool.TestRunner.assertNotNull;
import static tiktoktool.TestRunner.assertNull;
import static tiktoktool.TestRunner.assertThrows;
import static tiktoktool.TestRunner.assertTrue;
import static tiktoktool.TestRunner.test;

/**
 * Automated tests for JsonParser, TikTokMetadataParser, and VideoMetadata.
 */
public final class MetadataAndJsonTest {

    private MetadataAndJsonTest() {
    }

    public static List<TestRunner.TestCase> tests() {
        return Arrays.asList(
                test("jsonParserNestedObjectsArraysAndLiterals", MetadataAndJsonTest::testJsonParserNestedObjectsArraysAndLiterals),
                test("jsonParserEscapesAndUnicode", MetadataAndJsonTest::testJsonParserEscapesAndUnicode),
                test("jsonParserNumbersAndOverflow", MetadataAndJsonTest::testJsonParserNumbersAndOverflow),
                test("jsonParserDepthLimit", MetadataAndJsonTest::testJsonParserDepthLimit),
                test("jsonParserMalformedInputs", MetadataAndJsonTest::testJsonParserMalformedInputs),
                test("normalizeProfileUrlValidInputs", MetadataAndJsonTest::testNormalizeProfileUrlValidInputs),
                test("normalizeProfileUrlRejectsInvalidInputs", MetadataAndJsonTest::testNormalizeProfileUrlRejectsInvalidInputs),
                test("extractHashtagsDedupUnicodeAndEmpty", MetadataAndJsonTest::testExtractHashtagsDedupUnicodeAndEmpty),
                test("parseJsonLineFullAndFallbacks", MetadataAndJsonTest::testParseJsonLineFullAndFallbacks),
                test("parseJsonLineNullCountsAndNonJson", MetadataAndJsonTest::testParseJsonLineNullCountsAndNonJson),
                test("normalizeProfileUrlSchemelessAndHardening", MetadataAndJsonTest::testNormalizeProfileUrlSchemelessAndHardening)
        );
    }

    @SuppressWarnings("unchecked")
    private static void testJsonParserNestedObjectsArraysAndLiterals() {
        String json = " { \"user\": { \"name\": \"alice\", \"tags\": [\"a\", 42, true, false, null] }, \"emptyObj\": {}, \"emptyArr\": [] } ";
        Map<String, Object> root = JsonParser.parseObject(json);
        assertEquals(3, root.size(), "Root map size");

        Map<String, Object> user = (Map<String, Object>) root.get("user");
        assertNotNull(user, "Nested user object");
        assertEquals("alice", user.get("name"), "Nested string value");

        List<Object> tags = (List<Object>) user.get("tags");
        assertEquals(5, tags.size(), "Nested array size");
        assertEquals("a", tags.get(0), "Array element 0");
        assertEquals(42L, tags.get(1), "Array integer parsed as Long");
        assertEquals(Boolean.TRUE, tags.get(2), "Array boolean true");
        assertEquals(Boolean.FALSE, tags.get(3), "Array boolean false");
        assertNull(tags.get(4), "Array null");

        assertTrue(((Map<?, ?>) root.get("emptyObj")).isEmpty(), "Empty object");
        assertTrue(((List<?>) root.get("emptyArr")).isEmpty(), "Empty array");
    }

    private static void testJsonParserEscapesAndUnicode() {
        String json = "{\"text\":\"quote:\\\" slash:\\\\ fwd:\\/ b:\\b f:\\f n:\\n r:\\r t:\\t euro:\\u20AC\"}";
        Map<String, Object> root = JsonParser.parseObject(json);
        assertEquals(
                "quote:\" slash:\\ fwd:/ b:\b f:\f n:\n r:\r t:\t euro:\u20AC",
                root.get("text"),
                "Escaped string and unicode decoding");
    }

    private static void testJsonParserNumbersAndOverflow() {
        String json = "{\"neg\":-17,\"negZero\":-0,\"zero\":0,\"sciPos\":1e5,\"sciNeg\":1.2E-3,\"maxLong\":9223372036854775807,\"overflow\":9223372036854775808,\"negOverflow\":-9223372036854775809}";
        Map<String, Object> root = JsonParser.parseObject(json);

        assertEquals(-17L, root.get("neg"), "Negative integer");
        assertEquals(0L, root.get("negZero"), "Negative zero integer");
        assertEquals(0L, root.get("zero"), "Zero integer");

        Object sciPos = root.get("sciPos");
        assertTrue(sciPos instanceof Double, "1e5 should parse as Double");
        assertDoubleEquals(100000.0, ((Number) sciPos).doubleValue(), 1e-9, "1e5 value");

        Object sciNeg = root.get("sciNeg");
        assertTrue(sciNeg instanceof Double, "1.2E-3 should parse as Double");
        assertDoubleEquals(0.0012, ((Number) sciNeg).doubleValue(), 1e-12, "1.2E-3 value");

        assertEquals(Long.MAX_VALUE, root.get("maxLong"), "Long.MAX_VALUE exact");

        Object overflow = root.get("overflow");
        assertTrue(overflow instanceof Double, "Long overflow should fall back to Double");
        assertDoubleEquals(9.223372036854776e18, ((Number) overflow).doubleValue(), 1e5, "Long overflow value");

        Object negOverflow = root.get("negOverflow");
        assertTrue(negOverflow instanceof Double, "Negative Long overflow should fall back to Double");
    }

    private static void testJsonParserDepthLimit() {
        int max = JsonParser.MAX_DEPTH;
        StringBuilder ok = new StringBuilder();
        for (int i = 0; i < max; i++) {
            ok.append('[');
        }
        for (int i = 0; i < max; i++) {
            ok.append(']');
        }
        Object parsedOk = JsonParser.parse(ok.toString());
        assertTrue(parsedOk instanceof List<?>, "Depth equal to MAX_DEPTH should succeed");

        StringBuilder tooDeep = new StringBuilder();
        for (int i = 0; i < max + 1; i++) {
            tooDeep.append('[');
        }
        for (int i = 0; i < max + 1; i++) {
            tooDeep.append(']');
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> JsonParser.parse(tooDeep.toString()),
                "Depth > MAX_DEPTH should throw IllegalArgumentException");
    }

    private static void testJsonParserMalformedInputs() {
        String[] badInputs = {
                null,
                "",
                "   ",
                "{}",
                "{\"a\":1} trailing",
                "[1, 2] extra",
                "{\"a\":01}",
                "{\"a\":1.}",
                "{\"a\":1e}",
                "{\"a\":\"unterminated}",
                "{\"a\":\"line\nbreak\"}",
                "{\"a\":\"\\u12G4\"}",
                "{unquoted:1}",
                "{\"a\":1,}",
                "[1, 2,]",
                "tru"
        };
        for (int i = 0; i < badInputs.length; i++) {
            final String input = badInputs[i];
            if ("{}".equals(input)) {
                // parseObject fails on non-object root instead
                assertThrows(
                        IllegalArgumentException.class,
                        () -> JsonParser.parseObject("[1, 2]"),
                        "parseObject must reject non-object root");
            } else {
                assertThrows(
                        IllegalArgumentException.class,
                        () -> JsonParser.parse(input),
                        "Malformed JSON should be rejected: " + input);
            }
        }
    }

    private static void testNormalizeProfileUrlValidInputs() {
        assertEquals("https://www.tiktok.com/@user", TikTokMetadataParser.normalizeProfileUrl("@user"), "@user handle");
        assertEquals("https://www.tiktok.com/@user", TikTokMetadataParser.normalizeProfileUrl("user"), "bare user handle");
        assertEquals("https://www.tiktok.com/@user", TikTokMetadataParser.normalizeProfileUrl("  @@user  "), "trimmed @@user handle");
        assertEquals("https://www.tiktok.com/@user", TikTokMetadataParser.normalizeProfileUrl("https://www.tiktok.com/@user"), "full profile URL");
        assertEquals("http://tiktok.com/@user", TikTokMetadataParser.normalizeProfileUrl("http://tiktok.com/@user"), "http apex tiktok.com URL");
        assertEquals(
                "https://www.tiktok.com/@user/video/123",
                TikTokMetadataParser.normalizeProfileUrl("https://www.tiktok.com/@user/video/123"),
                "single video URL");
        assertEquals("https://www.tiktok.com/@valid_user.123", TikTokMetadataParser.normalizeProfileUrl("@valid_user.123"), "@valid_user.123 handle");
        assertEquals(
                "http://www.tiktok.com/@user/video/123?is_from_webapp=1",
                TikTokMetadataParser.normalizeProfileUrl("http://www.tiktok.com/@user/video/123?is_from_webapp=1"),
                "video URL with query parameters");
        assertEquals(
                "https://vm.tiktok.com/xyz",
                TikTokMetadataParser.normalizeProfileUrl("https://vm.tiktok.com/xyz"),
                "short vm.tiktok.com URL");
    }

    private static void testNormalizeProfileUrlRejectsInvalidInputs() {
        String[] invalid = {
                null,
                "",
                "   ",
                "@",
                "@@",
                "user name",
                "user/extra",
                "user?foo=1",
                "user#frag",
                "https://not-tiktok.com/@user",
                "https://example.com/@user",
                "https://tiktok.com.evil.com/@user",
                "https://user@www.tiktok.com/@user",
                "https://user:pass@www.tiktok.com/@user",
                "https://tiktok.com:abc/@user",
                "https:///missing-host"
        };
        for (String input : invalid) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> TikTokMetadataParser.normalizeProfileUrl(input),
                    "Invalid TikTok input should be rejected: " + input);
        }
    }

    private static void testExtractHashtagsDedupUnicodeAndEmpty() {
        assertEquals(Collections.emptyList(), TikTokMetadataParser.extractHashtags(null), "null text hashtags");
        assertEquals(Collections.emptyList(), TikTokMetadataParser.extractHashtags(""), "empty text hashtags");
        assertEquals(Collections.emptyList(), TikTokMetadataParser.extractHashtags("no hashtags here #"), "bare # ignored");

        List<String> tags = TikTokMetadataParser.extractHashtags(
                "Check #fyp #café #java_11 #fyp #日本語2026 and #café!");
        assertEquals(
                Arrays.asList("#fyp", "#café", "#java_11", "#日本語2026"),
                tags,
                "Hashtags deduplicated in order with Unicode letters/digits");
    }

    private static void testParseJsonLineFullAndFallbacks() {
        String fullLine = "{\"id\":\"731001\",\"title\":\"Morning Routine #fyp\",\"description\":\"Coffee time #morning #fyp\",\"like_count\":12500,\"repost_count\":340,\"view_count\":987654,\"webpage_url\":\"https://www.tiktok.com/@alice/video/731001\",\"uploader\":\"alice\",\"duration\":14.6}";
        Optional<VideoMetadata> fullOpt = TikTokMetadataParser.parseJsonLine(fullLine, 1);
        assertTrue(fullOpt.isPresent(), "Full NDJSON line should parse");

        VideoMetadata full = fullOpt.get();
        assertEquals(1, full.getIndex(), "index");
        assertEquals("731001", full.getId(), "id");
        assertEquals("Morning Routine #fyp", full.getTitle(), "title");
        assertEquals("Coffee time #morning #fyp", full.getDescription(), "description");
        assertEquals(Arrays.asList("#fyp", "#morning"), full.getHashtags(), "hashtags");
        assertEquals("#fyp #morning", full.getHashtagsDisplay(), "hashtags display");
        assertEquals(12500L, full.getLikes(), "likes");
        assertEquals(340L, full.getShares(), "shares from repost_count");
        assertEquals(987654L, full.getViews(), "views");
        assertEquals("https://www.tiktok.com/@alice/video/731001", full.getUrl(), "url");
        assertEquals("alice", full.getUploader(), "uploader");
        assertEquals(Integer.valueOf(15), full.getDurationSeconds(), "rounded durationSeconds");
        assertEquals("12,500", VideoMetadata.formatCount(full.getLikes()), "formatted count");

        // Fallback checks: description -> title, share_count -> shares, url -> webpage_url fallback, uploader_id
        String fallbackLine = "{\"id\":\"42\",\"title\":\"Fallback Title #tag1\",\"description\":\"  \",\"share_count\":88,\"url\":\"https://www.tiktok.com/@bob/video/42\",\"uploader_id\":\"bob\"}";
        VideoMetadata fb = TikTokMetadataParser.parseJsonLine(fallbackLine, 2).orElseThrow(AssertionError::new);
        assertEquals("Fallback Title #tag1", fb.getDescription(), "description falls back to title");
        assertEquals(88L, fb.getShares(), "shares falls back to share_count");
        assertEquals("https://www.tiktok.com/@bob/video/42", fb.getUrl(), "url fallback");
        assertEquals("bob", fb.getUploader(), "uploader fallback");
        assertEquals(Collections.singletonList("#tag1"), fb.getHashtags(), "hashtags from title fallback");
    }

    private static void testParseJsonLineNullCountsAndNonJson() {
        assertFalse(TikTokMetadataParser.parseJsonLine(null, 1).isPresent(), "null line -> empty");
        assertFalse(TikTokMetadataParser.parseJsonLine("   ", 1).isPresent(), "blank line -> empty");
        assertFalse(TikTokMetadataParser.parseJsonLine("[download] 10% of 5MiB", 1).isPresent(), "non-JSON line -> empty");

        String nullCountsLine = "{\"id\":\"99\",\"title\":\"No Stats\",\"like_count\":null,\"repost_count\":null,\"view_count\":null,\"duration\":0}";
        VideoMetadata meta = TikTokMetadataParser.parseJsonLine(nullCountsLine, 3).orElseThrow(AssertionError::new);
        assertNull(meta.getLikes(), "null likes");
        assertNull(meta.getShares(), "null shares");
        assertNull(meta.getViews(), "null views");
        assertNull(meta.getDurationSeconds(), "0 duration -> null");
        assertEquals("-", VideoMetadata.formatCount(meta.getLikes()), "null formatted count");
        assertEquals("-", VideoMetadata.formatCount(-5L), "negative formatted count");
    }

    private static void testNormalizeProfileUrlSchemelessAndHardening() {
        assertEquals(
                "https://www.tiktok.com/@creator",
                TikTokMetadataParser.normalizeProfileUrl("www.tiktok.com/@creator"),
                "Schemeless www.tiktok.com URL normalized to https");
        assertEquals(
                "https://tiktok.com/@creator/video/999",
                TikTokMetadataParser.normalizeProfileUrl("tiktok.com/@creator/video/999"),
                "Schemeless apex tiktok.com URL normalized to https");
        assertEquals(
                "https://vm.tiktok.com/ZM8xyz",
                TikTokMetadataParser.normalizeProfileUrl("vm.tiktok.com/ZM8xyz"),
                "Schemeless vm.tiktok.com URL normalized to https");

        String[] rejected = {
                "tiktok.com.evil.com/@user",
                "user@www.tiktok.com/@user",
                "javascript:alert(1)",
                "user@evil.com",
                "user:pass"
        };
        for (String bad : rejected) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> TikTokMetadataParser.normalizeProfileUrl(bad),
                    "Should reject unsafe/invalid input: " + bad);
        }

        // original_url fallback preferred over expiring cdn url, and sub-second duration rounds to 1s
        String line = "{\"id\":\"55\",\"title\":\"Short\",\"original_url\":\"https://www.tiktok.com/@u/video/55\",\"url\":\"https://cdn.example/tmp.mp4\",\"duration\":0.4}";
        VideoMetadata meta = TikTokMetadataParser.parseJsonLine(line, 1).orElseThrow(AssertionError::new);
        assertEquals("https://www.tiktok.com/@u/video/55", meta.getUrl(), "original_url preferred over raw url");
        assertEquals(Integer.valueOf(1), meta.getDurationSeconds(), "Sub-second positive duration rounds up to 1s");
    }
}
