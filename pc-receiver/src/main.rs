mod backend;
mod profile;
mod protocol;

use backend::{create_backend, LogicalKey};
use profile::{Profile, StickConfig};
use protocol::{ControllerPacket, PACKET_SIZE};
use std::collections::HashSet;
use std::fs;
use std::io::{self, ErrorKind, Read, Write};
use std::net::{TcpListener, UdpSocket};
use std::path::PathBuf;
use std::sync::{Arc, RwLock};
use std::thread;
use std::time::{Duration, Instant};

const UDP_BIND_ADDR: &str = "0.0.0.0:55123";
const TCP_SYNC_ADDR: &str = "0.0.0.0:55124";
const DISCOVERY_ADDR: &str = "0.0.0.0:55125";
const WATCHDOG_TIMEOUT: Duration = Duration::from_millis(1200);
const TICK_INTERVAL: Duration = Duration::from_millis(8); // Steady 125 Hz

fn log_line(msg: &str) {
    println!("{}", msg);
    let _ = io::stdout().flush();
}

fn active_layout_path() -> PathBuf {
    std::env::temp_dir().join("aeropad_active_profile.json")
}

fn save_active_layout(json: &str) {
    let path = active_layout_path();
    if fs::write(&path, json).is_ok() {
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = fs::set_permissions(&path, fs::Permissions::from_mode(0o666));
        }
    }
}

fn char_to_logical(c: char) -> Option<(LogicalKey, bool)> {
    match c {
        'a'..='z' => LogicalKey::from_name(&format!("Key{}", c.to_ascii_uppercase())).map(|k| (k, false)),
        'A'..='Z' => LogicalKey::from_name(&format!("Key{}", c)).map(|k| (k, true)),
        '0'..='9' => LogicalKey::from_name(&format!("Digit{}", c)).map(|k| (k, false)),
        ' ' => Some((LogicalKey::Space, false)),
        '\n' | '\r' => Some((LogicalKey::Enter, false)),
        '\t' => Some((LogicalKey::Tab, false)),
        _ => None,
    }
}

fn type_text_via_backend(backend: &mut Box<dyn backend::InputBackend>, text: &str) {
    for ch in text.chars() {
        if let Some((key, shift)) = char_to_logical(ch) {
            if shift {
                backend.send_key(LogicalKey::ShiftLeft, true);
                thread::sleep(Duration::from_millis(8));
            }
            backend.send_key(key, true);
            thread::sleep(Duration::from_millis(16));
            backend.send_key(key, false);
            if shift {
                thread::sleep(Duration::from_millis(8));
                backend.send_key(LogicalKey::ShiftLeft, false);
            }
            thread::sleep(Duration::from_millis(16));
        }
    }
}

fn insert_combo(combo: &str, desired: &mut HashSet<LogicalKey>) {
    for part in combo.split('+') {
        if let Some(key) = LogicalKey::from_name(part) {
            desired.insert(key);
        }
    }
}

fn process_stick(
    cfg: &StickConfig,
    raw_x: i16,
    raw_y: i16,
    desired: &mut HashSet<LogicalKey>,
    mouse_fx: &mut f32,
    mouse_fy: &mut f32,
) {
    if !cfg.enabled || cfg.mode == "off" {
        return;
    }
    let nx = raw_x as f32 / 32767.0;
    let ny = raw_y as f32 / 32767.0;

    match cfg.mode.as_str() {
        "wasd" => {
            if nx < -cfg.deadzone { desired.insert(LogicalKey::KeyA); }
            if nx > cfg.deadzone  { desired.insert(LogicalKey::KeyD); }
            if ny < -cfg.deadzone { desired.insert(LogicalKey::KeyW); }
            if ny > cfg.deadzone  { desired.insert(LogicalKey::KeyS); }
        }
        "arrows" => {
            if nx < -cfg.deadzone { desired.insert(LogicalKey::ArrowLeft); }
            if nx > cfg.deadzone  { desired.insert(LogicalKey::ArrowRight); }
            if ny < -cfg.deadzone { desired.insert(LogicalKey::ArrowUp); }
            if ny > cfg.deadzone  { desired.insert(LogicalKey::ArrowDown); }
        }
        "mouse" => {
            let mag = (nx * nx + ny * ny).sqrt();
            if mag > cfg.deadzone {
                let rescaled = ((mag - cfg.deadzone) / (1.0 - cfg.deadzone)).clamp(0.0, 1.0);
                let curved = rescaled.powf(1.65);
                *mouse_fx += (nx / mag) * curved * cfg.sensitivity;
                *mouse_fy += (ny / mag) * curved * cfg.sensitivity;
            }
        }
        _ => {}
    }
}

fn load_initial_profile() -> Profile {
    let candidates: Vec<String> = match std::env::args().nth(1) {
        Some(arg) => vec![arg],
        None => vec![
            "profiles/ps5-oled.json".to_string(),
            "../profiles/ps5-oled.json".to_string(),
            "../profiles/racing-default.json".to_string(),
        ],
    };

    for path in candidates {
        if let Ok(p) = Profile::load(&path) {
            return p;
        }
    }
    Profile::default()
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let initial_profile = load_initial_profile();
    let shared_profile = Arc::new(RwLock::new(initial_profile.clone()));
    let mut backend = create_backend()?;

    // LAN UDP Discovery Responder
    thread::spawn(|| {
        match UdpSocket::bind(DISCOVERY_ADDR) {
            Ok(disc_sock) => {
                log_line(&format!("LAN discovery listening on {}", DISCOVERY_ADDR));
                let mut dbuf = [0u8; 64];
                loop {
                    if let Ok((len, src)) = disc_sock.recv_from(&mut dbuf) {
                        if &dbuf[..len] == b"AEROPAD_DISCOVER" {
                            let _ = disc_sock.send_to(b"AEROPAD_HERE", src);
                        }
                    }
                }
            }
            Err(e) => log_line(&format!("Warning: LAN discovery bind failed: {}", e)),
        }
    });

    // TCP Profile Sync Listener
    let sync_profile = Arc::clone(&shared_profile);
    thread::spawn(move || {
        match TcpListener::bind(TCP_SYNC_ADDR) {
            Ok(listener) => {
                log_line(&format!("Profile sync listening on {}", TCP_SYNC_ADDR));
                for stream in listener.incoming().flatten() {
                    let peer_ip = stream.peer_addr().ok().map(|a| a.ip());
                    let mut stream = stream;
                    let _ = stream.set_read_timeout(Some(Duration::from_secs(2)));
                    let mut payload = String::new();
                    if stream.read_to_string(&mut payload).is_ok() {
                        if let Ok(new_profile) = Profile::from_json(&payload) {
                            if let Ok(mut guard) = sync_profile.write() {
                                let name = new_profile.name.clone();
                                *guard = new_profile;
                                save_active_layout(&payload);
                                if let Some(ip) = peer_ip {
                                    if !ip.is_loopback() {
                                        log_line(&format!("PHONE_IP:{}", ip));
                                        log_line(&format!("PROFILE_FROM_PHONE:{}", name));
                                    }
                                }
                                log_line(&format!("Synced profile: {}", name));
                            }
                        }
                    }
                }
            }
            Err(e) => log_line(&format!("Warning: Profile sync bind failed: {}", e)),
        }
    });

    let socket = UdpSocket::bind(UDP_BIND_ADDR)?;
    socket.set_nonblocking(true)?;

    log_line(&format!("AeroPad Receiver listening on {}", UDP_BIND_ADDR));
    log_line(&format!("Loaded profile: {}", initial_profile.name));

    let mut buf = [0u8; 256];
    let mut last_seq: u32 = 0;
    let mut last_packet_time = Instant::now();
    let mut last_ack_sent = Instant::now() - Duration::from_secs(1);
    let mut connected = false;
    let mut active_keys: HashSet<LogicalKey> = HashSet::new();
    let mut last_pkt: Option<ControllerPacket> = None;

    let mut target_mx: f32 = 0.0;
    let mut target_my: f32 = 0.0;
    let mut smooth_mx: f32 = 0.0;
    let mut smooth_my: f32 = 0.0;
    let mut rem_x: f32 = 0.0;
    let mut rem_y: f32 = 0.0;
    const SMOOTH_ALPHA: f32 = 0.35;

    let mut next_tick = Instant::now();
    let mut last_steer_instant = Instant::now();
    let mut steer_dir: i8 = 0;
    let mut steer_pressed = false;
    let mut steer_phase_ms: f32 = 0.0;
    let mut steer_err_ms: f32 = 0.0;
    let mut steer_smooth_duty: f32 = 0.0;
    let mut steer_kick_left_ms: f32 = 0.0;

    // Runtime-tunable via env vars (defaults tuned for 60Hz+ racing games)
    let steer_min_pulse_ms: f32 = std::env::var("AEROPAD_STEER_PULSE_MS")
        .ok().and_then(|v| v.parse().ok()).unwrap_or(32.0f32).clamp(8.0, 80.0);
    let steer_full_lock: f32 = std::env::var("AEROPAD_STEER_LOCK")
        .ok().and_then(|v| v.parse().ok()).unwrap_or(0.90f32).clamp(0.60, 1.0);
    let steer_curve_exp: f32 = std::env::var("AEROPAD_STEER_EXP")
        .ok().and_then(|v| v.parse().ok()).unwrap_or(0.85f32).clamp(0.4, 3.0);
    let steer_min_duty: f32 = std::env::var("AEROPAD_STEER_MIN_DUTY")
        .ok().and_then(|v| v.parse().ok()).unwrap_or(0.34f32).clamp(0.05, 0.60);

    loop {
        loop {
            match socket.recv_from(&mut buf) {
                Ok((len, src_addr)) if len > 5 && &buf[..5] == b"PING:" => {
                    let mut reply = [0u8; 64];
                    let rlen = len.min(reply.len());
                    reply[..5].copy_from_slice(b"PONG:");
                    reply[5..rlen].copy_from_slice(&buf[5..rlen]);
                    let _ = socket.send_to(&reply[..rlen], src_addr);
                }
                Ok((len, _src_addr)) if len == 10 && &buf[..10] == b"DISCONNECT" => {
                    if connected {
                        backend.release_all(&mut active_keys);
                        last_pkt = None;
                        steer_dir = 0;
                        steer_pressed = false;
                        steer_phase_ms = 0.0;
                        steer_err_ms = 0.0;
                        steer_smooth_duty = 0.0;
                        steer_kick_left_ms = 0.0;
                        target_mx = 0.0;
                        target_my = 0.0;
                        smooth_mx = 0.0;
                        smooth_my = 0.0;
                        rem_x = 0.0;
                        rem_y = 0.0;
                        connected = false;
                    }
                    log_line("PHONE_DISCONNECTED");
                    log_line("Controller disconnected by phone.");
                }
                Ok((len, _src_addr)) if len > 5 && &buf[..5] == b"TYPE:" => {
                    if let Ok(text) = std::str::from_utf8(&buf[5..len]) {
                        type_text_via_backend(&mut backend, text);
                    }
                }
                Ok((len, src_addr)) if len >= PACKET_SIZE => {
                    if let Some(pkt) = ControllerPacket::from_bytes(&buf[..len]) {
                        if !connected || pkt.seq == 1 || pkt.seq + 50 < last_seq {
                            last_seq = 0;
                            connected = true;
                            if !src_addr.ip().is_loopback() {
                                log_line(&format!("PHONE_IP:{}", src_addr.ip()));
                            }
                            log_line("Controller connected.");
                        }
                        if pkt.seq > last_seq {
                            last_seq = pkt.seq;
                            last_packet_time = Instant::now();
                            last_pkt = Some(pkt);
                            if last_ack_sent.elapsed() >= Duration::from_millis(150) {
                                let _ = socket.send_to(b"AEROPAD_ACK", src_addr);
                                last_ack_sent = Instant::now();
                            }
                        }
                    }
                }
                Err(e) if e.kind() == ErrorKind::WouldBlock => break,
                _ => break,
            }
        }

        if connected {
            if last_packet_time.elapsed() > WATCHDOG_TIMEOUT {
                backend.release_all(&mut active_keys);
                last_pkt = None;
                steer_dir = 0;
                steer_pressed = false;
                steer_phase_ms = 0.0;
                steer_err_ms = 0.0;
                steer_smooth_duty = 0.0;
                steer_kick_left_ms = 0.0;
                target_mx = 0.0;
                target_my = 0.0;
                smooth_mx = 0.0;
                smooth_my = 0.0;
                rem_x = 0.0;
                rem_y = 0.0;
                connected = false;
                log_line("PHONE_DISCONNECTED");
                log_line("Signal lost — released all controls.");
            } else {
                if let Some(ref pkt) = last_pkt {
                    let mut desired_keys = HashSet::new();
                    let mut mx = 0.0f32;
                    let mut my = 0.0f32;

                    if let Ok(profile) = shared_profile.read() {
                        for ctrl in &profile.controls {
                            if (pkt.buttons & (1 << ctrl.bit_index)) != 0 {
                                insert_combo(&ctrl.key, &mut desired_keys);
                            }
                        }

                        process_stick(&profile.left_stick, pkt.lx, pkt.ly, &mut desired_keys, &mut mx, &mut my);
                        if pkt.rx != 0 || pkt.ry != 0 {
                            let sens = if profile.right_stick.enabled && profile.right_stick.sensitivity > 0.5 {
                                profile.right_stick.sensitivity * 2.2
                            } else {
                                24.0
                            };
                            mx += (pkt.rx as f32 / 32767.0) * sens;
                            my += (pkt.ry as f32 / 32767.0) * sens;
                        }

                        let steer_now = Instant::now();
                        let steer_dt_ms = (steer_now.duration_since(last_steer_instant).as_secs_f32() * 1000.0).clamp(0.0, 50.0);
                        last_steer_instant = steer_now;

                        if profile.motion.enabled {
                            let mut roll = pkt.gyro_roll as f32 / 32767.0;
                            if profile.motion.invert {
                                roll = -roll;
                            }
                            let dz = 0.001f32;
                            let mag = roll.abs();
                            if mag > dz {
                                let dir: i8 = if roll < 0.0 { -1 } else { 1 };
                                let lin = ((mag - dz) / (1.0 - dz)).clamp(0.0, 1.0);
                                let target_duty = (steer_min_duty + (1.0 - steer_min_duty) * lin.powf(steer_curve_exp))
                                    .clamp(steer_min_duty, 1.0);

                                if dir != steer_dir {
                                    // 42ms breakaway kick overcomes game input deadband on 1-degree slight turns
                                    steer_dir = dir;
                                    steer_pressed = true;
                                    steer_phase_ms = 0.0;
                                    steer_err_ms = 0.0;
                                    steer_smooth_duty = target_duty;
                                    steer_kick_left_ms = 42.0;
                                } else {
                                    steer_smooth_duty += (target_duty - steer_smooth_duty) * 0.72;
                                    let duty = steer_smooth_duty;

                                    if duty >= steer_full_lock {
                                        steer_pressed = true;
                                        steer_phase_ms = steer_min_pulse_ms;
                                        steer_err_ms = 0.0;
                                        steer_kick_left_ms = 0.0;
                                    } else if steer_kick_left_ms > 0.0 {
                                        steer_kick_left_ms = (steer_kick_left_ms - steer_dt_ms).max(0.0);
                                        steer_pressed = true;
                                        steer_phase_ms = steer_min_pulse_ms;
                                        steer_err_ms = 0.0;
                                    } else {
                                        steer_phase_ms += steer_dt_ms;
                                        if steer_pressed {
                                            steer_err_ms += (duty - 1.0) * steer_dt_ms;
                                            if steer_phase_ms >= steer_min_pulse_ms && steer_err_ms <= 0.01 {
                                                steer_pressed = false;
                                                steer_phase_ms = 0.0;
                                            }
                                        } else {
                                            steer_err_ms += duty * steer_dt_ms;
                                            if (steer_phase_ms >= steer_min_pulse_ms && steer_err_ms >= -0.01)
                                                || steer_phase_ms >= 72.0
                                            {
                                                steer_pressed = true;
                                                steer_phase_ms = 0.0;
                                                steer_err_ms = 0.0;
                                            }
                                        }
                                        steer_err_ms = steer_err_ms.clamp(-steer_min_pulse_ms, steer_min_pulse_ms);
                                    }
                                }

                                if steer_pressed {
                                    if dir < 0 {
                                        insert_combo(&profile.motion.negative_key, &mut desired_keys);
                                    } else {
                                        insert_combo(&profile.motion.positive_key, &mut desired_keys);
                                    }
                                }
                            } else {
                                steer_dir = 0;
                                steer_pressed = false;
                                steer_phase_ms = 0.0;
                                steer_err_ms = 0.0;
                                steer_smooth_duty = 0.0;
                                steer_kick_left_ms = 0.0;
                            }
                        } else {
                            steer_dir = 0;
                            steer_pressed = false;
                            steer_phase_ms = 0.0;
                            steer_err_ms = 0.0;
                            steer_smooth_duty = 0.0;
                            steer_kick_left_ms = 0.0;
                        }
                    }

                    backend.sync_keys(&desired_keys, &mut active_keys);
                    target_mx = mx;
                    target_my = my;
                }

                smooth_mx = smooth_mx * (1.0 - SMOOTH_ALPHA) + target_mx * SMOOTH_ALPHA;
                smooth_my = smooth_my * (1.0 - SMOOTH_ALPHA) + target_my * SMOOTH_ALPHA;
                if target_mx == 0.0 && smooth_mx.abs() < 0.05 { smooth_mx = 0.0; }
                if target_my == 0.0 && smooth_my.abs() < 0.05 { smooth_my = 0.0; }

                rem_x += smooth_mx;
                rem_y += smooth_my;
                let dx = rem_x.trunc() as i32;
                let dy = rem_y.trunc() as i32;
                rem_x -= dx as f32;
                rem_y -= dy as f32;

                if dx != 0 || dy != 0 {
                    backend.move_mouse(dx, dy);
                }
            }
        }

        next_tick += TICK_INTERVAL;
        let now = Instant::now();
        if next_tick > now {
            thread::sleep(next_tick - now);
        } else {
            next_tick = now;
        }
    }
}
