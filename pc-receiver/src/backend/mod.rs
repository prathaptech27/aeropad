use std::collections::HashSet;
use std::thread;
use std::time::Duration;

#[cfg(target_os = "windows")]
mod windows;
#[cfg(target_os = "linux")]
mod linux;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum LogicalKey {
    Escape, Tab, Backspace, Enter, Space, Delete, CapsLock,
    ShiftLeft, ShiftRight, CtrlLeft, CtrlRight, AltLeft, AltRight,
    ArrowUp, ArrowDown, ArrowLeft, ArrowRight,
    Digit1, Digit2, Digit3, Digit4, Digit5, Digit6, Digit7, Digit8, Digit9, Digit0,
    KeyQ, KeyW, KeyE, KeyR, KeyT, KeyY, KeyU, KeyI, KeyO, KeyP,
    KeyA, KeyS, KeyD, KeyF, KeyG, KeyH, KeyJ, KeyK, KeyL,
    KeyZ, KeyX, KeyC, KeyV, KeyB, KeyN, KeyM,
    Minus, Equal, LeftBracket, RightBracket, Semicolon, Comma, Period, Slash,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12,
    MouseLeft, MouseRight, MouseMiddle,
}

impl LogicalKey {
    pub fn is_modifier(self) -> bool {
        matches!(
            self,
            Self::ShiftLeft | Self::ShiftRight | Self::CtrlLeft | Self::CtrlRight | Self::AltLeft | Self::AltRight
        )
    }

    pub fn from_name(name: &str) -> Option<Self> {
        match name.trim() {
            "Escape" | "Esc" | "ESC" => Some(Self::Escape),
            "Tab" | "TAB" => Some(Self::Tab),
            "Backspace" | "BackSpace" => Some(Self::Backspace),
            "Enter" | "Return" | "NumpadEnter" | "ENT" => Some(Self::Enter),
            "Space" | "Spacebar" | "SPC" => Some(Self::Space),
            "Delete" | "Del" => Some(Self::Delete),
            "CapsLock" => Some(Self::CapsLock),
            "ShiftLeft" | "Shift" | "LShift" | "Shift_L" => Some(Self::ShiftLeft),
            "ShiftRight" | "RShift" | "Shift_R" => Some(Self::ShiftRight),
            "CtrlLeft" | "ControlLeft" | "Ctrl" | "Control" | "LCtrl" | "Control_L" => Some(Self::CtrlLeft),
            "CtrlRight" | "ControlRight" | "RCtrl" | "Control_R" => Some(Self::CtrlRight),
            "AltLeft" | "Alt" | "LAlt" | "Alt_L" => Some(Self::AltLeft),
            "AltRight" | "RAlt" | "Alt_R" => Some(Self::AltRight),
            "ArrowUp" | "UpArrow" | "Up" => Some(Self::ArrowUp),
            "ArrowDown" | "DownArrow" | "Down" => Some(Self::ArrowDown),
            "ArrowLeft" | "LeftArrow" | "Left" => Some(Self::ArrowLeft),
            "ArrowRight" | "RightArrow" | "Right" => Some(Self::ArrowRight),
            "Digit1" | "Num1" | "1" => Some(Self::Digit1),
            "Digit2" | "Num2" | "2" => Some(Self::Digit2),
            "Digit3" | "Num3" | "3" => Some(Self::Digit3),
            "Digit4" | "Num4" | "4" => Some(Self::Digit4),
            "Digit5" | "Num5" | "5" => Some(Self::Digit5),
            "Digit6" | "Num6" | "6" => Some(Self::Digit6),
            "Digit7" | "Num7" | "7" => Some(Self::Digit7),
            "Digit8" | "Num8" | "8" => Some(Self::Digit8),
            "Digit9" | "Num9" | "9" => Some(Self::Digit9),
            "Digit0" | "Num0" | "0" => Some(Self::Digit0),
            "KeyQ" | "Q" | "q" => Some(Self::KeyQ),
            "KeyW" | "W" | "w" => Some(Self::KeyW),
            "KeyE" | "E" | "e" => Some(Self::KeyE),
            "KeyR" | "R" | "r" => Some(Self::KeyR),
            "KeyT" | "T" | "t" => Some(Self::KeyT),
            "KeyY" | "Y" | "y" => Some(Self::KeyY),
            "KeyU" | "U" | "u" => Some(Self::KeyU),
            "KeyI" | "I" | "i" => Some(Self::KeyI),
            "KeyO" | "O" | "o" => Some(Self::KeyO),
            "KeyP" | "P" | "p" => Some(Self::KeyP),
            "KeyA" | "A" | "a" => Some(Self::KeyA),
            "KeyS" | "S" | "s" => Some(Self::KeyS),
            "KeyD" | "D" | "d" => Some(Self::KeyD),
            "KeyF" | "F" | "f" => Some(Self::KeyF),
            "KeyG" | "G" | "g" => Some(Self::KeyG),
            "KeyH" | "H" | "h" => Some(Self::KeyH),
            "KeyJ" | "J" | "j" => Some(Self::KeyJ),
            "KeyK" | "K" | "k" => Some(Self::KeyK),
            "KeyL" | "L" | "l" => Some(Self::KeyL),
            "KeyZ" | "Z" | "z" => Some(Self::KeyZ),
            "KeyX" | "X" | "x" => Some(Self::KeyX),
            "KeyC" | "C" | "c" => Some(Self::KeyC),
            "KeyV" | "V" | "v" => Some(Self::KeyV),
            "KeyB" | "B" | "b" => Some(Self::KeyB),
            "KeyN" | "N" | "n" => Some(Self::KeyN),
            "KeyM" | "M" | "m" => Some(Self::KeyM),
            "Minus" | "-" => Some(Self::Minus),
            "Equal" | "=" => Some(Self::Equal),
            "LeftBracket" | "BracketLeft" | "[" => Some(Self::LeftBracket),
            "RightBracket" | "BracketRight" | "]" => Some(Self::RightBracket),
            "Semicolon" | "SemiColon" | ";" => Some(Self::Semicolon),
            "Comma" | "," => Some(Self::Comma),
            "Period" | "Dot" | "." => Some(Self::Period),
            "Slash" | "/" => Some(Self::Slash),
            "F1" => Some(Self::F1),
            "F2" => Some(Self::F2),
            "F3" => Some(Self::F3),
            "F4" => Some(Self::F4),
            "F5" => Some(Self::F5),
            "F6" => Some(Self::F6),
            "F7" => Some(Self::F7),
            "F8" => Some(Self::F8),
            "F9" => Some(Self::F9),
            "F10" => Some(Self::F10),
            "F11" => Some(Self::F11),
            "F12" => Some(Self::F12),
            "MouseLeft" | "L-CLK" => Some(Self::MouseLeft),
            "MouseRight" | "R-CLK" => Some(Self::MouseRight),
            "MouseMiddle" | "M-CLK" => Some(Self::MouseMiddle),
            _ => None,
        }
    }
}

pub trait InputBackend {
    fn send_key(&mut self, key: LogicalKey, pressed: bool);
    fn move_mouse(&mut self, dx: i32, dy: i32);
    fn set_steer_axis(&mut self, _val: i32) {}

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
