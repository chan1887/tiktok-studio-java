<div align="center">
  <img src="assets/logo.png" alt="TikTok Studio Logo" width="110" />
  <h1>TikTok Studio</h1>
  <p><strong>All-in-One Java 11+ Desktop Tool for TikTok Profile Fetching, Batch Downloading, FFmpeg Editing &amp; Automated Voiceover</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Java-11%2B-orange?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 11+" />
    <img src="https://img.shields.io/badge/External%20JARs-0-brightgreen?style=for-the-badge" alt="Zero External JARs" />
    <img src="https://img.shields.io/badge/UI-Dark%20Swing-0F172A?style=for-the-badge" alt="Dark Swing UI" />
    <img src="https://img.shields.io/badge/Tests-30%2F30%20Passing-10B981?style=for-the-badge" alt="30/30 Tests Passing" />
    <img src="https://img.shields.io/badge/Platform-Windows%2010%2F11-0078D6?style=for-the-badge&logo=windows&logoColor=white" alt="Windows" />
  </p>
</div>

---

## Preview

<div align="center">
  <img src="assets/preview.png" alt="TikTok Studio Dark Mode Preview" width="100%" />
</div>

---

## Why TikTok Studio?

TikTok Studio is a fast, multithreaded, **zero-external-JAR** desktop application built purely on the Java 11+ standard library. Just paste a TikTok `@username` or profile URL, inspect every video's metrics and hashtags, choose how many videos to download, and run an all-in-one editing and voiceover pipeline with real-time animated progress.

---

## Key Features

- **One-Click "Run All-in-One" Pipeline** — Paste a TikTok `@username` or URL and click **Run All-in-One** to fetch, select up to your limit (`10` / `20` / `50` / `All` / `Custom`), download, generate TTS voiceover, run **one single FFmpeg pass** (crop + 60s trim + crisp filters + voiceover merge), and log `attribution.csv` automatically.
- **Unlimited Profile Fetching** — Paste any `@username` or `tiktok.com` profile/video URL (`Max Videos = 0` fetches all videos by default) to inspect **Title**, **Description**, **Hashtags**, **Likes**, **Shares**, **Views**, and **URL**.
- **Instant In-Memory Table Sorting** — Click any column header (`Likes`, `Views`, `Shares`, `Title`, etc.) to sort smoothly on the spot.
- **Smart Download Limit Prompt** — Check multiple videos and pick how many to process on the fly (**`10`**, **`20`**, **`50`**, **`All`**, or **`Custom...`**).
- **FFmpeg Visual Editing Pipeline (Enabled by Default)**
  - **Aspect-Ratio Cropping**: `4:5` (default), `1:5`, `9:16`, `16:9`, `1:1`, and `Original (No Crop)` using `libx264`-safe even-dimension expressions.
  - **Auto 60-Second Trim**: Automatically trims videos longer than 60 seconds (`-t 60`) while keeping shorter videos intact.
  - **Crisp Clarity Preset ("ច្បាស់" Look — Enabled by Default)**:
    - **Sharpness `0.50`** (`unsharp=5:5:0.50:5:5:0.0`), **Contrast `1.08`**, **Saturation `1.10`**, **Brightness `0.03`**, **Film Grain `0`**.
    - **Light Denoise before Sharpening** (`hqdn3d=1.5:1.5:6:6`) + **Clean 1080p Lanczos Upscale** (`scale=1080:-2:flags=lanczos`) + high-detail **`-crf 18`** export.
  - **Descriptive Windows-Safe Filenames**: Saves `.mp4` files using the video's title, description, hashtags, and `[id]`, sanitized automatically for Windows paths.
- **All-in-One Post-Download Workflow (Enabled by Default)**
  - **Skip Already Downloaded (Enabled by Default)**: Tracks downloaded video IDs in `.downloaded_ids.txt` and scans existing `[id]` `.mp4` files in your save folder so the same video is never downloaded twice—and **Run All-in-One** automatically picks the next batch of brand-new videos.
  - **Automated Offline Voiceover + Single-File Output**: Generates voiceover via Windows `System.Speech`, merges it cleanly into the `.mp4` (preserving full video duration with `-af apad -shortest`), replaces the video in place, and deletes all temporary files so you get **one single complete `.mp4`** per video.
  - **Attribution & Permission Tracking**: Logs `timestamp,title,url,hashtags,permission_status` into `attribution.csv` inside your chosen save folder.
- **Real-Time Animated Progress Bar** — Custom dark-theme progress bar featuring a rotating neon spinner, moving diagonal processing stripes, sweeping shimmer, real-time `yt-dlp` `%`/speed/ETA parsing, FFmpeg progress tracking, and immediate **Cancel** support.
- **Portable Local `bin\` Support** — Automatically discovers standalone `ffmpeg.exe`, `ffprobe.exe`, and `yt-dlp.exe` placed in `bin\` next to `TikTokStudioApp.jar` before falling back to system `PATH`.

---

## Workflow Architecture

```mermaid
flowchart LR
    A["@username / URL\n(Run All-in-One)"] --> B["yt-dlp Fetch\n& Auto-Select"]
    B --> C["yt-dlp Download\n(Live % Animation)"]
    C --> D["Windows TTS\nVoiceover (.wav)"]
    D --> E["Single-Pass FFmpeg\n(4:5 Crop, 60s Trim,\nCrisp Filters + Voiceover)"]
    E --> F["1 Complete .mp4\n+ attribution.csv"]
```

---

## Quick Start (Windows)

### 1. Prerequisites
- **Java 11 or newer** (`java -version`)

### 2. Install Portable `ffmpeg` & `yt-dlp` into `bin\`
Run the included PowerShell installer once to populate `bin\ffmpeg.exe`, `bin\ffprobe.exe`, and standalone `bin\yt-dlp.exe` locally (no global `PATH` or Python installation required):

```powershell
powershell -ExecutionPolicy Bypass -File .\install-tools.ps1
```

*(Alternatively, if `yt-dlp` and `ffmpeg` are already in your system `PATH`, TikTok Studio will automatically detect and use them.)*

### 3. Launch the App
Double-click **`Run TikTok Studio.bat`** or **`TikTokStudioApp.jar`**, or run:

```powershell
java -jar TikTokStudioApp.jar
```

---

## FFmpeg Filter & Crop Reference

| Setting | Default | Range / Options | FFmpeg Behavior |
| :--- | :--- | :--- | :--- |
| **Apply FFmpeg Visual Edits** | **Enabled** | Checked / Unchecked | Runs high-detail transcode (`libx264`, **`crf 18`**, `yuv420p`, `aac 192k`) |
| **Max Duration** | **60s** | Automatic | `-t 60` (trims videos > 60s; leaves shorter clips unchanged) |
| **Crop Ratio** | **`4:5`** | `4:5`, `9:16`, `16:9`, `1:1`, `1:5`, `Original` | Centered even-dimension `crop=...` |
| **Upscale 1080p (Lanczos)** | **Enabled** | Checked / Unchecked | `scale=1080:-2:flags=lanczos` (`scale=-2:1920:flags=lanczos` for `1:5`) |
| **Denoise (hqdn3d)** | **Enabled** | Checked / Unchecked | `hqdn3d=1.5:1.5:6:6` applied right before sharpening |
| **Saturation** | **`1.10`** | `0.00` – `3.00` | `eq=contrast=...:saturation=...:brightness=...` |
| **Brightness** | **`0.03`** | `-1.00` – `1.00` | `eq=contrast=...:saturation=...:brightness=...` |
| **Contrast** | **`1.08`** | `0.50` – `2.00` | `eq=contrast=...:saturation=...:brightness=...` |
| **Sharpness** | **`0.50`** | `0.00` – `2.00` | `unsharp=5:5:<val>:5:5:0.0` |
| **Film Grain** | **`0`** | `0` – `50` | `noise=alls=<val>:allf=t+u` |

---

## Build, Package & Test from Source

All commands use **Windows PowerShell** and require only JDK 11+ (zero external build tools or JARs):

### Compile Main Application
```powershell
New-Item -ItemType Directory -Force out\main\assets | Out-Null
javac --release 11 -encoding UTF-8 -d out\main src\tiktoktool\*.java
Copy-Item assets\logo.png out\main\assets\logo.png -Force
```

### Run Compiled Classes
```powershell
java -cp out\main tiktoktool.TikTokStudioApp
```

### Package Runnable JAR
```powershell
jar --create --file TikTokStudioApp.jar --main-class tiktoktool.TikTokStudioApp -C out\main .
```

### Run Offline Automated Tests (`30/30`)
```powershell
New-Item -ItemType Directory -Force out\test | Out-Null
javac --release 11 -encoding UTF-8 -cp out\main -d out\test test\tiktoktool\*.java
java -cp "out\main;out\test" tiktoktool.TestRunner
```

---

## Project Structure

```text
tiktok-studio-java/
├── assets/
│   ├── logo.png                    # Embedded window & desktop app icon
│   └── preview.png                 # Dark-mode UI preview screenshot
├── bin/
│   └── .gitkeep                    # Drop standalone ffmpeg.exe / yt-dlp.exe here
├── src/tiktoktool/
│   ├── TikTokStudioApp.java        # Main dark-theme Swing UI & workflow orchestration
│   ├── AnimatedProgressBar.java    # Custom ~30 FPS spinner, stripes & shimmer bar
│   ├── EditSettingsPanel.java      # Crop dropdown & live visual filter sliders
│   ├── VideoTableModel.java        # Sortable, selectable video metadata table model
│   ├── TikTokToolController.java   # Fetch, download, edit & cleanup coordinator
│   ├── CommandBuilder.java         # yt-dlp / FFmpeg command, filter & filename builder
│   ├── ProcessRunner.java          # Local bin\ resolver, UTF-8 process & cancel runner
│   ├── ProcessExecutor.java        # Process execution interface for offline testing
│   ├── ProgressParser.java         # Real-time yt-dlp & FFmpeg progress parser
│   ├── JsonParser.java             # Pure-Java RFC-8259 JSON / NDJSON parser
│   ├── TikTokMetadataParser.java   # Profile URL normalizer & Unicode hashtag extractor
│   ├── VideoMetadata.java          # Immutable video metadata record
│   ├── VisualEditSettings.java     # Validated visual filter settings
│   └── CropRatio.java              # Aspect ratio enum & even-dimension FFmpeg formulas
├── test/tiktoktool/
│   ├── TestRunner.java             # Zero-dependency Java test runner
│   ├── MetadataAndJsonTest.java    # JSON, URL & hashtag extraction tests
│   ├── CommandAndFilterTest.java   # yt-dlp, FFmpeg filter, trim & filename tests
│   └── ControllerAndUiTest.java    # Pipeline, animation, bin\ lookup & Swing layout tests
├── install-tools.ps1               # One-click installer for portable bin\ tools
├── Run TikTok Studio.bat           # Windows double-click launcher
├── TikTokStudioApp.jar             # Pre-packaged runnable JAR
└── TikTokVideoTool.java            # Legacy single-file CLI downloader
```

---

## Notice

This tool is intended for downloading and editing content you own, have permission to reuse, or pair with properly licensed / royalty-free media. Always follow TikTok's Terms of Service and applicable copyright laws when publishing content.
