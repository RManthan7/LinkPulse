# LinkPulse Windows 11 Environment Check & Setup
# Tuned for Intel i3-2130 / 8 GB RAM

Write-Host "== LinkPulse Setup Check ==" -ForegroundColor Cyan

foreach ($tool in @("node", "npm", "rustc", "cargo", "adb")) {
    if (Get-Command $tool -ErrorAction SilentlyContinue) {
        $ver = & $tool --version 2>$null | Select-Object -First 1
        Write-Host "[OK] $tool -> $ver" -ForegroundColor Green
    } else {
        Write-Host "[MISSING] $tool (install before full native build)" -ForegroundColor Yellow
    }
}

$pcApp = Join-Path $PSScriptRoot "..\pc-app"
if (Test-Path $pcApp) {
    Push-Location $pcApp
    Write-Host "`nInstalling pc-app frontend dependencies..." -ForegroundColor Cyan
    npm install
    Pop-Location
}

Write-Host "`nNext steps:" -ForegroundColor Cyan
Write-Host "  1. Plug in phone via USB & run .\scripts\adb-forward.ps1"
Write-Host "  2. Run 'cd pc-app; npm run dev' for UI preview or 'npx tauri dev' for full app"
Write-Host "  3. Open android-app/ in Android Studio to deploy to Redmi 12 5G / Moto G96"
