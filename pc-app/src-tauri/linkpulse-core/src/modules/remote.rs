use super::FeatureModule;
use crate::pairing::PairingManager;
use crate::protocol::{now_ms, ModuleStatus};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, UdpSocket};

pub const OP_MOVE: u8 = 0x01;
pub const OP_SCROLL: u8 = 0x02;
pub const OP_CLICK: u8 = 0x03;
pub const OP_MOUSE_DOWN: u8 = 0x04;
pub const OP_MOUSE_UP: u8 = 0x05;
pub const OP_PING: u8 = 0x06;

/// Real Windows PC Remote executor (Media, Power, Laptop Trackpad, Keyboard, Unicode Typing, Clipboard).
/// Uses Win32 `user32.dll`, `kernel32.dll`, and `powrprof.dll` directly on Windows — ZERO subprocesses,
/// ZERO flashing CMD windows, and sub-millisecond latency.
#[derive(Clone)]
pub struct PcRemoteModule {
    active: Arc<AtomicBool>,
    packets_received: Arc<AtomicU64>,
    last_event_ms: Arc<AtomicU64>,
}

impl Default for PcRemoteModule {
    fn default() -> Self {
        Self::new()
    }
}

impl PcRemoteModule {
    pub fn new() -> Self {
        Self {
            active: Arc::new(AtomicBool::new(true)),
            packets_received: Arc::new(AtomicU64::new(0)),
            last_event_ms: Arc::new(AtomicU64::new(0)),
        }
    }

    pub fn stats(&self) -> (u64, u64) {
        (
            self.packets_received.load(Ordering::Relaxed),
            self.last_event_ms.load(Ordering::Relaxed),
        )
    }

    /// Spawns BOTH UDP (`:47781`, Wi-Fi/Hotspot ultra-low-latency) AND TCP `TCP_NODELAY` (`:47781`, USB ADB reverse)
    /// listeners sharing the same token-authenticated binary protocol.
    pub fn spawn_listeners(&self, port: u16, pairing: PairingManager) {
        let udp_self = self.clone();
        let udp_pairing = pairing.clone();
        tokio::spawn(async move {
            let Ok(sock) = UdpSocket::bind(("0.0.0.0", port)).await else {
                return;
            };
            let mut buf = [0u8; 512];
            loop {
                match sock.recv_from(&mut buf).await {
                    Ok((len, peer)) => {
                        if let Some(reply) = udp_self.handle_binary_packet(&buf[..len], &udp_pairing) {
                            let _ = sock.send_to(&reply, peer).await;
                        }
                    }
                    Err(_) => {
                        tokio::time::sleep(std::time::Duration::from_millis(20)).await;
                    }
                }
            }
        });

        let tcp_self = self.clone();
        let tcp_pairing = pairing;
        tokio::spawn(async move {
            let Ok(listener) = TcpListener::bind(("0.0.0.0", port)).await else {
                return;
            };
            loop {
                match listener.accept().await {
                    Ok((mut stream, addr)) => {
                        let _ = stream.set_nodelay(true);
                        let is_loopback = addr.ip().is_loopback();
                        let me = tcp_self.clone();
                        let pm = tcp_pairing.clone();
                        tokio::spawn(async move {
                            let mut hdr = [0u8; 2];
                            let mut body = vec![0u8; 512];
                            loop {
                                if stream.read_exact(&mut hdr).await.is_err() {
                                    break;
                                }
                                let frame_len = u16::from_be_bytes(hdr) as usize;
                                if frame_len == 0 || frame_len > body.len() {
                                    break;
                                }
                                if stream.read_exact(&mut body[..frame_len]).await.is_err() {
                                    break;
                                }
                                let reply_opt = if is_loopback {
                                    me.handle_binary_packet_auth(&body[..frame_len], &pm, true)
                                } else {
                                    me.handle_binary_packet(&body[..frame_len], &pm)
                                };
                                if let Some(reply) = reply_opt {
                                    let rlen = (reply.len() as u16).to_be_bytes();
                                    if stream.write_all(&rlen).await.is_err()
                                        || stream.write_all(&reply).await.is_err()
                                    {
                                        break;
                                    }
                                    let _ = stream.flush().await;
                                }
                            }
                        });
                    }
                    Err(_) => {
                        tokio::time::sleep(std::time::Duration::from_millis(50)).await;
                    }
                }
            }
        });
    }

    pub fn handle_binary_packet(&self, packet: &[u8], pairing: &PairingManager) -> Option<Vec<u8>> {
        self.handle_binary_packet_auth(packet, pairing, false)
    }

    pub fn handle_binary_packet_auth(
        &self,
        packet: &[u8],
        pairing: &PairingManager,
        allow_empty_loopback: bool,
    ) -> Option<Vec<u8>> {
        if !self.active.load(Ordering::Relaxed) || packet.len() < 2 {
            return None;
        }
        let tok_len = packet[0] as usize;
        if packet.len() < 1 + tok_len + 1 {
            return None;
        }
        let token = std::str::from_utf8(&packet[1..1 + tok_len]).ok()?;
        let authorized = pairing.is_valid_token(token) || (allow_empty_loopback && token.is_empty());
        if !authorized {
            return None;
        }

        let opcode = packet[1 + tok_len];
        let payload = &packet[1 + tok_len + 1..];
        self.packets_received.fetch_add(1, Ordering::Relaxed);
        self.last_event_ms.store(now_ms(), Ordering::Relaxed);

        match opcode {
            OP_MOVE if payload.len() >= 8 => {
                let dx = f32::from_le_bytes(payload[0..4].try_into().ok()?) as f64;
                let dy = f32::from_le_bytes(payload[4..8].try_into().ok()?) as f64;
                let _ = self.execute_action("mouse_move", dx, dy, "left", None);
                None
            }
            OP_SCROLL if payload.len() >= 8 => {
                let dx = f32::from_le_bytes(payload[0..4].try_into().ok()?) as f64;
                let dy = f32::from_le_bytes(payload[4..8].try_into().ok()?) as f64;
                let _ = self.execute_action("mouse_scroll", dx, dy, "left", None);
                None
            }
            OP_CLICK if !payload.is_empty() => {
                let btn = match payload[0] {
                    1 => "right",
                    2 => "middle",
                    _ => "left",
                };
                let _ = self.execute_action("mouse_click", 0.0, 0.0, btn, None);
                None
            }
            OP_MOUSE_DOWN if !payload.is_empty() => {
                let btn = if payload[0] == 1 { "right" } else { "left" };
                let _ = self.execute_action("mouse_down", 0.0, 0.0, btn, None);
                None
            }
            OP_MOUSE_UP if !payload.is_empty() => {
                let btn = if payload[0] == 1 { "right" } else { "left" };
                let _ = self.execute_action("mouse_up", 0.0, 0.0, btn, None);
                None
            }
            OP_PING if payload.len() >= 8 => {
                let mut reply = Vec::with_capacity(9);
                reply.push(OP_PING);
                reply.extend_from_slice(&payload[0..8]);
                Some(reply)
            }
            _ => None,
        }
    }

    pub fn execute_action(
        &self,
        action: &str,
        dx: f64,
        dy: f64,
        button: &str,
        text: Option<&str>,
    ) -> Result<String, String> {
        #[cfg(windows)]
        {
            use win32::*;
            const VK_BACK: u8 = 0x08;
            const VK_TAB: u8 = 0x09;
            const VK_RETURN: u8 = 0x0D;
            const VK_CONTROL: u8 = 0x11;
            const VK_MENU: u8 = 0x12; // Alt
            const VK_ESCAPE: u8 = 0x1B;
            const VK_LWIN: u8 = 0x5B;
            const VK_A: u8 = 0x41;
            const VK_C: u8 = 0x43;
            const VK_D: u8 = 0x44;
            const VK_V: u8 = 0x56;
            const VK_X: u8 = 0x58;
            const VK_Z: u8 = 0x5A;
            const VK_VOLUME_MUTE: u8 = 0xAD;
            const VK_VOLUME_DOWN: u8 = 0xAE;
            const VK_VOLUME_UP: u8 = 0xAF;
            const VK_MEDIA_NEXT_TRACK: u8 = 0xB0;
            const VK_MEDIA_PREV_TRACK: u8 = 0xB1;
            const VK_MEDIA_PLAY_PAUSE: u8 = 0xB3;
            const KEYEVENTF_KEYUP: u32 = 0x0002;
            const MOUSEEVENTF_LEFTDOWN: u32 = 0x0002;
            const MOUSEEVENTF_LEFTUP: u32 = 0x0004;
            const MOUSEEVENTF_RIGHTDOWN: u32 = 0x0008;
            const MOUSEEVENTF_RIGHTUP: u32 = 0x0010;
            const MOUSEEVENTF_MIDDLEDOWN: u32 = 0x0020;
            const MOUSEEVENTF_MIDDLEUP: u32 = 0x0040;
            const MOUSEEVENTF_WHEEL: u32 = 0x0800;
            const MOUSEEVENTF_HWHEEL: u32 = 0x1000;

            let press_key = |vk: u8| {
                send_vk_key(vk, false);
                send_vk_key(vk, true);
            };
            let press_combo = |mod_vk: u8, key_vk: u8| {
                // Guarantee clean down -> hold -> up -> modifier release so Ctrl/Alt/Win never stick
                send_vk_key(mod_vk, false);
                std::thread::sleep(std::time::Duration::from_millis(8));
                send_vk_key(key_vk, false);
                std::thread::sleep(std::time::Duration::from_millis(8));
                send_vk_key(key_vk, true);
                std::thread::sleep(std::time::Duration::from_millis(6));
                send_vk_key(mod_vk, true);
            };

            match action {
                "media_play_pause" => {
                    press_key(VK_MEDIA_PLAY_PAUSE);
                    Ok("Play/Pause toggled".into())
                }
                "media_next" => {
                    press_key(VK_MEDIA_NEXT_TRACK);
                    Ok("Next track".into())
                }
                "media_prev" => {
                    press_key(VK_MEDIA_PREV_TRACK);
                    Ok("Previous track".into())
                }
                "vol_up" => {
                    press_key(VK_VOLUME_UP);
                    Ok("Volume up".into())
                }
                "vol_down" => {
                    press_key(VK_VOLUME_DOWN);
                    Ok("Volume down".into())
                }
                "vol_mute" => {
                    press_key(VK_VOLUME_MUTE);
                    Ok("Mute toggled".into())
                }
                "lock_pc" => {
                    let ok = unsafe { LockWorkStation() };
                    if ok != 0 {
                        Ok("PC locked".into())
                    } else {
                        Err("LockWorkStation failed".into())
                    }
                }
                "sleep_pc" => {
                    let ok = unsafe { SetSuspendState(0, 0, 0) };
                    if ok != 0 {
                        Ok("PC entering sleep".into())
                    } else {
                        Err("SetSuspendState failed".into())
                    }
                }
                "key_copy" => {
                    press_combo(VK_CONTROL, VK_C);
                    Ok("Ctrl+C".into())
                }
                "key_paste" => {
                    press_combo(VK_CONTROL, VK_V);
                    Ok("Ctrl+V".into())
                }
                "key_cut" => {
                    press_combo(VK_CONTROL, VK_X);
                    Ok("Ctrl+X".into())
                }
                "key_undo" => {
                    press_combo(VK_CONTROL, VK_Z);
                    Ok("Ctrl+Z".into())
                }
                "key_select_all" => {
                    press_combo(VK_CONTROL, VK_A);
                    Ok("Ctrl+A".into())
                }
                "key_backspace" => {
                    press_key(VK_BACK);
                    Ok("Backspace".into())
                }
                "key_enter" => {
                    press_key(VK_RETURN);
                    Ok("Enter".into())
                }
                "key_esc" => {
                    press_key(VK_ESCAPE);
                    Ok("Esc".into())
                }
                "key_alt_tab" => {
                    press_combo(VK_MENU, VK_TAB);
                    Ok("Alt+Tab".into())
                }
                "key_win_d" => {
                    press_combo(VK_LWIN, VK_D);
                    Ok("Win+D (Show Desktop)".into())
                }
                "type_text" => {
                    let s = text.unwrap_or("");
                    if s.is_empty() {
                        return Ok("Nothing to type".into());
                    }
                    send_unicode_text(s)?;
                    Ok(format!("Typed {} char(s)", s.chars().count()))
                }
                "mouse_move" => {
                    let mut pt = POINT { x: 0, y: 0 };
                    unsafe {
                        if GetCursorPos(&mut pt) != 0 {
                            SetCursorPos(pt.x + dx.round() as i32, pt.y + dy.round() as i32);
                        }
                    }
                    Ok("Mouse moved".into())
                }
                "mouse_scroll" => {
                    unsafe {
                        let vy = dy.round() as i32;
                        let hx = dx.round() as i32;
                        if vy != 0 {
                            mouse_event(MOUSEEVENTF_WHEEL, 0, 0, vy as u32, 0);
                        }
                        if hx != 0 {
                            mouse_event(MOUSEEVENTF_HWHEEL, 0, 0, hx as u32, 0);
                        }
                    }
                    Ok("Scrolled".into())
                }
                "mouse_down" => {
                    unsafe {
                        let flag = if button == "right" {
                            MOUSEEVENTF_RIGHTDOWN
                        } else {
                            MOUSEEVENTF_LEFTDOWN
                        };
                        mouse_event(flag, 0, 0, 0, 0);
                    }
                    Ok(format!("{button} down"))
                }
                "mouse_up" => {
                    unsafe {
                        let flag = if button == "right" {
                            MOUSEEVENTF_RIGHTUP
                        } else {
                            MOUSEEVENTF_LEFTUP
                        };
                        mouse_event(flag, 0, 0, 0, 0);
                    }
                    Ok(format!("{button} up"))
                }
                "mouse_click" => {
                    unsafe {
                        match button {
                            "right" => {
                                mouse_event(MOUSEEVENTF_RIGHTDOWN, 0, 0, 0, 0);
                                mouse_event(MOUSEEVENTF_RIGHTUP, 0, 0, 0, 0);
                            }
                            "middle" => {
                                mouse_event(MOUSEEVENTF_MIDDLEDOWN, 0, 0, 0, 0);
                                mouse_event(MOUSEEVENTF_MIDDLEUP, 0, 0, 0, 0);
                            }
                            _ => {
                                mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0);
                                mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0);
                            }
                        }
                    }
                    Ok(format!("{button} click"))
                }
                other => Err(format!("Unknown remote action: {other}")),
            }
        }
        #[cfg(not(windows))]
        {
            let _ = (dx, dy, button, text);
            Ok(format!("Remote action accepted (non-Windows host): {action}"))
        }
    }

    pub fn get_clipboard_text(&self) -> Result<String, String> {
        #[cfg(windows)]
        {
            win32::read_clipboard_unicode()
        }
        #[cfg(not(windows))]
        {
            Ok(String::new())
        }
    }

    pub fn set_clipboard_text(&self, text: &str) -> Result<(), String> {
        #[cfg(windows)]
        {
            win32::write_clipboard_unicode(text)
        }
        #[cfg(not(windows))]
        {
            let _ = text;
            Ok(())
        }
    }
}

#[cfg(windows)]
mod win32 {
    use std::ptr;

    #[repr(C)]
    pub struct POINT {
        pub x: i32,
        pub y: i32,
    }

    #[repr(C)]
    #[derive(Copy, Clone)]
    pub struct MOUSEINPUT {
        pub dx: i32,
        pub dy: i32,
        pub mouse_data: u32,
        pub dw_flags: u32,
        pub time: u32,
        pub dw_extra_info: usize,
    }

    #[repr(C)]
    #[derive(Copy, Clone)]
    pub struct KEYBDINPUT {
        pub w_vk: u16,
        pub w_scan: u16,
        pub dw_flags: u32,
        pub time: u32,
        pub dw_extra_info: usize,
    }

    #[repr(C)]
    pub union INPUT_UNION {
        pub mi: MOUSEINPUT,
        pub ki: KEYBDINPUT,
    }

    #[repr(C)]
    pub struct INPUT {
        pub type_: u32,
        pub u: INPUT_UNION,
    }

    const INPUT_KEYBOARD: u32 = 1;
    const KEYEVENTF_EXTENDEDKEY: u32 = 0x0001;
    const KEYEVENTF_KEYUP: u32 = 0x0002;
    const KEYEVENTF_UNICODE: u32 = 0x0004;
    const MAPVK_VK_TO_VSC: u32 = 0;
    const CF_UNICODETEXT: u32 = 13;
    const GMEM_MOVEABLE: u32 = 0x0002;
    const VK_RETURN_U8: u8 = 0x0D;
    const VK_TAB_U8: u8 = 0x09;
    const VK_LWIN_U8: u8 = 0x5B;
    const VK_MEDIA_NEXT_U8: u8 = 0xB0;
    const VK_MEDIA_PREV_U8: u8 = 0xB1;
    const VK_MEDIA_PLAY_PAUSE_U8: u8 = 0xB3;
    const VK_VOLUME_MUTE_U8: u8 = 0xAD;
    const VK_VOLUME_DOWN_U8: u8 = 0xAE;
    const VK_VOLUME_UP_U8: u8 = 0xAF;

    #[link(name = "user32")]
    extern "system" {
        pub fn LockWorkStation() -> i32;
        pub fn MapVirtualKeyW(u_code: u32, u_map_type: u32) -> u32;
        pub fn GetCursorPos(lp_point: *mut POINT) -> i32;
        pub fn SetCursorPos(x: i32, y: i32) -> i32;
        pub fn mouse_event(dw_flags: u32, dx: u32, dy: u32, dw_data: u32, dw_extra_info: usize);
        pub fn SendInput(c_inputs: u32, p_inputs: *const INPUT, cb_size: i32) -> u32;
        pub fn OpenClipboard(hwnd_new_owner: isize) -> i32;
        pub fn CloseClipboard() -> i32;
        pub fn EmptyClipboard() -> i32;
        pub fn GetClipboardData(u_format: u32) -> isize;
        pub fn SetClipboardData(u_format: u32, h_mem: isize) -> isize;
    }

    #[link(name = "kernel32")]
    extern "system" {
        pub fn GlobalAlloc(u_flags: u32, dw_bytes: usize) -> isize;
        pub fn GlobalFree(h_mem: isize) -> isize;
        pub fn GlobalLock(h_mem: isize) -> *mut u16;
        pub fn GlobalUnlock(h_mem: isize) -> i32;
    }

    #[link(name = "powrprof")]
    extern "system" {
        pub fn SetSuspendState(hibernate: u8, force_critical: u8, disable_wake_event: u8) -> u8;
    }

    fn is_extended_vk(vk: u8) -> bool {
        matches!(
            vk,
            VK_LWIN_U8
                | VK_MEDIA_NEXT_U8
                | VK_MEDIA_PREV_U8
                | VK_MEDIA_PLAY_PAUSE_U8
                | VK_VOLUME_MUTE_U8
                | VK_VOLUME_DOWN_U8
                | VK_VOLUME_UP_U8
        )
    }

    pub fn send_vk_key(vk: u8, key_up: bool) {
        unsafe {
            let scan = MapVirtualKeyW(vk as u32, MAPVK_VK_TO_VSC) as u16;
            let mut flags = 0u32;
            if is_extended_vk(vk) {
                flags |= KEYEVENTF_EXTENDEDKEY;
            }
            if key_up {
                flags |= KEYEVENTF_KEYUP;
            }
            let input = INPUT {
                type_: INPUT_KEYBOARD,
                u: INPUT_UNION {
                    ki: KEYBDINPUT {
                        w_vk: vk as u16,
                        w_scan: scan,
                        dw_flags: flags,
                        time: 0,
                        dw_extra_info: 0,
                    },
                },
            };
            SendInput(1, &input, std::mem::size_of::<INPUT>() as i32);
        }
    }

    pub fn send_unicode_text(s: &str) -> Result<(), String> {
        let mut inputs: Vec<INPUT> = Vec::with_capacity(s.len() * 2);
        for ch in s.chars() {
            match ch {
                '\r' => continue,
                '\n' => {
                    let scan = unsafe { MapVirtualKeyW(VK_RETURN_U8 as u32, MAPVK_VK_TO_VSC) as u16 };
                    inputs.push(INPUT {
                        type_: INPUT_KEYBOARD,
                        u: INPUT_UNION {
                            ki: KEYBDINPUT { w_vk: VK_RETURN_U8 as u16, w_scan: scan, dw_flags: 0, time: 0, dw_extra_info: 0 },
                        },
                    });
                    inputs.push(INPUT {
                        type_: INPUT_KEYBOARD,
                        u: INPUT_UNION {
                            ki: KEYBDINPUT { w_vk: VK_RETURN_U8 as u16, w_scan: scan, dw_flags: KEYEVENTF_KEYUP, time: 0, dw_extra_info: 0 },
                        },
                    });
                }
                '\t' => {
                    let scan = unsafe { MapVirtualKeyW(VK_TAB_U8 as u32, MAPVK_VK_TO_VSC) as u16 };
                    inputs.push(INPUT {
                        type_: INPUT_KEYBOARD,
                        u: INPUT_UNION {
                            ki: KEYBDINPUT { w_vk: VK_TAB_U8 as u16, w_scan: scan, dw_flags: 0, time: 0, dw_extra_info: 0 },
                        },
                    });
                    inputs.push(INPUT {
                        type_: INPUT_KEYBOARD,
                        u: INPUT_UNION {
                            ki: KEYBDINPUT { w_vk: VK_TAB_U8 as u16, w_scan: scan, dw_flags: KEYEVENTF_KEYUP, time: 0, dw_extra_info: 0 },
                        },
                    });
                }
                other => {
                    let mut buf = [0u16; 2];
                    let encoded = other.encode_utf16(&mut buf);
                    for &u in encoded.iter() {
                        inputs.push(INPUT {
                            type_: INPUT_KEYBOARD,
                            u: INPUT_UNION {
                                ki: KEYBDINPUT { w_vk: 0, w_scan: u, dw_flags: KEYEVENTF_UNICODE, time: 0, dw_extra_info: 0 },
                            },
                        });
                        inputs.push(INPUT {
                            type_: INPUT_KEYBOARD,
                            u: INPUT_UNION {
                                ki: KEYBDINPUT { w_vk: 0, w_scan: u, dw_flags: KEYEVENTF_UNICODE | KEYEVENTF_KEYUP, time: 0, dw_extra_info: 0 },
                            },
                        });
                    }
                }
            }
        }
        if inputs.is_empty() {
            return Ok(());
        }
        // Send in small batches so Electron/browser/terminal apps never drop long strings
        for chunk in inputs.chunks(32) {
            let sent = unsafe {
                SendInput(
                    chunk.len() as u32,
                    chunk.as_ptr(),
                    std::mem::size_of::<INPUT>() as i32,
                )
            };
            if sent == 0 {
                return Err("Windows blocked keyboard input (click inside a non-admin window first)".into());
            }
            if inputs.len() > 32 {
                std::thread::sleep(std::time::Duration::from_millis(4));
            }
        }
        Ok(())
    }

    fn open_clipboard_retry() -> Result<(), String> {
        for _ in 0..5 {
            if unsafe { OpenClipboard(0) } != 0 {
                return Ok(());
            }
            std::thread::sleep(std::time::Duration::from_millis(15));
        }
        Err("Windows clipboard is busy — try again".into())
    }

    pub fn read_clipboard_unicode() -> Result<String, String> {
        open_clipboard_retry()?;
        unsafe {
            let h = GetClipboardData(CF_UNICODETEXT);
            let mut result = String::new();
            if h != 0 {
                let p = GlobalLock(h);
                if !p.is_null() {
                    let mut len = 0usize;
                    while *p.add(len) != 0 && len < 65_536 {
                        len += 1;
                    }
                    let slice = std::slice::from_raw_parts(p, len);
                    result = String::from_utf16_lossy(slice);
                    GlobalUnlock(h);
                }
            }
            CloseClipboard();
            Ok(result)
        }
    }

    pub fn write_clipboard_unicode(text: &str) -> Result<(), String> {
        let mut utf16: Vec<u16> = text.encode_utf16().collect();
        utf16.push(0);
        let bytes = utf16.len() * 2;
        open_clipboard_retry()?;
        unsafe {
            EmptyClipboard();
            let h = GlobalAlloc(GMEM_MOVEABLE, bytes);
            if h == 0 {
                CloseClipboard();
                return Err("GlobalAlloc failed".into());
            }
            let p = GlobalLock(h);
            if p.is_null() {
                GlobalFree(h);
                CloseClipboard();
                return Err("GlobalLock failed".into());
            }
            ptr::copy_nonoverlapping(utf16.as_ptr(), p, utf16.len());
            GlobalUnlock(h);
            if SetClipboardData(CF_UNICODETEXT, h) == 0 {
                GlobalFree(h);
                CloseClipboard();
                return Err("SetClipboardData failed".into());
            }
            CloseClipboard();
            Ok(())
        }
    }
}

impl FeatureModule for PcRemoteModule {
    fn id(&self) -> &'static str {
        "pc_remote"
    }

    fn name(&self) -> &'static str {
        "PC Remote (60Hz UDP/TCP)"
    }

    fn phase(&self) -> u8 {
        4
    }

    fn status(&self) -> ModuleStatus {
        let on = self.active.load(Ordering::Relaxed);
        let pkts = self.packets_received.load(Ordering::Relaxed);
        ModuleStatus {
            id: self.id().into(),
            name: self.name().into(),
            phase: 4,
            state: if on { "active".into() } else { "standby".into() },
            summary: if on {
                format!("Active — Win32 Trackpad/Keyboard/Clipboard/Power (:47781, {pkts} packets)")
            } else {
                "Disabled".into()
            },
        }
    }

    fn start(&self) -> Result<ModuleStatus, String> {
        self.active.store(true, Ordering::Relaxed);
        Ok(self.status())
    }

    fn stop(&self) -> Result<ModuleStatus, String> {
        self.active.store(false, Ordering::Relaxed);
        Ok(self.status())
    }
}
