# LinkPulse

Lightweight cross-platform companion pairing a **Windows 11 PC** (`pc-app/` — Tauri v2 + React + Tailwind + Rust) with an **Android Phone** (`android-app/` — Kotlin + Jetpack Compose + Material 3). Tuned specifically for low-RAM PCs (**Intel i3-2130, 8 GB RAM**) with a shared AMOLED dark theme (`#0E1416`) and cyan accents (`#4CD7F6` / `#06B6D4`).

## Project Layout

```
LinkPulse/
├── ui-reference/                 # Original HTML mockups (code 1.html, code 2.html)
├── protocol/PROTOCOL.md          # Phase 1 wire protocol (UDP :47777, HTTP :47778, ADB :47779)
├── scripts/
│   ├── setup-windows.ps1         # Checks Node, Rust, WebView2, ADB & installs pc-app deps
│   └── adb-forward.ps1           # Sets up USB ADB bidirectional tunnels for instant transfer
├── pc-app/                       # Desktop Hub (Tauri v2 + React + Tailwind v3)
│   ├── src/                      # 7 views: Devices, Files, Queue, Mirror, Webcam, Remote, Pairing
│   └── src-tauri/
│       ├── linkpulse-core/       # Pure-Rust Phase 1 core engine (tested via `cargo test`)
│       └── src/                  # Thin Tauri v2 IPC wrapper
└── android-app/                  # Android Companion (Kotlin + Jetpack Compose)
    └── app/src/main/java/com/linkpulse/app/
        ├── core/                 # NSD/UDP discovery, FileBrowser (.files), HTTP server & chunked uploader
        └── ui/screens/           # 4 tabs: Hub, Files, Queue, Scan QR (CameraX + Torch + PIN + USB)
```

## Phase 1 Core (Implemented Now)

- **Local Discovery**: UDP broadcast beacon on port `47777` + Android NSD (`_linkpulse._tcp.local.`) for Wi-Fi & Hotspot.
- **USB (ADB) Connection**: Automatic `adb devices -l` parsing, battery query, `adb forward tcp:47778 tcp:47778`, and `adb reverse tcp:47779 tcp:47779`.
- **Full File Browser with Hidden `.files`**: Dotfiles (`.nomedia`, `.env`, etc.) and Windows `FILE_ATTRIBUTE_HIDDEN` entries surfaced when **Show Hidden .files** is toggled on; category tabs for Photos, Videos, Audio, and Hidden `.files`; drag-and-drop upload preserving dotfile names.
- **Chunked Bidirectional Transfer**: Raw-Tokio HTTP/1.1 server (PC) & embedded `ServerSocket` HTTP/1.1 server (Android) streaming **1 MB chunks** with HTTP `Range` / `X-Offset` Pause & Resume, streaming SHA-256 helper, and live MB/s speed.
- **Modular Phase 2 Hooks**: Clean `FeatureModule` interfaces for Scrcpy mirroring (`scrcpy_mirror`), CameraX/PCM webcam+mic streaming (`webcam_mic`), and PC Remote / Internet relay (`pc_remote`).

## Quick Start on Windows 11 (`D:\LinkPulse`)

### 1. Run Desktop Hub (Preview or Tauri)

```powershell
cd D:\LinkPulse\pc-app
npm install
npm run dev          # Fast browser preview (zero native compile overhead)
npm run build        # Production bundle (~67 KB gzipped)
```

For the full native Windows `.exe` / `.msi` installer (uses system WebView2 instead of bundling Chromium):

```powershell
cd D:\LinkPulse\pc-app
npm install -D @tauri-apps/cli
npx tauri dev        # Starts Rust linkpulse-core + WebView2 window
npx tauri build      # Produces lightweight NSIS/MSI installer
```

### 2. Connect Android Phone via USB (Fastest, Zero Wi-Fi Needed)

Enable **USB Debugging** on Redmi 12 5G / Moto G96, plug in USB, and run:

```powershell
.\scripts\adb-forward.ps1
```

### 3. Build Android Companion (`android-app/`)

Open `D:\LinkPulse\android-app` in **Android Studio** (or run `gradle assembleDebug` with Android SDK 35 + JDK 17). Grant **All Files Access** on Android 11+ when prompted so hidden `.files` such as `/Android/media/.nomedia` are accessible.

## Running Rust Core Tests

```bash
cd pc-app/src-tauri/linkpulse-core
cargo test
```

Includes unit & async loopback integration tests covering dotfile classification, `Show Hidden .files` toggle, traversal-safe dotfile sanitization, `adb devices -l` parsing, 6-digit PIN pairing handshake, and chunked upload + HTTP `206 Partial Content` Range resume download.

## Phase 2 Roadmap (Clean Plug-ins)

1. **App Mirror & Control**: Launch bundled `scrcpy` with i3-2130-friendly presets (`720p@30fps 4M`, `1080p@60fps 8M`).
2. **Webcam & Mic**: Stream CameraX H.264/MJPEG + 48 kHz PCM audio over reserved TCP port `47780`.
3. **PC Remote & Internet Access**: Media controls, wireless trackpad, Lock PC (`LockWorkStation`), and TLS WebSocket relay over port `47781`.

## Cloud Builds (GitHub Actions)

No local build setup is required. Both apps compile automatically in GitHub Actions on every push to `main` (or manual `workflow_dispatch`):

- **Android Debug APK** (`.github/workflows/build-android.yml`) — artifact: `LinkPulse-Android-APK`
- **Windows Desktop Installer** (`.github/workflows/build-windows.yml`) — artifact: `LinkPulse-Windows-App` (`.exe` / `.msi`)
