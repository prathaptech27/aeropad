use super::{InputBackend, LogicalKey};
use evdev::{uinput::VirtualDeviceBuilder, AttributeSet, EventType, InputEvent, Key, RelativeAxisType};

pub struct LinuxBackend {
    keyboard: evdev::uinput::VirtualDevice,
    mouse: evdev::uinput::VirtualDevice,
}

impl LinuxBackend {
    pub fn new() -> Result<Self, Box<dyn std::error::Error>> {
        let mut kb_keys = AttributeSet::<Key>::new();
        for key in [
            Key::KEY_ESC, Key::KEY_TAB, Key::KEY_BACKSPACE, Key::KEY_ENTER, Key::KEY_SPACE,
            Key::KEY_LEFTSHIFT, Key::KEY_LEFTCTRL, Key::KEY_LEFTALT,
            Key::KEY_UP, Key::KEY_DOWN, Key::KEY_LEFT, Key::KEY_RIGHT,
            Key::KEY_1, Key::KEY_2, Key::KEY_3, Key::KEY_4, Key::KEY_5,
            Key::KEY_6, Key::KEY_7, Key::KEY_8, Key::KEY_9, Key::KEY_0,
            Key::KEY_Q, Key::KEY_W, Key::KEY_E, Key::KEY_R, Key::KEY_T,
            Key::KEY_Y, Key::KEY_U, Key::KEY_I, Key::KEY_O, Key::KEY_P,
            Key::KEY_A, Key::KEY_S, Key::KEY_D, Key::KEY_F, Key::KEY_G,
            Key::KEY_H, Key::KEY_J, Key::KEY_K, Key::KEY_L,
            Key::KEY_Z, Key::KEY_X, Key::KEY_C, Key::KEY_V, Key::KEY_B,
            Key::KEY_N, Key::KEY_M,
        ] {
            kb_keys.insert(key);
        }

        let keyboard = VirtualDeviceBuilder::new()?
            .name("AeroPad Virtual Keyboard")
            .with_keys(&kb_keys)?
            .build()?;

        let mut mouse_btns = AttributeSet::<Key>::new();
        mouse_btns.insert(Key::BTN_LEFT);
        mouse_btns.insert(Key::BTN_RIGHT);
        mouse_btns.insert(Key::BTN_MIDDLE);

        let mut rel_axes = AttributeSet::<RelativeAxisType>::new();
        rel_axes.insert(RelativeAxisType::REL_X);
        rel_axes.insert(RelativeAxisType::REL_Y);

        let mouse = VirtualDeviceBuilder::new()?
            .name("AeroPad Virtual Mouse")
            .with_keys(&mouse_btns)?
            .with_relative_axes(&rel_axes)?
            .build()?;

        Ok(Self { keyboard, mouse })
    }

    fn is_mouse_btn(key: LogicalKey) -> bool {
        matches!(key, LogicalKey::MouseLeft | LogicalKey::MouseRight | LogicalKey::MouseMiddle)
    }

    fn evdev_key(key: LogicalKey) -> Key {
        match key {
            LogicalKey::Escape => Key::KEY_ESC,
            LogicalKey::Tab => Key::KEY_TAB,
            LogicalKey::Backspace => Key::KEY_BACKSPACE,
            LogicalKey::Enter => Key::KEY_ENTER,
            LogicalKey::Space => Key::KEY_SPACE,
            LogicalKey::ShiftLeft => Key::KEY_LEFTSHIFT,
            LogicalKey::CtrlLeft => Key::KEY_LEFTCTRL,
            LogicalKey::AltLeft => Key::KEY_LEFTALT,
            LogicalKey::ArrowUp => Key::KEY_UP,
            LogicalKey::ArrowDown => Key::KEY_DOWN,
            LogicalKey::ArrowLeft => Key::KEY_LEFT,
            LogicalKey::ArrowRight => Key::KEY_RIGHT,
            LogicalKey::Digit1 => Key::KEY_1,
            LogicalKey::Digit2 => Key::KEY_2,
            LogicalKey::Digit3 => Key::KEY_3,
            LogicalKey::Digit4 => Key::KEY_4,
            LogicalKey::Digit5 => Key::KEY_5,
            LogicalKey::Digit6 => Key::KEY_6,
            LogicalKey::Digit7 => Key::KEY_7,
            LogicalKey::Digit8 => Key::KEY_8,
            LogicalKey::Digit9 => Key::KEY_9,
            LogicalKey::Digit0 => Key::KEY_0,
            LogicalKey::KeyQ => Key::KEY_Q,
            LogicalKey::KeyW => Key::KEY_W,
            LogicalKey::KeyE => Key::KEY_E,
            LogicalKey::KeyR => Key::KEY_R,
            LogicalKey::KeyT => Key::KEY_T,
            LogicalKey::KeyY => Key::KEY_Y,
            LogicalKey::KeyU => Key::KEY_U,
            LogicalKey::KeyI => Key::KEY_I,
            LogicalKey::KeyO => Key::KEY_O,
            LogicalKey::KeyP => Key::KEY_P,
            LogicalKey::KeyA => Key::KEY_A,
            LogicalKey::KeyS => Key::KEY_S,
            LogicalKey::KeyD => Key::KEY_D,
            LogicalKey::KeyF => Key::KEY_F,
            LogicalKey::KeyG => Key::KEY_G,
            LogicalKey::KeyH => Key::KEY_H,
            LogicalKey::KeyJ => Key::KEY_J,
            LogicalKey::KeyK => Key::KEY_K,
            LogicalKey::KeyL => Key::KEY_L,
            LogicalKey::KeyZ => Key::KEY_Z,
            LogicalKey::KeyX => Key::KEY_X,
            LogicalKey::KeyC => Key::KEY_C,
            LogicalKey::KeyV => Key::KEY_V,
            LogicalKey::KeyB => Key::KEY_B,
            LogicalKey::KeyN => Key::KEY_N,
            LogicalKey::KeyM => Key::KEY_M,
            LogicalKey::MouseLeft => Key::BTN_LEFT,
            LogicalKey::MouseRight => Key::BTN_RIGHT,
            LogicalKey::MouseMiddle => Key::BTN_MIDDLE,
        }
    }
}

impl InputBackend for LinuxBackend {
    fn send_key(&mut self, key: LogicalKey, pressed: bool) {
        let value = if pressed { 1 } else { 0 };
        let event = InputEvent::new(EventType::KEY, Self::evdev_key(key).code(), value);
        if Self::is_mouse_btn(key) {
            let _ = self.mouse.emit(&[event]);
        } else {
            let _ = self.keyboard.emit(&[event]);
        }
    }

    fn move_mouse(&mut self, dx: i32, dy: i32) {
        if dx == 0 && dy == 0 {
            return;
        }
        let mut events = Vec::with_capacity(2);
        if dx != 0 {
            events.push(InputEvent::new(EventType::RELATIVE, RelativeAxisType::REL_X.0, dx));
        }
        if dy != 0 {
            events.push(InputEvent::new(EventType::RELATIVE, RelativeAxisType::REL_Y.0, dy));
        }
        let _ = self.mouse.emit(&events);
    }
}
