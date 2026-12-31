pub mod adb;
pub mod discovery;
pub mod fs_browser;
pub mod modules;
pub mod pairing;
pub mod protocol;
pub mod transfer;

use discovery::DiscoveryService;
use modules::ModuleRegistry;
use pairing::{detect_local_ip, PairingManager};
use protocol::{PairingPayload, TRANSFER_HTTP_PORT};
use std::path::PathBuf;
use transfer::{start_http_server, HttpServerState, TransferQueue};

/// Unified Phase 1 engine owned by the Tauri desktop shell (or a headless CLI runner).
#[derive(Clone)]
pub struct LinkPulseEngine {
    pub pc_name: String,
    pub discovery: DiscoveryService,
    pub pairing: PairingManager,
    pub queue: TransferQueue,
    pub modules: ModuleRegistry,
}

impl LinkPulseEngine {
    pub fn new(pc_name: impl Into<String>, receive_dir: Option<PathBuf>) -> Self {
        let name = pc_name.into();
        let id = format!("win11-{}", name.to_lowercase().replace(' ', "-"));
        Self {
            discovery: DiscoveryService::new(id, name.clone(), TRANSFER_HTTP_PORT),
            pairing: PairingManager::new(name.clone(), TRANSFER_HTTP_PORT),
            queue: TransferQueue::new(receive_dir),
            modules: ModuleRegistry::with_phase2_stubs(),
            pc_name: name,
        }
    }

    pub fn qr_payload(&self) -> PairingPayload {
        let ip = detect_local_ip().unwrap_or_else(|| "127.0.0.1".to_string());
        self.pairing.build_qr_payload(ip)
    }

    pub async fn start_background_services(&self, http_port: u16) -> std::io::Result<u16> {
        let _ = self.discovery.spawn();
        let state = HttpServerState {
            pc_name: self.pc_name.clone(),
            pairing: self.pairing.clone(),
            queue: self.queue.clone(),
            modules: self.modules.clone(),
        };
        start_http_server(http_port, state).await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::adb::parse_adb_devices;
    use crate::fs_browser::{list_directory, sanitize_filename};
    use crate::protocol::{classify_file, is_dotfile_name, FileCategory, PairRequest};
    use std::fs;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpStream;

    #[test]
    fn dotfile_detection_and_classification() {
        assert!(is_dotfile_name(".nomedia"));
        assert!(is_dotfile_name(".env"));
        assert!(!is_dotfile_name("."));
        assert!(!is_dotfile_name(".."));
        assert!(!is_dotfile_name("IMG_4821_RAW.dng"));

        assert_eq!(classify_file("IMG_4821_RAW.dng", false), FileCategory::Photos);
        assert_eq!(classify_file("Vacation_4K_Clip.mp4", false), FileCategory::Videos);
        assert_eq!(classify_file("Voice_Memo.m4a", false), FileCategory::Audio);
        assert_eq!(classify_file(".nomedia", true), FileCategory::Hidden);
        assert_eq!(classify_file(".secret.jpg", false), FileCategory::Hidden);
    }

    #[test]
    fn fs_browser_toggles_hidden_dotfiles() {
        let tmp = tempfile::tempdir().unwrap();
        fs::write(tmp.path().join("IMG_4821_RAW.dng"), b"raw").unwrap();
        fs::write(tmp.path().join(".nomedia"), b"hidden").unwrap();

        let with_hidden = list_directory(tmp.path(), true, None).unwrap();
        assert_eq!(with_hidden.entries.len(), 2);
        assert!(with_hidden.entries.iter().any(|e| e.name == ".nomedia" && e.is_hidden));

        let without_hidden = list_directory(tmp.path(), false, None).unwrap();
        assert_eq!(without_hidden.entries.len(), 1);
        assert_eq!(without_hidden.entries[0].name, "IMG_4821_RAW.dng");
    }

    #[test]
    fn sanitize_preserves_dotfiles_and_strips_traversal() {
        assert_eq!(sanitize_filename(".nomedia"), ".nomedia");
        assert_eq!(sanitize_filename("../../.bashrc"), ".bashrc");
        assert_eq!(sanitize_filename(".."), "transfer.bin");
    }

    #[test]
    fn parses_adb_devices_list() {
        let raw = "List of devices attached\nR92W30ABCDE\tdevice product:sky_in model:Redmi_12_5G device:sky\nZY22G96XYZ\tdevice model:Moto_G96\n";
        let devs = parse_adb_devices(raw);
        assert_eq!(devs.len(), 2);
        assert_eq!(devs[0].model, "Redmi 12 5G");
        assert_eq!(devs[1].model, "Moto G96");
    }

    #[test]
    fn pairing_validates_pin_and_issues_token() {
        let pm = PairingManager::new("WIN11-PC", TRANSFER_HTTP_PORT);
        let pin = pm.current_pin();

        let bad = pm.handle_pair_request(
            PairRequest {
                pin: "000000".into(),
                device_id: "d1".into(),
                device_name: "Redmi 12 5G".into(),
                platform: "android".into(),
                battery_pct: 84,
                free_bytes: 72_000_000_000,
            },
            "192.168.1.50".into(),
        );
        if pin != "000000" {
            assert!(!bad.paired);
        }

        let formatted = format!("{}-{}", &pin[..3], &pin[3..]);
        let ok = pm.handle_pair_request(
            PairRequest {
                pin: formatted,
                device_id: "d1".into(),
                device_name: "Redmi 12 5G".into(),
                platform: "android".into(),
                battery_pct: 84,
                free_bytes: 72_000_000_000,
            },
            "127.0.0.1".into(),
        );
        assert!(ok.paired);
        assert!(pm.is_valid_token(&ok.session_token));
        assert_eq!(pm.paired_devices().len(), 1);
    }

    #[tokio::test]
    async fn chunked_upload_and_range_download_roundtrip() {
        let tmp = tempfile::tempdir().unwrap();
        let engine = LinkPulseEngine::new("TEST-PC", Some(tmp.path().to_path_buf()));
        let port = engine.start_background_services(0).await.unwrap();

        let part1 = b"LinkPulse-Chunk-1-";
        let part2 = b"Chunk-2-Resumed!";
        let total = part1.len() + part2.len();

        // Upload part 1 at offset 0
        let mut s = TcpStream::connect(("127.0.0.1", port)).await.unwrap();
        let req1 = format!(
            "POST /api/upload HTTP/1.1\r\nHost: 127.0.0.1\r\nX-File-Name: .nomedia\r\nX-Offset: 0\r\nX-Total-Size: {total}\r\nX-Transfer-Id: tx-1\r\nContent-Length: {}\r\n\r\n",
            part1.len()
        );
        s.write_all(req1.as_bytes()).await.unwrap();
        s.write_all(part1).await.unwrap();
        let mut resp1 = String::new();
        s.read_to_string(&mut resp1).await.unwrap();
        assert!(resp1.contains("\"complete\":false"));

        // Resume upload part 2 at exact offset
        let mut s2 = TcpStream::connect(("127.0.0.1", port)).await.unwrap();
        let req2 = format!(
            "POST /api/upload HTTP/1.1\r\nHost: 127.0.0.1\r\nX-File-Name: .nomedia\r\nX-Offset: {}\r\nX-Total-Size: {total}\r\nX-Transfer-Id: tx-1\r\nContent-Length: {}\r\n\r\n",
            part1.len(),
            part2.len()
        );
        s2.write_all(req2.as_bytes()).await.unwrap();
        s2.write_all(part2).await.unwrap();
        let mut resp2 = String::new();
        s2.read_to_string(&mut resp2).await.unwrap();
        assert!(resp2.contains("\"complete\":true"));

        // Range download from offset 10
        let dl_path = urlencoding::encode(&tmp.path().join(".nomedia").to_string_lossy()).into_owned();
        let mut s3 = TcpStream::connect(("127.0.0.1", port)).await.unwrap();
        let req3 = format!(
            "GET /api/download?path={dl_path} HTTP/1.1\r\nHost: 127.0.0.1\r\nRange: bytes=10-\r\n\r\n"
        );
        s3.write_all(req3.as_bytes()).await.unwrap();
        let mut resp3 = String::new();
        s3.read_to_string(&mut resp3).await.unwrap();
        assert!(resp3.contains("206 Partial Content"));
        assert!(resp3.ends_with("Chunk-1-Chunk-2-Resumed!"));
    }
}
