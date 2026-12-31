pub mod adb;
pub mod discovery;
pub mod fs_browser;
pub mod modules;
pub mod pairing;
pub mod protocol;
pub mod remote_client;
pub mod store;
pub mod transfer;

use adb::check_tool_version;
use discovery::DiscoveryService;
use modules::ModuleRegistry;
use pairing::{detect_local_ip, PairingManager};
use protocol::{EnvironmentTools, PairingPayload, REMOTE_PORT, TRANSFER_HTTP_PORT, WEBCAM_TCP_PORT};
use std::path::PathBuf;
use store::DeviceStore;
use transfer::{start_http_server, HttpServerState, TransferQueue};

/// Unified Phase 1-4 engine owned by the Tauri desktop shell (never seeded with mock devices).
#[derive(Clone)]
pub struct LinkPulseEngine {
    pub pc_name: String,
    pub store: DeviceStore,
    pub discovery: DiscoveryService,
    pub pairing: PairingManager,
    pub queue: TransferQueue,
    pub modules: ModuleRegistry,
}

impl LinkPulseEngine {
    pub fn new(pc_name: impl Into<String>, receive_dir: Option<PathBuf>) -> Self {
        let store_path = receive_dir
            .as_ref()
            .map(|d| d.join(".linkpulse_devices.json"))
            .unwrap_or_else(DeviceStore::default_path);
        let store = DeviceStore::new(store_path);
        let effective_receive = receive_dir.or_else(|| {
            store
                .load_settings()
                .receive_dir
                .filter(|s| !s.trim().is_empty())
                .map(PathBuf::from)
        });
        let name = pc_name.into();
        let id = format!("win11-{}", name.to_lowercase().replace(' ', "-"));
        Self {
            discovery: DiscoveryService::new(id, name.clone(), TRANSFER_HTTP_PORT),
            pairing: PairingManager::new(name.clone(), TRANSFER_HTTP_PORT, store.clone()),
            queue: TransferQueue::new(effective_receive),
            modules: ModuleRegistry::new(),
            store,
            pc_name: name,
        }
    }

    pub fn qr_payload(&self) -> PairingPayload {
        let ip = detect_local_ip().unwrap_or_else(|| "127.0.0.1".to_string());
        self.pairing.build_qr_payload(ip)
    }

    pub async fn start_background_services(&self, http_port: u16) -> std::io::Result<u16> {
        let _ = self.discovery.spawn();
        let _ = self.modules.webcam.spawn_listener(WEBCAM_TCP_PORT);
        self.modules.remote.spawn_listeners(REMOTE_PORT, self.pairing.clone());
        let state = HttpServerState {
            pc_name: self.pc_name.clone(),
            pairing: self.pairing.clone(),
            queue: self.queue.clone(),
            modules: self.modules.clone(),
        };
        start_http_server(http_port, state).await
    }

    pub async fn refresh_devices(&self) -> Vec<protocol::DeviceInfo> {
        self.refresh_devices_with_force(false).await
    }

    pub async fn refresh_devices_with_force(&self, force_usb_scan: bool) -> Vec<protocol::DeviceInfo> {
        let now = protocol::now_ms();
        self.store.mark_all_offline_older_than(now.saturating_sub(25_000));

        let discovered = self.discovery.discovered_devices();
        let usb = adb::scan_usb_device_infos_with_force(force_usb_scan).await;
        for live in discovered.into_iter().chain(usb.into_iter()) {
            if live.mode == protocol::ConnectionMode::Usb {
                if let Some(serial) = live.adb_serial.as_deref() {
                    let _ = adb::setup_usb_tunnels(serial).await;
                }
            }
            if let Some(existing_id) = self.store.find_matching_id(&live) {
                if let Some(mut saved) = self.store.get(&existing_id) {
                    saved.host = if live.mode == protocol::ConnectionMode::Usb {
                        "127.0.0.1".to_string()
                    } else {
                        live.host
                    };
                    saved.port = live.port;
                    saved.mode = live.mode;
                    saved.adb_serial = live.adb_serial.or(saved.adb_serial);
                    if live.battery_pct.is_some() {
                        saved.battery_pct = live.battery_pct;
                    }
                    if live.free_bytes.is_some() {
                        saved.free_bytes = live.free_bytes;
                    }
                    if live.total_bytes.is_some() {
                        saved.total_bytes = live.total_bytes;
                    }
                    saved.online = true;
                    saved.last_seen_ms = now;
                    self.store.upsert(saved);
                }
            }
        }

        self.store.list()
    }

    pub async fn inspect_environment(&self) -> EnvironmentTools {
        adb::reset_adb_backoff();
        let adb_bin = adb::resolve_tool_path("adb");
        let scrcpy_bin = adb::resolve_tool_path("scrcpy");
        let adb_ver = check_tool_version(&adb_bin, &["version"]).await;
        let scrcpy_ver = check_tool_version(&scrcpy_bin, &["--version"]).await;
        EnvironmentTools {
            adb_available: adb_ver.is_some(),
            adb_version: adb_ver,
            adb_path: Some(adb_bin),
            scrcpy_available: scrcpy_ver.is_some(),
            scrcpy_version: scrcpy_ver,
            scrcpy_path: Some(scrcpy_bin),
            receive_dir: fs_browser::clean_display_path(&self.queue.receive_dir().to_string_lossy()),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::adb::{parse_adb_devices, parse_df_storage};
    use crate::fs_browser::{list_directory, sanitize_filename};
    use crate::modules::scrcpy::ScrcpyMirrorModule;
    use crate::modules::webcam::{
        compute_pcm16_rms_pct, FRAME_AUDIO_PCM, FRAME_META_JSON, FRAME_VIDEO_JPEG,
    };
    use crate::protocol::{classify_file, is_dotfile_name, FileCategory, PairRequest};
    use std::fs;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpStream;

    #[test]
    fn dotfile_and_document_classification() {
        assert!(is_dotfile_name(".nomedia"));
        assert!(!is_dotfile_name("."));
        assert_eq!(classify_file("photo.dng", false), FileCategory::Photos);
        assert_eq!(classify_file("clip.mp4", false), FileCategory::Videos);
        assert_eq!(classify_file("memo.m4a", false), FileCategory::Audio);
        assert_eq!(classify_file("notes.pdf", false), FileCategory::Documents);
        assert_eq!(classify_file(".hidden", true), FileCategory::Hidden);
        assert_eq!(classify_file(".secret.jpg", false), FileCategory::Hidden);
    }

    #[test]
    fn fs_browser_toggles_hidden_dotfiles() {
        let tmp = tempfile::tempdir().unwrap();
        fs::write(tmp.path().join("photo.jpg"), b"img").unwrap();
        fs::write(tmp.path().join(".hidden_cfg"), b"cfg").unwrap();

        let with_hidden = list_directory(tmp.path(), true, None).unwrap();
        assert_eq!(with_hidden.entries.len(), 2);
        assert!(with_hidden.entries.iter().any(|e| e.name == ".hidden_cfg" && e.is_hidden));

        let without_hidden = list_directory(tmp.path(), false, None).unwrap();
        assert_eq!(without_hidden.entries.len(), 1);
        assert_eq!(without_hidden.entries[0].name, "photo.jpg");
    }

    #[test]
    fn sanitize_preserves_dotfiles_and_strips_traversal() {
        assert_eq!(sanitize_filename(".nomedia"), ".nomedia");
        assert_eq!(sanitize_filename("../../.env"), ".env");
        assert_eq!(sanitize_filename(".."), "transfer.bin");
    }

    #[test]
    fn parses_adb_devices_and_df_storage() {
        let raw = "List of devices attached\nSERIAL1\tdevice model:Pixel_8\nSERIAL2\tdevice model:SM_S918B\n";
        let devs = parse_adb_devices(raw);
        assert_eq!(devs.len(), 2);
        assert_eq!(devs[0].model, "Pixel 8");

        let df = "Filesystem     1K-blocks     Used Available Use% Mounted on\n/dev/fuse      115000000 40000000  75000000  35% /storage/emulated/0\n";
        assert_eq!(parse_df_storage(df), Some((75_000_000 * 1024, 115_000_000 * 1024)));
    }

    #[test]
    fn device_store_persists_and_unpairs_real_devices() {
        let tmp = tempfile::tempdir().unwrap();
        let store_file = tmp.path().join("paired_devices.json");
        let store = DeviceStore::new(store_file.clone());
        assert!(store.list().is_empty());

        let pm = PairingManager::new("TEST-PC", TRANSFER_HTTP_PORT, store.clone());
        let pin = pm.current_pin();
        let res = pm.handle_pair_request(
            PairRequest {
                pin,
                device_id: "dev-1".into(),
                device_name: "Pixel 8".into(),
                platform: "android".into(),
                battery_pct: Some(77),
                free_bytes: Some(40_000_000_000),
                total_bytes: Some(128_000_000_000),
                adb_serial: Some("SERIAL1".into()),
            },
            "127.0.0.1".into(),
        );
        assert!(res.paired);
        assert!(pm.is_valid_token(&res.session_token));

        // Reload from disk confirms persistence
        let reloaded = DeviceStore::new(store_file);
        assert_eq!(reloaded.list().len(), 1);
        assert_eq!(reloaded.list()[0].name, "Pixel 8");
        assert!(!reloaded.list()[0].online);

        // Unpair removes persistently
        assert!(pm.unpair_device("dev-1"));
        assert!(store.list().is_empty());
    }

    #[test]
    fn scrcpy_presets_and_pcm_rms() {
        let eco = ScrcpyMirrorModule::build_command_args("SER1", "eco", "Phone");
        assert!(eco.contains(&"--max-size=720".to_string()));
        assert!(eco.contains(&"--max-fps=30".to_string()));

        let sharp = ScrcpyMirrorModule::build_command_args("SER1", "sharp", "Phone");
        assert!(!sharp.iter().any(|a| a.starts_with("--max-size=")));

        let silent = [0u8; 64];
        assert_eq!(compute_pcm16_rms_pct(&silent), 0);
        let loud: Vec<u8> = std::iter::repeat(16000i16.to_le_bytes()).take(32).flatten().collect();
        assert!(compute_pcm16_rms_pct(&loud) > 50);
    }

    #[tokio::test]
    async fn chunked_upload_and_range_download_roundtrip() {
        let tmp = tempfile::tempdir().unwrap();
        let engine = LinkPulseEngine::new("TEST-PC", Some(tmp.path().to_path_buf()));
        let port = engine.start_background_services(0).await.unwrap();

        let part1 = b"LinkPulse-Chunk-1-";
        let part2 = b"Chunk-2-Resumed!";
        let total = part1.len() + part2.len();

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

    #[tokio::test]
    async fn webcam_tcp_receiver_parses_meta_jpeg_and_pcm() {
        let m = modules::webcam::WebcamMicModule::new();
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = listener.local_addr().unwrap().port();
        drop(listener);
        let _h = m.spawn_listener(port);
        tokio::time::sleep(std::time::Duration::from_millis(80)).await;

        let mut s = TcpStream::connect(("127.0.0.1", port)).await.unwrap();
        let hello = br#"{"device_id":"phone-cam-1","lens":"front","resolution":"720p","sample_rate":48000}"#;
        s.write_u8(FRAME_META_JSON).await.unwrap();
        s.write_u32(hello.len() as u32).await.unwrap();
        s.write_all(hello).await.unwrap();

        let fake_jpg = b"\xff\xd8\xff\xe0TESTJPEG\xff\xd9";
        s.write_u8(FRAME_VIDEO_JPEG).await.unwrap();
        s.write_u32(fake_jpg.len() as u32).await.unwrap();
        s.write_all(fake_jpg).await.unwrap();

        let pcm: Vec<u8> = std::iter::repeat(8000i16.to_le_bytes()).take(32).flatten().collect();
        s.write_u8(FRAME_AUDIO_PCM).await.unwrap();
        s.write_u32(pcm.len() as u32).await.unwrap();
        s.write_all(&pcm).await.unwrap();
        s.flush().await.unwrap();

        tokio::time::sleep(std::time::Duration::from_millis(120)).await;
        let st = m.get_status("phone-cam-1");
        assert!(st.active);
        assert_eq!(st.lens, "front");
        assert_eq!(st.resolution, "720p");
        assert!(st.audio_active);
        assert!(m.get_frame_data_url("phone-cam-1").unwrap().starts_with("data:image/jpeg;base64,"));
    }

    #[test]
    fn strips_windows_extended_path_prefix() {
        assert_eq!(
            fs_browser::clean_display_path(r"\\?\C:\Users\Me\Downloads\LinkPulse"),
            r"C:\Users\Me\Downloads\LinkPulse"
        );
        assert_eq!(
            fs_browser::clean_display_path(r"\\?\UNC\server\share\file.txt"),
            r"\\server\share\file.txt"
        );
        assert_eq!(fs_browser::clean_display_path("/home/user/files"), "/home/user/files");
    }

    #[tokio::test]
    async fn accepts_transfer_encoding_chunked_upload() {
        let tmp = tempfile::tempdir().unwrap();
        let engine = LinkPulseEngine::new("TEST-PC", Some(tmp.path().to_path_buf()));
        let port = engine.start_background_services(0).await.unwrap();

        let mut s = TcpStream::connect(("127.0.0.1", port)).await.unwrap();
        let req = "POST /api/upload HTTP/1.1\r\nHost: 127.0.0.1\r\nX-File-Name: chunked.txt\r\nX-Total-Size: 11\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nHello\r\n6\r\n World\r\n0\r\n\r\n";
        s.write_all(req.as_bytes()).await.unwrap();
        let mut resp = String::new();
        s.read_to_string(&mut resp).await.unwrap();
        assert!(resp.contains("\"complete\":true"));
        assert_eq!(fs::read_to_string(tmp.path().join("chunked.txt")).unwrap(), "Hello World");
    }

    #[test]
    fn remote_binary_packet_auth_and_ping() {
        let tmp = tempfile::tempdir().unwrap();
        let store = DeviceStore::new(tmp.path().join("devices.json"));
        let pm = PairingManager::new("PC", TRANSFER_HTTP_PORT, store);
        let payload = pm.build_qr_payload("127.0.0.1".into());
        let remote = modules::remote::PcRemoteModule::new();

        // Build OP_PING packet with valid token
        let mut pkt = vec![payload.token.len() as u8];
        pkt.extend_from_slice(payload.token.as_bytes());
        pkt.push(modules::remote::OP_PING);
        let ts: u64 = 123_456_789;
        pkt.extend_from_slice(&ts.to_le_bytes());

        let reply = remote.handle_binary_packet(&pkt, &pm).expect("valid token ping reply");
        assert_eq!(reply[0], modules::remote::OP_PING);
        assert_eq!(u64::from_le_bytes(reply[1..9].try_into().unwrap()), ts);

        // Bad token must be rejected silently
        let mut bad = vec![3u8];
        bad.extend_from_slice(b"bad");
        bad.push(modules::remote::OP_PING);
        bad.extend_from_slice(&ts.to_le_bytes());
        assert!(remote.handle_binary_packet(&bad, &pm).is_none());
    }

    #[test]
    fn scrcpy_single_app_window_flags() {
        let args = ScrcpyMirrorModule::build_command_args_ext(
            "SER1",
            "eco",
            "Phone",
            Some("com.whatsapp"),
            true,
            true,
            false,
        );
        assert!(args.contains(&"--start-app=com.whatsapp".to_string()));
        assert!(args.contains(&"--new-display=1080x2400".to_string()));
        assert!(args.contains(&"--stay-awake".to_string()));
        assert!(args.contains(&"--power-off-on-close=false".to_string()));
        assert!(args.contains(&"--turn-screen-off".to_string()));
    }

    #[test]
    fn scrcpy_otg_and_stay_awake_flags() {
        let args = ScrcpyMirrorModule::build_command_args_ext(
            "SER1",
            "eco",
            "Phone",
            None,
            false,
            false,
            true,
        );
        assert_eq!(args[0], "-s");
        assert_eq!(args[1], "SER1");
        assert!(args.contains(&"--otg".to_string()));
        assert!(!args.iter().any(|a| a.starts_with("--video-bit-rate")));
    }

    #[test]
    fn store_deduplicates_same_model() {
        use crate::protocol::{now_ms, ConnectionMode, DeviceInfo};
        let tmp = tempfile::tempdir().unwrap();
        let store = DeviceStore::new(tmp.path().join("devices.json"));
        let now = now_ms();
        store.upsert(DeviceInfo {
            id: "adb-23076RN4BI".into(),
            name: "23076RN4BI".into(),
            model: "23076RN4BI".into(),
            platform: "android".into(),
            mode: ConnectionMode::Usb,
            host: "127.0.0.1".into(),
            port: TRANSFER_HTTP_PORT,
            adb_serial: Some("23076RN4BI".into()),
            battery_pct: None,
            free_bytes: None,
            total_bytes: None,
            online: false,
            paired: false,
            session_token: None,
            last_seen_ms: now - 5_000,
        });
        store.upsert(DeviceInfo {
            id: "android-23076rn4bi".into(),
            name: "Xiaomi 23076RN4BI".into(),
            model: "Xiaomi 23076RN4BI".into(),
            platform: "android".into(),
            mode: ConnectionMode::Wifi,
            host: "192.168.1.25".into(),
            port: TRANSFER_HTTP_PORT,
            adb_serial: None,
            battery_pct: Some(82),
            free_bytes: Some(10_000),
            total_bytes: Some(20_000),
            online: true,
            paired: true,
            session_token: Some("tok-123".into()),
            last_seen_ms: now,
        });
        let devices = store.list();
        assert_eq!(devices.len(), 1, "Expected duplicate model entries to merge");
        assert!(devices[0].online);
        assert_eq!(devices[0].battery_pct, Some(82));
        assert_eq!(devices[0].adb_serial.as_deref(), Some("23076RN4BI"));
    }

    #[test]
    fn store_persists_remote_tunnel_config() {
        let tmp = tempfile::tempdir().unwrap();
        let store = DeviceStore::new(tmp.path().join("devices.json"));
        let saved = store
            .save_remote_config(Some("https://pc.tailnet.ts.net/".into()), true)
            .unwrap();
        assert_eq!(saved.tunnel_url.as_deref(), Some("https://pc.tailnet.ts.net"));
        assert!(saved.tunnel_enabled);
        let loaded = store.load_settings();
        assert_eq!(loaded.tunnel_url.as_deref(), Some("https://pc.tailnet.ts.net"));
        assert!(loaded.tunnel_enabled);
    }

    #[test]
    fn pairing_token_persists_across_restart() {
        let tmp = tempfile::tempdir().unwrap();
        let path = tmp.path().join("devices.json");
        let store1 = DeviceStore::new(path.clone());
        let pm1 = PairingManager::new("PC", TRANSFER_HTTP_PORT, store1);
        let pin = pm1.current_pin();
        let res = pm1.handle_pair_request(
            PairRequest {
                pin,
                device_id: "phone-1".into(),
                device_name: "Redmi".into(),
                platform: "android".into(),
                battery_pct: None,
                free_bytes: None,
                total_bytes: None,
                adb_serial: None,
            },
            "192.168.43.1".into(),
        );
        assert!(res.paired);
        let qr1 = pm1.build_qr_payload("192.168.43.10".into()).token;

        // Simulate PC restart
        let store2 = DeviceStore::new(path);
        let pm2 = PairingManager::new("PC", TRANSFER_HTTP_PORT, store2);
        assert!(pm2.is_valid_token(&res.session_token));
        assert!(pm2.is_valid_token(&qr1));
        assert!(pairing::is_hotspot_ip("192.168.43.1"));
        assert!(pairing::is_hotspot_ip("172.20.10.2"));
    }
}
