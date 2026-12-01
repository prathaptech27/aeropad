use super::{InputBackend, LogicalKey};
use std::mem::size_of;
use windows::Win32::UI::Input::KeyboardAndMouse::{
    SendInput, INPUT, INPUT_0, INPUT_KEYBOARD, INPUT_MOUSE, KEYBDINPUT, KEYEVENTF_EXTENDEDKEY,
    KEYEVENTF_KEYUP, KEYEVENTF_SCANCODE, MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP,
    MOUSEEVENTF_MIDDLEDOWN, MOUSEEVENTF_MIDDLEUP, MOUSEEVENTF_MOVE, MOUSEEVENTF_RIGHTDOWN,
    MOUSEEVENTF_RIGHTUP, MOUSEINPUT,
};

pub struct WindowsBackend;

impl WindowsBackend {
    pub fn new() -> Self {
        Self
    }

    fn scan_code(key: LogicalKey) -> Option<(u16, bool)> {
        match key {
            LogicalKey::Escape => Some((0x01, false)),
            LogicalKey::Digit1 => Some((0x02, false)),
            LogicalKey::Digit2 => Some((0x03, false)),
            LogicalKey::Digit3 => Some((0x04, false)),
            LogicalKey::Digit4 => Some((0x05, false)),
            LogicalKey::Digit5 => Some((0x06, false)),
            LogicalKey::Digit6 => Some((0x07, false)),
            LogicalKey::Digit7 => Some((0x08, false)),
            LogicalKey::Digit8 => Some((0x09, false)),
            LogicalKey::Digit9 => Some((0x0A, false)),
            LogicalKey::Digit0 => Some((0x0B, false)),
            LogicalKey::Backspace => Some((0x0E, false)),
            LogicalKey::Tab => Some((0x0F, false)),
            LogicalKey::KeyQ => Some((0x10, false)),
            LogicalKey::KeyW => Some((0x11, false)),
            LogicalKey::KeyE => Some((0x12, false)),
            LogicalKey::KeyR => Some((0x13, false)),
            LogicalKey::KeyT => Some((0x14, false)),
            LogicalKey::KeyY => Some((0x15, false)),
            LogicalKey::KeyU => Some((0x16, false)),
            LogicalKey::KeyI => Some((0x17, false)),
            LogicalKey::KeyO => Some((0x18, false)),
            LogicalKey::KeyP => Some((0x19, false)),
            LogicalKey::Enter => Some((0x1C, false)),
            LogicalKey::CtrlLeft => Some((0x1D, false)),
            LogicalKey::KeyA => Some((0x1E, false)),
            LogicalKey::KeyS => Some((0x1F, false)),
            LogicalKey::KeyD => Some((0x20, false)),
            LogicalKey::KeyF => Some((0x21, false)),
            LogicalKey::KeyG => Some((0x22, false)),
            LogicalKey::KeyH => Some((0x23, false)),
            LogicalKey::KeyJ => Some((0x24, false)),
            LogicalKey::KeyK => Some((0x25, false)),
            LogicalKey::KeyL => Some((0x26, false)),
            LogicalKey::ShiftLeft => Some((0x2A, false)),
            LogicalKey::KeyZ => Some((0x2C, false)),
            LogicalKey::KeyX => Some((0x2D, false)),
            LogicalKey::KeyC => Some((0x2E, false)),
            LogicalKey::KeyV => Some((0x2F, false)),
            LogicalKey::KeyB => Some((0x30, false)),
            LogicalKey::KeyN => Some((0x31, false)),
            LogicalKey::KeyM => Some((0x32, false)),
            LogicalKey::AltLeft => Some((0x38, false)),
            LogicalKey::Space => Some((0x39, false)),
            LogicalKey::ArrowUp => Some((0x48, true)),
            LogicalKey::ArrowLeft => Some((0x4B, true)),
            LogicalKey::ArrowRight => Some((0x4D, true)),
            LogicalKey::ArrowDown => Some((0x50, true)),
            LogicalKey::MouseLeft | LogicalKey::MouseRight | LogicalKey::MouseMiddle => None,
        }
    }
}

impl InputBackend for WindowsBackend {
    fn send_key(&mut self, key: LogicalKey, pressed: bool) {
        let mouse_flag = match (key, pressed) {
            (LogicalKey::MouseLeft, true) => Some(MOUSEEVENTF_LEFTDOWN),
            (LogicalKey::MouseLeft, false) => Some(MOUSEEVENTF_LEFTUP),
            (LogicalKey::MouseRight, true) => Some(MOUSEEVENTF_RIGHTDOWN),
            (LogicalKey::MouseRight, false) => Some(MOUSEEVENTF_RIGHTUP),
            (LogicalKey::MouseMiddle, true) => Some(MOUSEEVENTF_MIDDLEDOWN),
            (LogicalKey::MouseMiddle, false) => Some(MOUSEEVENTF_MIDDLEUP),
            _ => None,
        };

        if let Some(dw_flags) = mouse_flag {
            let input = INPUT {
                r#type: INPUT_MOUSE,
                Anonymous: INPUT_0 {
                    mi: MOUSEINPUT {
                        dx: 0,
                        dy: 0,
                        mouseData: 0,
                        dwFlags: dw_flags,
                        time: 0,
                        dwExtraInfo: 0,
                    },
                },
            };
            unsafe {
                SendInput(&[input], size_of::<INPUT>() as i32);
            }
            return;
        }

        if let Some((code, extended)) = Self::scan_code(key) {
            let mut flags = KEYEVENTF_SCANCODE;
            if extended {
                flags |= KEYEVENTF_EXTENDEDKEY;
            }
            if !pressed {
                flags |= KEYEVENTF_KEYUP;
            }

            let input = INPUT {
                r#type: INPUT_KEYBOARD,
                Anonymous: INPUT_0 {
                    ki: KEYBDINPUT {
                        wVk: Default::default(),
                        wScan: code,
                        dwFlags: flags,
                        time: 0,
                        dwExtraInfo: 0,
                    },
                },
            };

            unsafe {
                SendInput(&[input], size_of::<INPUT>() as i32);
            }
        }
    }

    fn move_mouse(&mut self, dx: i32, dy: i32) {
        if dx == 0 && dy == 0 {
            return;
        }
        let input = INPUT {
            r#type: INPUT_MOUSE,
            Anonymous: INPUT_0 {
                mi: MOUSEINPUT {
                    dx,
                    dy,
                    mouseData: 0,
                    dwFlags: MOUSEEVENTF_MOVE,
                    time: 0,
                    dwExtraInfo: 0,
                },
            },
        };
        unsafe {
            SendInput(&[input], size_of::<INPUT>() as i32);
        }
    }
}
