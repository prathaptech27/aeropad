use serde::Deserialize;
use std::fs;

#[derive(Debug, Clone, Deserialize)]
#[serde(default)]
pub struct Profile {
    pub name: String,
    pub motion: MotionConfig,
    pub left_stick: StickConfig,
    pub right_stick: StickConfig,
    pub controls: Vec<ControlMapping>,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(default)]
pub struct MotionConfig {
    pub enabled: bool,
    pub invert: bool,
    pub deadzone: f32,
    pub sensitivity: f32,
    pub negative_key: String,
    pub positive_key: String,
    pub wheel_x: f32,
    pub wheel_y: f32,
    pub wheel_size: f32,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(default)]
pub struct StickConfig {
    pub enabled: bool,
    pub mode: String,
    pub deadzone: f32,
    pub sensitivity: f32,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ControlMapping {
    pub bit_index: u8,
    pub key: String,
}

impl Default for MotionConfig {
    fn default() -> Self {
        Self {
            enabled: false,
            invert: false,
            deadzone: 0.08,
            sensitivity: 1.0,
            negative_key: "KeyA".to_string(),
            positive_key: "KeyD".to_string(),
            wheel_x: 0.39,
            wheel_y: 0.28,
            wheel_size: 0.22,
        }
    }
}

impl Default for StickConfig {
    fn default() -> Self {
        Self {
            enabled: false,
            mode: "off".to_string(),
            deadzone: 0.15,
            sensitivity: 12.0,
        }
    }
}

impl Default for Profile {
    fn default() -> Self {
        Self {
            name: "Default Built-in Profile".to_string(),
            motion: MotionConfig::default(),
            left_stick: StickConfig {
                enabled: true,
                mode: "wasd".to_string(),
                deadzone: 0.15,
                sensitivity: 12.0,
            },
            right_stick: StickConfig {
                enabled: true,
                mode: "mouse".to_string(),
                deadzone: 0.12,
                sensitivity: 10.0,
            },
            controls: vec![
                ControlMapping { bit_index: 0, key: "MouseRight".to_string() },
                ControlMapping { bit_index: 1, key: "MouseLeft".to_string() },
                ControlMapping { bit_index: 2, key: "ArrowUp".to_string() },
                ControlMapping { bit_index: 3, key: "ArrowLeft".to_string() },
                ControlMapping { bit_index: 4, key: "ArrowRight".to_string() },
                ControlMapping { bit_index: 5, key: "ArrowDown".to_string() },
                ControlMapping { bit_index: 6, key: "Tab".to_string() },
                ControlMapping { bit_index: 7, key: "KeyM".to_string() },
                ControlMapping { bit_index: 8, key: "Escape".to_string() },
                ControlMapping { bit_index: 9, key: "KeyE".to_string() },
                ControlMapping { bit_index: 10, key: "KeyR".to_string() },
                ControlMapping { bit_index: 11, key: "CtrlLeft".to_string() },
                ControlMapping { bit_index: 12, key: "Space".to_string() },
            ],
        }
    }
}

impl Profile {
    pub fn load(path: &str) -> Result<Self, Box<dyn std::error::Error>> {
        let data = fs::read_to_string(path)?;
        Self::from_json(&data)
    }

    pub fn from_json(json: &str) -> Result<Self, Box<dyn std::error::Error>> {
        let profile: Profile = serde_json::from_str(json)?;
        Ok(profile)
    }
}
