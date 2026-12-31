# Sets up bidirectional USB ADB tunnels for LinkPulse high-speed transfers
param(
    [string]$Serial = ""
)

$adbArgs = @()
if ($Serial -ne "") {
    $adbArgs += @("-s", $Serial)
}

Write-Host "Checking connected ADB devices..." -ForegroundColor Cyan
adb devices -l

Write-Host "`nConfiguring LinkPulse USB tunnels..." -ForegroundColor Cyan
adb @adbArgs forward tcp:47778 tcp:47778
adb @adbArgs reverse tcp:47779 tcp:47778

if ($LASTEXITCODE -eq 0) {
    Write-Host "[OK] USB bridge active (PC->Phone :47778, Phone->PC :47779)" -ForegroundColor Green
} else {
    Write-Host "[ERROR] Failed to configure ADB tunnels. Enable USB Debugging and accept the prompt on your phone." -ForegroundColor Red
}
