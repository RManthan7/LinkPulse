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
        let settings = store.load_settings();
        let mut session_tokens = settings.saved_tokens.clone();
        for dev in store.list() {
            if let Some(tok) = dev.session_token {
                session_tokens.insert(tok, dev.id);
            }
        }
        let qr_nonce = settings
            .qr_nonce
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(generate_token);
        let _ = store.save_pairing_tokens(&qr_nonce, &session_tokens);
        Self {
            pc_name: pc_name.into(),
            http_port,
            store,
            inner: Arc::new(Mutex::new(PairingState {
                pin: generate_pin(),
                qr_nonce,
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
        // Rotate PIN only — preserve qr_nonce & existing device session tokens so paired phones stay authenticated!
        let mut st = self.inner.lock().unwrap();
        st.pin = generate_pin();
        drop(st);
        self.build_qr_payload(detect_preferred_ip())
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

        // Reuse existing device token if already paired so parallel sessions never break each other
        let existing = self.store.get(&req.device_id);
        let token = existing
            .as_ref()
            .and_then(|e| e.session_token.clone())
            .filter(|t| !t.trim().is_empty())
            .unwrap_or_else(generate_token);
        st.session_tokens
            .insert(token.clone(), req.device_id.clone());
        let _ = self.store.save_pairing_tokens(&st.qr_nonce, &st.session_tokens);
        drop(st);

        let mode = if remote_ip == "127.0.0.1" || remote_ip == "::1" {
            ConnectionMode::Usb
        } else if is_hotspot_ip(&remote_ip) {
            ConnectionMode::Hotspot
        } else {
            ConnectionMode::Wifi
        };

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
        let _ = self.store.save_pairing_tokens(&st.qr_nonce, &st.session_tokens);
        drop(st);
        self.store.remove(device_id)
    }

    pub fn is_valid_token(&self, token: &str) -> bool {
        if token.is_empty() {
            return false;
        }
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

/// Returns true if an IPv4 address belongs to common Android/Windows/iOS/Linux mobile hotspot subnets.
pub fn is_hotspot_ip(ip: &str) -> bool {
    ip.starts_with("192.168.43.")
        || ip.starts_with("192.168.137.")
        || ip.starts_with("192.168.42.")
        || ip.starts_with("192.168.44.")
        || ip.starts_with("172.20.10.")
        || ip.starts_with("10.42.")
}

/// Returns true if an IPv4 address belongs to common Bluetooth PAN tethering subnets.
pub fn is_bluetooth_pan_ip(ip: &str) -> bool {
    ip.starts_with("192.168.44.") || ip.starts_with("169.254.")
}

/// Detects all reachable local IPv4 addresses across LAN/Wi-Fi, Hotspot, and Bluetooth PAN without sending packets.
pub fn detect_all_local_ips() -> Vec<String> {
    let mut found = Vec::new();
    for target in [
        "8.8.8.8:80",
        "192.168.1.1:80",
        "192.168.0.1:80",
        "192.168.43.1:80",
        "192.168.137.1:80",
        "192.168.44.1:80",
        "192.168.42.1:80",
        "172.20.10.1:80",
        "10.42.0.1:80",
    ] {
        if let Ok(socket) = std::net::UdpSocket::bind("0.0.0.0:0") {
            if socket.connect(target).is_ok() {
                if let Ok(addr) = socket.local_addr() {
                    let ip = addr.ip().to_string();
                    if ip != "0.0.0.0" && ip != "127.0.0.1" && !found.contains(&ip) {
                        found.push(ip);
                    }
                }
            }
        }
    }
    found
}

/// Detects the preferred outbound LAN, Hotspot, or Bluetooth PAN IPv4 address without sending any packets.
pub fn detect_local_ip() -> Option<String> {
    detect_all_local_ips().into_iter().next()
}

pub fn detect_preferred_ip() -> String {
    detect_local_ip().unwrap_or_else(|| "127.0.0.1".to_string())
}
