use crate::fs_browser::{default_receive_dir, list_directory, sanitize_filename};
use crate::modules::ModuleRegistry;
use crate::pairing::PairingManager;
use crate::protocol::{
    guess_mime, FileCategory, PairRequest, TransferDirection, TransferItem, TransferState,
    DEFAULT_CHUNK_SIZE, PROTOCOL_VERSION, TRANSFER_HTTP_PORT,
};
use serde_json::json;
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::Instant;
use tokio::fs::{self, OpenOptions};
use tokio::io::{AsyncReadExt, AsyncSeekExt, AsyncWriteExt, SeekFrom};
use tokio::net::{TcpListener, TcpStream};

#[derive(Clone)]
pub struct TransferQueue {
    items: Arc<Mutex<HashMap<String, TransferItem>>>,
    receive_dir: PathBuf,
}

impl TransferQueue {
    pub fn new(receive_dir: Option<PathBuf>) -> Self {
        let dir = receive_dir.unwrap_or_else(default_receive_dir);
        let _ = std::fs::create_dir_all(&dir);
        Self {
            items: Arc::new(Mutex::new(HashMap::new())),
            receive_dir: dir,
        }
    }

    pub fn receive_dir(&self) -> &Path {
        &self.receive_dir
    }

    pub fn list(&self) -> Vec<TransferItem> {
        let map = self.items.lock().unwrap();
        let mut v: Vec<_> = map.values().cloned().collect();
        v.sort_by(|a, b| a.id.cmp(&b.id));
        v
    }

    pub fn upsert(&self, item: TransferItem) {
        self.items.lock().unwrap().insert(item.id.clone(), item);
    }

    pub fn set_state(&self, id: &str, state: TransferState) -> Option<TransferItem> {
        let mut map = self.items.lock().unwrap();
        if let Some(item) = map.get_mut(id) {
            item.state = state.clone();
            if matches!(state, TransferState::Paused | TransferState::Completed | TransferState::Canceled) {
                item.speed_mbps = 0.0;
            }
            return Some(item.clone());
        }
        None
    }

    pub fn set_all_paused(&self, paused: bool) -> Vec<TransferItem> {
        let mut map = self.items.lock().unwrap();
        for item in map.values_mut() {
            if paused && item.state == TransferState::Running {
                item.state = TransferState::Paused;
                item.speed_mbps = 0.0;
            } else if !paused && item.state == TransferState::Paused {
                item.state = TransferState::Running;
            }
        }
        map.values().cloned().collect()
    }

    pub fn clear_completed(&self) -> Vec<TransferItem> {
        let mut map = self.items.lock().unwrap();
        map.retain(|_, i| i.state != TransferState::Completed && i.state != TransferState::Canceled);
        let mut v: Vec<_> = map.values().cloned().collect();
        v.sort_by(|a, b| a.id.cmp(&b.id));
        v
    }

    pub fn is_paused_or_canceled(&self, id: &str) -> bool {
        self.items
            .lock()
            .unwrap()
            .get(id)
            .map(|i| matches!(i.state, TransferState::Paused | TransferState::Canceled))
            .unwrap_or(false)
    }

    pub fn get_received_bytes(&self, id: &str) -> u64 {
        self.items
            .lock()
            .unwrap()
            .get(id)
            .map(|i| i.transferred_bytes)
            .unwrap_or(0)
    }

    pub fn record_progress(&self, id: &str, transferred_bytes: u64, total_bytes: u64, speed_mbps: f64) {
        let mut map = self.items.lock().unwrap();
        if let Some(item) = map.get_mut(id) {
            item.transferred_bytes = transferred_bytes;
            item.total_bytes = total_bytes;
            item.speed_mbps = speed_mbps;
            if transferred_bytes >= total_bytes && total_bytes > 0 {
                item.state = TransferState::Completed;
                item.speed_mbps = 0.0;
            }
        }
    }
}

#[derive(Clone)]
pub struct HttpServerState {
    pub pc_name: String,
    pub pairing: PairingManager,
    pub queue: TransferQueue,
    pub modules: ModuleRegistry,
}

/// Spawns the lightweight raw-Tokio HTTP/1.1 transfer server (low RAM, zero framework bloat).
pub async fn start_http_server(bind_port: u16, state: HttpServerState) -> std::io::Result<u16> {
    let listener = TcpListener::bind(("0.0.0.0", bind_port)).await?;
    let actual_port = listener.local_addr()?.port();
    tokio::spawn(async move {
        loop {
            match listener.accept().await {
                Ok((stream, addr)) => {
                    let st = state.clone();
                    let remote_ip = addr.ip().to_string();
                    tokio::spawn(async move {
                        let _ = handle_connection(stream, remote_ip, st).await;
                    });
                }
                Err(_) => {
                    tokio::time::sleep(std::time::Duration::from_millis(50)).await;
                }
            }
        }
    });
    Ok(actual_port)
}

async fn read_http_head(stream: &mut TcpStream) -> std::io::Result<(String, HashMap<String, String>, Vec<u8>)> {
    let mut buf = Vec::with_capacity(4096);
    let mut tmp = [0u8; 2048];
    let header_end = loop {
        let n = stream.read(&mut tmp).await?;
        if n == 0 {
            return Err(std::io::Error::new(std::io::ErrorKind::UnexpectedEof, "EOF"));
        }
        buf.extend_from_slice(&tmp[..n]);
        if let Some(pos) = find_double_crlf(&buf) {
            break pos;
        }
        if buf.len() > 64 * 1024 {
            return Err(std::io::Error::new(std::io::ErrorKind::InvalidData, "Header too large"));
        }
    };

    let header_text = String::from_utf8_lossy(&buf[..header_end]).to_string();
    let leftover = buf[header_end + 4..].to_vec();
    let mut lines = header_text.split("\r\n");
    let request_line = lines.next().unwrap_or("").to_string();
    let mut headers = HashMap::new();
    for line in lines {
        if let Some((k, v)) = line.split_once(':') {
            headers.insert(k.trim().to_ascii_lowercase(), v.trim().to_string());
        }
    }
    Ok((request_line, headers, leftover))
}

fn find_double_crlf(data: &[u8]) -> Option<usize> {
    data.windows(4).position(|w| w == b"\r\n\r\n")
}

fn parse_query(query: &str) -> HashMap<String, String> {
    let mut map = HashMap::new();
    for pair in query.split('&') {
        if pair.is_empty() {
            continue;
        }
        if let Some((k, v)) = pair.split_once('=') {
            let dk = urlencoding::decode(k).map(|c| c.into_owned()).unwrap_or_else(|_| k.to_string());
            let dv = urlencoding::decode(v).map(|c| c.into_owned()).unwrap_or_else(|_| v.to_string());
            map.insert(dk, dv);
        }
    }
    map
}

fn parse_range_start(range_hdr: &str) -> u64 {
    range_hdr
        .strip_prefix("bytes=")
        .and_then(|s| s.split('-').next())
        .and_then(|n| n.trim().parse::<u64>().ok())
        .unwrap_or(0)
}

async fn write_json(stream: &mut TcpStream, status: &str, body: &serde_json::Value) -> std::io::Result<()> {
    let bytes = serde_json::to_vec(body).unwrap_or_else(|_| b"{}".to_vec());
    let resp = format!(
        "HTTP/1.1 {status}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Allow-Headers: *\r\nAccess-Control-Allow-Methods: GET, POST, OPTIONS\r\nConnection: close\r\n\r\n",
        bytes.len()
    );
    stream.write_all(resp.as_bytes()).await?;
    stream.write_all(&bytes).await?;
    stream.flush().await
}

async fn handle_connection(
    mut stream: TcpStream,
    remote_ip: String,
    state: HttpServerState,
) -> std::io::Result<()> {
    let (request_line, headers, leftover) = read_http_head(&mut stream).await?;
    let mut parts = request_line.split_whitespace();
    let method = parts.next().unwrap_or("");
    let target = parts.next().unwrap_or("/");
    let (path, query_str) = target.split_once('?').unwrap_or((target, ""));
    let query = parse_query(query_str);

    if method == "OPTIONS" {
        return write_json(&mut stream, "204 No Content", &json!({})).await;
    }

    match (method, path) {
        ("GET", "/api/ping") => {
            write_json(
                &mut stream,
                "200 OK",
                &json!({ "ok": true, "app": "LinkPulse", "version": PROTOCOL_VERSION }),
            )
            .await
        }
        ("GET", "/api/info") => {
            write_json(
                &mut stream,
                "200 OK",
                &json!({
                    "name": state.pc_name,
                    "platform": std::env::consts::OS,
                    "version": PROTOCOL_VERSION,
                    "http_port": TRANSFER_HTTP_PORT,
                    "receive_dir": state.queue.receive_dir().to_string_lossy(),
                    "modules": state.modules.list_statuses(),
                }),
            )
            .await
        }
        ("POST", "/api/pair") => {
            let content_len = headers
                .get("content-length")
                .and_then(|s| s.parse::<usize>().ok())
                .unwrap_or(0)
                .min(64 * 1024);
            let mut body = leftover;
            while body.len() < content_len {
                let mut tmp = vec![0u8; (content_len - body.len()).min(4096)];
                let n = stream.read(&mut tmp).await?;
                if n == 0 {
                    break;
                }
                body.extend_from_slice(&tmp[..n]);
            }
            let req: PairRequest = match serde_json::from_slice(&body[..body.len().min(content_len)]) {
                Ok(r) => r,
                Err(e) => {
                    return write_json(&mut stream, "400 Bad Request", &json!({ "error": e.to_string() })).await;
                }
            };
            let res = state.pairing.handle_pair_request(req, remote_ip);
            let status = if res.paired { "200 OK" } else { "401 Unauthorized" };
            write_json(&mut stream, status, &serde_json::to_value(res).unwrap()).await
        }
        ("GET", "/api/files") => {
            let raw_dir = query
                .get("path")
                .cloned()
                .unwrap_or_else(|| state.queue.receive_dir().to_string_lossy().to_string());
            let show_hidden = query
                .get("show_hidden")
                .map(|v| v == "true" || v == "1")
                .unwrap_or(true);
            let category = query.get("category").and_then(|c| match c.as_str() {
                "photos" => Some(FileCategory::Photos),
                "videos" => Some(FileCategory::Videos),
                "audio" => Some(FileCategory::Audio),
                "documents" => Some(FileCategory::Documents),
                "hidden" => Some(FileCategory::Hidden),
                "all" | "" => Some(FileCategory::All),
                _ => None,
            });
            match list_directory(Path::new(&raw_dir), show_hidden, category) {
                Ok(listing) => write_json(&mut stream, "200 OK", &serde_json::to_value(listing).unwrap()).await,
                Err(e) => write_json(&mut stream, "404 Not Found", &json!({ "error": e.to_string() })).await,
            }
        }
        ("GET", "/api/download") => {
            let Some(file_path) = query.get("path") else {
                return write_json(&mut stream, "400 Bad Request", &json!({ "error": "Missing path" })).await;
            };
            let path_buf = PathBuf::from(file_path);
            let mut file = match fs::File::open(&path_buf).await {
                Ok(f) => f,
                Err(e) => {
                    return write_json(&mut stream, "404 Not Found", &json!({ "error": e.to_string() })).await;
                }
            };
            let meta = file.metadata().await?;
            let total = meta.len();
            let start = headers
                .get("range")
                .map(|r| parse_range_start(r))
                .unwrap_or(0)
                .min(total);
            let remaining = total.saturating_sub(start);
            file.seek(SeekFrom::Start(start)).await?;
            let name = path_buf
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or("file.bin");
            let mime = guess_mime(name);

            let hdr = if start > 0 {
                format!(
                    "HTTP/1.1 206 Partial Content\r\nContent-Type: {mime}\r\nAccept-Ranges: bytes\r\nContent-Range: bytes {start}-{}/{total}\r\nContent-Length: {remaining}\r\nContent-Disposition: attachment; filename=\"{name}\"\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n",
                    total.saturating_sub(1)
                )
            } else {
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: {mime}\r\nAccept-Ranges: bytes\r\nContent-Length: {total}\r\nContent-Disposition: attachment; filename=\"{name}\"\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
                )
            };
            stream.write_all(hdr.as_bytes()).await?;

            // Stream in 1 MB chunks to maintain low RAM on i3-2130 / 8 GB PC
            let mut buf = vec![0u8; DEFAULT_CHUNK_SIZE];
            loop {
                let n = file.read(&mut buf).await?;
                if n == 0 {
                    break;
                }
                stream.write_all(&buf[..n]).await?;
            }
            stream.flush().await
        }
        ("GET", "/api/upload/status") => {
            let id = query.get("id").cloned().unwrap_or_default();
            let received = state.queue.get_received_bytes(&id);
            write_json(
                &mut stream,
                "200 OK",
                &json!({ "transfer_id": id, "received_bytes": received }),
            )
            .await
        }
        ("POST", "/api/upload") => {
            let raw_name = headers
                .get("x-file-name")
                .cloned()
                .unwrap_or_else(|| "upload.bin".to_string());
            let decoded_name = urlencoding::decode(&raw_name)
                .map(|c| c.into_owned())
                .unwrap_or(raw_name);
            let safe_name = sanitize_filename(&decoded_name);
            let target_dir = headers
                .get("x-target-dir")
                .map(PathBuf::from)
                .unwrap_or_else(|| state.queue.receive_dir().to_path_buf());
            let _ = fs::create_dir_all(&target_dir).await;
            let target_path = target_dir.join(&safe_name);

            let offset = headers
                .get("x-offset")
                .and_then(|s| s.parse::<u64>().ok())
                .unwrap_or(0);
            let total_size = headers
                .get("x-total-size")
                .and_then(|s| s.parse::<u64>().ok())
                .unwrap_or(0);
            let content_len = headers
                .get("content-length")
                .and_then(|s| s.parse::<u64>().ok())
                .unwrap_or(0);
            let transfer_id = headers
                .get("x-transfer-id")
                .cloned()
                .unwrap_or_else(|| format!("rx-{}", crate::protocol::now_ms()));

            state.queue.upsert(TransferItem {
                id: transfer_id.clone(),
                name: safe_name.clone(),
                source_path: remote_ip.clone(),
                target_path: target_path.to_string_lossy().to_string(),
                direction: TransferDirection::Download,
                total_bytes: if total_size > 0 { total_size } else { offset + content_len },
                transferred_bytes: offset,
                speed_mbps: 0.0,
                state: TransferState::Running,
                device_id: remote_ip.clone(),
                error: None,
            });

            let mut file = OpenOptions::new()
                .create(true)
                .write(true)
                .open(&target_path)
                .await?;
            file.seek(SeekFrom::Start(offset)).await?;

            let mut received = offset;
            let mut remaining = content_len;
            let started = Instant::now();
            let mut session_bytes: u64 = 0;

            if !leftover.is_empty() {
                let take = (leftover.len() as u64).min(remaining) as usize;
                file.write_all(&leftover[..take]).await?;
                received += take as u64;
                session_bytes += take as u64;
                remaining -= take as u64;
            }

            let mut buf = vec![0u8; DEFAULT_CHUNK_SIZE];
            while remaining > 0 {
                let to_read = (buf.len() as u64).min(remaining) as usize;
                let n = stream.read(&mut buf[..to_read]).await?;
                if n == 0 {
                    break;
                }
                file.write_all(&buf[..n]).await?;
                received += n as u64;
                session_bytes += n as u64;
                remaining -= n as u64;

                let secs = started.elapsed().as_secs_f64().max(0.001);
                let speed_mbps = (session_bytes as f64 / (1024.0 * 1024.0)) / secs;
                state.queue.record_progress(
                    &transfer_id,
                    received,
                    total_size.max(received),
                    (speed_mbps * 10.0).round() / 10.0,
                );
            }
            file.flush().await?;

            let complete = total_size == 0 || received >= total_size;
            if complete {
                state.queue.set_state(&transfer_id, TransferState::Completed);
            }

            write_json(
                &mut stream,
                "200 OK",
                &json!({
                    "transfer_id": transfer_id,
                    "name": safe_name,
                    "received_bytes": received,
                    "total_bytes": total_size.max(received),
                    "complete": complete
                }),
            )
            .await
        }
        _ => write_json(&mut stream, "404 Not Found", &json!({ "error": "Unknown route" })).await,
    }
}
