use crate::protocol::{
    now_ms, ConnectionMode, DeviceInfo, PairRequest, PairResponse, PairingPayload,
    ADB_REVERSE_PORT, REMOTE_PORT, TRANSFER_HTTP_PORT, WEBCAM_TCP_PORT,
};
use crate::store::DeviceStore;
use rand::Rng;
use std::collections::HashMap;
use std::sync::{Arc, Mutex};

#[derive(Debug, Clone)]
pub struct PairingManager {
    pc_name: String,
    http_port: u16,
    store: DeviceStore,
    inner: Arc<Mutex<PairingState>>,
}

#[derive(Debug)]
struct PairingState {
    pin: String,
    qr_nonce: String,
    session_tokens: HashMap<String, String>, // token -> device_id
}

impl PairingManager {
    pub fn new(pc_name: impl Into<String>, http_port: u16, store: DeviceStore) -> Self {
        let mut session_tokens = HashMap::new();
        for dev in store.list() {
            if let Some(tok) = dev.session_token {
                session_tokens.insert(tok, dev.id);
            }
        }
        Self {
            pc_name: pc_name.into(),
            http_port,
            store,
            inner: Arc::new(Mutex::new(PairingState {
                pin: generate_pin(),
                qr_nonce: generate_token(),
                session_tokens,
            })),
        }
    }

    pub fn current_pin(&self) -> String {
        self.inner.lock().unwrap().pin.clone()
    }

    pub fn formatted_pin(&self) -> String {
        let pin = self.current_pin();
        if pin.len() == 6 {
            format!("{}-{}", &pin[..3], &pin[3..])
        } else {
            pin
        }
    }

    pub fn regenerate_pin(&self) -> PairingPayload {
        let mut st = self.inner.lock().unwrap();
        st.pin = generate_pin();
        st.qr_nonce = generate_token();
        drop(st);
        self.build_qr_payload(detect_local_ip().unwrap_or_else(|| "127.0.0.1".to_string()))
    }

    pub fn build_qr_payload(&self, host: String) -> PairingPayload {
        let settings = self.store.load_settings();
        let tunnel_url = if settings.tunnel_enabled {
            settings.tunnel_url
        } else {
            None
        };
        let st = self.inner.lock().unwrap();
        let pin_fmt = if st.pin.len() == 6 {
            format!("{}-{}", &st.pin[..3], &st.pin[3..])
        } else {
            st.pin.clone()
        };
        PairingPayload {
            v: 1,
            name: self.pc_name.clone(),
            host,
            port: self.http_port,
            pin: pin_fmt,
            usb_port: ADB_REVERSE_PORT,
            webcam_port: WEBCAM_TCP_PORT,
            remote_port: REMOTE_PORT,
            tunnel_url,
            token: st.qr_nonce.clone(),
        }
    }

    pub fn handle_pair_request(&self, req: PairRequest, remote_ip: String) -> PairResponse {
        let settings = self.store.load_settings();
        let tunnel_url = if settings.tunnel_enabled {
            settings.tunnel_url
        } else {
            None
        };
        let normalized = req.pin.replace(['-', ' '], "");
        let mut st = self.inner.lock().unwrap();
        if normalized != st.pin {
            return PairResponse {
                paired: false,
                peer_name: self.pc_name.clone(),
                session_token: String::new(),
                http_port: self.http_port,
                webcam_port: WEBCAM_TCP_PORT,
                remote_port: REMOTE_PORT,
                tunnel_url: None,
                message: Some("Invalid 6-digit pairing PIN".to_string()),
            };
        }

        let token = generate_token();
        st.session_tokens
            .insert(token.clone(), req.device_id.clone());
        drop(st);

        let mode = if remote_ip == "127.0.0.1" || remote_ip == "::1" {
            ConnectionMode::Usb
        } else if remote_ip.starts_with("192.168.43.") || remote_ip.starts_with("192.168.137.") {
            ConnectionMode::Hotspot
        } else {
            ConnectionMode::Wifi
        };

        let existing = self.store.get(&req.device_id);
        let device = DeviceInfo {
            id: req.device_id,
            name: req.device_name.clone(),
            model: req.device_name,
            platform: req.platform,
            host: remote_ip,
            port: TRANSFER_HTTP_PORT,
            adb_serial: req.adb_serial.or_else(|| existing.and_then(|e| e.adb_serial)),
            mode,
            battery_pct: req.battery_pct,
            free_bytes: req.free_bytes,
            total_bytes: req.total_bytes,
            session_token: Some(token.clone()),
            paired: true,
            online: true,
            last_seen_ms: now_ms(),
        };
        self.store.upsert(device);

        PairResponse {
            paired: true,
            peer_name: self.pc_name.clone(),
            session_token: token,
            http_port: self.http_port,
            webcam_port: WEBCAM_TCP_PORT,
            remote_port: REMOTE_PORT,
            tunnel_url,
            message: Some("Paired successfully".to_string()),
        }
    }

    pub fn unpair_device(&self, device_id: &str) -> bool {
        let mut st = self.inner.lock().unwrap();
        st.session_tokens.retain(|_, v| v != device_id);
        drop(st);
        self.store.remove(device_id)
    }

    pub fn is_valid_token(&self, token: &str) -> bool {
        let st = self.inner.lock().unwrap();
        st.session_tokens.contains_key(token) || token == st.qr_nonce
    }

    pub fn paired_devices(&self) -> Vec<DeviceInfo> {
        self.store.list()
    }
}

pub fn generate_pin() -> String {
    let mut rng = rand::thread_rng();
    let n: u32 = rng.gen_range(100_000..=999_999);
    n.to_string()
}

pub fn generate_token() -> String {
    let mut rng = rand::thread_rng();
    let bytes: [u8; 16] = rng.gen();
    hex::encode(bytes)
}

/// Detects the preferred outbound LAN IPv4 address without sending any packets.
pub fn detect_local_ip() -> Option<String> {
    let socket = std::net::UdpSocket::bind("0.0.0.0:0").ok()?;
    socket.connect("8.8.8.8:80").ok()?;
    let addr = socket.local_addr().ok()?;
    Some(addr.ip().to_string())
}
