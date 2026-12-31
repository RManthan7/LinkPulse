use crate::fs_browser::sanitize_filename;
use crate::protocol::{
    DirectoryListing, FileCategory, TransferDirection, TransferItem, TransferState,
    DEFAULT_CHUNK_SIZE,
};
use crate::transfer::TransferQueue;
use std::path::PathBuf;
use std::time::Instant;
use tokio::fs::{self, OpenOptions};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;

/// Performs a lightweight raw-Tokio HTTP GET request and returns `(status_code, body_bytes)`.
async fn http_get_raw(host: &str, port: u16, target: &str) -> Result<(u16, Vec<u8>), String> {
    let addr = format!("{host}:{port}");
    let mut stream = TcpStream::connect(&addr)
        .await
        .map_err(|e| format!("Cannot connect to {addr}: {e}"))?;
    let req = format!(
        "GET {target} HTTP/1.1\r\nHost: {host}\r\nConnection: close\r\n\r\n"
    );
    stream
        .write_all(req.as_bytes())
        .await
        .map_err(|e| format!("Write error: {e}"))?;

    let mut raw = Vec::new();
    stream
        .read_to_end(&mut raw)
        .await
        .map_err(|e| format!("Read error: {e}"))?;
    let sep = raw
        .windows(4)
        .position(|w| w == b"\r\n\r\n")
        .ok_or_else(|| "Malformed HTTP response".to_string())?;
    let header_str = String::from_utf8_lossy(&raw[..sep]);
    let status_code = header_str
        .lines()
        .next()
        .and_then(|l| l.split_whitespace().nth(1))
        .and_then(|s| s.parse::<u16>().ok())
        .unwrap_or(500);
    Ok((status_code, raw[sep + 4..].to_vec()))
}

pub async fn http_post_json(host: &str, port: u16, target: &str, json_body: &str) -> Result<(u16, String), String> {
    let addr = format!("{host}:{port}");
    let mut stream = TcpStream::connect(&addr)
        .await
        .map_err(|e| format!("Cannot connect to {addr}: {e}"))?;
    let body_bytes = json_body.as_bytes();
    let req = format!(
        "POST {target} HTTP/1.1\r\nHost: {host}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
        body_bytes.len()
    );
    stream.write_all(req.as_bytes()).await.map_err(|e| e.to_string())?;
    stream.write_all(body_bytes).await.map_err(|e| e.to_string())?;
    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).await.map_err(|e| e.to_string())?;
    let sep = raw
        .windows(4)
        .position(|w| w == b"\r\n\r\n")
        .ok_or_else(|| "Malformed HTTP response".to_string())?;
    let header_str = String::from_utf8_lossy(&raw[..sep]);
    let status_code = header_str
        .lines()
        .next()
        .and_then(|l| l.split_whitespace().nth(1))
        .and_then(|s| s.parse::<u16>().ok())
        .unwrap_or(500);
    Ok((status_code, String::from_utf8_lossy(&raw[sep + 4..]).to_string()))
}

pub async fn fetch_phone_info(host: &str, port: u16) -> Result<serde_json::Value, String> {
    let (status, body) = http_get_raw(host, port, "/api/info").await?;
    if status != 200 {
        return Err(format!("Phone /api/info returned HTTP {status}"));
    }
    serde_json::from_slice(&body).map_err(|e| e.to_string())
}

pub async fn fetch_phone_files(
    host: &str,
    port: u16,
    path: &str,
    show_hidden: bool,
    category: Option<FileCategory>,
) -> Result<DirectoryListing, String> {
    let enc_path = urlencoding::encode(path);
    let cat_str = match category.unwrap_or(FileCategory::All) {
        FileCategory::Photos => "photos",
        FileCategory::Videos => "videos",
        FileCategory::Audio => "audio",
        FileCategory::Documents => "documents",
        FileCategory::Hidden => "hidden",
        FileCategory::Other => "other",
        FileCategory::All => "all",
    };
    let target = format!(
        "/api/files?path={enc_path}&show_hidden={show_hidden}&category={cat_str}"
    );
    let (status, body) = http_get_raw(host, port, &target).await?;
    if status != 200 {
        return Err(format!("Phone /api/files returned HTTP {status}"));
    }
    serde_json::from_slice(&body).map_err(|e| format!("Invalid phone listing JSON: {e}"))
}

/// Streams a file from the paired Android phone to PC Downloads/LinkPulse with real Pause/Resume.
pub async fn download_from_phone(
    queue: TransferQueue,
    device_id: String,
    host: String,
    port: u16,
    remote_path: String,
    file_name: String,
    total_size: u64,
    transfer_id: String,
) -> Result<PathBuf, String> {
    let safe_name = sanitize_filename(&file_name);
    let target_path = queue.receive_dir().join(&safe_name);
    let existing_len = fs::metadata(&target_path).await.map(|m| m.len()).unwrap_or(0);
    let offset = if existing_len < total_size { existing_len } else { 0 };

    queue.upsert(TransferItem {
        id: transfer_id.clone(),
        name: safe_name.clone(),
        source_path: remote_path.clone(),
        target_path: target_path.to_string_lossy().to_string(),
        direction: TransferDirection::Download,
        total_bytes: total_size,
        transferred_bytes: offset,
        speed_mbps: 0.0,
        state: TransferState::Running,
        device_id,
        error: None,
    });

    let enc_path = urlencoding::encode(&remote_path);
    let mut stream = TcpStream::connect(format!("{host}:{port}"))
        .await
        .map_err(|e| e.to_string())?;
    let req = format!(
        "GET /api/download?path={enc_path} HTTP/1.1\r\nHost: {host}\r\nRange: bytes={offset}-\r\nConnection: close\r\n\r\n"
    );
    stream.write_all(req.as_bytes()).await.map_err(|e| e.to_string())?;

    let mut hdr_buf = Vec::with_capacity(2048);
    let mut tmp = [0u8; 1024];
    let header_end = loop {
        let n = stream.read(&mut tmp).await.map_err(|e| e.to_string())?;
        if n == 0 {
            return Err("Connection closed before headers".into());
        }
        hdr_buf.extend_from_slice(&tmp[..n]);
        if let Some(pos) = hdr_buf.windows(4).position(|w| w == b"\r\n\r\n") {
            break pos;
        }
    };
    let leftover = hdr_buf[header_end + 4..].to_vec();

    let mut file = OpenOptions::new()
        .create(true)
        .write(true)
        .open(&target_path)
        .await
        .map_err(|e| e.to_string())?;
    if offset == 0 {
        file.set_len(0).await.map_err(|e| e.to_string())?;
    } else {
        use tokio::io::AsyncSeekExt;
        file.seek(std::io::SeekFrom::Start(offset))
            .await
            .map_err(|e| e.to_string())?;
    }

    let mut received = offset;
    let mut session_bytes: u64 = 0;
    let started = Instant::now();

    if !leftover.is_empty() {
        file.write_all(&leftover).await.map_err(|e| e.to_string())?;
        received += leftover.len() as u64;
        session_bytes += leftover.len() as u64;
    }

    let mut buf = vec![0u8; DEFAULT_CHUNK_SIZE];
    loop {
        if queue.is_paused_or_canceled(&transfer_id) {
            let _ = file.flush().await;
            return Ok(target_path);
        }
        let n = stream.read(&mut buf).await.map_err(|e| e.to_string())?;
        if n == 0 {
            break;
        }
        file.write_all(&buf[..n]).await.map_err(|e| e.to_string())?;
        received += n as u64;
        session_bytes += n as u64;
        let secs = started.elapsed().as_secs_f64().max(0.001);
        let speed = (session_bytes as f64 / (1024.0 * 1024.0)) / secs;
        queue.record_progress(&transfer_id, received, total_size.max(received), (speed * 10.0).round() / 10.0);
    }
    file.flush().await.map_err(|e| e.to_string())?;
    queue.set_state(&transfer_id, TransferState::Completed);
    Ok(target_path)
}

/// Streams a local PC file to the paired Android phone over HTTP POST `/api/upload` in 1 MB chunks.
pub async fn upload_to_phone(
    queue: TransferQueue,
    device_id: String,
    host: String,
    port: u16,
    local_path: PathBuf,
    transfer_id: String,
) -> Result<(), String> {
    let mut file = fs::File::open(&local_path)
        .await
        .map_err(|e| format!("Cannot open {}: {e}", local_path.display()))?;
    let total = file.metadata().await.map_err(|e| e.to_string())?.len();
    let name = local_path
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("upload.bin")
        .to_string();

    queue.upsert(TransferItem {
        id: transfer_id.clone(),
        name: name.clone(),
        source_path: local_path.to_string_lossy().to_string(),
        target_path: format!("Phone/{name}"),
        direction: TransferDirection::Upload,
        total_bytes: total,
        transferred_bytes: 0,
        speed_mbps: 0.0,
        state: TransferState::Running,
        device_id,
        error: None,
    });

    let mut stream = TcpStream::connect(format!("{host}:{port}"))
        .await
        .map_err(|e| e.to_string())?;
    let enc_name = urlencoding::encode(&name);
    let hdr = format!(
        "POST /api/upload HTTP/1.1\r\nHost: {host}\r\nX-File-Name: {enc_name}\r\nX-Offset: 0\r\nX-Total-Size: {total}\r\nX-Transfer-Id: {transfer_id}\r\nContent-Length: {total}\r\nConnection: close\r\n\r\n"
    );
    stream.write_all(hdr.as_bytes()).await.map_err(|e| e.to_string())?;

    let mut sent: u64 = 0;
    let started = Instant::now();
    let mut buf = vec![0u8; DEFAULT_CHUNK_SIZE];
    loop {
        if queue.is_paused_or_canceled(&transfer_id) {
            return Ok(());
        }
        let n = file.read(&mut buf).await.map_err(|e| e.to_string())?;
        if n == 0 {
            break;
        }
        stream.write_all(&buf[..n]).await.map_err(|e| e.to_string())?;
        sent += n as u64;
        let secs = started.elapsed().as_secs_f64().max(0.001);
        let speed = (sent as f64 / (1024.0 * 1024.0)) / secs;
        queue.record_progress(&transfer_id, sent, total, (speed * 10.0).round() / 10.0);
    }
    stream.flush().await.map_err(|e| e.to_string())?;
    let _ = stream.read(&mut [0u8; 512]).await;
    queue.set_state(&transfer_id, TransferState::Completed);
    Ok(())
}

/// Sends webcam/mic start/stop command to the paired Android phone.
pub async fn set_phone_webcam(
    host: &str,
    port: u16,
    enabled: bool,
    lens: &str,
    resolution: &str,
    mic_enabled: bool,
) -> Result<String, String> {
    let route = if enabled { "/api/webcam/start" } else { "/api/webcam/stop" };
    let body = serde_json::json!({
        "lens": lens,
        "resolution": resolution,
        "mic_enabled": mic_enabled,
    })
    .to_string();
    let (status, resp) = http_post_json(host, port, route, &body).await?;
    if status != 200 {
        return Err(format!("Phone webcam endpoint returned HTTP {status}: {resp}"));
    }
    Ok(resp)
}
