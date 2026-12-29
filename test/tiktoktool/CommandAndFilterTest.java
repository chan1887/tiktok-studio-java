package tiktoktool;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;

import static tiktoktool.TestRunner.assertDoubleEquals;
import static tiktoktool.TestRunner.assertEquals;
import static tiktoktool.TestRunner.assertFalse;
import static tiktoktool.TestRunner.assertThrows;
import static tiktoktool.TestRunner.assertTrue;
import static tiktoktool.TestRunner.test;

/**
 * Automated tests for CommandBuilder, CropRatio, VisualEditSettings, and ProgressParser.
 */
public final class CommandAndFilterTest {

    private CommandAndFilterTest() {
    }

    public static List<TestRunner.TestCase> tests() {
        return Arrays.asList(
                test("buildFetchAndDownloadCommands", CommandAndFilterTest::testBuildFetchAndDownloadCommands),
                test("visualEditSettingsDefaultsAndValidation", CommandAndFilterTest::testVisualEditSettingsDefaultsAndValidation),
                test("buildFilterChainAllCropsAndAdjustmentsUnderNonUsLocales", CommandAndFilterTest::testBuildFilterChainAllCropsAndAdjustmentsUnderNonUsLocales),
                test("buildFfmpegCommandWithAndWithoutFilters", CommandAndFilterTest::testBuildFfmpegCommandWithAndWithoutFilters),
                test("sanitizeFilenameRulesAndSurrogateSafety", CommandAndFilterTest::testSanitizeFilenameRulesAndSurrogateSafety),
                test("progressParserYtDlpAndFfmpeg", CommandAndFilterTest::testProgressParserYtDlpAndFfmpeg)
        );
    }

    private static void testBuildFetchAndDownloadCommands() {
        List<String> fetchCmd = CommandBuilder.buildFetchCommand("https://www.tiktok.com/@creator", 25);
        assertEquals(
                Arrays.asList("yt-dlp", "--dump-json", "--no-download", "--playlist-end", "25", "https://www.tiktok.com/@creator"),
                fetchCmd,
                "buildFetchCommand exact args");

        assertThrows(IllegalArgumentException.class, () -> CommandBuilder.buildFetchCommand(" ", 10), "blank profileUrl");
        assertThrows(IllegalArgumentException.class, () -> CommandBuilder.buildFetchCommand("https://www.tiktok.com/@a", -1), "maxVideos < 0");
        assertThrows(IllegalArgumentException.class, () -> CommandBuilder.buildFetchCommand("https://www.tiktok.com/@a", 1001), "maxVideos > 1000");

        Path saveDir = Paths.get("downloads");
        String tempTemplate = ".tiktok_tmp_1_12345.%(ext)s";
        List<String> dlCmd = CommandBuilder.buildDownloadCommand(
                "https://www.tiktok.com/@creator/video/99",
                saveDir,
                tempTemplate);
        assertEquals(
                Arrays.asList(
                        "yt-dlp",
                        "--progress",
                        "--newline",
                        "-f",
                        "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/b",
                        "--merge-output-format",
                        "mp4",
                        "-P",
                        saveDir.toString(),
                        "-o",
                        tempTemplate,
                        "https://www.tiktok.com/@creator/video/99"),
                dlCmd,
                "buildDownloadCommand exact args");

        assertThrows(IllegalArgumentException.class, () -> CommandBuilder.buildDownloadCommand("", saveDir, "a.mp4"), "blank videoUrl");
        assertThrows(IllegalArgumentException.class, () -> CommandBuilder.buildDownloadCommand("https://www.tiktok.com/@a/video/1", null, "a.mp4"), "null saveDir");
        assertThrows(IllegalArgumentException.class, () -> CommandBuilder.buildDownloadCommand("https://www.tiktok.com/@a/video/1", saveDir, " "), "blank template");
    }

    private static void testVisualEditSettingsDefaultsAndValidation() {
        VisualEditSettings defaults = VisualEditSettings.defaults();
        assertTrue(defaults.isEnabled(), "defaults enabled=true");
        assertEquals(CropRatio.RATIO_4_5, defaults.getCropRatio(), "defaults cropRatio=RATIO_4_5");
        assertDoubleEquals(1.10, defaults.getSaturation(), 1e-9, "defaults saturation=1.10");
        assertDoubleEquals(0.03, defaults.getBrightness(), 1e-9, "defaults brightness=0.03");
        assertDoubleEquals(1.08, defaults.getContrast(), 1e-9, "defaults contrast=1.08");
        assertDoubleEquals(0.50, defaults.getSharpness(), 1e-9, "defaults sharpness=0.50");
        assertEquals(0, defaults.getFilmGrain(), "defaults filmGrain=0");
        assertTrue(defaults.isDenoiseBeforeSharpen(), "defaults denoiseBeforeSharpen=true");
        assertTrue(defaults.isUpscale1080p(), "defaults upscale1080p=true");
        assertTrue(defaults.hasActiveFilters(), "crisp defaults count as active filters");

        assertThrows(IllegalArgumentException.class,
                () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 0.0, 0.49, 0.0, 0, false, false),
                "contrast < 0.5");
        assertThrows(IllegalArgumentException.class,
                () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 0.0, 2.01, 0.0, 0, false, false),
                "contrast > 2.0");

        VisualEditSettings neutralOriginal = new VisualEditSettings(true, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0);
        assertFalse(neutralOriginal.hasActiveFilters(), "ORIGINAL + neutral settings has no active filters");

        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, null, 1.0, 0.0, 0.0, 0), "null cropRatio");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, -0.01, 0.0, 0.0, 0), "saturation < 0");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 3.01, 0.0, 0.0, 0), "saturation > 3");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, Double.NaN, 0.0, 0.0, 0), "saturation NaN");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, -1.01, 0.0, 0), "brightness < -1");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 1.01, 0.0, 0), "brightness > 1");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, Double.POSITIVE_INFINITY, 0.0, 0), "brightness Infinity");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 0.0, -0.1, 0), "sharpness < 0");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 0.0, 2.01, 0), "sharpness > 2");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 0.0, Double.NaN, 0), "sharpness NaN");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 0.0, 0.0, -1), "filmGrain < 0");
        assertThrows(IllegalArgumentException.class, () -> new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 0.0, 0.0, 51), "filmGrain > 50");
    }

    private static void testBuildFilterChainAllCropsAndAdjustmentsUnderNonUsLocales() {
        VisualEditSettings neutralOriginal = new VisualEditSettings(true, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0);
        assertEquals("", CommandBuilder.buildFilterChain(neutralOriginal), "ORIGINAL + neutral -> empty filter chain");

        assertEquals(
                "crop=trunc(min(iw\\,ih/5)/2)*2:trunc(min(ih\\,iw*5)/2)*2",
                CommandBuilder.buildFilterChain(new VisualEditSettings(true, CropRatio.RATIO_1_5, 1.0, 0.0, 0.0, 0)),
                "1:5 crop expression");
        assertEquals(
                "crop=trunc(min(iw\\,ih*9/16)/2)*2:trunc(min(ih\\,iw*16/9)/2)*2",
                CommandBuilder.buildFilterChain(new VisualEditSettings(true, CropRatio.RATIO_9_16, 1.0, 0.0, 0.0, 0)),
                "9:16 crop expression");
        assertEquals(
                "crop=trunc(min(iw\\,ih*16/9)/2)*2:trunc(min(ih\\,iw*9/16)/2)*2",
                CommandBuilder.buildFilterChain(new VisualEditSettings(true, CropRatio.RATIO_16_9, 1.0, 0.0, 0.0, 0)),
                "16:9 crop expression");
        assertEquals(
                "crop=trunc(min(iw\\,ih)/2)*2:trunc(min(iw\\,ih)/2)*2",
                CommandBuilder.buildFilterChain(new VisualEditSettings(true, CropRatio.RATIO_1_1, 1.0, 0.0, 0.0, 0)),
                "1:1 crop expression");
        assertEquals(
                "crop=trunc(min(iw\\,ih*4/5)/2)*2:trunc(min(ih\\,iw*5/4)/2)*2",
                CommandBuilder.buildFilterChain(new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.0, 0.0, 0.0, 0)),
                "4:5 crop expression");

        VisualEditSettings combined = new VisualEditSettings(true, CropRatio.RATIO_4_5, 1.35, -0.15, 0.80, 12);
        String expectedCombined =
                "crop=trunc(min(iw\\,ih*4/5)/2)*2:trunc(min(ih\\,iw*5/4)/2)*2,"
                        + "eq=saturation=1.35:brightness=-0.15,"
                        + "unsharp=5:5:0.80:5:5:0.0,"
                        + "noise=alls=12:allf=t+u";

        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals(expectedCombined, CommandBuilder.buildFilterChain(combined), "Filter chain under Locale.GERMANY");

            Locale.setDefault(Locale.FRANCE);
            assertEquals(expectedCombined, CommandBuilder.buildFilterChain(combined), "Filter chain under Locale.FRANCE");
        } finally {
            Locale.setDefault(previous);
        }

        // Individual adjustments
        assertEquals(
                "eq=saturation=1.50:brightness=0.00",
                CommandBuilder.buildFilterChain(new VisualEditSettings(true, CropRatio.ORIGINAL, 1.5, 0.0, 0.0, 0)),
                "Saturation only");
        assertEquals(
                "eq=saturation=1.00:brightness=0.25",
                CommandBuilder.buildFilterChain(new VisualEditSettings(true, CropRatio.ORIGINAL, 1.0, 0.25, 0.0, 0)),
                "Brightness only");
        assertEquals(
                "unsharp=5:5:1.25:5:5:0.0",
                CommandBuilder.buildFilterChain(new VisualEditSettings(true, CropRatio.ORIGINAL, 1.0, 0.0, 1.25, 0)),
                "Sharpness only");
        assertEquals(
                "noise=alls=20:allf=t+u",
                CommandBuilder.buildFilterChain(new VisualEditSettings(true, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 20)),
                "Film grain only");

        // Crisp default preset filter chain
        assertEquals(
                "crop=trunc(min(iw\\,ih*4/5)/2)*2:trunc(min(ih\\,iw*5/4)/2)*2,"
                        + "scale=1080:-2:flags=lanczos,"
                        + "hqdn3d=1.5:1.5:6:6,"
                        + "eq=contrast=1.08:saturation=1.10:brightness=0.03,"
                        + "unsharp=5:5:0.50:5:5:0.0",
                CommandBuilder.buildFilterChain(VisualEditSettings.defaults()),
                "Crisp default filter chain");

        // 1:5 upscale uses height cap to avoid extreme dimensions
        VisualEditSettings ultraNarrowUpscale = new VisualEditSettings(
                true, CropRatio.RATIO_1_5, 1.0, 0.0, 1.0, 0.0, 0, false, true);
        assertEquals(
                "crop=trunc(min(iw\\,ih/5)/2)*2:trunc(min(ih\\,iw*5)/2)*2,scale=-2:1920:flags=lanczos",
                CommandBuilder.buildFilterChain(ultraNarrowUpscale),
                "1:5 upscale caps height to 1920");
    }

    private static void testBuildFfmpegCommandWithAndWithoutFilters() {
        Path inFile = Paths.get("in.webm");
        Path outFile = Paths.get("out.mp4");

        VisualEditSettings noFilters = new VisualEditSettings(true, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0);
        List<String> cmdWithoutVf = CommandBuilder.buildFfmpegCommand(inFile, outFile, noFilters);
        assertFalse(cmdWithoutVf.contains("-vf"), "Omit -vf when filter chain is empty");
        assertEquals(
                Arrays.asList(
                        "ffmpeg", "-y", "-i", inFile.toString(), "-t", "60",
                        "-c:v", "libx264", "-preset", "medium", "-crf", "18", "-pix_fmt", "yuv420p",
                        "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", "-progress", "pipe:1",
                        outFile.toString()),
                cmdWithoutVf,
                "FFmpeg command without -vf");

        VisualEditSettings withFilters = new VisualEditSettings(true, CropRatio.RATIO_1_1, 1.20, 0.05, 0.50, 8);
        List<String> cmdWithVf = CommandBuilder.buildFfmpegCommand(inFile, outFile, withFilters);
        int vfIndex = cmdWithVf.indexOf("-vf");
        assertTrue(vfIndex > 0, "Includes -vf when filters active");
        assertEquals(CommandBuilder.buildFilterChain(withFilters), cmdWithVf.get(vfIndex + 1), "-vf argument matches filter chain");
        assertTrue(cmdWithVf.contains("libx264"), "Contains libx264");
        assertTrue(cmdWithVf.contains("aac") && cmdWithVf.contains("192k"), "Contains -c:a aac -b:a 192k");
        assertTrue(cmdWithVf.contains("-progress") && cmdWithVf.contains("pipe:1"), "Contains -progress pipe:1");
        assertEquals(outFile.toString(), cmdWithVf.get(cmdWithVf.size() - 1), "Output file is last arg");

        Path voFile = Paths.get("vo.wav");
        List<String> cmdSinglePassVo = CommandBuilder.buildFfmpegCommand(inFile, outFile, VisualEditSettings.defaults(), voFile);
        assertTrue(cmdSinglePassVo.contains(voFile.toString()), "Single-pass FFmpeg includes voiceover input");
        assertTrue(cmdSinglePassVo.contains("-vf"), "Single-pass FFmpeg includes visual filters");
        assertTrue(cmdSinglePassVo.contains("-af") && cmdSinglePassVo.contains("apad") && cmdSinglePassVo.contains("-shortest"),
                "Single-pass FFmpeg includes apad + shortest for full duration");
        assertTrue(cmdSinglePassVo.contains("-map") && cmdSinglePassVo.contains("0:v:0") && cmdSinglePassVo.contains("1:a:0"),
                "Single-pass FFmpeg maps video 0 and voiceover 1");

        VisualEditSettings editsOff = new VisualEditSettings(false, CropRatio.ORIGINAL, 1.0, 0.0, 0.0, 0);
        List<String> cmdVoOnly = CommandBuilder.buildFfmpegCommand(inFile, outFile, editsOff, voFile);
        assertFalse(cmdVoOnly.contains("-vf"), "Voiceover-only FFmpeg omits -vf");
        assertTrue(cmdVoOnly.contains("-c:v") && cmdVoOnly.contains("copy"), "Voiceover-only FFmpeg copies video stream");

        VisualEditSettings originalWithSat = new VisualEditSettings(true, CropRatio.ORIGINAL, 1.35, 0.0, 0.0, 0);
        assertEquals(
                "eq=saturation=1.35:brightness=0.00",
                CommandBuilder.buildFilterChain(originalWithSat),
                "buildFilterChain remains unchanged for ORIGINAL + saturation=1.35");
        List<String> cmdOriginalWithSat = CommandBuilder.buildFfmpegCommand(inFile, outFile, originalWithSat);
        int origVfIndex = cmdOriginalWithSat.indexOf("-vf");
        assertTrue(origVfIndex > 0, "Includes -vf when ORIGINAL paired with active visual filter");
        assertEquals(
                "crop=trunc(iw/2)*2:trunc(ih/2)*2,eq=saturation=1.35:brightness=0.00",
                cmdOriginalWithSat.get(origVfIndex + 1),
                "ORIGINAL + active visual filter prepends even-dimension crop guard in FFmpeg command");
    }

    private static void testSanitizeFilenameRulesAndSurrogateSafety() {
        assertEquals(
                "Hello World [abc123]",
                CommandBuilder.sanitizeFilename("Hello: World?*\"<>|/\\\t  ", "abc:123"),
                "Illegal Windows chars stripped and whitespace collapsed");

        assertEquals(
                "Trailing Dots",
                CommandBuilder.sanitizeFilename("Trailing Dots...   ", ""),
                "Trailing dots and spaces stripped");

        assertEquals(
                "tiktok_video",
                CommandBuilder.sanitizeFilename("///:::***", ""),
                "Empty sanitized title falls back to tiktok_video");

        // Windows reserved device names guarded when id is empty, allowed inside brackets when id is present
        assertEquals("_CON", CommandBuilder.sanitizeFilename("CON", ""), "CON reserved when id empty");
        assertEquals("_CON.txt", CommandBuilder.sanitizeFilename("CON.txt", ""), "CON.txt reserved when id empty");
        assertEquals("_aux", CommandBuilder.sanitizeFilename("aux", null), "aux reserved when id null");
        assertEquals("_nul", CommandBuilder.sanitizeFilename("nul", null), "nul reserved when id null");
        assertEquals("_COM1", CommandBuilder.sanitizeFilename("COM1", " "), "COM1 reserved when id blank");
        assertEquals("CON [99]", CommandBuilder.sanitizeFilename("CON", "99"), "CON with id does not need prefix");

        // Surrogate-pair safe truncation at <= 80 code points:
        // 79 'a' chars + 2 supplementary emoji code points (each 2 UTF-16 chars)
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 79; i++) {
            sb.append('a');
        }
        String emoji = "\uD83D\uDE00"; // U+1F600
        sb.append(emoji).append(emoji).append("extra");

        String truncated = CommandBuilder.sanitizeFilename(sb.toString(), "");
        assertEquals(80, truncated.codePointCount(0, truncated.length()), "Truncated to <= 80 code points");
        assertTrue(truncated.endsWith(emoji), "Truncated cleanly after whole surrogate pair");
        assertFalse(Character.isHighSurrogate(truncated.charAt(truncated.length() - 1)), "Must not end with dangling high surrogate");
    }

    private static void testProgressParserYtDlpAndFfmpeg() {
        ProgressParser.YtDlpProgress full = ProgressParser.parseYtDlpProgress(
                "[download]  42.3% of ~  12.34MiB at  2.45MiB/s ETA 00:03").orElseThrow(AssertionError::new);
        assertDoubleEquals(42.3, full.getPercent(), 1e-6, "yt-dlp percent");
        assertEquals("2.45MiB/s \u2022 ETA 00:03", full.getDetail(), "yt-dlp speed + ETA");

        ProgressParser.YtDlpProgress speedOnly = ProgressParser.parseYtDlpProgress(
                "[download] 100.0% of 4.50MiB at 1.20MiB/s").orElseThrow(AssertionError::new);
        assertDoubleEquals(100.0, speedOnly.getPercent(), 1e-6, "yt-dlp 100%");
        assertEquals("1.20MiB/s", speedOnly.getDetail(), "yt-dlp speed only");

        ProgressParser.YtDlpProgress clamped = ProgressParser.parseYtDlpProgress(
                "[download] 125.5%").orElseThrow(AssertionError::new);
        assertDoubleEquals(100.0, clamped.getPercent(), 1e-6, "yt-dlp percent clamped to 100");

        ProgressParser.YtDlpProgress zeroUnknown = ProgressParser.parseYtDlpProgress(
                "[download]   0.0% of ~  12.34MiB at  Unknown B/s ETA Unknown").orElseThrow(AssertionError::new);
        assertDoubleEquals(0.0, zeroUnknown.getPercent(), 1e-6, "yt-dlp 0.0%");

        assertFalse(ProgressParser.parseYtDlpProgress("[info] Writing video metadata").isPresent(), "Non-progress yt-dlp line ignored");

        // FFmpeg out_time_us (microseconds), ignoring out_time_ms, N/A, and negative values
        OptionalDouble us = ProgressParser.parseFfmpegElapsedSeconds("out_time_us=12500000");
        assertTrue(us.isPresent(), "out_time_us present");
        assertDoubleEquals(12.5, us.getAsDouble(), 1e-6, "out_time_us -> seconds");

        assertFalse(ProgressParser.parseFfmpegElapsedSeconds("out_time_ms=12500000").isPresent(), "out_time_ms ignored");
        assertFalse(ProgressParser.parseFfmpegElapsedSeconds("out_time_us=N/A").isPresent(), "out_time_us=N/A ignored");
        assertFalse(ProgressParser.parseFfmpegElapsedSeconds("out_time_us=-500000").isPresent(), "negative out_time_us ignored");

        OptionalDouble outTime = ProgressParser.parseFfmpegElapsedSeconds("out_time=00:01:05.500000");
        assertTrue(outTime.isPresent(), "out_time HH:MM:SS.sss present");
        assertDoubleEquals(65.5, outTime.getAsDouble(), 1e-6, "out_time -> seconds");

        OptionalDouble stderrTime = ProgressParser.parseFfmpegElapsedSeconds("frame=  120 fps=30 q=28.0 size= 1024kB time=00:00:10.25 bitrate= 819.2kbits/s");
        assertTrue(stderrTime.isPresent(), "stderr time= present");
        assertDoubleEquals(10.25, stderrTime.getAsDouble(), 1e-6, "stderr time= -> seconds");

        // computeFfmpegPercent
        assertDoubleEquals(-1.0, ProgressParser.computeFfmpegPercent(5.0, null), 1e-9, "null duration -> -1.0");
        assertDoubleEquals(-1.0, ProgressParser.computeFfmpegPercent(5.0, 0), 1e-9, "zero duration -> -1.0");
        assertDoubleEquals(0.0, ProgressParser.computeFfmpegPercent(-2.0, 20), 1e-9, "negative elapsed clamped to 0");
        assertDoubleEquals(50.0, ProgressParser.computeFfmpegPercent(10.0, 20), 1e-9, "known duration percent");
        assertDoubleEquals(100.0, ProgressParser.computeFfmpegPercent(25.0, 20), 1e-9, "elapsed > duration clamped to 100");
    }
}
