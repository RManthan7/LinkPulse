use crate::fs_browser::{clean_display_path, default_receive_dir, list_directory, sanitize_filename};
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
use std::time::{Duration, Instant};
use tokio::fs::{self, OpenOptions};
use tokio::io::{AsyncReadExt, AsyncSeekExt, AsyncWriteExt, SeekFrom};
use tokio::net::{TcpListener, TcpStream};

#[derive(Clone)]
pub struct TransferQueue {
    items: Arc<Mutex<HashMap<String, TransferItem>>>,
    receive_dir: Arc<Mutex<PathBuf>>,
}

impl TransferQueue {
    pub fn new(receive_dir: Option<PathBuf>) -> Self {
        let dir = receive_dir.unwrap_or_else(default_receive_dir);
        let _ = std::fs::create_dir_all(&dir);
        Self {
            items: Arc::new(Mutex::new(HashMap::new())),
            receive_dir: Arc::new(Mutex::new(dir)),
        }
    }

    pub fn receive_dir(&self) -> PathBuf {
        self.receive_dir.lock().unwrap().clone()
    }

    pub fn set_receive_dir(&self, new_dir: PathBuf) -> std::io::Result<String> {
        std::fs::create_dir_all(&new_dir)?;
        let clean = clean_display_path(&new_dir.to_string_lossy());
        *self.receive_dir.lock().unwrap() = PathBuf::from(&clean);
        Ok(clean)
    }

    pub fn list(&self) -> Vec<TransferItem> {
        let map = self.items.lock().unwrap();
        let mut v: Vec<_> = map.values().cloned().collect();
        v.sort_by(|a, b| b.id.cmp(&a.id));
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
        v.sort_by(|a, b| b.id.cmp(&a.id));
        v
    }

    pub fn cancel_and_clear_all(&self) -> Vec<TransferItem> {
        let mut map = self.items.lock().unwrap();
        for item in map.values_mut() {
            item.state = TransferState::Canceled;
            item.speed_mbps = 0.0;
        }
        map.clear();
        Vec::new()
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

    pub fn mark_failed(&self, id: &str, err: String) {
        let mut map = self.items.lock().unwrap();
        if let Some(item) = map.get_mut(id) {
            item.state = TransferState::Failed;
            item.speed_mbps = 0.0;
            item.error = Some(err);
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

/// Spawns the lightweight raw-Tokio HTTP/1.1 transfer server (low RAM, TCP_NODELAY, generous timeouts).
pub async fn start_http_server(bind_port: u16, state: HttpServerState) -> std::io::Result<u16> {
    let listener = TcpListener::bind(("0.0.0.0", bind_port)).await?;
    let actual_port = listener.local_addr()?.port();
    tokio::spawn(async move {
        loop {
            match listener.accept().await {
                Ok((stream, addr)) => {
                    let _ = stream.set_nodelay(true);
                    let st = state.clone();
                    let remote_ip = addr.ip().to_string();
                    tokio::spawn(async move {
                        let _ = handle_connection(stream, remote_ip, st).await;
                    });
                }
                Err(_) => {
                    tokio::time::sleep(Duration::from_millis(50)).await;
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
        let n = tokio::time::timeout(Duration::from_secs(30), stream.read(&mut tmp))
            .await
            .map_err(|_| std::io::Error::new(std::io::ErrorKind::TimedOut, "Header read timeout"))??;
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
    stream.flush().await?;
    let _ = stream.shutdown().await;
    Ok(())
}

async fn read_chunked_body_to_file(
    stream: &mut TcpStream,
    file: &mut fs::File,
    initial: &[u8],
    on_bytes: impl Fn(u64),
) -> std::io::Result<u64> {
    let mut pending = initial.to_vec();
    let mut total_written: u64 = 0;
    let mut tmp = vec![0u8; 64 * 1024];

    loop {
        // Ensure we have CRLF for chunk size line
        while !pending.windows(2).any(|w| w == b"\r\n") {
            let n = tokio::time::timeout(Duration::from_secs(60), stream.read(&mut tmp))
                .await
                .map_err(|_| std::io::Error::new(std::io::ErrorKind::TimedOut, "Chunk read timeout"))??;
            if n == 0 {
                return Ok(total_written);
            }
            pending.extend_from_slice(&tmp[..n]);
        }
        let crlf = pending.windows(2).position(|w| w == b"\r\n").unwrap();
        let size_line = String::from_utf8_lossy(&pending[..crlf]);
        let size_hex = size_line.split(';').next().unwrap_or("0").trim();
        let chunk_size = usize::from_str_radix(size_hex, 16).unwrap_or(0);
        pending.drain(..crlf + 2);
        if chunk_size == 0 {
            break;
        }
        let mut need = chunk_size;
        while need > 0 {
            if pending.is_empty() {
                let n = tokio::time::timeout(Duration::from_secs(60), stream.read(&mut tmp))
                    .await
                    .map_err(|_| std::io::Error::new(std::io::ErrorKind::TimedOut, "Chunk body timeout"))??;
                if n == 0 {
                    return Ok(total_written);
                }
                pending.extend_from_slice(&tmp[..n]);
            }
            let take = need.min(pending.len());
            file.write_all(&pending[..take]).await?;
            pending.drain(..take);
            need -= take;
            total_written += take as u64;
            on_bytes(total_written);
        }
        // Consume trailing CRLF after chunk payload
        while pending.len() < 2 {
            let n = stream.read(&mut tmp).await?;
            if n == 0 {
                break;
            }
            pending.extend_from_slice(&tmp[..n]);
        }
        if pending.len() >= 2 && &pending[..2] == b"\r\n" {
            pending.drain(..2);
        }
    }
    Ok(total_written)
}

fn is_authorized(remote_ip: &str, headers: &HashMap<String, String>, state: &HttpServerState) -> bool {
    // Allow loopback (local WebView2 MJPEG & USB ADB reverse tunnel)
    if remote_ip == "127.0.0.1" || remote_ip == "::1" || remote_ip == "::ffff:127.0.0.1" {
        return true;
    }
    headers
        .get("x-linkpulse-token")
        .map(|tok| state.pairing.is_valid_token(tok.trim()))
        .unwrap_or(false)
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
                &json!({ "ok": true, "app": "LinkPulse", "version": PROTOCOL_VERSION, "ts_ms": crate::protocol::now_ms() }),
            )
            .await
        }
        ("GET", "/api/webcam/stream") => {
            if !is_authorized(&remote_ip, &headers, &state) {
                return write_json(&mut stream, "401 Unauthorized", &json!({ "error": "Pairing token required" })).await;
            }
            let device_id = query.get("device_id").cloned().unwrap_or_default();
            let (first, rx_opt) = state.modules.webcam.subscribe_frames(&device_id);
            let hdr = "HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=frame\r\nCache-Control: no-cache, no-store, must-revalidate\r\nPragma: no-cache\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n";
            stream.write_all(hdr.as_bytes()).await?;

            let write_mjpeg_frame = |jpeg: &[u8]| -> Vec<u8> {
                let mut part = format!(
                    "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: {}\r\n\r\n",
                    jpeg.len()
                )
                .into_bytes();
                part.extend_from_slice(jpeg);
                part.extend_from_slice(b"\r\n");
                part
            };

            if let Some(jpeg) = first {
                if stream.write_all(&write_mjpeg_frame(&jpeg)).await.is_err() {
                    return Ok(());
                }
                let _ = stream.flush().await;
            }

            if let Some(mut rx) = rx_opt {
                loop {
                    match tokio::time::timeout(Duration::from_secs(10), rx.recv()).await {
                        Ok(Ok(jpeg)) => {
                            if stream.write_all(&write_mjpeg_frame(&jpeg)).await.is_err() {
                                break;
                            }
                            let _ = stream.flush().await;
                        }
                        Ok(Err(tokio::sync::broadcast::error::RecvError::Lagged(_))) => continue,
                        _ => break,
                    }
                }
            }
            Ok(())
        }
        ("POST", "/api/remote") => {
            if !is_authorized(&remote_ip, &headers, &state) {
                return write_json(&mut stream, "401 Unauthorized", &json!({ "error": "Pairing token required" })).await;
            }
            let content_len = headers
                .get("content-length")
                .and_then(|s| s.parse::<usize>().ok())
                .unwrap_or(0)
                .min(32 * 1024);
            let mut body = leftover;
            while body.len() < content_len {
                let mut tmp = vec![0u8; (content_len - body.len()).min(2048)];
                let n = stream.read(&mut tmp).await?;
                if n == 0 {
                    break;
                }
                body.extend_from_slice(&tmp[..n]);
            }
            let v: serde_json::Value = match serde_json::from_slice(&body[..body.len().min(content_len)]) {
                Ok(val) => val,
                Err(e) => {
                    return write_json(&mut stream, "400 Bad Request", &json!({ "error": e.to_string() })).await;
                }
            };
            let action = v.get("action").and_then(|a| a.as_str()).unwrap_or("");
            let dx = v.get("dx").and_then(|n| n.as_f64()).unwrap_or(0.0);
            let dy = v.get("dy").and_then(|n| n.as_f64()).unwrap_or(0.0);
            let button = v.get("button").and_then(|b| b.as_str()).unwrap_or("left");
            let text = v.get("text").and_then(|t| t.as_str());
            match state.modules.remote.execute_action(action, dx, dy, button, text) {
                Ok(msg) => write_json(&mut stream, "200 OK", &json!({ "ok": true, "message": msg })).await,
                Err(err) => write_json(&mut stream, "400 Bad Request", &json!({ "ok": false, "error": err })).await,
            }
        }
        ("GET", "/api/clipboard") => {
            if !is_authorized(&remote_ip, &headers, &state) {
                return write_json(&mut stream, "401 Unauthorized", &json!({ "error": "Pairing token required" })).await;
            }
            match state.modules.remote.get_clipboard_text() {
                Ok(text) => write_json(&mut stream, "200 OK", &json!({ "ok": true, "text": text })).await,
                Err(e) => write_json(&mut stream, "500 Internal Server Error", &json!({ "ok": false, "error": e })).await,
            }
        }
        ("POST", "/api/clipboard") => {
            if !is_authorized(&remote_ip, &headers, &state) {
                return write_json(&mut stream, "401 Unauthorized", &json!({ "error": "Pairing token required" })).await;
            }
            let content_len = headers
                .get("content-length")
                .and_then(|s| s.parse::<usize>().ok())
                .unwrap_or(0)
                .min(256 * 1024);
            let mut body = leftover;
            while body.len() < content_len {
                let mut tmp = vec![0u8; (content_len - body.len()).min(4096)];
                let n = stream.read(&mut tmp).await?;
                if n == 0 {
                    break;
                }
                body.extend_from_slice(&tmp[..n]);
            }
            let v: serde_json::Value = match serde_json::from_slice(&body[..body.len().min(content_len)]) {
                Ok(val) => val,
                Err(e) => {
                    return write_json(&mut stream, "400 Bad Request", &json!({ "error": e.to_string() })).await;
                }
            };
            let text = v.get("text").and_then(|t| t.as_str()).unwrap_or("");
            match state.modules.remote.set_clipboard_text(text) {
                Ok(()) => write_json(&mut stream, "200 OK", &json!({ "ok": true, "chars": text.chars().count() })).await,
                Err(e) => write_json(&mut stream, "500 Internal Server Error", &json!({ "ok": false, "error": e })).await,
            }
        }
        ("GET", "/api/info") => {
            let dir = state.queue.receive_dir();
            write_json(
                &mut stream,
                "200 OK",
                &json!({
                    "name": state.pc_name,
                    "platform": std::env::consts::OS,
                    "version": PROTOCOL_VERSION,
                    "http_port": TRANSFER_HTTP_PORT,
                    "receive_dir": clean_display_path(&dir.to_string_lossy()),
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
            if !is_authorized(&remote_ip, &headers, &state) {
                return write_json(&mut stream, "401 Unauthorized", &json!({ "error": "Pairing token required" })).await;
            }
            let raw_dir = query
                .get("path")
                .filter(|s| !s.trim().is_empty())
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
            if !is_authorized(&remote_ip, &headers, &state) {
                return write_json(&mut stream, "401 Unauthorized", &json!({ "error": "Pairing token required" })).await;
            }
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

            let mut buf = vec![0u8; DEFAULT_CHUNK_SIZE];
            loop {
                let n = file.read(&mut buf).await?;
                if n == 0 {
                    break;
                }
                stream.write_all(&buf[..n]).await?;
            }
            stream.flush().await?;
            let _ = stream.shutdown().await;
            Ok(())
        }
        ("GET", "/api/upload/status") => {
            if !is_authorized(&remote_ip, &headers, &state) {
                return write_json(&mut stream, "401 Unauthorized", &json!({ "error": "Pairing token required" })).await;
            }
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
            if !is_authorized(&remote_ip, &headers, &state) {
                return write_json(&mut stream, "401 Unauthorized", &json!({ "error": "Pairing token required" })).await;
            }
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
                .filter(|s| !s.trim().is_empty())
                .map(PathBuf::from)
                .unwrap_or_else(|| state.queue.receive_dir());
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
            let is_chunked = headers
                .get("transfer-encoding")
                .map(|v| v.to_ascii_lowercase().contains("chunked"))
                .unwrap_or(false);
            let content_len = headers
                .get("content-length")
                .and_then(|s| s.parse::<u64>().ok())
                .unwrap_or(0);
            let transfer_id = headers
                .get("x-transfer-id")
                .cloned()
                .unwrap_or_else(|| format!("rx-{}", crate::protocol::now_ms()));

            let initial_total = if total_size > 0 {
                total_size
            } else {
                offset + content_len
            };

            state.queue.upsert(TransferItem {
                id: transfer_id.clone(),
                name: safe_name.clone(),
                source_path: remote_ip.clone(),
                target_path: clean_display_path(&target_path.to_string_lossy()),
                direction: TransferDirection::Download,
                total_bytes: initial_total,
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

            let started = Instant::now();
            let mut received = offset;

            if is_chunked {
                let q = state.queue.clone();
                let tid = transfer_id.clone();
                let written = read_chunked_body_to_file(&mut stream, &mut file, &leftover, |w| {
                    let secs = started.elapsed().as_secs_f64().max(0.001);
                    let speed = (w as f64 / (1024.0 * 1024.0)) / secs;
                    q.record_progress(&tid, offset + w, total_size.max(offset + w), (speed * 10.0).round() / 10.0);
                })
                .await?;
                received += written;
            } else {
                let mut remaining = content_len;
                let mut session_bytes: u64 = 0;

                if !leftover.is_empty() && remaining > 0 {
                    let take = (leftover.len() as u64).min(remaining) as usize;
                    file.write_all(&leftover[..take]).await?;
                    received += take as u64;
                    session_bytes += take as u64;
                    remaining -= take as u64;
                }

                let mut buf = vec![0u8; DEFAULT_CHUNK_SIZE];
                while remaining > 0 {
                    let to_read = (buf.len() as u64).min(remaining) as usize;
                    let n = tokio::time::timeout(Duration::from_secs(60), stream.read(&mut buf[..to_read]))
                        .await
                        .map_err(|_| std::io::Error::new(std::io::ErrorKind::TimedOut, "Upload read timeout"))??;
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
