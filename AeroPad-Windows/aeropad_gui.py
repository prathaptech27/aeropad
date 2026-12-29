#!/usr/bin/env python3
import atexit
import base64
import collections
import glob
import io
import json
import os
import re
import shutil
import signal
import socket
import subprocess
import sys
import tempfile
import threading
import time
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

# Optional fallback to legacy Tkinter window via `python3 aeropad_gui.py --tk`
if "--tk" in sys.argv:
    legacy = os.path.join(os.path.dirname(os.path.abspath(__file__)), "aeropad_gui_tk.py")
    if os.path.exists(legacy):
        os.execv(sys.executable, [sys.executable, legacy])

import qrcode
from PIL import Image

try:
    import updater
    APP_VERSION = getattr(updater, "APP_VERSION", "1.5.0")
except Exception:
    updater = None
    APP_VERSION = "1.5.0"

BASE_DIR = os.path.dirname(sys.executable) if getattr(sys, "frozen", False) else os.path.dirname(os.path.abspath(__file__))
PROFILES_DIR = os.path.join(BASE_DIR, "profiles")
ACTIVE_LAYOUT_FILE = os.path.join(tempfile.gettempdir(), "aeropad_active_profile.json")
PREFS_FILE = os.path.join(os.path.expanduser("~"), ".aeropad_glass_studio.json")
PC_SYNC_PORT = 55124
PULL_PORT = 55127
ALL_PROFILES_PORT = 55128
LIB_SYNC_PORT = 55129

RECEIVER_CANDIDATES = [
    os.path.join(BASE_DIR, "aeropad-receiver.exe" if os.name == "nt" else "aeropad-receiver"),
    os.path.abspath(os.path.join(BASE_DIR, "..", "pc-receiver", "target", "release", "aeropad-receiver")),
]


def find_receiver_bin():
    for p in RECEIVER_CANDIDATES:
        if os.path.exists(p):
            return p
    return RECEIVER_CANDIDATES[0]


def get_local_ip():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.settimeout(0.5)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


def make_qr_data_uri(payload, target_px=380, border_modules=4):
    qr = qrcode.QRCode(
        version=None,
        error_correction=qrcode.constants.ERROR_CORRECT_M,
        box_size=1,
        border=border_modules,
    )
    qr.add_data(payload)
    qr.make(fit=True)
    raw = qr.make_image(fill_color="black", back_color="white")
    img = raw.get_image() if hasattr(raw, "get_image") else raw
    img = img.convert("RGB")
    scale = max(1, target_px // max(1, img.size[0]))
    out_size = img.size[0] * scale
    nearest = getattr(Image, "Resampling", Image).NEAREST
    img = img.resize((out_size, out_size), nearest)
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    b64 = base64.b64encode(buf.getvalue()).decode("ascii")
    return f"data:image/png;base64,{b64}"


def default_profile(name="New Profile"):
    return {
        "name": name,
        "motion": {
            "enabled": False,
            "invert": False,
            "deadzone": 0.02,
            "sensitivity": 1.0,
            "negative_key": "KeyA",
            "positive_key": "KeyD",
            "wheel_x": 0.39,
            "wheel_y": 0.28,
            "wheel_size": 0.22,
        },
        "controls": [
            {"id": "up", "bit_index": 0, "label": "▲", "key": "KeyW", "x": 0.11, "y": 0.38, "width": 0.075, "height": 0.13, "color": 0xFF38BDF8, "shape": "rect"},
            {"id": "down", "bit_index": 1, "label": "▼", "key": "KeyS", "x": 0.11, "y": 0.68, "width": 0.075, "height": 0.13, "color": 0xFF38BDF8, "shape": "rect"},
            {"id": "left", "bit_index": 2, "label": "◀", "key": "KeyA", "x": 0.03, "y": 0.53, "width": 0.075, "height": 0.13, "color": 0xFF38BDF8, "shape": "rect"},
            {"id": "right", "bit_index": 3, "label": "▶", "key": "KeyD", "x": 0.19, "y": 0.53, "width": 0.075, "height": 0.13, "color": 0xFF38BDF8, "shape": "rect"},
            {"id": "tri", "bit_index": 9, "label": "△", "key": "KeyE", "x": 0.82, "y": 0.44, "width": 0.08, "height": 0.15, "color": 0xFF4ADE80, "shape": "circle"},
            {"id": "sqr", "bit_index": 10, "label": "□", "key": "KeyR", "x": 0.73, "y": 0.58, "width": 0.08, "height": 0.15, "color": 0xFFF472B6, "shape": "circle"},
            {"id": "cir", "bit_index": 11, "label": "○", "key": "CtrlLeft", "x": 0.90, "y": 0.58, "width": 0.08, "height": 0.15, "color": 0xFFFB7185, "shape": "circle"},
            {"id": "crs", "bit_index": 12, "label": "✕", "key": "Space", "x": 0.82, "y": 0.72, "width": 0.08, "height": 0.15, "color": 0xFF60A5FA, "shape": "circle"},
        ],
    }


def slugify(text):
    return re.sub(r"[^a-z0-9]+", "-", (text or "").strip().lower()).strip("-") or "custom"


class StudioManager:
    def __init__(self):
        self.lock = threading.Lock()
        self.proc = None
        self.active_file = None
        self.phone_ip = ""
        self.sync_version = 1
        self.ui_rev = 1
        self.server_running = True
        self.logs = collections.deque(maxlen=250)
        self.update_state = {
            "checking": False,
            "available": False,
            "latest": APP_VERSION,
            "url": "",
            "downloading": False,
            "progress": 0,
            "status": f"v{APP_VERSION}",
            "error": "",
        }
        self.settings = {
            "theme": "dark",
            "wheel_rate": float(os.environ.get("AEROPAD_WHEEL_RATE", "4.5")),
            "pulse_ms": int(float(os.environ.get("AEROPAD_STEER_PULSE_MS", "16"))),
            "full_lock": int(round(float(os.environ.get("AEROPAD_STEER_LOCK", "0.95")) * 100)),
            "analog_wheel": os.environ.get("AEROPAD_ANALOG_WHEEL", "0") == "1",
        }
        self._load_prefs()
        os.makedirs(PROFILES_DIR, exist_ok=True)
        files = self.list_profile_files()
        if files:
            saved_file = self.settings.get("last_profile", "")
            preferred = saved_file if saved_file in files else ("racing-tilt.json" if "racing-tilt.json" in files else files[0])
            self.select_profile(preferred, bump_phone_sync=False)
        self.add_log(f"AeroPad Glass Studio v{APP_VERSION} ready")
        self._start_pull_server()
        self._start_all_profiles_server()
        self._start_library_sync_server()
        threading.Timer(2.5, self.check_update_async).start()

    def add_log(self, msg):
        ts = time.strftime("%H:%M:%S")
        self.logs.append(f"[{ts}] {msg}")

    def _load_prefs(self):
        try:
            if os.path.exists(PREFS_FILE):
                with open(PREFS_FILE, "r", encoding="utf-8") as f:
                    d = json.load(f)
                if d.get("theme") in ("dark", "light"):
                    self.settings["theme"] = d["theme"]
                if "wheel_rate" in d:
                    self.settings["wheel_rate"] = round(max(1.0, min(15.0, float(d["wheel_rate"]))), 1)
                if "pulse_ms" in d:
                    self.settings["pulse_ms"] = max(8, min(50, int(d["pulse_ms"])))
                if "full_lock" in d:
                    self.settings["full_lock"] = max(75, min(100, int(d["full_lock"])))
                if "analog_wheel" in d:
                    self.settings["analog_wheel"] = bool(d["analog_wheel"])
                if isinstance(d.get("phone_ip"), str):
                    self.phone_ip = d["phone_ip"]
                if isinstance(d.get("last_profile"), str):
                    self.settings["last_profile"] = d["last_profile"]
        except Exception:
            pass

    def _save_prefs(self):
        try:
            payload = dict(self.settings)
            payload["phone_ip"] = self.phone_ip
            if self.active_file:
                payload["last_profile"] = self.active_file
            with open(PREFS_FILE, "w", encoding="utf-8") as f:
                json.dump(payload, f, indent=2)
        except Exception:
            pass

    def list_profile_files(self):
        return [os.path.basename(p) for p in sorted(glob.glob(os.path.join(PROFILES_DIR, "*.json")))]

    def normalize_profile(self, data, fallback_id="custom"):
        if not isinstance(data, dict):
            data = default_profile()
        pid = slugify(data.get("id") or data.get("name") or fallback_id)
        data["id"] = pid
        data.setdefault("name", pid.replace("-", " ").title())
        motion = data.setdefault("motion", {})
        motion.setdefault("enabled", False)
        motion.setdefault("invert", False)
        motion.setdefault("deadzone", 0.02)
        motion.setdefault("sensitivity", 1.0)
        motion.setdefault("negative_key", "KeyA")
        motion.setdefault("positive_key", "KeyD")
        motion.setdefault("wheel_x", 0.39)
        motion.setdefault("wheel_y", 0.28)
        motion.setdefault("wheel_size", 0.22)
        controls = data.setdefault("controls", [])
        for idx, c in enumerate(controls):
            c.setdefault("id", f"btn_{idx}")
            c.setdefault("bit_index", idx)
            c.setdefault("label", c.get("id", "BTN").upper())
            c.setdefault("key", "Space")
            c.setdefault("x", 0.45)
            c.setdefault("y", 0.45)
            c.setdefault("width", 0.09)
            c.setdefault("height", 0.14)
            c.setdefault("color", 0xFF818CF8)
            c.setdefault("shape", "circle" if c.get("id") in ("tri", "sqr", "cir", "crs") else "rect")
            c.setdefault("icon", "")
            c.setdefault("fx", "glow")
        return data

    def read_profile(self, filename):
        if not filename:
            return None
        safe = os.path.basename(filename)
        path = os.path.join(PROFILES_DIR, safe)
        if not os.path.exists(path):
            return None
        with open(path, "r", encoding="utf-8-sig") as f:
            data = json.load(f)
        return self.normalize_profile(data, fallback_id=os.path.splitext(safe)[0])

    def write_active_layout(self, profile_data):
        try:
            tmp_path = ACTIVE_LAYOUT_FILE + ".tmp"
            with open(tmp_path, "w", encoding="utf-8") as f:
                json.dump(profile_data, f, indent=2)
            os.replace(tmp_path, ACTIVE_LAYOUT_FILE)
        except Exception as exc:
            self.add_log(f"Active layout write failed: {exc}")

    def push_to_receiver(self, profile_data):
        if not profile_data:
            return False
        try:
            raw = json.dumps(profile_data).encode("utf-8")
            with socket.create_connection(("127.0.0.1", PC_SYNC_PORT), timeout=0.6) as s:
                s.sendall(raw)
            return True
        except Exception:
            return False

    def select_profile(self, filename, bump_phone_sync=True):
        data = self.read_profile(filename)
        if data is None:
            return None
        self.active_file = os.path.basename(filename)
        self.write_active_layout(data)
        self.push_to_receiver(data)
        if bump_phone_sync:
            self.sync_version += 1
        self._save_prefs()
        self.add_log(f"Loaded profile: {data.get('name', self.active_file)} (sync v{self.sync_version})")
        return data

    def save_profile(self, filename, profile_data, bump_phone_sync=True):
        safe = os.path.basename(filename)
        prof = self.normalize_profile(profile_data, fallback_id=os.path.splitext(safe)[0])
        path = os.path.join(PROFILES_DIR, safe)
        with open(path, "w", encoding="utf-8") as f:
            json.dump(prof, f, indent=2)
        self.active_file = safe
        self.write_active_layout(prof)
        self.push_to_receiver(prof)
        if bump_phone_sync:
            self.sync_version += 1
        self._save_prefs()
        self.add_log(f"Saved & synced: {prof.get('name', safe)} (sync v{self.sync_version})")
        return prof

    def create_profile(self, name):
        clean_name = (name or "").strip() or "Custom Profile"
        slug = slugify(clean_name)
        fn = f"{slug}.json"
        n = 2
        while os.path.exists(os.path.join(PROFILES_DIR, fn)):
            fn = f"{slug}-{n}.json"
            n += 1
        prof = default_profile(clean_name)
        prof["id"] = os.path.splitext(fn)[0]
        self.save_profile(fn, prof, bump_phone_sync=True)
        return fn, prof

    def delete_profile(self, filename):
        files = self.list_profile_files()
        if len(files) <= 1:
            return False, "Cannot delete the last remaining profile"
        safe = os.path.basename(filename or "")
        path = os.path.join(PROFILES_DIR, safe)
        if not os.path.exists(path):
            return False, "Profile not found"
        os.remove(path)
        self.add_log(f"Deleted profile: {safe}")
        remaining = self.list_profile_files()
        if self.active_file == safe and remaining:
            self.select_profile(remaining[0], bump_phone_sync=True)
        return True, f"Deleted {safe}"

    # Port 55127: Phone polls every 2s expecting {"version": int, "profile": {...}}
    def _start_pull_server(self):
        def _serve():
            try:
                srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                srv.bind(("0.0.0.0", PULL_PORT))
                srv.listen(5)
                srv.settimeout(1.0)
                while self.server_running:
                    try:
                        conn, addr = srv.accept()
                    except socket.timeout:
                        continue
                    try:
                        self.phone_ip = addr[0]
                        prof = self.read_profile(self.active_file) if self.active_file else default_profile()
                        payload = json.dumps({"version": self.sync_version, "profile": prof}).encode("utf-8")
                        conn.sendall(payload)
                    except Exception:
                        pass
                    finally:
                        try:
                            conn.close()
                        except Exception:
                            pass
                srv.close()
            except Exception as exc:
                self.add_log(f"Pull server port {PULL_PORT}: {exc}")

        threading.Thread(target=_serve, daemon=True).start()

    # Port 55128: Serves full profile library array to Android
    def _start_all_profiles_server(self):
        def _serve():
            try:
                srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                srv.bind(("0.0.0.0", ALL_PROFILES_PORT))
                srv.listen(5)
                srv.settimeout(1.0)
                while self.server_running:
                    try:
                        conn, _addr = srv.accept()
                    except socket.timeout:
                        continue
                    try:
                        items = []
                        for fn in self.list_profile_files():
                            p = self.read_profile(fn)
                            if p:
                                items.append(p)
                        conn.sendall(json.dumps(items).encode("utf-8"))
                    except Exception:
                        pass
                    finally:
                        try:
                            conn.close()
                        except Exception:
                            pass
                srv.close()
            except Exception as exc:
                self.add_log(f"Library list port {ALL_PROFILES_PORT}: {exc}")

        threading.Thread(target=_serve, daemon=True).start()

    # Port 55129: Receives profile switches/saves/deletes pushed from Android ProfileSync.kt
    def _start_library_sync_server(self):
        def _serve():
            try:
                srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                srv.bind(("0.0.0.0", LIB_SYNC_PORT))
                srv.listen(5)
                srv.settimeout(1.0)
                while self.server_running:
                    try:
                        conn, addr = srv.accept()
                    except socket.timeout:
                        continue
                    try:
                        self.phone_ip = addr[0]
                        conn.settimeout(2.0)
                        chunks = []
                        while True:
                            buf = conn.recv(8192)
                            if not buf:
                                break
                            chunks.append(buf)
                        conn.close()
                        raw = b"".join(chunks).decode("utf-8").strip()
                        if not raw:
                            continue
                        msg = json.loads(raw)
                        action = msg.get("action", "save")
                        if action == "save" and "profile" in msg:
                            prof = self.normalize_profile(msg["profile"])
                            pid = prof["id"]
                            fn = f"{pid}.json"
                            with open(os.path.join(PROFILES_DIR, fn), "w", encoding="utf-8") as f:
                                json.dump(prof, f, indent=2)
                            self.active_file = fn
                            self.write_active_layout(prof)
                            self.push_to_receiver(prof)
                            self.ui_rev += 1
                            self._save_prefs()
                            self.add_log(f"Synced from phone: {prof.get('name')} ({fn})")
                        elif action == "delete" and msg.get("id"):
                            pid = slugify(msg["id"])
                            fn = f"{pid}.json"
                            fpath = os.path.join(PROFILES_DIR, fn)
                            if os.path.exists(fpath) and len(self.list_profile_files()) > 1:
                                os.remove(fpath)
                                if self.active_file == fn:
                                    rem = self.list_profile_files()
                                    if rem:
                                        self.select_profile(rem[0], bump_phone_sync=False)
                                self.ui_rev += 1
                                self.add_log(f"Deleted from phone: {fn}")
                    except Exception:
                        pass
                srv.close()
            except Exception as exc:
                self.add_log(f"Library sync port {LIB_SYNC_PORT}: {exc}")

        threading.Thread(target=_serve, daemon=True).start()

    def sync_to_phone(self, ip_override=""):
        if ip_override and ip_override.strip():
            self.phone_ip = ip_override.strip()
        prof = self.read_profile(self.active_file)
        if not prof:
            return False, "No active profile loaded"
        self.write_active_layout(prof)
        pushed_rx = self.push_to_receiver(prof)
        self.sync_version += 1
        self._save_prefs()
        rx_note = " + PC receiver updated" if pushed_rx else ""
        self.add_log(f"Pushed '{prof.get('name')}' (v{self.sync_version}) for phone pull{rx_note}")
        return True, f"Synced v{self.sync_version} (phone auto-pulls in ≤2s){rx_note}"

    def is_running(self):
        return self.proc is not None and self.proc.poll() is None

    def _pipe_reader(self, proc):
        try:
            for line in proc.stdout:
                cleaned = line.strip()
                if cleaned:
                    self.add_log(cleaned)
        except Exception:
            pass

    def start_receiver(self):
        with self.lock:
            if self.is_running():
                return True, "Receiver already running"
            bin_path = find_receiver_bin()
            if not os.path.exists(bin_path):
                msg = f"Receiver binary not found at {bin_path}"
                self.add_log(msg)
                return False, msg
            active_data = self.read_profile(self.active_file) if self.active_file else None
            if active_data:
                self.write_active_layout(active_data)
            env = os.environ.copy()
            env["AEROPAD_WHEEL_RATE"] = f"{self.settings['wheel_rate']:.1f}"
            env["AEROPAD_STEER_PULSE_MS"] = str(self.settings["pulse_ms"])
            env["AEROPAD_STEER_LOCK"] = f"{self.settings['full_lock'] / 100.0:.2f}"
            env["AEROPAD_ANALOG_WHEEL"] = "1" if self.settings.get("analog_wheel") else "0"
            try:
                self.proc = subprocess.Popen(
                    [bin_path],
                    cwd=BASE_DIR,
                    env=env,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.STDOUT,
                    text=True,
                    bufsize=1,
                )
                threading.Thread(target=self._pipe_reader, args=(self.proc,), daemon=True).start()
                if active_data:
                    threading.Timer(0.45, self.push_to_receiver, args=(active_data,)).start()
                self.add_log(
                    f"Receiver started (Rate={env['AEROPAD_WHEEL_RATE']}x, Pulse={env['AEROPAD_STEER_PULSE_MS']}ms, Lock={self.settings['full_lock']}%)"
                )
                return True, "Receiver started"
            except Exception as exc:
                self.proc = None
                self.add_log(f"Start receiver error: {exc}")
                return False, str(exc)

    def stop_receiver(self):
        with self.lock:
            if self.proc is not None:
                try:
                    self.proc.terminate()
                    self.proc.wait(timeout=2)
                except Exception:
                    try:
                        self.proc.kill()
                    except Exception:
                        pass
                self.proc = None
                self.add_log("Receiver stopped")
            return True, "Receiver stopped"

    def restart_if_running(self):
        if self.is_running():
            self.stop_receiver()
            time.sleep(0.15)
            return self.start_receiver()
        return True, "Settings saved"

    def check_update_async(self):
        if updater is None:
            self.update_state.update({"checking": False, "status": "updater.py missing", "error": "updater.py missing"})
            return self.update_state
        if self.update_state.get("checking") or self.update_state.get("downloading"):
            return self.update_state
        self.update_state.update({"checking": True, "error": "", "status": "Checking GitHub..."})

        def _worker():
            try:
                res = updater.check_for_update()
                if res:
                    latest, url = res
                    self.update_state.update({
                        "checking": False,
                        "available": True,
                        "latest": latest,
                        "url": url,
                        "status": f"Update available: v{latest}",
                        "error": "",
                    })
                    self.add_log(f"Update available: v{latest} (current v{APP_VERSION})")
                else:
                    self.update_state.update({
                        "checking": False,
                        "available": False,
                        "latest": APP_VERSION,
                        "url": "",
                        "status": f"Up to date (v{APP_VERSION})",
                        "error": "",
                    })
            except Exception as exc:
                self.update_state.update({
                    "checking": False,
                    "status": "Update check failed",
                    "error": str(exc),
                })
                self.add_log(f"Update check failed: {exc}")

        threading.Thread(target=_worker, daemon=True).start()
        return self.update_state

    def apply_update_async(self):
        if updater is None:
            return False, "updater.py not found"
        url = self.update_state.get("url", "")
        if not url:
            return False, "Click Check for Updates first"
        if self.update_state.get("downloading"):
            return True, "Already downloading..."
        self.update_state.update({
            "downloading": True,
            "progress": 0,
            "error": "",
            "status": "Starting download...",
        })
        self.add_log(f"Downloading AeroPad v{self.update_state.get('latest')}...")

        def _prog(pct):
            self.update_state["progress"] = int(pct)
            self.update_state["status"] = f"Downloading... {int(pct)}%"

        def _stat(msg):
            self.update_state["status"] = str(msg)
            self.add_log(str(msg))

        def _err(msg):
            self.update_state["downloading"] = False
            self.update_state["error"] = str(msg)
            self.update_state["status"] = f"Failed: {msg}"
            self.add_log(f"Update failed: {msg}")

        threading.Thread(
            target=updater.download_and_apply_update,
            kwargs={
                "zip_url": url,
                "on_progress": _prog,
                "on_error": _err,
                "on_status": _stat,
                "before_restart": self.stop_receiver,
            },
            daemon=True,
        ).start()
        return True, "Downloading update..."

    def get_state_payload(self):
        ip = get_local_ip()
        payload = f"aeropad://{ip}"
        profiles = []
        for fn in self.list_profile_files():
            p = self.read_profile(fn)
            if p:
                profiles.append({
                    "file": fn,
                    "name": p.get("name", fn),
                    "motion_enabled": bool(p.get("motion", {}).get("enabled", False)),
                    "count": len(p.get("controls", [])),
                })
        active_data = self.read_profile(self.active_file) if self.active_file else None
        return {
            "version": APP_VERSION,
            "ui_rev": self.ui_rev,
            "ip": ip,
            "phone_ip": self.phone_ip,
            "payload": payload,
            "qr_thumb": make_qr_data_uri(payload, target_px=96, border_modules=2),
            "qr_large": make_qr_data_uri(payload, target_px=380, border_modules=4),
            "running": self.is_running(),
            "receiver_bin": find_receiver_bin(),
            "settings": self.settings,
            "active_file": self.active_file,
            "active_profile": active_data,
            "profiles": profiles,
            "logs": list(self.logs),
            "update": self.update_state,
        }


MANAGER = StudioManager()
atexit.register(MANAGER.stop_receiver)

HTML_PAGE = r"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>AeroPad Studio</title>
<link rel="icon" type="image/svg+xml" href="data:image/svg+xml,%3Csvg xmlns=%27http://www.w3.org/2000/svg%27 viewBox=%270 0 64 64%27%3E%3Crect width=%2764%27 height=%2764%27 rx=%2716%27 fill=%27%234F46E5%27/%3E%3Ccircle cx=%2732%27 cy=%2732%27 r=%2718%27 fill=%27none%27 stroke=%27white%27 stroke-width=%275%27/%3E%3Ccircle cx=%2732%27 cy=%2732%27 r=%275%27 fill=%27%2310B981%27/%3E%3C/svg%3E" />
<style>
  :root {
    --radius: 18px;
    --indigo: #4f46e5;
    --indigo-light: #818cf8;
    --emerald: #10b981;
    --emerald-bg: rgba(16, 185, 129, 0.14);
    --amber: #f59e0b;
    --amber-bg: rgba(245, 158, 11, 0.16);
    --rose: #ef4444;
    --rose-bg: rgba(239, 68, 68, 0.16);
    --bg-base: #0b1120;
    --glass-bg: rgba(20, 29, 49, 0.74);
    --glass-elev: rgba(30, 41, 66, 0.78);
    --glass-border: rgba(129, 140, 248, 0.24);
    --text-main: #f8fafc;
    --text-sub: #94a3b8;
    --canvas-grid: rgba(148, 163, 184, 0.08);
    --shadow: 0 18px 42px rgba(2, 6, 23, 0.48);
  }
  body.light {
    --bg-base: #eef2ff;
    --glass-bg: rgba(255, 255, 255, 0.80);
    --glass-elev: rgba(241, 245, 249, 0.92);
    --glass-border: rgba(79, 70, 229, 0.22);
    --text-main: #0f172a;
    --text-sub: #475569;
    --canvas-grid: rgba(15, 23, 42, 0.06);
    --shadow: 0 14px 34px rgba(15, 23, 42, 0.10);
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: Inter, "Segoe UI", system-ui, -apple-system, sans-serif;
    background: var(--bg-base);
    color: var(--text-main);
    min-height: 100vh;
    padding: 14px;
    background-image:
      radial-gradient(640px circle at 10% 8%, rgba(79, 70, 229, 0.28), transparent 55%),
      radial-gradient(560px circle at 90% 15%, rgba(16, 185, 129, 0.18), transparent 52%),
      radial-gradient(520px circle at 52% 96%, rgba(245, 158, 11, 0.14), transparent 55%);
    transition: background 0.22s ease, color 0.22s ease;
  }
  .shell {
    max-width: 1360px;
    margin: 0 auto;
    display: flex;
    flex-direction: column;
    gap: 12px;
  }
  .glass {
    background: var(--glass-bg);
    backdrop-filter: blur(18px);
    -webkit-backdrop-filter: blur(18px);
    border: 1px solid var(--glass-border);
    border-radius: var(--radius);
    box-shadow: var(--shadow);
  }
  .topbar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    padding: 10px 16px;
    flex-wrap: wrap;
  }
  .brand-group { display: flex; align-items: center; gap: 12px; }
  .qr-chip {
    background: #ffffff;
    border: 2px solid var(--indigo-light);
    border-radius: 12px;
    padding: 4px;
    cursor: pointer;
    display: flex;
    flex-direction: column;
    align-items: center;
    transition: transform 0.15s ease, box-shadow 0.15s ease;
  }
  .qr-chip:hover {
    transform: translateY(-2px);
    box-shadow: 0 8px 20px rgba(79, 70, 229, 0.42);
  }
  .qr-chip img {
    width: 60px;
    height: 60px;
    image-rendering: pixelated;
    display: block;
  }
  .qr-hint { font-size: 8px; font-weight: 800; color: #0f172a; margin-top: 2px; }
  .logo-badge {
    width: 36px;
    height: 36px;
    border-radius: 11px;
    background: linear-gradient(135deg, #4f46e5, #818cf8);
    display: grid;
    place-items: center;
    color: #fff;
    font-weight: 900;
    font-size: 17px;
    box-shadow: 0 6px 16px rgba(79, 70, 229, 0.42);
  }
  .title-block h1 { font-size: 15px; font-weight: 800; letter-spacing: 0.03em; }
  .title-block .ip-line {
    font-family: ui-monospace, "JetBrains Mono", Consolas, monospace;
    font-size: 14px;
    font-weight: 800;
    color: var(--indigo-light);
  }
  .title-block .sub-line { font-size: 11px; color: var(--text-sub); }
  .pill {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 6px;
    border-radius: 999px;
    padding: 7px 14px;
    font-size: 12px;
    font-weight: 700;
    border: 1px solid var(--glass-border);
    background: var(--glass-elev);
    color: var(--text-main);
    cursor: pointer;
    transition: transform 0.14s ease, filter 0.14s ease;
    user-select: none;
  }
  .pill:hover { transform: translateY(-1px); filter: brightness(1.08); }
  .pill.sm { padding: 5px 10px; font-size: 11px; }
  .pill.indigo {
    background: linear-gradient(135deg, #4f46e5, #6366f1);
    color: #ffffff;
    border-color: #818cf8;
    box-shadow: 0 6px 16px rgba(79, 70, 229, 0.36);
  }
  .pill.emerald {
    background: var(--emerald-bg);
    color: var(--emerald);
    border-color: rgba(16, 185, 129, 0.55);
  }
  .pill.amber {
    background: var(--amber-bg);
    color: var(--amber);
    border-color: rgba(245, 158, 11, 0.65);
  }
  .pill.rose {
    background: var(--rose-bg);
    color: var(--rose);
    border-color: rgba(239, 68, 68, 0.55);
  }
  .pill.listening {
    background: linear-gradient(135deg, #d97706, #f59e0b);
    color: #0b1120;
    border-color: #fde68a;
    animation: pulseGlow 1s infinite alternate;
  }
  @keyframes pulseGlow {
    from { box-shadow: 0 0 8px rgba(245, 158, 11, 0.45); }
    to { box-shadow: 0 0 22px rgba(245, 158, 11, 0.9); }
  }
  .dot {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: currentColor;
    box-shadow: 0 0 8px currentColor;
  }
  .actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
  .nav-wrap { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
  .seg-nav { display: inline-flex; gap: 6px; padding: 5px; border-radius: 999px; }
  .seg-btn {
    border: 1px solid transparent;
    background: transparent;
    color: var(--text-sub);
    padding: 7px 16px;
    border-radius: 999px;
    font-size: 12px;
    font-weight: 700;
    cursor: pointer;
    transition: all 0.15s ease;
  }
  .seg-btn.active {
    background: linear-gradient(135deg, #4f46e5, #6366f1);
    color: #ffffff;
    border-color: #818cf8;
    box-shadow: 0 6px 14px rgba(79, 70, 229, 0.35);
  }
  .workspace {
    display: grid;
    grid-template-columns: 1.6fr 1fr;
    gap: 12px;
    align-items: stretch;
  }
  @media (max-width: 980px) { .workspace { grid-template-columns: 1fr; } }
  .card { padding: 14px; display: flex; flex-direction: column; gap: 10px; }
  .card-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
  .card-title { font-size: 11px; font-weight: 800; letter-spacing: 0.08em; color: var(--text-sub); text-transform: uppercase; }
  .stage {
    position: relative;
    width: 100%;
    aspect-ratio: 16 / 9;
    min-height: 380px;
    border-radius: 14px;
    border: 1px solid var(--glass-border);
    background-color: rgba(11, 17, 32, 0.58);
    background-image:
      linear-gradient(var(--canvas-grid) 1px, transparent 1px),
      linear-gradient(90deg, var(--canvas-grid) 1px, transparent 1px);
    background-size: 26px 26px;
    overflow: hidden;
    user-select: none;
    touch-action: none;
  }
  body.light .stage { background-color: rgba(248, 250, 252, 0.92); }
  .ctrl-btn {
    position: absolute;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 3px;
    border-radius: 14px;
    border: 2px solid var(--accent, #818cf8);
    background: var(--btn-fill, rgba(30, 41, 66, 0.78));
    color: var(--text-main);
    cursor: grab;
    box-shadow: 0 6px 18px rgba(2, 6, 23, 0.34);
    transition: box-shadow 0.12s ease, border-color 0.12s ease;
    padding: 4px 6px;
    text-align: center;
    overflow: hidden;
  }
  .ctrl-btn:active { cursor: grabbing; }
  .ctrl-btn.circle { border-radius: 50%; }
  .ctrl-btn.selected {
    border-color: #f59e0b !important;
    box-shadow: 0 0 0 3px rgba(245, 158, 11, 0.35), 0 10px 24px rgba(245, 158, 11, 0.25);
    z-index: 5;
  }
  .ctrl-lbl { font-size: 13px; font-weight: 800; line-height: 1.05; pointer-events: none; }
  .ctrl-key {
    font-size: 10px;
    font-weight: 700;
    font-family: ui-monospace, Consolas, monospace;
    color: var(--text-sub);
    background: rgba(15, 23, 42, 0.45);
    padding: 1px 6px;
    border-radius: 999px;
    pointer-events: none;
    max-width: 95%;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  body.light .ctrl-key { background: rgba(226, 232, 240, 0.85); color: #334155; }
  .wheel-preview {
    position: absolute;
    border-radius: 50%;
    border: 9px solid rgba(99, 102, 241, 0.45);
    background: radial-gradient(circle, rgba(30, 41, 66, 0.86) 38%, rgba(15, 23, 42, 0.94) 100%);
    box-shadow: 0 0 0 2px rgba(129, 140, 248, 0.48), 0 16px 32px rgba(2, 6, 23, 0.5);
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    pointer-events: none;
  }
  .wheel-marker {
    position: absolute;
    top: -11px;
    left: 50%;
    transform: translateX(-50%);
    width: 11px;
    height: 15px;
    border-radius: 4px;
    background: #38bdf8;
    box-shadow: 0 0 10px #38bdf8;
  }
  .telemetry-bar {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 10px;
    padding: 8px 12px;
    border-radius: 12px;
    background: var(--glass-elev);
    border: 1px solid var(--glass-border);
    font-size: 11px;
    color: var(--text-sub);
    flex-wrap: wrap;
  }
  .section-box { display: none; flex-direction: column; gap: 10px; }
  .section-box.visible { display: flex; }
  .profile-list { display: flex; flex-direction: column; gap: 7px; max-height: 310px; overflow-y: auto; }
  .profile-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 9px 12px;
    border-radius: 12px;
    background: var(--glass-elev);
    border: 1px solid var(--glass-border);
    cursor: pointer;
    transition: all 0.14s ease;
  }
  .profile-row.active {
    border-color: var(--indigo-light);
    background: rgba(79, 70, 229, 0.22);
  }
  .profile-name { font-size: 13px; font-weight: 700; }
  .profile-file { font-size: 10px; color: var(--text-sub); font-family: monospace; }
  .field-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
  .field { display: flex; flex-direction: column; gap: 4px; font-size: 10px; color: var(--text-sub); font-weight: 800; letter-spacing: 0.04em; }
  .field input, .field select {
    padding: 8px 10px;
    border-radius: 10px;
    border: 1px solid var(--glass-border);
    background: var(--glass-elev);
    color: var(--text-main);
    font-family: ui-monospace, Consolas, monospace;
    font-weight: 700;
    font-size: 12px;
  }
  .slider-row { display: flex; flex-direction: column; gap: 5px; }
  .slider-top { display: flex; justify-content: space-between; align-items: center; font-size: 12px; font-weight: 600; }
  .stepper { display: inline-flex; align-items: center; gap: 6px; }
  .step-btn {
    width: 24px;
    height: 24px;
    border-radius: 50%;
    border: 1px solid var(--glass-border);
    background: var(--glass-elev);
    color: var(--indigo-light);
    font-weight: 900;
    cursor: pointer;
  }
  .step-val { min-width: 50px; text-align: center; font-family: monospace; font-weight: 800; color: var(--indigo-light); }
  input[type="range"] { width: 100%; accent-color: var(--indigo); cursor: pointer; }
  .switch-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 8px 12px;
    border-radius: 12px;
    background: var(--glass-elev);
    border: 1px solid var(--glass-border);
    font-size: 12px;
    font-weight: 600;
  }
  .switch-row input { width: 18px; height: 18px; accent-color: var(--emerald); cursor: pointer; }
  .swatch-row { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
  .swatch {
    width: 24px;
    height: 24px;
    border-radius: 50%;
    border: 2px solid rgba(255,255,255,0.4);
    cursor: pointer;
  }
  .chip-row { display: flex; gap: 6px; flex-wrap: wrap; }
  .logs-panel {
    display: none;
    padding: 12px 14px;
    font-family: ui-monospace, Consolas, monospace;
    font-size: 11px;
    max-height: 170px;
    overflow-y: auto;
    color: var(--text-sub);
    white-space: pre-wrap;
  }
  .logs-panel.open { display: block; }
  .modal-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(2, 6, 23, 0.72);
    backdrop-filter: blur(8px);
    display: none;
    align-items: center;
    justify-content: center;
    z-index: 99;
    padding: 20px;
  }
  .modal-backdrop.open { display: flex; }
  .modal-card {
    padding: 24px;
    max-width: 440px;
    width: 100%;
    text-align: center;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 14px;
  }
  .modal-qr-frame {
    background: #ffffff;
    padding: 16px;
    border-radius: 16px;
    box-shadow: 0 12px 32px rgba(0, 0, 0, 0.35);
  }
  .modal-qr-frame img { width: 320px; height: 320px; image-rendering: pixelated; display: block; cursor: pointer; }
  .toast {
    position: fixed;
    bottom: 18px;
    right: 18px;
    padding: 10px 16px;
    border-radius: 999px;
    background: linear-gradient(135deg, #4f46e5, #6366f1);
    color: #fff;
    font-size: 12px;
    font-weight: 700;
    opacity: 0;
    pointer-events: none;
    transform: translateY(8px);
    transition: all 0.2s ease;
    box-shadow: 0 10px 24px rgba(79, 70, 229, 0.45);
    z-index: 120;
  }
  .toast.show { opacity: 1; transform: translateY(0); }
</style>
</head>
<body>
<div class="shell">
  <header class="glass topbar">
    <div class="brand-group">
      <div class="qr-chip" onclick="openQrModal()" title="Click to enlarge QR code">
        <img id="qrThumb" alt="QR Code" />
        <span class="qr-hint">⛶ ENLARGE</span>
      </div>
      <div class="logo-badge">⚡</div>
      <div class="title-block">
        <h1>AEROPAD STUDIO <span id="verTag" style="font-size:11px;color:var(--emerald);font-weight:700;"></span></h1>
        <div class="ip-line" id="ipReadout">Detecting IP...</div>
        <div class="sub-line">Click QR to scan · Click any canvas button to bind keyboard keys</div>
      </div>
    </div>

    <div class="actions">
      <span id="statusPill" class="pill rose"><span class="dot"></span> RECEIVER OFFLINE</span>
      <button id="updTopBtn" class="pill emerald" style="display:none;" onclick="applyUpdate()">⬆ UPDATE</button>
      <button class="pill" onclick="syncToPhone()">📱 SYNC TO PHONE</button>
      <button id="receiverBtn" class="pill indigo" onclick="toggleReceiver()">▶ START RECEIVER</button>
      <button class="pill" onclick="toggleTheme()" id="themeBtn">🌙 Dark Glass</button>
    </div>
  </header>

  <div class="nav-wrap">
    <nav class="glass seg-nav">
      <button class="seg-btn active" data-tab="profiles" onclick="switchTab('profiles')">PROFILES</button>
      <button class="seg-btn" data-tab="keys" onclick="switchTab('keys')">EDIT KEYS</button>
      <button class="seg-btn" data-tab="steering" onclick="switchTab('steering')">SETTINGS &amp; STEERING</button>
      <button class="seg-btn" data-tab="connect" onclick="switchTab('connect')">CONNECT &amp; SYNC</button>
    </nav>
    <div style="display:flex;gap:8px;align-items:center;">
      <button class="pill sm" onclick="toggleLogs()">▤ LOGS</button>
      <button class="pill sm indigo" onclick="saveAll()">✓ SAVE PROFILE</button>
    </div>
  </div>

  <main class="workspace">
    <section class="glass card">
      <div class="card-head">
        <span class="card-title" id="canvasHeader">LIVE CONTROLLER CANVAS</span>
        <div style="display:flex;gap:6px;flex-wrap:wrap;">
          <button class="pill sm" onclick="addControl()">+ ADD BUTTON</button>
          <button class="pill sm" onclick="previewWheel(-30)">◀ -30°</button>
          <button class="pill sm" onclick="previewWheel(0)">0°</button>
          <button class="pill sm" onclick="previewWheel(30)">+30° ▶</button>
        </div>
      </div>

      <div class="stage" id="canvasStage"></div>

      <div class="telemetry-bar">
        <span>Tip: <strong>Drag</strong> any button to move · <strong>Click</strong> to edit &amp; bind keyboard keys</span>
        <span>Active: <strong id="activeFileLabel">—</strong></span>
      </div>
    </section>

    <aside class="glass card">
      <div class="card-head">
        <span class="card-title" id="inspectorTitle">PROFILES</span>
        <span id="dirtyBadge" class="pill sm emerald" style="cursor:default;">● SAVED</span>
      </div>

      <!-- TAB 1: PROFILES -->
      <div id="tab-profiles" class="section-box visible">
        <div class="profile-list" id="profileList"></div>
        <div style="display:flex;gap:8px;">
          <input id="newProfileName" type="text" placeholder="New profile name (e.g. Asphalt 9)"
            style="flex:1;padding:8px 10px;border-radius:10px;border:1px solid var(--glass-border);background:var(--glass-elev);color:var(--text-main);font-size:12px;" />
          <button class="pill sm indigo" onclick="createProfile()">+ NEW</button>
        </div>
        <div style="display:flex;gap:8px;justify-content:space-between;">
          <button class="pill sm indigo" style="flex:1;" onclick="saveAll()">✓ SAVE CURRENT</button>
          <button class="pill sm rose" onclick="deleteActiveProfile()">🗑 DELETE</button>
        </div>
      </div>

      <!-- TAB 2: EDIT KEYS (WITH KEYBOARD CAPTURE!) -->
      <div id="tab-keys" class="section-box">
        <div id="noSelectionHint" style="font-size:12px;color:var(--text-sub);padding:10px;border-radius:12px;background:var(--glass-elev);border:1px solid var(--glass-border);">
          Click any button on the controller canvas on the left to change its keyboard key, label, size, shape, or color.
        </div>

        <div id="keyEditorBody" style="display:none;flex-direction:column;gap:10px;">
          <button id="captureBtn" class="pill amber" style="width:100%;padding:10px;" onclick="startKeyCapture('control')">
            🎹 CLICK HERE, THEN PRESS KEY ON KEYBOARD
          </button>

          <div class="field-grid">
            <label class="field">BUTTON LABEL<input type="text" id="ctrlLabel" oninput="updateSelected('label', this.value)" /></label>
            <label class="field">PC KEY BINDING<input type="text" id="ctrlKey" oninput="updateSelected('key', this.value)" /></label>
          </div>

          <div class="chip-row">
            <button class="pill sm" onclick="assignQuickKey('MouseLeft')">L-Click</button>
            <button class="pill sm" onclick="assignQuickKey('MouseRight')">R-Click</button>
            <button class="pill sm" onclick="assignQuickKey('Space')">Space</button>
            <button class="pill sm" onclick="assignQuickKey('ShiftLeft')">Shift</button>
            <button class="pill sm" onclick="assignQuickKey('CtrlLeft')">Ctrl</button>
            <button class="pill sm" onclick="assignQuickKey('Escape')">Esc</button>
            <button class="pill sm" onclick="assignQuickKey('Tab')">Tab</button>
            <button class="pill sm" onclick="assignQuickKey('Enter')">Enter</button>
          </div>

          <div class="field-grid">
            <label class="field">SHAPE
              <select id="ctrlShape" onchange="updateSelected('shape', this.value)">
                <option value="rect">Rounded Rect</option>
                <option value="circle">Circle</option>
              </select>
            </label>
            <label class="field">BIT INDEX
              <input type="number" id="ctrlBit" min="0" max="31" oninput="updateSelected('bit_index', parseInt(this.value||'0',10))" />
            </label>
          </div>

          <div class="slider-row">
            <div class="slider-top"><span>Width</span><span class="step-val" id="ctrlWVal">9%</span></div>
            <input type="range" id="ctrlW" min="5" max="28" step="1" oninput="updateSelected('width', parseFloat(this.value)/100)" />
          </div>
          <div class="slider-row">
            <div class="slider-top"><span>Height</span><span class="step-val" id="ctrlHVal">14%</span></div>
            <input type="range" id="ctrlH" min="7" max="32" step="1" oninput="updateSelected('height', parseFloat(this.value)/100)" />
          </div>

          <div>
            <div class="card-title" style="margin-bottom:6px;">GLOW ACCENT COLOR</div>
            <div class="swatch-row" id="swatchRow"></div>
          </div>

          <div style="display:flex;gap:8px;margin-top:4px;">
            <button class="pill sm indigo" style="flex:1;" onclick="saveAll()">✓ SAVE KEY</button>
            <button class="pill sm rose" onclick="deleteSelectedControl()">🗑 REMOVE BUTTON</button>
          </div>
        </div>
      </div>

      <!-- TAB 3: SETTINGS & STEERING -->
      <div id="tab-steering" class="section-box">
        <label class="switch-row">
          <span>Enable Motion / Gyro Steering</span>
          <input type="checkbox" id="motionEnabled" onchange="updateMotion('enabled', this.checked)" />
        </label>
        <label class="switch-row" title="Forza, BeamNG, GTA, ETS2 — true 1:1 Linux ABS_X steering wheel">
          <span>Analog Virtual Wheel (1:1 ABS_X · Linux)</span>
          <input type="checkbox" id="analogWheelChk" onchange="setSetting('analog_wheel', this.checked)" />
        </label>
        <label class="switch-row">
          <span>Invert Steering Direction</span>
          <input type="checkbox" id="motionInvert" onchange="updateMotion('invert', this.checked)" />
        </label>

        <div class="field-grid">
          <div class="field">
            STEER LEFT KEY
            <div style="display:flex;gap:4px;">
              <input type="text" id="negKey" style="flex:1;min-width:0;" oninput="updateMotion('negative_key', this.value)" />
              <button id="capLeftBtn" class="pill sm amber" onclick="startKeyCapture('steer_left')" title="Press key on keyboard">🎹</button>
            </div>
          </div>
          <div class="field">
            STEER RIGHT KEY
            <div style="display:flex;gap:4px;">
              <input type="text" id="posKey" style="flex:1;min-width:0;" oninput="updateMotion('positive_key', this.value)" />
              <button id="capRightBtn" class="pill sm amber" onclick="startKeyCapture('steer_right')" title="Press key on keyboard">🎹</button>
            </div>
          </div>
        </div>

        <div class="slider-row">
          <div class="slider-top">
            <span>Closed-Loop Wheel Sync Rate</span>
            <span class="stepper">
              <button class="step-btn" onclick="stepSetting('wheel_rate', -0.5, 1, 15)">−</button>
              <span class="step-val" id="rateVal">4.5x</span>
              <button class="step-btn" onclick="stepSetting('wheel_rate', 0.5, 1, 15)">+</button>
            </span>
          </div>
          <input type="range" id="rateSlider" min="1" max="15" step="0.5" value="4.5" oninput="setSetting('wheel_rate', this.value)" />
        </div>

        <div class="slider-row">
          <div class="slider-top">
            <span>Base Pulse Width</span>
            <span class="stepper">
              <button class="step-btn" onclick="stepSetting('pulse_ms', -2, 8, 50)">−</button>
              <span class="step-val" id="pulseVal">16 ms</span>
              <button class="step-btn" onclick="stepSetting('pulse_ms', 2, 8, 50)">+</button>
            </span>
          </div>
          <input type="range" id="pulseSlider" min="8" max="50" step="2" value="16" oninput="setSetting('pulse_ms', this.value)" />
        </div>

        <div class="slider-row">
          <div class="slider-top">
            <span>Full Lock Threshold</span>
            <span class="stepper">
              <button class="step-btn" onclick="stepSetting('full_lock', -5, 75, 100)">−</button>
              <span class="step-val" id="lockVal">95%</span>
              <button class="step-btn" onclick="stepSetting('full_lock', 5, 75, 100)">+</button>
            </span>
          </div>
          <input type="range" id="lockSlider" min="75" max="100" step="1" value="95" oninput="setSetting('full_lock', this.value)" />
        </div>

        <button class="pill indigo" style="width:100%;" onclick="saveAll()">✓ SAVE &amp; APPLY STEERING</button>
      </div>

      <!-- TAB 4: CONNECT & SYNC -->
      <div id="tab-connect" class="section-box">
        <div class="switch-row">
          <span>PC IP Address</span>
          <strong id="connectIp" style="font-family:monospace;color:var(--indigo-light);">—</strong>
        </div>
        <label class="field">PHONE IP (FOR PUSH SYNC)
          <input type="text" id="phoneIpInput" placeholder="e.g. 10.64.67.205 (auto-fills when phone pulls)" />
        </label>
        <div style="display:flex;gap:8px;flex-wrap:wrap;">
          <button class="pill sm indigo" style="flex:1;" onclick="syncToPhone()">📱 SYNC PROFILE TO PHONE</button>
          <button class="pill sm amber" onclick="openQrModal()">⛶ ENLARGE QR</button>
          <button class="pill sm" onclick="refreshState()">↻ REFRESH IP</button>
        </div>
        <div class="switch-row">
          <span>Ports</span>
          <span style="font-family:monospace;font-size:11px;color:var(--text-sub);">UDP 55123 · TCP 55124 / 55127–55129</span>
        </div>
        <div class="switch-row">
          <span>App Updates</span>
          <span id="updStatusTxt" style="font-size:11px;color:var(--text-sub);font-weight:700;">Checking...</span>
        </div>
        <div style="display:flex;gap:8px;flex-wrap:wrap;">
          <button class="pill sm" id="updCheckBtn" onclick="checkUpdate()">↻ CHECK FOR UPDATES</button>
          <button class="pill sm emerald" id="updApplyBtn" style="display:none;" onclick="applyUpdate()">⬇ INSTALL UPDATE</button>
        </div>
      </div>
    </aside>
  </main>

  <section class="glass logs-panel" id="logsPanel"></section>
</div>

<div class="modal-backdrop" id="qrModal" onclick="if(event.target===this) closeQrModal()">
  <div class="glass modal-card">
    <h2 style="font-size:15px;letter-spacing:0.06em;color:var(--indigo-light);">SCAN WITH AEROPAD MOBILE</h2>
    <div class="modal-qr-frame">
      <img id="qrLarge" alt="Large QR Code" onclick="closeQrModal()" />
    </div>
    <div id="qrModalIp" style="font-family:monospace;font-size:14px;font-weight:800;"></div>
    <div style="font-size:11px;color:var(--text-sub);">Click the QR code or press Esc to close</div>
    <div style="display:flex;gap:10px;">
      <button class="pill amber" onclick="refreshState()">↻ REFRESH IP</button>
      <button class="pill indigo" onclick="closeQrModal()">CLOSE</button>
    </div>
  </div>
</div>

<div class="toast" id="toast"></div>

<script>
const SWATCHES = [
  { hex: "#818CF8", val: 0xFF818CF8 },
  { hex: "#38BDF8", val: 0xFF38BDF8 },
  { hex: "#4ADE80", val: 0xFF4ADE80 },
  { hex: "#F59E0B", val: 0xFFF59E0B },
  { hex: "#F472B6", val: 0xFFF472B6 },
  { hex: "#FB7185", val: 0xFFFB7185 },
  { hex: "#A78BFA", val: 0xFFA78BFA },
  { hex: "#CBD5E1", val: 0xFFCBD5E1 },
];

let STATE = null;
let SELECTED_IDX = -1;
let PREVIEW_DEG = 0;
let CAPTURE_TARGET = null; // null | 'control' | 'steer_left' | 'steer_right'
let CAPTURE_MOD_ONLY = null;
let DIRTY = false;

function showToast(msg) {
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.classList.add("show");
  clearTimeout(window._tId);
  window._tId = setTimeout(() => el.classList.remove("show"), 2300);
}

function setDirty(v) {
  DIRTY = v;
  const b = document.getElementById("dirtyBadge");
  if (v) {
    b.className = "pill sm amber";
    b.textContent = "● UNSAVED";
  } else {
    b.className = "pill sm emerald";
    b.textContent = "● SAVED";
  }
}

async function api(path, body) {
  const opts = body !== undefined
    ? { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }
    : { method: "GET" };
  const res = await fetch(path, opts);
  return await res.json();
}

function intToHex(c) {
  if (typeof c === "string" && c.startsWith("#")) return c;
  const n = (Number(c) >>> 0) & 0xFFFFFF;
  return "#" + n.toString(16).padStart(6, "0");
}

function hexToRgba(hex, a) {
  const h = hex.replace("#", "");
  const r = parseInt(h.slice(0, 2), 16) || 129;
  const g = parseInt(h.slice(2, 4), 16) || 140;
  const b = parseInt(h.slice(4, 6), 16) || 248;
  return `rgba(${r},${g},${b},${a})`;
}

function mapEventCodeToAeroKey(code) {
  if (!code) return "";
  if (/^Key[A-Z]$/.test(code)) return code;
  if (/^Digit[0-9]$/.test(code)) return code;
  if (/^F([1-9]|1[0-2])$/.test(code)) return code;
  const map = {
    Space: "Space", Enter: "Enter", NumpadEnter: "Enter",
    Escape: "Escape", Tab: "Tab", Backspace: "Backspace", Delete: "Delete",
    ShiftLeft: "ShiftLeft", ShiftRight: "ShiftRight",
    ControlLeft: "CtrlLeft", ControlRight: "CtrlRight",
    AltLeft: "AltLeft", AltRight: "AltRight",
    ArrowUp: "ArrowUp", ArrowDown: "ArrowDown",
    ArrowLeft: "ArrowLeft", ArrowRight: "ArrowRight",
    CapsLock: "CapsLock", Minus: "Minus", Equal: "Equal",
    BracketLeft: "LeftBracket", BracketRight: "RightBracket",
    Comma: "Comma", Period: "Period", Slash: "Slash", Semicolon: "Semicolon",
  };
  return map[code] || code;
}

function isModCode(code) {
  return ["ShiftLeft","ShiftRight","ControlLeft","ControlRight","AltLeft","AltRight"].includes(code);
}

function stopKeyCapture() {
  CAPTURE_TARGET = null;
  CAPTURE_MOD_ONLY = null;
  const cb = document.getElementById("captureBtn");
  cb.className = "pill amber";
  cb.textContent = "🎹 CLICK HERE, THEN PRESS KEY ON KEYBOARD";
  document.getElementById("capLeftBtn").className = "pill sm amber";
  document.getElementById("capRightBtn").className = "pill sm amber";
}

function startKeyCapture(target) {
  if (CAPTURE_TARGET === target) {
    stopKeyCapture();
    return;
  }
  stopKeyCapture();
  CAPTURE_TARGET = target;
  if (target === "control") {
    const cb = document.getElementById("captureBtn");
    cb.className = "pill listening";
    cb.textContent = "⌨ LISTENING... PRESS ANY KEY OR COMBO (ESC TO CANCEL)";
  } else if (target === "steer_left") {
    document.getElementById("capLeftBtn").className = "pill sm listening";
  } else if (target === "steer_right") {
    document.getElementById("capRightBtn").className = "pill sm listening";
  }
  showToast("Press any keyboard key now...");
}

function applyCapturedKey(keyStr) {
  if (!keyStr || !STATE || !STATE.active_profile) return;
  if (CAPTURE_TARGET === "control" && SELECTED_IDX >= 0) {
    STATE.active_profile.controls[SELECTED_IDX].key = keyStr;
    document.getElementById("ctrlKey").value = keyStr;
    renderCanvas();
  } else if (CAPTURE_TARGET === "steer_left") {
    STATE.active_profile.motion.negative_key = keyStr;
    document.getElementById("negKey").value = keyStr;
  } else if (CAPTURE_TARGET === "steer_right") {
    STATE.active_profile.motion.positive_key = keyStr;
    document.getElementById("posKey").value = keyStr;
  }
  setDirty(true);
  showToast("Bound key: " + keyStr);
  stopKeyCapture();
}

document.addEventListener("keydown", e => {
  if (!CAPTURE_TARGET) {
    if (e.key === "Escape") closeQrModal();
    return;
  }
  e.preventDefault();
  e.stopPropagation();
  if (e.code === "Escape") {
    stopKeyCapture();
    showToast("Key capture cancelled");
    return;
  }
  if (isModCode(e.code)) {
    CAPTURE_MOD_ONLY = mapEventCodeToAeroKey(e.code);
    return;
  }
  CAPTURE_MOD_ONLY = null;
  const parts = [];
  if (e.ctrlKey) parts.push("CtrlLeft");
  if (e.shiftKey) parts.push("ShiftLeft");
  if (e.altKey) parts.push("AltLeft");
  parts.push(mapEventCodeToAeroKey(e.code));
  applyCapturedKey(parts.join("+"));
}, true);

document.addEventListener("keyup", e => {
  if (CAPTURE_TARGET && CAPTURE_MOD_ONLY && isModCode(e.code)) {
    e.preventDefault();
    const k = CAPTURE_MOD_ONLY;
    CAPTURE_MOD_ONLY = null;
    applyCapturedKey(k);
  }
}, true);

function assignQuickKey(k) {
  if (!STATE || !STATE.active_profile || SELECTED_IDX < 0) return;
  STATE.active_profile.controls[SELECTED_IDX].key = k;
  document.getElementById("ctrlKey").value = k;
  setDirty(true);
  renderCanvas();
  showToast("Assigned: " + k);
}

function applyTheme(mode) {
  document.body.classList.toggle("light", mode === "light");
  document.getElementById("themeBtn").textContent = mode === "light" ? "☀ Light Glass" : "🌙 Dark Glass";
}

async function toggleTheme() {
  if (!STATE) return;
  STATE.settings.theme = STATE.settings.theme === "dark" ? "light" : "dark";
  applyTheme(STATE.settings.theme);
  await api("/api/settings", STATE.settings);
}

function switchTab(name) {
  stopKeyCapture();
  const titles = {
    profiles: "GAME PROFILES",
    keys: "EDIT KEYS & BUTTONS",
    steering: "SETTINGS & STEERING SYNC",
    connect: "CONNECT & PHONE SYNC",
  };
  document.getElementById("inspectorTitle").textContent = titles[name] || name.toUpperCase();
  document.querySelectorAll(".seg-btn").forEach(b => b.classList.toggle("active", b.dataset.tab === name));
  document.querySelectorAll(".section-box").forEach(s => s.classList.remove("visible"));
  document.getElementById("tab-" + name).classList.add("visible");
}

function toggleLogs() {
  document.getElementById("logsPanel").classList.toggle("open");
}

function openQrModal() { document.getElementById("qrModal").classList.add("open"); }
function closeQrModal() { document.getElementById("qrModal").classList.remove("open"); }

function previewWheel(deg) {
  PREVIEW_DEG = deg;
  renderCanvas();
}

function selectControl(idx, openTab = true) {
  SELECTED_IDX = idx;
  const prof = STATE && STATE.active_profile;
  const body = document.getElementById("keyEditorBody");
  const hint = document.getElementById("noSelectionHint");
  if (!prof || idx < 0 || idx >= (prof.controls || []).length) {
    body.style.display = "none";
    hint.style.display = "block";
    renderCanvas();
    return;
  }
  const c = prof.controls[idx];
  hint.style.display = "none";
  body.style.display = "flex";
  document.getElementById("ctrlLabel").value = c.label || "";
  document.getElementById("ctrlKey").value = c.key || "";
  document.getElementById("ctrlShape").value = c.shape === "circle" ? "circle" : "rect";
  document.getElementById("ctrlBit").value = Number(c.bit_index || 0);
  const wp = Math.round((c.width || 0.09) * 100);
  const hp = Math.round((c.height || 0.14) * 100);
  document.getElementById("ctrlW").value = wp;
  document.getElementById("ctrlWVal").textContent = wp + "%";
  document.getElementById("ctrlH").value = hp;
  document.getElementById("ctrlHVal").textContent = hp + "%";
  if (openTab) switchTab("keys");
  renderCanvas();
}

function updateSelected(field, val) {
  if (!STATE || !STATE.active_profile || SELECTED_IDX < 0) return;
  const c = STATE.active_profile.controls[SELECTED_IDX];
  c[field] = val;
  if (field === "width") document.getElementById("ctrlWVal").textContent = Math.round(val * 100) + "%";
  if (field === "height") document.getElementById("ctrlHVal").textContent = Math.round(val * 100) + "%";
  setDirty(true);
  renderCanvas();
}

function addControl() {
  if (!STATE || !STATE.active_profile) return;
  const list = STATE.active_profile.controls;
  const usedBits = new Set(list.map(x => Number(x.bit_index || 0)));
  let nextBit = 0;
  while (usedBits.has(nextBit) && nextBit < 31) nextBit++;
  list.push({
    id: "btn_" + Date.now().toString(36).slice(-4),
    bit_index: nextBit,
    label: "NEW",
    key: "Space",
    x: 0.45,
    y: 0.42,
    width: 0.10,
    height: 0.14,
    color: 0xFF818CF8,
    shape: "rect",
  });
  setDirty(true);
  selectControl(list.length - 1, true);
  showToast("Added button — drag to position and press a key to bind");
}

function deleteSelectedControl() {
  if (!STATE || !STATE.active_profile || SELECTED_IDX < 0) return;
  STATE.active_profile.controls.splice(SELECTED_IDX, 1);
  SELECTED_IDX = -1;
  setDirty(true);
  selectControl(-1, false);
  showToast("Removed button");
}

function renderCanvas() {
  const stage = document.getElementById("canvasStage");
  stage.innerHTML = "";
  const prof = STATE && STATE.active_profile;
  if (!prof) return;

  document.getElementById("canvasHeader").textContent = `LIVE CONTROLLER CANVAS · ${(prof.name || "").toUpperCase()}`;

  if (prof.motion && prof.motion.enabled) {
    const wheel = document.createElement("div");
    wheel.className = "wheel-preview";
    const wx = (prof.motion.wheel_x ?? 0.39) * 100;
    const wy = (prof.motion.wheel_y ?? 0.28) * 100;
    const ws = Math.max(18, (prof.motion.wheel_size ?? 0.22) * 100);
    wheel.style.left = `${wx}%`;
    wheel.style.top = `${wy}%`;
    wheel.style.width = `${ws}%`;
    wheel.style.aspectRatio = "1 / 1";
    wheel.style.transform = `rotate(${PREVIEW_DEG}deg)`;
    const dirTxt = PREVIEW_DEG < 0
      ? `LEFT · ${prof.motion.negative_key || "KeyA"}`
      : (PREVIEW_DEG > 0 ? `RIGHT · ${prof.motion.positive_key || "KeyD"}` : "CENTER · 0°");
    wheel.innerHTML = `
      <div class="wheel-marker"></div>
      <div style="transform:rotate(${-PREVIEW_DEG}deg);text-align:center;">
        <div style="font-size:20px;font-weight:900;color:#f8fafc;">${PREVIEW_DEG > 0 ? "+" : ""}${PREVIEW_DEG}°</div>
        <div style="font-size:9px;font-weight:800;color:#818cf8;">${dirTxt}</div>
      </div>`;
    stage.appendChild(wheel);
  }

  (prof.controls || []).forEach((c, idx) => {
    const btn = document.createElement("div");
    const hex = intToHex(c.color);
    btn.className = "ctrl-btn" + (c.shape === "circle" ? " circle" : "") + (idx === SELECTED_IDX ? " selected" : "");
    btn.style.setProperty("--accent", hex);
    btn.style.setProperty("--btn-fill", hexToRgba(hex, document.body.classList.contains("light") ? 0.16 : 0.20));
    btn.style.left = `${(c.x || 0.1) * 100}%`;
    btn.style.top = `${(c.y || 0.2) * 100}%`;
    btn.style.width = `${Math.max(0.05, c.width || 0.09) * 100}%`;
    btn.style.height = `${Math.max(0.07, c.height || 0.14) * 100}%`;
    btn.innerHTML = `<div class="ctrl-lbl">${c.label || c.id}</div><div class="ctrl-key">${c.key || ""}</div>`;

    btn.addEventListener("pointerdown", ev => {
      ev.stopPropagation();
      btn.setPointerCapture(ev.pointerId);
      const rect = stage.getBoundingClientRect();
      const startX = ev.clientX;
      const startY = ev.clientY;
      const origX = Number(c.x || 0);
      const origY = Number(c.y || 0);
      let moved = false;

      const onMove = mv => {
        const dx = (mv.clientX - startX) / rect.width;
        const dy = (mv.clientY - startY) / rect.height;
        if (Math.abs(dx) > 0.004 || Math.abs(dy) > 0.004) moved = true;
        if (moved) {
          c.x = Math.max(0, Math.min(1 - (c.width || 0.09), origX + dx));
          c.y = Math.max(0, Math.min(1 - (c.height || 0.14), origY + dy));
          btn.style.left = `${c.x * 100}%`;
          btn.style.top = `${c.y * 100}%`;
        }
      };

      const onUp = () => {
        btn.removeEventListener("pointermove", onMove);
        btn.removeEventListener("pointerup", onUp);
        if (moved) setDirty(true);
        selectControl(idx, true);
      };

      btn.addEventListener("pointermove", onMove);
      btn.addEventListener("pointerup", onUp);
    });

    stage.appendChild(btn);
  });
}

function renderLogs(logs) {
  const el = document.getElementById("logsPanel");
  el.textContent = (logs || []).join("\n");
  el.scrollTop = el.scrollHeight;
}

function renderAll() {
  if (!STATE) return;
  applyTheme(STATE.settings.theme);
  document.getElementById("verTag").textContent = "v" + (STATE.version || "1.5.0");
  document.getElementById("qrThumb").src = STATE.qr_thumb;
  document.getElementById("qrLarge").src = STATE.qr_large;
  document.getElementById("ipReadout").textContent = STATE.ip;
  document.getElementById("connectIp").textContent = STATE.ip;
  document.getElementById("qrModalIp").textContent = `${STATE.ip} · ${STATE.payload}`;
  document.getElementById("activeFileLabel").textContent = STATE.active_file || "—";
  if (STATE.phone_ip && !document.getElementById("phoneIpInput").value) {
    document.getElementById("phoneIpInput").value = STATE.phone_ip;
  }

  const pill = document.getElementById("statusPill");
  const rbtn = document.getElementById("receiverBtn");
  if (STATE.running) {
    pill.className = "pill emerald";
    pill.innerHTML = '<span class="dot"></span> RECEIVER ONLINE';
    rbtn.className = "pill rose";
    rbtn.textContent = "■ STOP RECEIVER";
  } else {
    pill.className = "pill rose";
    pill.innerHTML = '<span class="dot"></span> RECEIVER OFFLINE';
    rbtn.className = "pill indigo";
    rbtn.textContent = "▶ START RECEIVER";
  }

  document.getElementById("rateSlider").value = STATE.settings.wheel_rate;
  document.getElementById("rateVal").textContent = Number(STATE.settings.wheel_rate).toFixed(1) + "x";
  document.getElementById("pulseSlider").value = STATE.settings.pulse_ms;
  document.getElementById("pulseVal").textContent = STATE.settings.pulse_ms + " ms";
  document.getElementById("lockSlider").value = STATE.settings.full_lock;
  document.getElementById("lockVal").textContent = STATE.settings.full_lock + "%";
  const aw = document.getElementById("analogWheelChk");
  if (aw) aw.checked = !!STATE.settings.analog_wheel;

  const prof = STATE.active_profile;
  if (prof && prof.motion) {
    document.getElementById("motionEnabled").checked = !!prof.motion.enabled;
    document.getElementById("motionInvert").checked = !!prof.motion.invert;
    document.getElementById("negKey").value = prof.motion.negative_key || "KeyA";
    document.getElementById("posKey").value = prof.motion.positive_key || "KeyD";
  }

  const list = document.getElementById("profileList");
  list.innerHTML = "";
  (STATE.profiles || []).forEach(p => {
    const row = document.createElement("div");
    const isAct = p.file === STATE.active_file;
    row.className = "profile-row" + (isAct ? " active" : "");
    row.innerHTML = `
      <div>
        <div class="profile-name">${p.name}</div>
        <div class="profile-file">${p.file} · ${p.count} keys${p.motion_enabled ? " · 🚗 Gyro ON" : ""}</div>
      </div>
      <span class="pill sm ${isAct ? "emerald" : ""}" style="pointer-events:none;">
        ${isAct ? "● ACTIVE" : "LOAD"}
      </span>`;
    row.onclick = () => selectProfile(p.file);
    list.appendChild(row);
  });

  renderLogs(STATE.logs);
  renderUpdate(STATE.update);
  renderCanvas();
}

function initSwatches() {
  const row = document.getElementById("swatchRow");
  row.innerHTML = "";
  SWATCHES.forEach(s => {
    const el = document.createElement("div");
    el.className = "swatch";
    el.style.background = s.hex;
    el.onclick = () => updateSelected("color", s.val);
    row.appendChild(el);
  });
}

async function refreshState() {
  STATE = await api("/api/state");
  renderAll();
}

async function selectProfile(file) {
  SELECTED_IDX = -1;
  STATE = await api("/api/profile/select", { file });
  setDirty(false);
  selectControl(-1, false);
  renderAll();
  showToast("Loaded: " + file);
}

async function createProfile() {
  const input = document.getElementById("newProfileName");
  const name = input.value.trim();
  if (!name) {
    showToast("Enter a profile name first");
    return;
  }
  const res = await api("/api/profile/new", { name });
  input.value = "";
  STATE = res.state;
  SELECTED_IDX = -1;
  setDirty(false);
  renderAll();
  showToast("Created profile: " + name);
}

async function deleteActiveProfile() {
  if (!STATE || !STATE.active_file) return;
  if (!confirm(`Delete profile ${STATE.active_file}?`)) return;
  const res = await api("/api/profile/delete", { file: STATE.active_file });
  STATE = res.state;
  SELECTED_IDX = -1;
  setDirty(false);
  renderAll();
  showToast(res.message || "Deleted");
}

function setSetting(key, val) {
  STATE.settings[key] = key === "analog_wheel" ? !!val : (key === "wheel_rate" ? parseFloat(val) : parseInt(val, 10));
  setDirty(true);
  renderAll();
}

function stepSetting(key, delta, minV, maxV) {
  const cur = Number(STATE.settings[key]);
  const next = Math.max(minV, Math.min(maxV, Math.round((cur + delta) * 10) / 10));
  STATE.settings[key] = key === "wheel_rate" ? next : Math.round(next);
  setDirty(true);
  renderAll();
}

function updateMotion(field, val) {
  if (!STATE || !STATE.active_profile) return;
  STATE.active_profile.motion[field] = val;
  setDirty(true);
  if (field === "enabled") renderCanvas();
}

async function saveAll() {
  if (!STATE) return;
  await api("/api/settings", STATE.settings);
  if (STATE.active_file && STATE.active_profile) {
    STATE = await api("/api/profile/save", {
      file: STATE.active_file,
      profile: STATE.active_profile,
    });
  }
  setDirty(false);
  renderAll();
  showToast("Saved & applied to receiver!");
}

async function syncToPhone() {
  const ip = document.getElementById("phoneIpInput").value.trim();
  const res = await api("/api/sync", { phone_ip: ip });
  if (res.state) STATE = res.state;
  renderAll();
  showToast(res.message || "Sync complete");
}

async function toggleReceiver() {
  const endpoint = STATE && STATE.running ? "/api/receiver/stop" : "/api/receiver/start";
  const res = await api(endpoint, {});
  STATE = res.state;
  renderAll();
  showToast(res.message || "Done");
}

function renderUpdate(upd) {
  if (!upd) return;
  const topBtn = document.getElementById("updTopBtn");
  const txt = document.getElementById("updStatusTxt");
  const chkBtn = document.getElementById("updCheckBtn");
  const appBtn = document.getElementById("updApplyBtn");
  if (txt) {
    txt.textContent = upd.status || ("v" + (STATE ? STATE.version : ""));
    txt.style.color = upd.error ? "var(--rose)" : (upd.available ? "var(--emerald)" : "var(--text-sub)");
  }
  if (chkBtn) chkBtn.disabled = !!(upd.checking || upd.downloading);
  if (upd.downloading) {
    if (topBtn) {
      topBtn.style.display = "inline-flex";
      topBtn.textContent = `⬇ ${upd.progress || 0}%`;
    }
    if (appBtn) {
      appBtn.style.display = "inline-flex";
      appBtn.disabled = true;
      appBtn.textContent = `⬇ ${upd.progress || 0}%`;
    }
  } else if (upd.available && upd.latest) {
    if (topBtn) {
      topBtn.style.display = "inline-flex";
      topBtn.textContent = `⬆ UPDATE v${upd.latest}`;
    }
    if (appBtn) {
      appBtn.style.display = "inline-flex";
      appBtn.disabled = false;
      appBtn.textContent = `⬇ INSTALL v${upd.latest}`;
    }
  } else {
    if (topBtn) topBtn.style.display = "none";
    if (appBtn) appBtn.style.display = "none";
  }
}

async function checkUpdate() {
  const res = await api("/api/update/check", {});
  if (STATE && res.update) {
    STATE.update = res.update;
    renderUpdate(res.update);
  }
  showToast("Checking GitHub Releases...");
}

async function applyUpdate() {
  const res = await api("/api/update/apply", {});
  if (STATE && res.update) {
    STATE.update = res.update;
    renderUpdate(res.update);
  }
  showToast(res.message || "Updating...");
}

initSwatches();
refreshState();
setInterval(async () => {
  try {
    const s = await api("/api/status");
    if (STATE) {
      let changed = STATE.running !== s.running;
      STATE.running = s.running;
      if (s.update) { STATE.update = s.update; renderUpdate(s.update); }
      if (s.phone_ip && !STATE.phone_ip) {
        STATE.phone_ip = s.phone_ip;
        document.getElementById("phoneIpInput").value = s.phone_ip;
      }
      renderLogs(s.logs);
      if (!DIRTY && s.ui_rev && STATE.ui_rev !== s.ui_rev) {
        await refreshState();
        showToast("Synced active profile from phone");
      } else if (changed) {
        renderAll();
      }
    }
  } catch (e) {}
}, 2000);
</script>
</body>
</html>
"""


class Handler(BaseHTTPRequestHandler):
    def log_message(self, _fmt, *_args):
        pass

    def _send_json(self, obj, code=200):
        body = json.dumps(obj).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _read_json(self):
        length = int(self.headers.get("Content-Length", "0") or "0")
        if length <= 0:
            return {}
        return json.loads(self.rfile.read(length).decode("utf-8"))

    def do_GET(self):
        path = urlparse(self.path).path
        if path in ("/", "/index.html"):
            body = HTML_PAGE.encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        elif path == "/api/state":
            self._send_json(MANAGER.get_state_payload())
        elif path == "/api/status":
            self._send_json({
                "running": MANAGER.is_running(),
                "phone_ip": MANAGER.phone_ip,
                "ui_rev": MANAGER.ui_rev,
                "update": MANAGER.update_state,
                "logs": list(MANAGER.logs),
            })
        else:
            self.send_error(404)

    def do_POST(self):
        path = urlparse(self.path).path
        body = self._read_json()
        if path == "/api/profile/select":
            MANAGER.select_profile(body.get("file", ""))
            self._send_json(MANAGER.get_state_payload())
        elif path == "/api/profile/save":
            fn = body.get("file")
            prof = body.get("profile")
            if fn and isinstance(prof, dict):
                MANAGER.save_profile(fn, prof)
            self._send_json(MANAGER.get_state_payload())
        elif path == "/api/profile/new":
            MANAGER.create_profile(body.get("name", ""))
            self._send_json({"ok": True, "state": MANAGER.get_state_payload()})
        elif path == "/api/profile/delete":
            ok, msg = MANAGER.delete_profile(body.get("file", ""))
            self._send_json({"ok": ok, "message": msg, "state": MANAGER.get_state_payload()})
        elif path == "/api/sync":
            ok, msg = MANAGER.sync_to_phone(body.get("phone_ip", ""))
            self._send_json({"ok": ok, "message": msg, "state": MANAGER.get_state_payload()})
        elif path == "/api/settings":
            for k in ("theme", "wheel_rate", "pulse_ms", "full_lock", "analog_wheel"):
                if k in body:
                    MANAGER.settings[k] = body[k]
            MANAGER._save_prefs()
            MANAGER.restart_if_running()
            self._send_json({"ok": True, "settings": MANAGER.settings})
        elif path == "/api/receiver/start":
            ok, msg = MANAGER.start_receiver()
            self._send_json({"ok": ok, "message": msg, "state": MANAGER.get_state_payload()})
        elif path == "/api/receiver/stop":
            ok, msg = MANAGER.stop_receiver()
            self._send_json({"ok": ok, "message": msg, "state": MANAGER.get_state_payload()})
        elif path == "/api/update/check":
            self._send_json({"ok": True, "update": MANAGER.check_update_async()})
        elif path == "/api/update/apply":
            ok, msg = MANAGER.apply_update_async()
            self._send_json({"ok": ok, "message": msg, "update": MANAGER.update_state})
        else:
            self.send_error(404)


def run_native_window(url):
    os.environ.setdefault("WEBKIT_DISABLE_DMABUF_RENDERER", "1")
    icon_path = os.path.expanduser("~/.local/share/icons/aeropad-studio.svg")

    # 1. Native GTK3 + WebKit2GTK window (primary on Ubuntu)
    try:
        import gi
        gi.require_version("Gtk", "3.0")
        try:
            gi.require_version("WebKit2", "4.1")
        except ValueError:
            gi.require_version("WebKit2", "4.0")
        from gi.repository import GLib, Gtk, WebKit2

        GLib.set_prgname("AeroPadStudio")
        GLib.set_application_name("AeroPad Studio")

        win = Gtk.Window(title="AeroPad Studio")
        win.set_default_size(1320, 840)
        win.set_position(Gtk.WindowPosition.CENTER)
        if os.path.exists(icon_path):
            try:
                win.set_icon_from_file(icon_path)
            except Exception:
                pass

        wv = WebKit2.WebView()
        wv.get_settings().set_enable_developer_extras(False)
        wv.load_uri(url)
        win.add(wv)
        win.connect("destroy", lambda _w: Gtk.main_quit())
        win.show_all()
        Gtk.main()
        return True
    except Exception as e_gtk3:
        gtk3_err = e_gtk3

    # 2. Native GTK4 + WebKit 6.0 fallback
    try:
        import gi
        gi.require_version("Gtk", "4.0")
        gi.require_version("WebKit", "6.0")
        from gi.repository import GLib, Gtk, WebKit

        GLib.set_prgname("AeroPadStudio")
        GLib.set_application_name("AeroPad Studio")

        app = Gtk.Application(application_id="com.vpiq.aeropadstudio")

        def _on_activate(a):
            win = Gtk.ApplicationWindow(application=a, title="AeroPad Studio")
            win.set_default_size(1320, 840)
            wv = WebKit.WebView()
            wv.load_uri(url)
            win.set_child(wv)
            win.present()

        app.connect("activate", _on_activate)
        app.run(None)
        return True
    except Exception as e_gtk4:
        gtk4_err = e_gtk4

    # 3. pywebview fallback
    try:
        import webview
        webview.create_window("AeroPad Studio", url, width=1320, height=840)
        webview.start()
        return True
    except Exception as e_wv:
        if os.name == "nt":
            for b in ("msedge", "chrome", "brave"):
                exe = shutil.which(b)
                if exe:
                    subprocess.Popen([exe, f"--app={url}", "--window-size=1320,840"])
                    return True
            webbrowser.open(url)
            return True
        print("[ERROR] No native desktop WebView runtime found:")
        print(f"  GTK3/WebKit2: {gtk3_err}")
        print(f"  GTK4/WebKit6: {gtk4_err}")
        print(f"  pywebview:    {e_wv}")
        print("Install with: sudo apt install -y python3-gi gir1.2-gtk-3.0 gir1.2-webkit2-4.1")
        return False


def main():
    port = 55130
    server = None
    for p in range(55130, 55140):
        try:
            server = ThreadingHTTPServer(("127.0.0.1", p), Handler)
            port = p
            break
        except OSError:
            continue
    if server is None:
        print("[ERROR] No free local port in 55130-55139")
        sys.exit(1)

    threading.Thread(target=server.serve_forever, daemon=True).start()
    url = f"http://127.0.0.1:{port}/"
    print(f"[AeroPad Studio] Launching native desktop window ({url})")

    def _sig(_signum, _frame):
        MANAGER.stop_receiver()
        os._exit(0)

    signal.signal(signal.SIGINT, _sig)
    signal.signal(signal.SIGTERM, _sig)

    try:
        ok = run_native_window(url)
        if not ok:
            sys.exit(1)
    finally:
        MANAGER.stop_receiver()
        server.shutdown()


if __name__ == "__main__":
    main()
