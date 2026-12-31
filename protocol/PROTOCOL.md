# LinkPulse Wire Protocol (v1 — Phase 1 Core)

Lightweight, LAN-first protocol engineered for low-RAM Windows 11 hardware (Intel i3-2130, 8 GB RAM) and modern Android phones (Redmi 12 5G, Moto G96). Zero cloud dependency in Phase 1.

## 1. Ports & Service Names

| Purpose | Transport | Port / Identifier |
| --- | --- | --- |
| UDP Discovery Beacon | UDP broadcast (`255.255.255.255` + subnet broadcast) | `47777` |
| mDNS / Android NSD | TCP service | `_linkpulse._tcp.local.` |
| Chunked File Transfer & Control API | HTTP/1.1 over TCP (keep-alive) | `47778` |
| USB ADB Tunnel | `adb forward tcp:47778 tcp:47778` (PC → Phone) & `adb reverse tcp:47779 tcp:47779` (Phone → PC) | `47778` / `47779` |
| Phase 2 Scrcpy Control | Subprocess / TCP | `27183` (scrcpy default) |
| Phase 2 Webcam & Mic Stream | TCP / WebRTC | `47780` (reserved) |
| Phase 2 Remote Relay | TLS WebSocket | `47781` (reserved) |

## 2. Discovery Beacon JSON (UDP :47777)

Broadcast every 3 seconds over Wi-Fi and Hotspot interfaces:

```json
{
  "magic": "LINKPULSE_V1",
  "device_id": "win11-pc-a1b2c3",
  "device_name": "WIN11-PC",
  "device_type": "windows",
  "http_port": 47778,
  "version": "1.0.0",
  "capabilities": ["files", "hidden_files", "chunked_transfer", "usb_adb"],
  "modes": ["usb", "wifi", "hotspot"]
}
```

Android responds directly to the sender's IP with `device_type: "android"`, `battery_pct`, `free_bytes`, and `model`.

## 3. Pairing Payload (QR Code & 6-Digit PIN)

The QR code encodes a compact JSON string:

```json
{
  "v": 1,
  "name": "WIN11-PC",
  "host": "192.168.1.42",
  "port": 47778,
  "pin": "482-910",
  "usb_port": 47779,
  "token": "lp_session_nonce_hex"
}
```

### Handshake Endpoint: `POST /api/pair`

Request:
```json
{
  "pin": "482910",
  "device_id": "redmi-12-5g-01",
  "device_name": "Redmi 12 5G",
  "platform": "android",
  "battery_pct": 84,
  "free_bytes": 77309411328
}
```

Response (`200 OK`):
```json
{
  "paired": true,
  "peer_name": "WIN11-PC",
  "session_token": "hex-32-bytes",
  "http_port": 47778
}
```

All subsequent requests include `X-LinkPulse-Token: <session_token>`.

## 4. File Browser API

### `GET /api/info`
Returns device metadata, battery %, free space, OS, active mode, and Phase 2 module states.

### `GET /api/files?path=<rel_or_abs>&category=<all|photos|videos|audio|hidden>&show_hidden=<true|false>`
Returns directory listing including dotfiles (names starting with `.` and Windows `FILE_ATTRIBUTE_HIDDEN` when `show_hidden=true`).

```json
{
  "path": "/DCIM/Camera",
  "parent": "/DCIM",
  "show_hidden": true,
  "entries": [
    {
      "name": "IMG_4821_RAW.dng",
      "path": "/DCIM/Camera/IMG_4821_RAW.dng",
      "is_dir": false,
      "is_hidden": false,
      "category": "photos",
      "size_bytes": 29779558,
      "modified_ms": 1735584000000,
      "mime_type": "image/x-adobe-dng"
    }
  ]
}
```

## 5. Bidirectional Chunked Transfer API (Pause/Resume Safe)

Streaming chunk size: **1 MB** (`1_048_576` bytes) — tunable from 256 KB to 4 MB to keep peak RAM under 16 MB on an 8 GB PC.

### Download (Phone → PC or PC → Phone): `GET /api/download?path=<path>`
- Supports standard HTTP `Range: bytes=<offset>-` header for instant Pause/Resume.
- Server returns `206 Partial Content` with `Content-Range`, `Content-Length`, and `Accept-Ranges: bytes`.
- Client computes rolling 1-second MB/s speed and updates queue progress atomically.

### Upload (PC → Phone or Phone → PC): `POST /api/upload`
Headers:
- `X-File-Name`: URL-encoded file name (dotfiles preserved verbatim, e.g. `.nomedia`)
- `X-Target-Dir`: Destination folder
- `X-Total-Size`: Total byte length
- `X-Offset`: Byte offset to append at (0 for new file, previous offset to resume)
- `X-Transfer-Id`: Unique transfer ID for resume tracking

Body: raw binary chunk stream.
Response:
```json
{
  "transfer_id": "tx-01",
  "received_bytes": 1153433600,
  "total_bytes": 1572864000,
  "complete": false,
  "sha256": null
}
```

### Resume Status: `GET /api/upload/status?id=<transfer_id>`
Returns `{ "transfer_id": "...", "received_bytes": 1153433600 }` so paused transfers resume from the exact byte written to disk.

### Health: `GET /api/ping`
Returns `{ "ok": true, "app": "LinkPulse", "version": "1.0.0" }`.

## 6. Modular Phase 2 Extension Points

| Module ID | Interface / Trait | Status | Planned Transport |
| --- | --- | --- | --- |
| `scrcpy_mirror` | `FeatureModule` / `MirrorModule` | `planned` | Bundled `scrcpy` over USB/Wi-Fi |
| `webcam_mic` | `FeatureModule` / `WebcamMicModule` | `planned` | CameraX H.264/MJPEG + PCM over TCP :47780 |
| `pc_remote` | `FeatureModule` / `RemoteAccessModule` | `planned` | Low-latency UDP/WS control events + TLS relay :47781 |
