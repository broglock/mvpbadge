# Downloads the small English Vosk model into the app's assets (not committed: ~40 MB).
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$root = Split-Path -Parent $PSScriptRoot
$dest = Join-Path $root 'app/src/main/assets/model-en-us'
$tmp = Join-Path ([IO.Path]::GetTempPath()) ('vosk-' + [guid]::NewGuid())
New-Item -ItemType Directory -Force $tmp | Out-Null
$zip = Join-Path $tmp 'model.zip'
if ($args.Count -gt 0) { Copy-Item $args[0] $zip } else {
  Invoke-WebRequest https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip -OutFile $zip
}
Expand-Archive $zip -DestinationPath $tmp -Force
if (Test-Path $dest) { Remove-Item $dest -Recurse -Force }
Move-Item (Join-Path $tmp 'vosk-model-small-en-us-0.15') $dest
Set-Content -Path (Join-Path $dest 'uuid') -Value 'vosk-model-small-en-us-0.15' -NoNewline
Remove-Item $tmp -Recurse -Force
Write-Host "Vosk model installed to $dest"
