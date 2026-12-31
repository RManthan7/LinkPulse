use super::FeatureModule;
use crate::protocol::{now_ms, ModuleStatus, WebcamStreamStatus, WEBCAM_TCP_PORT};
use base64::{engine::general_purpose::STANDARD as BASE64, Engine as _};
use serde::Deserialize;
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Instant;
use tokio::io::AsyncReadExt;
use tokio::net::{TcpListener, TcpStream};

/// Binary frame tags sent from Android WebcamMicStreamer over TCP :47780
pub const FRAME_VIDEO_JPEG: u8 = 0x01;
pub const FRAME_AUDIO_PCM: u8 = 0x02;
pub const FRAME_META_JSON: u8 = 0x03;

#[derive(Debug, Deserialize)]
struct StreamHello {
    device_id: String,
    #[serde(default = "default_lens")]
    lens: String,
    #[serde(default = "default_res")]
    resolution: String,
    #[serde(default = "default_sr")]
    sample_rate: u32,
}

fn default_lens() -> String {
    "rear".to_string()
}
fn default_res() -> String {
    "1080p".to_string()
}
fn default_sr() -> u32 {
    48_000
}

struct DeviceWebcamState {
    latest_jpeg: Vec<u8>,
    status: WebcamStreamStatus,
    window_start: Instant,
    window_frames: u32,
    window_bytes: u64,
}

/// Phase 3 real multi-device CameraX JPEG + 48 kHz PCM audio TCP receiver (port 47780).
#[derive(Clone)]
pub struct WebcamMicModule {
    listening: Arc<AtomicBool>,
    streams: Arc<Mutex<HashMap<String, DeviceWebcamState>>>,
}

impl Default for WebcamMicModule {
    fn default() -> Self {
        Self::new()
    }
}

impl WebcamMicModule {
    pub fn new() -> Self {
        Self {
            listening: Arc::new(AtomicBool::new(false)),
            streams: Arc::new(Mutex::new(HashMap::new())),
        }
    }

    pub fn spawn_listener(&self, port: u16) -> tokio::task::JoinHandle<()> {
        let this = self.clone();
        tokio::spawn(async move {
            let Ok(listener) = TcpListener::bind(("0.0.0.0", port)).await else {
                return;
            };
            this.listening.store(true, Ordering::Relaxed);
            loop {
                match listener.accept().await {
                    Ok((stream, addr)) => {
                        let m = this.clone();
                        let fallback_id = addr.ip().to_string();
                        tokio::spawn(async move {
                            let _ = m.handle_client(stream, fallback_id).await;
                        });
                    }
                    Err(_) => {
                        tokio::time::sleep(std::time::Duration::from_millis(50)).await;
                    }
                }
            }
        })
    }

    async fn handle_client(&self, mut stream: TcpStream, fallback_id: String) -> std::io::Result<()> {
        let mut device_id = fallback_id;
        let mut header = [0u8; 5];

        loop {
            if stream.read_exact(&mut header).await.is_err() {
                break;
            }
            let tag = header[0];
            let len = u32::from_be_bytes([header[1], header[2], header[3], header[4]]) as usize;
            if len == 0 || len > 8 * 1024 * 1024 {
                break;
            }
            let mut payload = vec![0u8; len];
            if stream.read_exact(&mut payload).await.is_err() {
                break;
            }

            let now = now_ms();
            let mut map = self.streams.lock().unwrap();
            match tag {
                FRAME_META_JSON => {
                    if let Ok(hello) = serde_json::from_slice::<StreamHello>(&payload) {
                        device_id = hello.device_id.clone();
                        let entry = map.entry(device_id.clone()).or_insert_with(|| DeviceWebcamState {
                            latest_jpeg: Vec::new(),
                            status: WebcamStreamStatus {
                                device_id: device_id.clone(),
                                active: true,
                                lens: hello.lens.clone(),
                                resolution: hello.resolution.clone(),
                                fps: 0.0,
                                bitrate_mbps: 0.0,
                                audio_active: false,
                                audio_sample_rate: hello.sample_rate,
                                audio_level_pct: 0,
                                last_frame_ms: now,
                            },
                            window_start: Instant::now(),
                            window_frames: 0,
                            window_bytes: 0,
                        });
                        entry.status.active = true;
                        entry.status.lens = hello.lens;
                        entry.status.resolution = hello.resolution;
                        entry.status.audio_sample_rate = hello.sample_rate;
                    }
                }
                FRAME_VIDEO_JPEG => {
                    let entry = map.entry(device_id.clone()).or_insert_with(|| DeviceWebcamState {
                        latest_jpeg: Vec::new(),
                        status: WebcamStreamStatus {
                            device_id: device_id.clone(),
                            active: true,
                            lens: "rear".into(),
                            resolution: "1080p".into(),
                            fps: 0.0,
                            bitrate_mbps: 0.0,
                            audio_active: false,
                            audio_sample_rate: 48_000,
                            audio_level_pct: 0,
                            last_frame_ms: now,
                        },
                        window_start: Instant::now(),
                        window_frames: 0,
                        window_bytes: 0,
                    });
                    entry.latest_jpeg = payload;
                    entry.status.active = true;
                    entry.status.last_frame_ms = now;
                    entry.window_frames += 1;
                    entry.window_bytes += len as u64;
                    let elapsed = entry.window_start.elapsed().as_secs_f64();
                    if elapsed >= 0.5 {
                        entry.status.fps = (entry.window_frames as f64 / elapsed * 10.0).round() / 10.0;
                        entry.status.bitrate_mbps =
                            ((entry.window_bytes as f64 / (1024.0 * 1024.0)) / elapsed * 100.0).round() / 100.0;
                        entry.window_frames = 0;
                        entry.window_bytes = 0;
                        entry.window_start = Instant::now();
                    }
                }
                FRAME_AUDIO_PCM => {
                    let level = compute_pcm16_rms_pct(&payload);
                    let entry = map.entry(device_id.clone()).or_insert_with(|| DeviceWebcamState {
                        latest_jpeg: Vec::new(),
                        status: WebcamStreamStatus {
                            device_id: device_id.clone(),
                            active: true,
                            lens: "rear".into(),
                            resolution: "1080p".into(),
                            fps: 0.0,
                            bitrate_mbps: 0.0,
                            audio_active: true,
                            audio_sample_rate: 48_000,
                            audio_level_pct: level,
                            last_frame_ms: now,
                        },
                        window_start: Instant::now(),
                        window_frames: 0,
                        window_bytes: 0,
                    });
                    entry.status.audio_active = true;
                    entry.status.audio_level_pct = level;
                    entry.status.last_frame_ms = now;
                }
                _ => {}
            }
        }

        // Stream disconnected: mark inactive
        let mut map = self.streams.lock().unwrap();
        if let Some(entry) = map.get_mut(&device_id) {
            entry.status.active = false;
            entry.status.fps = 0.0;
            entry.status.bitrate_mbps = 0.0;
            entry.status.audio_active = false;
            entry.status.audio_level_pct = 0;
        }
        Ok(())
    }

    pub fn get_status(&self, device_id: &str) -> WebcamStreamStatus {
        let now = now_ms();
        let mut map = self.streams.lock().unwrap();
        if let Some(entry) = map.get_mut(device_id) {
            if now.saturating_sub(entry.status.last_frame_ms) > 5_000 {
                entry.status.active = false;
                entry.status.fps = 0.0;
                entry.status.bitrate_mbps = 0.0;
                entry.status.audio_active = false;
                entry.status.audio_level_pct = 0;
            }
            return entry.status.clone();
        }
        // Also match single active stream by host/fallback if id differs
        if let Some(entry) = map.values().find(|e| e.status.active) {
            return entry.status.clone();
        }
        WebcamStreamStatus {
            device_id: device_id.to_string(),
            active: false,
            lens: "rear".into(),
            resolution: "1080p".into(),
            fps: 0.0,
            bitrate_mbps: 0.0,
            audio_active: false,
            audio_sample_rate: 48_000,
            audio_level_pct: 0,
            last_frame_ms: 0,
        }
    }

    pub fn get_frame_data_url(&self, device_id: &str) -> Option<String> {
        let map = self.streams.lock().unwrap();
        let entry = map
            .get(device_id)
            .or_else(|| map.values().find(|e| e.status.active && !e.latest_jpeg.is_empty()))?;
        if entry.latest_jpeg.is_empty() {
            return None;
        }
        Some(format!("data:image/jpeg;base64,{}", BASE64.encode(&entry.latest_jpeg)))
    }
}

/// Computes normalized 0..100 RMS amplitude from 16-bit little-endian PCM audio chunks.
pub fn compute_pcm16_rms_pct(pcm: &[u8]) -> u8 {
    if pcm.len() < 2 {
        return 0;
    }
    let samples = pcm.len() / 2;
    let mut sum_sq: f64 = 0.0;
    for chunk in pcm.chunks_exact(2) {
        let s = i16::from_le_bytes([chunk[0], chunk[1]]) as f64 / 32768.0;
        sum_sq += s * s;
    }
    let rms = (sum_sq / samples as f64).sqrt();
    (rms * 250.0).clamp(0.0, 100.0).round() as u8
}

impl FeatureModule for WebcamMicModule {
    fn id(&self) -> &'static str {
        "webcam_mic"
    }

    fn name(&self) -> &'static str {
        "Webcam & Mic Stream"
    }

    fn phase(&self) -> u8 {
        3
    }

    fn status(&self) -> ModuleStatus {
        let active = self.streams.lock().unwrap().values().filter(|e| e.status.active).count();
        ModuleStatus {
            id: self.id().into(),
            name: self.name().into(),
            phase: 3,
            state: if active > 0 {
                "active".into()
            } else if self.listening.load(Ordering::Relaxed) {
                "armed".into()
            } else {
                "standby".into()
            },
            summary: if active > 0 {
                format!("{active} live CameraX/PCM stream(s) on :{WEBCAM_TCP_PORT}")
            } else {
                format!("Listening for CameraX JPEG + 48 kHz PCM on TCP :{WEBCAM_TCP_PORT}")
            },
        }
    }

    fn start(&self) -> Result<ModuleStatus, String> {
        Ok(self.status())
    }

    fn stop(&self) -> Result<ModuleStatus, String> {
        Ok(self.status())
    }
}
