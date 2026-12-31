use crate::protocol::{
    now_ms, ConnectionMode, DeviceInfo, DiscoveryBeacon, DISCOVERY_UDP_PORT, PROTOCOL_MAGIC,
    PROTOCOL_VERSION, TRANSFER_HTTP_PORT,
};
use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tokio::net::UdpSocket;

/// Lightweight UDP LAN/Hotspot discovery service (port 47777).
/// Pairs cleanly with Android NSD (`_linkpulse._tcp.local.`) and UDP broadcast.
#[derive(Clone)]
pub struct DiscoveryService {
    device_id: String,
    device_name: String,
    http_port: u16,
    discovered: Arc<Mutex<HashMap<String, DeviceInfo>>>,
}

impl DiscoveryService {
    pub fn new(device_id: impl Into<String>, device_name: impl Into<String>, http_port: u16) -> Self {
        Self {
            device_id: device_id.into(),
            device_name: device_name.into(),
            http_port,
            discovered: Arc::new(Mutex::new(HashMap::new())),
        }
    }

    pub fn local_beacon(&self) -> DiscoveryBeacon {
        DiscoveryBeacon {
            magic: PROTOCOL_MAGIC.to_string(),
            device_id: self.device_id.clone(),
            device_name: self.device_name.clone(),
            device_type: "windows".to_string(),
            http_port: self.http_port,
            version: PROTOCOL_VERSION.to_string(),
            capabilities: vec![
                "files".into(),
                "hidden_files".into(),
                "chunked_transfer".into(),
                "usb_adb".into(),
            ],
            modes: vec!["usb".into(), "wifi".into(), "hotspot".into()],
            battery_pct: None,
            free_bytes: None,
            model: None,
        }
    }

    pub fn discovered_devices(&self) -> Vec<DeviceInfo> {
        let now = now_ms();
        let mut map = self.discovered.lock().unwrap();
        for dev in map.values_mut() {
            dev.online = now.saturating_sub(dev.last_seen_ms) < 15_000;
        }
        map.values().cloned().collect()
    }

    pub fn record_beacon(&self, beacon: DiscoveryBeacon, addr: SocketAddr) {
        if beacon.magic != PROTOCOL_MAGIC || beacon.device_id == self.device_id {
            return;
        }
        let host = addr.ip().to_string();
        let mode = if host.starts_with("192.168.43.") || host.starts_with("192.168.137.") {
            ConnectionMode::Hotspot
        } else {
            ConnectionMode::Wifi
        };

        let mut map = self.discovered.lock().unwrap();
        map.insert(
            beacon.device_id.clone(),
            DeviceInfo {
                id: beacon.device_id,
                name: beacon.device_name.clone(),
                model: beacon.model.unwrap_or(beacon.device_name),
                platform: beacon.device_type,
                host,
                port: if beacon.http_port == 0 {
                    TRANSFER_HTTP_PORT
                } else {
                    beacon.http_port
                },
                mode,
                battery_pct: beacon.battery_pct.unwrap_or(100),
                free_bytes: beacon.free_bytes.unwrap_or(0),
                paired: false,
                online: true,
                last_seen_ms: now_ms(),
            },
        );
    }

    /// Starts async UDP beacon broadcasting + listener on port 47777.
    pub fn spawn(&self) -> tokio::task::JoinHandle<()> {
        let this = self.clone();
        tokio::spawn(async move {
            let bind_addr = format!("0.0.0.0:{DISCOVERY_UDP_PORT}");
            let socket = match UdpSocket::bind(&bind_addr).await {
                Ok(s) => s,
                Err(_) => return,
            };
            let _ = socket.set_broadcast(true);
            let socket = Arc::new(socket);

            // Receiver task
            let rx_sock = socket.clone();
            let rx_svc = this.clone();
            let _rx_task = tokio::spawn(async move {
                let mut buf = [0u8; 4096];
                loop {
                    match rx_sock.recv_from(&mut buf).await {
                        Ok((len, addr)) => {
                            if let Ok(beacon) = serde_json::from_slice::<DiscoveryBeacon>(&buf[..len])
                            {
                                rx_svc.record_beacon(beacon, addr);
                            }
                        }
                        Err(_) => {
                            tokio::time::sleep(Duration::from_millis(500)).await;
                        }
                    }
                }
            });

            // Broadcaster loop (every 3 seconds — negligible CPU/battery)
            let tx_addr = format!("255.255.255.255:{DISCOVERY_UDP_PORT}");
            loop {
                if let Ok(payload) = serde_json::to_vec(&this.local_beacon()) {
                    let _ = socket.send_to(&payload, &tx_addr).await;
                }
                tokio::time::sleep(Duration::from_secs(3)).await;
            }
        })
    }
}
