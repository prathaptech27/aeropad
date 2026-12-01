use std::collections::HashSet;
use std::thread;
use std::time::Duration;

#[cfg(target_os = "windows")]
mod windows;
#[cfg(target_os = "linux")]
mod linux;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum LogicalKey {
    Escape, Tab, Backspace, Enter, Space,
    ShiftLeft, CtrlLeft, AltLeft,
    ArrowUp, ArrowDown, ArrowLeft, ArrowRight,
    Digit1, Digit2, Digit3, Digit4, Digit5, Digit6, Digit7, Digit8, Digit9, Digit0,
    KeyQ, KeyW, KeyE, KeyR, KeyT, KeyY, KeyU, KeyI, KeyO, KeyP,
    KeyA, KeyS, KeyD, KeyF, KeyG, KeyH, KeyJ, KeyK, KeyL,
    KeyZ, KeyX, KeyC, KeyV, KeyB, KeyN, KeyM,
    MouseLeft, MouseRight, MouseMiddle,
}

impl LogicalKey {
    pub fn is_modifier(self) -> bool {
        matches!(self, Self::ShiftLeft | Self::CtrlLeft | Self::AltLeft)
    }

    pub fn from_name(name: &str) -> Option<Self> {
        match name.trim() {
            "Escape" => Some(Self::Escape),
            "Tab" => Some(Self::Tab),
            "Backspace" => Some(Self::Backspace),
            "Enter" => Some(Self::Enter),
            "Space" => Some(Self::Space),
            "ShiftLeft" => Some(Self::ShiftLeft),
            "CtrlLeft" => Some(Self::CtrlLeft),
            "AltLeft" => Some(Self::AltLeft),
            "ArrowUp" => Some(Self::ArrowUp),
            "ArrowDown" => Some(Self::ArrowDown),
            "ArrowLeft" => Some(Self::ArrowLeft),
            "ArrowRight" => Some(Self::ArrowRight),
            "Digit1" => Some(Self::Digit1),
            "Digit2" => Some(Self::Digit2),
            "Digit3" => Some(Self::Digit3),
            "Digit4" => Some(Self::Digit4),
            "Digit5" => Some(Self::Digit5),
            "Digit6" => Some(Self::Digit6),
            "Digit7" => Some(Self::Digit7),
            "Digit8" => Some(Self::Digit8),
            "Digit9" => Some(Self::Digit9),
            "Digit0" => Some(Self::Digit0),
            "KeyQ" => Some(Self::KeyQ),
            "KeyW" => Some(Self::KeyW),
            "KeyE" => Some(Self::KeyE),
            "KeyR" => Some(Self::KeyR),
            "KeyT" => Some(Self::KeyT),
            "KeyY" => Some(Self::KeyY),
            "KeyU" => Some(Self::KeyU),
            "KeyI" => Some(Self::KeyI),
            "KeyO" => Some(Self::KeyO),
            "KeyP" => Some(Self::KeyP),
            "KeyA" => Some(Self::KeyA),
            "KeyS" => Some(Self::KeyS),
            "KeyD" => Some(Self::KeyD),
            "KeyF" => Some(Self::KeyF),
            "KeyG" => Some(Self::KeyG),
            "KeyH" => Some(Self::KeyH),
            "KeyJ" => Some(Self::KeyJ),
            "KeyK" => Some(Self::KeyK),
            "KeyL" => Some(Self::KeyL),
            "KeyZ" => Some(Self::KeyZ),
            "KeyX" => Some(Self::KeyX),
            "KeyC" => Some(Self::KeyC),
            "KeyV" => Some(Self::KeyV),
            "KeyB" => Some(Self::KeyB),
            "KeyN" => Some(Self::KeyN),
            "KeyM" => Some(Self::KeyM),
            "MouseLeft" => Some(Self::MouseLeft),
            "MouseRight" => Some(Self::MouseRight),
            "MouseMiddle" => Some(Self::MouseMiddle),
            _ => None,
        }
    }
}

pub trait InputBackend {
    fn send_key(&mut self, key: LogicalKey, pressed: bool);
    fn move_mouse(&mut self, dx: i32, dy: i32);

    fn sync_keys(&mut self, desired: &HashSet<LogicalKey>, active: &mut HashSet<LogicalKey>) {
        let mut to_release: Vec<LogicalKey> = active.difference(desired).copied().collect();
        to_release.sort_by_key(|k| k.is_modifier());
        for key in to_release {
            self.send_key(key, false);
            active.remove(&key);
        }

        let mut to_press: Vec<LogicalKey> = desired.difference(active).copied().collect();
        to_press.sort_by_key(|k| !k.is_modifier());

        let mut pressed_modifier = false;
        for key in to_press {
            if !key.is_modifier() && pressed_modifier {
                thread::sleep(Duration::from_millis(2));
                pressed_modifier = false;
            }
            self.send_key(key, true);
            active.insert(key);
            if key.is_modifier() {
                pressed_modifier = true;
            }
        }
    }

    fn release_all(&mut self, active: &mut HashSet<LogicalKey>) {
        let mut keys: Vec<LogicalKey> = active.drain().collect();
        keys.sort_by_key(|k| k.is_modifier());
        for key in keys {
            self.send_key(key, false);
        }
    }
}

pub fn create_backend() -> Result<Box<dyn InputBackend>, Box<dyn std::error::Error>> {
    #[cfg(target_os = "windows")]
    {
        Ok(Box::new(windows::WindowsBackend::new()))
    }
    #[cfg(target_os = "linux")]
    {
        Ok(Box::new(linux::LinuxBackend::new()?))
    }
    #[cfg(not(any(target_os = "windows", target_os = "linux")))]
    {
        Err("Unsupported OS for AeroPad backend".into())
    }
}
