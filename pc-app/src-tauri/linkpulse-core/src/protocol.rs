use serde::{Deserialize, Serialize};
use std::path::Path;

pub const PROTOCOL_MAGIC: &str = "LINKPULSE_V1";
pub const PROTOCOL_VERSION: &str = "2.0.0";
pub const DISCOVERY_UDP_PORT: u16 = 47777;
pub const TRANSFER_HTTP_PORT: u16 = 47778;
pub const ADB_REVERSE_PORT: u16 = 47779;
pub const WEBCAM_TCP_PORT: u16 = 47780;
pub const REMOTE_PORT: u16 = 47781;
pub const DEFAULT_CHUNK_SIZE: usize = 1024 * 1024; // 1 MB — keeps RAM footprint tiny on 8 GB PCs

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum ConnectionMode {
    Usb,
    Wifi,
    Hotspot,
    Bluetooth,
    Internet,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum FileCategory {
    All,
    Photos,
    Videos,
    Audio,
    Documents,
    Hidden,
    Other,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DiscoveryBeacon {
    pub magic: String,
    pub device_id: String,
    pub device_name: String,
    pub device_type: String,
    pub http_port: u16,
    pub version: String,
    pub capabilities: Vec<String>,
    pub modes: Vec<String>,
    #[serde(default)]
    pub battery_pct: Option<u8>,
    #[serde(default)]
    pub free_bytes: Option<u64>,
    #[serde(default)]
    pub total_bytes: Option<u64>,
    #[serde(default)]
    pub model: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DeviceInfo {
    pub id: String,
    pub name: String,
    pub model: String,
    pub platform: String,
    pub host: String,
    pub port: u16,
    #[serde(default)]
    pub adb_serial: Option<String>,
    pub mode: ConnectionMode,
    pub battery_pct: Option<u8>,
    pub free_bytes: Option<u64>,
    pub total_bytes: Option<u64>,
    #[serde(default)]
    pub session_token: Option<String>,
    pub paired: bool,
    pub online: bool,
    pub last_seen_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FileEntry {
    pub name: String,
    pub path: String,
    pub is_dir: bool,
    pub is_hidden: bool,
    pub category: FileCategory,
    pub size_bytes: u64,
    pub modified_ms: u64,
    pub mime_type: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DirectoryListing {
    pub path: String,
    pub parent: Option<String>,
    pub show_hidden: bool,
    pub entries: Vec<FileEntry>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum TransferDirection {
    Upload,
    Download,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum TransferState {
    Queued,
    Running,
    Paused,
    Completed,
    Failed,
    Canceled,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TransferItem {
    pub id: String,
    pub name: String,
    pub source_path: String,
    pub target_path: String,
    pub direction: TransferDirection,
    pub total_bytes: u64,
    pub transferred_bytes: u64,
    pub speed_mbps: f64,
    pub state: TransferState,
    pub device_id: String,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PairingPayload {
    pub v: u8,
    pub name: String,
    pub host: String,
    pub port: u16,
    pub pin: String,
    pub usb_port: u16,
    pub webcam_port: u16,
    #[serde(default)]
    pub remote_port: u16,
    #[serde(default)]
    pub tunnel_url: Option<String>,
    pub token: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PairRequest {
    pub pin: String,
    pub device_id: String,
    pub device_name: String,
    pub platform: String,
    #[serde(default)]
    pub battery_pct: Option<u8>,
    #[serde(default)]
    pub free_bytes: Option<u64>,
    #[serde(default)]
    pub total_bytes: Option<u64>,
    #[serde(default)]
    pub adb_serial: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PairResponse {
    pub paired: bool,
    pub peer_name: String,
    pub session_token: String,
    pub http_port: u16,
    pub webcam_port: u16,
    #[serde(default)]
    pub remote_port: u16,
    #[serde(default)]
    pub tunnel_url: Option<String>,
    pub message: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModuleStatus {
    pub id: String,
    pub name: String,
    pub phase: u8,
    pub state: String,
    pub summary: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EnvironmentTools {
    pub adb_available: bool,
    pub adb_version: Option<String>,
    pub adb_path: Option<String>,
    pub scrcpy_available: bool,
    pub scrcpy_version: Option<String>,
    pub scrcpy_path: Option<String>,
    pub receive_dir: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct CategoryStat {
    pub count: u64,
    pub bytes: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct StorageStats {
    pub photos: CategoryStat,
    pub videos: CategoryStat,
    pub audio: CategoryStat,
    pub documents: CategoryStat,
    pub hidden: CategoryStat,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ScrcpyDeviceStatus {
    pub device_id: String,
    pub running: bool,
    pub preset: String,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct WebcamStreamStatus {
    pub device_id: String,
    pub active: bool,
    pub lens: String,
    pub resolution: String,
    pub fps: f64,
    pub bitrate_mbps: f64,
    pub audio_active: bool,
    pub audio_sample_rate: u32,
    pub audio_level_pct: u8,
    pub last_frame_ms: u64,
}

/// Returns true if a filename is a dotfile (starts with `.` and is not `.` or `..`).
pub fn is_dotfile_name(name: &str) -> bool {
    name.starts_with('.') && name != "." && name != ".."
}

/// Classifies a file entry into Photos, Videos, Audio, Documents, Hidden, or Other.
pub fn classify_file(name: &str, is_hidden: bool) -> FileCategory {
    if is_hidden || is_dotfile_name(name) {
        return FileCategory::Hidden;
    }
    let ext = Path::new(name)
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();

    match ext.as_str() {
        "jpg" | "jpeg" | "png" | "webp" | "gif" | "bmp" | "heic" | "heif" | "dng" | "raw"
        | "cr2" | "nef" => FileCategory::Photos,
        "mp4" | "mkv" | "mov" | "avi" | "webm" | "3gp" | "m4v" => FileCategory::Videos,
        "mp3" | "m4a" | "flac" | "wav" | "ogg" | "opus" | "aac" => FileCategory::Audio,
        "pdf" | "doc" | "docx" | "xls" | "xlsx" | "ppt" | "pptx" | "txt" | "md" | "csv"
        | "json" | "xml" | "zip" | "rar" | "7z" | "apk" => FileCategory::Documents,
        _ => FileCategory::Other,
    }
}

pub fn guess_mime(name: &str) -> &'static str {
    let ext = Path::new(name)
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();

    match ext.as_str() {
        "jpg" | "jpeg" => "image/jpeg",
        "png" => "image/png",
        "webp" => "image/webp",
        "gif" => "image/gif",
        "dng" => "image/x-adobe-dng",
        "mp4" | "m4v" => "video/mp4",
        "mkv" => "video/x-matroska",
        "mov" => "video/quicktime",
        "webm" => "video/webm",
        "mp3" => "audio/mpeg",
        "m4a" => "audio/mp4",
        "flac" => "audio/flac",
        "wav" => "audio/wav",
        "ogg" | "opus" => "audio/ogg",
        "zip" => "application/zip",
        "pdf" => "application/pdf",
        "txt" | "md" | "log" | "json" | "cfg" | "ini" | "csv" => "text/plain",
        _ => "application/octet-stream",
    }
}

pub fn now_ms() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}
