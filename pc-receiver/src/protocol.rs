pub const PACKET_SIZE: usize = 32;
pub const MAGIC: u16 = 0x4150; // "AP" (AeroPad)

#[derive(Debug, Clone, Copy, Default)]
pub struct ControllerPacket {
    pub version: u8,
    pub flags: u8,
    pub seq: u32,
    pub buttons: u32,
    pub lx: i16,
    pub ly: i16,
    pub rx: i16,
    pub ry: i16,
    pub lt: u8,
    pub rt: u8,
    pub gyro_roll: i16,
    pub gyro_pitch: i16,
    pub gyro_yaw: i16,
    pub session_token: u32,
}

impl ControllerPacket {
    pub fn from_bytes(buf: &[u8]) -> Option<Self> {
        if buf.len() < PACKET_SIZE {
            return None;
        }
        let magic = u16::from_le_bytes([buf[0], buf[1]]);
        if magic != MAGIC {
            return None;
        }

        Some(Self {
            version: buf[2],
            flags: buf[3],
            seq: u32::from_le_bytes([buf[4], buf[5], buf[6], buf[7]]),
            buttons: u32::from_le_bytes([buf[8], buf[9], buf[10], buf[11]]),
            lx: i16::from_le_bytes([buf[12], buf[13]]),
            ly: i16::from_le_bytes([buf[14], buf[15]]),
            rx: i16::from_le_bytes([buf[16], buf[17]]),
            ry: i16::from_le_bytes([buf[18], buf[19]]),
            lt: buf[20],
            rt: buf[21],
            gyro_roll: i16::from_le_bytes([buf[22], buf[23]]),
            gyro_pitch: i16::from_le_bytes([buf[24], buf[25]]),
            gyro_yaw: i16::from_le_bytes([buf[26], buf[27]]),
            session_token: u32::from_le_bytes([buf[28], buf[29], buf[30], buf[31]]),
        })
    }
}
