param([string]$OutRoot = 'E:\google\badge-assistant\badge-dump')
Add-Type @"
using System; using System.Runtime.InteropServices; using Microsoft.Win32.SafeHandles;
public static class RawDisk {
  [DllImport("kernel32.dll", SetLastError=true, CharSet=CharSet.Unicode)]
  public static extern SafeFileHandle CreateFile(string n, uint a, uint s, IntPtr p, uint c, uint f, IntPtr t);
}
"@
New-Item -ItemType Directory -Force -Path $OutRoot | Out-Null
Write-Host "Waiting for BR35 UDISK (Ctrl+C to stop)..."
$seen = $false
while ($true) {
    $disk = Get-Disk -ErrorAction SilentlyContinue | Where-Object FriendlyName -like '*BR35*'
    if ($disk -and -not $seen) {
        $stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
        $out   = Join-Path $OutRoot "badge-raw-$stamp.bin"
        $h = [RawDisk]::CreateFile("\\.\PhysicalDrive$($disk.Number)", [uint32]2147483648, 3, [IntPtr]::Zero, 3, 0, [IntPtr]::Zero)
        if ($h.IsInvalid) { Write-Host "Open failed (error $([Runtime.InteropServices.Marshal]::GetLastWin32Error())). Run as Administrator." }
        else {
            $fs  = New-Object IO.FileStream($h, [IO.FileAccess]::Read)
            $buf = New-Object byte[] $disk.Size
            $got = 0
            try { while ($got -lt $buf.Length) { $n = $fs.Read($buf, $got, $buf.Length - $got); if ($n -le 0) { break }; $got += $n } }
            catch { Write-Host "Read stopped at $got bytes: $_" }
            $fs.Close()
            [IO.File]::WriteAllBytes($out, $buf[0..($got-1)])
            Write-Host "[$stamp] saved $got of $($disk.Size) bytes to $out"
            Get-Partition -DiskNumber $disk.Number -ErrorAction SilentlyContinue | Format-List * | Out-File "$out.partitions.txt"
            Get-Volume -ErrorAction SilentlyContinue | Where-Object DriveLetter -eq 'H' | Format-List * | Out-File "$out.volume.txt"
        }
    }
    $seen = [bool]$disk
    Start-Sleep -Milliseconds 50
}
