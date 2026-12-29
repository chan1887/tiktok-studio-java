import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

/**
 * Downloads a TikTok video using yt-dlp and applies visual edits using FFmpeg:
 * - Crop (default 1:5 aspect ratio; adjust CROP_FILTER as needed, e.g. 9:16 or 4:5)
 * - More color (saturation)
 * - Sharpening (unsharp)
 * - Texture (subtle film grain / noise)
 * - Lighting (brightness, contrast, gamma, vignette)
 *
 * Requirements: yt-dlp and ffmpeg installed and available in system PATH.
 */
public class TikTokVideoTool {

    private static final String DOWNLOAD_DIR = "./downloads";

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("Usage: java TikTokVideoTool <tiktok-url> [output-file.mp4]");
            return;
        }

        String tiktokUrl = args[0];
        String outputFile = (args.length >= 2) ? args[1] : "edited_output.mp4";

        try {
            Files.createDirectories(Paths.get(DOWNLOAD_DIR));

            System.out.println("1. Downloading video with yt-dlp...");
            Path rawVideo = downloadTikTok(tiktokUrl, DOWNLOAD_DIR);
            System.out.println("Downloaded: " + rawVideo);

            System.out.println("2. Applying visual edits with FFmpeg...");
            Path editedVideo = Paths.get(DOWNLOAD_DIR, outputFile);
            applyVisualEdits(rawVideo, editedVideo);
            System.out.println("Done! Saved edited video to: " + editedVideo.toAbsolutePath());

        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
        }
    }

    private static Path downloadTikTok(String url, String outputDir) throws IOException, InterruptedException {
        Path rawPath = Paths.get(outputDir, "raw_input.mp4");
        Files.deleteIfExists(rawPath);

        List<String> command = Arrays.asList(
                "yt-dlp",
                "-f", "mp4",
                "-o", rawPath.toString(),
                url
        );

        runCommand(command);
        return rawPath;
    }

    private static void applyVisualEdits(Path input, Path output) throws IOException, InterruptedException {
        // Video filter chain:
        // 1. crop: crops centered to 1:5 aspect ratio (width = height / 5).
        //    Note: for standard TikTok vertical video use crop=ih*9/16:ih (or 4:5 -> crop=ih*4/5:ih).
        // 2. eq: boost color (saturation), brightness/lighting, contrast, and gamma
        // 3. unsharp: add sharpness / edge clarity
        // 4. noise: add subtle film-grain texture
        // 5. vignette: add soft lighting falloff around edges
        String videoFilters = String.join(",",
                "crop=min(iw\\,ih/5):min(ih\\,iw*5)",
                "eq=saturation=1.35:contrast=1.10:brightness=0.04:gamma=1.08",
                "unsharp=5:5:0.8:5:5:0.0",
                "noise=alls=8:allf=t+u",
                "vignette=PI/5"
        );

        List<String> command = Arrays.asList(
                "ffmpeg",
                "-y",
                "-i", input.toString(),
                "-vf", videoFilters,
                "-c:v", "libx264",
                "-preset", "medium",
                "-crf", "20",
                "-c:a", "aac",
                "-b:a", "192k",
                output.toString()
        );

        runCommand(command);
    }

    private static void runCommand(List<String> command) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process process = pb.start();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                System.out.println(line);
            }
        }

        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new IOException("Command failed with exit code " + exitCode + ": " + String.join(" ", command));
        }
    }
}
