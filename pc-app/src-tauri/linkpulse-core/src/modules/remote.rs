use super::FeatureModule;
use crate::protocol::ModuleStatus;
use std::sync::atomic::{AtomicBool, Ordering};

/// Real Windows PC Remote executor (Media Controls, Wireless Trackpad, Lock PC).
/// Uses Win32 `user32.dll` directly on Windows — zero subprocesses, zero flashing CMD windows, <0.1 ms latency.
pub struct PcRemoteModule {
    active: AtomicBool,
}

impl Default for PcRemoteModule {
    fn default() -> Self {
        Self::new()
    }
}

impl PcRemoteModule {
    pub fn new() -> Self {
        Self {
            active: AtomicBool::new(true),
        }
    }

    pub fn execute_action(
        &self,
        action: &str,
        dx: f64,
        dy: f64,
        button: &str,
    ) -> Result<String, String> {
        #[cfg(windows)]
        {
            use win32::*;
            const VK_MEDIA_PLAY_PAUSE: u8 = 0xB3;
            const VK_MEDIA_NEXT_TRACK: u8 = 0xB0;
            const VK_MEDIA_PREV_TRACK: u8 = 0xB1;
            const VK_VOLUME_MUTE: u8 = 0xAD;
            const VK_VOLUME_DOWN: u8 = 0xAE;
            const VK_VOLUME_UP: u8 = 0xAF;
            const KEYEVENTF_KEYUP: u32 = 0x0002;
            const MOUSEEVENTF_LEFTDOWN: u32 = 0x0002;
            const MOUSEEVENTF_LEFTUP: u32 = 0x0004;
            const MOUSEEVENTF_RIGHTDOWN: u32 = 0x0008;
            const MOUSEEVENTF_RIGHTUP: u32 = 0x0010;

            let press_key = |vk: u8| unsafe {
                keybd_event(vk, 0, 0, 0);
                keybd_event(vk, 0, KEYEVENTF_KEYUP, 0);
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
                "mouse_move" => {
                    let mut pt = POINT { x: 0, y: 0 };
                    unsafe {
                        if GetCursorPos(&mut pt) != 0 {
                            let nx = pt.x + dx.round() as i32;
                            let ny = pt.y + dy.round() as i32;
                            SetCursorPos(nx, ny);
                        }
                    }
                    Ok("Mouse moved".into())
                }
                "mouse_click" => {
                    unsafe {
                        if button == "right" {
                            mouse_event(MOUSEEVENTF_RIGHTDOWN, 0, 0, 0, 0);
                            mouse_event(MOUSEEVENTF_RIGHTUP, 0, 0, 0, 0);
                        } else {
                            mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0);
                            mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0);
                        }
                    }
                    Ok(format!("{button} click"))
                }
                other => Err(format!("Unknown remote action: {other}")),
            }
        }
        #[cfg(not(windows))]
        {
            let _ = (dx, dy, button);
            Ok(format!("Remote action accepted (non-Windows host): {action}"))
        }
    }
}

#[cfg(windows)]
mod win32 {
    #[repr(C)]
    pub struct POINT {
        pub x: i32,
        pub y: i32,
    }
    #[link(name = "user32")]
    extern "system" {
        pub fn LockWorkStation() -> i32;
        pub fn keybd_event(b_vk: u8, b_scan: u8, dw_flags: u32, dw_extra_info: usize);
        pub fn GetCursorPos(lp_point: *mut POINT) -> i32;
        pub fn SetCursorPos(x: i32, y: i32) -> i32;
        pub fn mouse_event(dw_flags: u32, dx: u32, dy: u32, dw_data: u32, dw_extra_info: usize);
    }
}

impl FeatureModule for PcRemoteModule {
    fn id(&self) -> &'static str {
        "pc_remote"
    }

    fn name(&self) -> &'static str {
        "PC Remote (Token-Protected)"
    }

    fn phase(&self) -> u8 {
        4
    }

    fn status(&self) -> ModuleStatus {
        let on = self.active.load(Ordering::Relaxed);
        ModuleStatus {
            id: self.id().into(),
            name: self.name().into(),
            phase: 4,
            state: if on { "active".into() } else { "standby".into() },
            summary: if on {
                "Active — Win32 Media, Trackpad & Lock PC (X-LinkPulse-Token required)".into()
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
