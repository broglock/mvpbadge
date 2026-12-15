<#
.SYNOPSIS
Renders a badge clip from a folder of views, updates the content manifest, and optionally pushes.

.EXAMPLE
powershell -ExecutionPolicy Bypass -File tools\new-clip.ps1 -Name kakashi -Frames E:\renders\kakashi -Title "Kakashi" -Push

Without -Push it stops after regenerating the manifest, so you can look at the clip first.
#>
param(
    [Parameter(Mandatory = $true)][string]$Name,
    [Parameter(Mandatory = $true)][string]$Frames,
    [string]$Title,
    [int]$Seconds = 6,
    [int]$Fps = 8,
    [switch]$Push
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

if ($Name -notmatch '^[A-Za-z0-9_]+$') { throw "Name must be letters, digits and underscores only: '$Name'" }
if (-not (Test-Path -PathType Container $Frames)) { throw "No such folder: $Frames" }
if (-not $Title) { $Title = (Get-Culture).TextInfo.ToTitleCase($Name -replace '_', ' ') }

$avi = "app\src\main\assets\clips\$Name.avi"
$sheet = "build\tt\${Name}_sheet.png"
New-Item -ItemType Directory -Force -Path (Split-Path $sheet) | Out-Null

python tools\avatar\render_turntable.py $avi --frames $Frames --seconds $Seconds --fps $Fps --title $Title --preview $sheet
python tools\content\build_manifest.py

Write-Host ""
Write-Host "Preview sheet: $sheet" -ForegroundColor Cyan

if (-not $Push) {
    Write-Host "Not pushed. Re-run with -Push once the clip looks right." -ForegroundColor Yellow
    exit 0
}

git add app/src/main/assets/clips content/manifest.json
git commit -m "feat: $Name badge clip"
git push origin main
Write-Host ""
Write-Host "Pushed. Tap 'Check for new badge videos' in Settings." -ForegroundColor Green
