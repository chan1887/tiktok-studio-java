<#
.SYNOPSIS
    Downloads standalone yt-dlp.exe and FFmpeg (ffmpeg.exe, ffprobe.exe) into .\bin\
    so TikTok Studio runs completely self-contained without global PATH setup.
#>
$ErrorActionPreference = "Stop"

$binDir = Join-Path $PSScriptRoot "bin"
New-Item -ItemType Directory -Force -Path $binDir | Out-Null

Write-Host "1/2 Downloading standalone yt-dlp.exe..." -ForegroundColor Cyan
$ytDlpOut = Join-Path $binDir "yt-dlp.exe"
Invoke-WebRequest -Uri "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe" -OutFile $ytDlpOut -UseBasicParsing

Write-Host "2/2 Downloading FFmpeg essentials (Windows x64)..." -ForegroundColor Cyan
$tmpZip = Join-Path $env:TEMP "ffmpeg-essentials.zip"
$tmpExtract = Join-Path $env:TEMP "ffmpeg-essentials-extract"
if (Test-Path $tmpExtract) { Remove-Item $tmpExtract -Recurse -Force }
Invoke-WebRequest -Uri "https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip" -OutFile $tmpZip -UseBasicParsing
Expand-Archive -Path $tmpZip -DestinationPath $tmpExtract -Force

$ffmpegExe = Get-ChildItem -Path $tmpExtract -Recurse -Filter "ffmpeg.exe" | Select-Object -First 1
$ffprobeExe = Get-ChildItem -Path $tmpExtract -Recurse -Filter "ffprobe.exe" | Select-Object -First 1
if (-not $ffmpegExe -or -not $ffprobeExe) {
    throw "Could not locate ffmpeg.exe / ffprobe.exe inside downloaded archive."
}

Copy-Item $ffmpegExe.FullName (Join-Path $binDir "ffmpeg.exe") -Force
Copy-Item $ffprobeExe.FullName (Join-Path $binDir "ffprobe.exe") -Force
Remove-Item $tmpZip -Force -ErrorAction SilentlyContinue
Remove-Item $tmpExtract -Recurse -Force -ErrorAction SilentlyContinue

Write-Host "`nInstalled local tools into $binDir :" -ForegroundColor Green
& (Join-Path $binDir "ffmpeg.exe") -version | Select-Object -First 1
Write-Host ("yt-dlp " + (& $ytDlpOut --version))
