<#
.SYNOPSIS
  Waits for the badge drive to appear and grabs everything on it before it disconnects.

.USAGE
  powershell -ExecutionPolicy Bypass -File .\Catch-Badge.ps1
  powershell -ExecutionPolicy Bypass -File .\Catch-Badge.ps1 -DriveLetter H -OutRoot E:\google\badge-assistant\badge-dump

  Start the script first, then plug in / power on the badge.
  Each connection gets its own timestamped folder. Ctrl+C to stop.
#>
param(
    [string]$DriveLetter = 'H',
    [string]$OutRoot     = 'E:\google\badge-assistant\badge-dump',
    [int]$PollMs         = 50
)

$root = "$($DriveLetter.TrimEnd(':'))`:\"
New-Item -ItemType Directory -Force -Path $OutRoot | Out-Null
Write-Host "Watching for $root (Ctrl+C to stop). Output: $OutRoot"

$wasPresent = $false
while ($true) {
    $present = Test-Path $root
    if ($present -and -not $wasPresent) {
        $stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
        $dest  = Join-Path $OutRoot $stamp
        $files = Join-Path $dest 'files'
        $log   = Join-Path $dest 'capture.log'
        New-Item -ItemType Directory -Force -Path $files | Out-Null
        Write-Host "[$stamp] $root appeared, capturing..."

        # 1. Volume info (fast)
        try { Get-Volume -DriveLetter $DriveLetter.TrimEnd(':') -ErrorAction Stop |
              Format-List * | Out-File $log -Append } catch { "Get-Volume failed: $_" | Out-File $log -Append }

        # 2. Full listing with sizes and dates (fast, survives even if the copy is cut short)
        try { Get-ChildItem $root -Recurse -Force -ErrorAction SilentlyContinue |
              Select-Object FullName, Length, LastWriteTime, Attributes |
              Export-Csv (Join-Path $dest 'listing.csv') -NoTypeInformation } catch {}

        # 3. Copy small files first, then everything (no retries, no waits)
        robocopy $root $files /E /MAX:1048576 /R:0 /W:0 /NP /NJH /NJS /XJ /LOG+:$log | Out-Null
        robocopy $root $files /E /R:0 /W:0 /NP /NJH /NJS /XJ /LOG+:$log | Out-Null

        # 4. USB identity (VID/PID, model) - may run after the badge has gone; that is fine
        try {
            Get-Disk | Where-Object BusType -eq 'USB' |
                Format-List Number, FriendlyName, SerialNumber, Size, PartitionStyle, Path |
                Out-File (Join-Path $dest 'usb-disk.txt')
            Get-PnpDevice -PresentOnly -ErrorAction SilentlyContinue |
                Where-Object { $_.InstanceId -like 'USB*' -or $_.InstanceId -like 'USBSTOR*' } |
                Select-Object Status, Class, FriendlyName, InstanceId |
                Format-Table -AutoSize | Out-String -Width 300 |
                Out-File (Join-Path $dest 'usb-pnp.txt')
        } catch {}

        $n = (Get-ChildItem $files -Recurse -File -ErrorAction SilentlyContinue).Count
        Write-Host "[$stamp] done: $n file(s) copied to $dest"
    }
    elseif (-not $present -and $wasPresent) {
        Write-Host "[$(Get-Date -Format 'HH:mm:ss.fff')] $root disconnected"
    }
    $wasPresent = $present
    Start-Sleep -Milliseconds $PollMs
}
