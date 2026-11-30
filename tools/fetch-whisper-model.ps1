# Downloads the Whisper base.en model (q5_1, ~60 MB) for on-device speech-to-text of badge-mic
# audio into the app's assets (not committed). Source: https://huggingface.co/ggerganov/whisper.cpp (MIT).
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$root = Split-Path -Parent $PSScriptRoot
$destDir = Join-Path $root 'app/src/main/assets/whisper'
$dest = Join-Path $destDir 'ggml-base.en-q5_1.bin'
New-Item -ItemType Directory -Force $destDir | Out-Null
if ($args.Count -gt 0) { Copy-Item $args[0] $dest } else {
  Invoke-WebRequest https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en-q5_1.bin -OutFile $dest
}
Write-Host "Whisper model installed to $dest ($((Get-Item $dest).Length) bytes)"
