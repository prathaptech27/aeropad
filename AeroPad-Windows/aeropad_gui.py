#!/usr/bin/env python3
import glob
import json
import math
import os
import re
import socket
import subprocess
import sys
import tempfile
import threading
import time
import tkinter as tk
from tkinter import ttk, messagebox, simpledialog
import qrcode
from PIL import ImageTk
import updater

BASE_DIR = os.path.dirname(sys.executable) if getattr(sys, "frozen", False) else os.path.dirname(os.path.abspath(__file__))
RECEIVER_BIN = os.path.join(BASE_DIR, "aeropad-receiver.exe" if os.name == "nt" else "aeropad-receiver")
PROFILES_DIR = os.path.join(BASE_DIR, "profiles")
ACTIVE_LAYOUT_FILE = os.path.join(tempfile.gettempdir(), "aeropad_active_profile.json")
PC_SYNC_PORT = 55124
PULL_PORT = 55127
ALL_PROFILES_PORT = 55128
LIB_SYNC_PORT = 55129

SHAPES = ["rect", "circle", "pill"]
STICK_MODES = ["wasd", "mouse", "arrows", "off"]

BG_DEEP = "#03060D"
BG_PANEL = "#09101E"
BG_CARD = "#0F172A"
BG_INPUT = "#1E293B"
BORDER_SUBTLE = "#1E293B"
ACCENT_CYAN = "#38BDF8"
ACCENT_PURPLE = "#A855F7"
ACCENT_GREEN = "#22C55E"
ACCENT_AMBER = "#F59E0B"
ACCENT_RED = "#EF4444"
TEXT_PRIMARY = "#F8FAFC"
TEXT_MUTED = "#94A3B8"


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


def slugify(name):
    slug = re.sub(r"[^a-zA-Z0-9_-]+", "-", name.strip().lower()).strip("-")
    return slug or f"profile-{int(time.time())}"


def tk_event_to_logical_key(event):
    ks = (event.keysym or "").strip()
    special = {
        "Escape": "Escape",
        "Tab": "Tab",
        "ISO_Left_Tab": "Tab",
        "BackSpace": "Backspace",
        "Return": "Enter",
        "KP_Enter": "Enter",
        "space": "Space",
        "Shift_L": "ShiftLeft",
        "Shift_R": "ShiftLeft",
        "Control_L": "CtrlLeft",
        "Control_R": "CtrlLeft",
        "Alt_L": "AltLeft",
        "Alt_R": "AltLeft",
        "Up": "ArrowUp",
        "Down": "ArrowDown",
        "Left": "ArrowLeft",
        "Right": "ArrowRight",
    }
    if ks in special:
        return special[ks]
    if len(ks) == 1 and ks.isalpha():
        return f"Key{ks.upper()}"
    if len(ks) == 1 and ks.isdigit():
        return f"Digit{ks}"
    shift_digits = {")": "0", "!": "1", "@": "2", "#": "3", "$": "4", "%": "5", "^": "6", "&": "7", "*": "8", "(": "9"}
    if ks in shift_digits:
        return f"Digit{shift_digits[ks]}"
    ch = (event.char or "").strip()
    if len(ch) == 1 and ch.isalpha():
        return f"Key{ch.upper()}"
    if len(ch) == 1 and ch.isdigit():
        return f"Digit{ch}"
    return None


def short_combo_label(combo):
    short_map = {
        "ShiftLeft": "SHIFT", "CtrlLeft": "CTRL", "AltLeft": "ALT",
        "Escape": "ESC", "Backspace": "BKSP", "Enter": "ENT", "Space": "SPC",
        "ArrowUp": "↑", "ArrowDown": "↓", "ArrowLeft": "←", "ArrowRight": "→",
        "MouseLeft": "L-CLK", "MouseRight": "R-CLK", "MouseMiddle": "M-CLK",
    }
    parts = [p.strip() for p in str(combo or "").split("+") if p.strip()]
    out = []
    for p in parts:
        if p in short_map:
            out.append(short_map[p])
        elif p.startswith("Key"):
            out.append(p[3:].upper())
        elif p.startswith("Digit"):
            out.append(p[5:])
        else:
            out.append(p.upper())
    return "+".join(out)


def default_motion():
    return {
        "enabled": False,
        "invert": False,
        "deadzone": 0.08,
        "sensitivity": 1.0,
        "negative_key": "KeyA",
        "positive_key": "KeyD",
        "wheel_x": 0.39,
        "wheel_y": 0.28,
        "wheel_size": 0.22,
    }


def default_ps5_profile():
    return {
        "id": "ps5-oled",
        "name": "PS5 — OLED",
        "updated_at": 0,
        "motion": default_motion(),
        "left_stick": {"enabled": True, "mode": "wasd", "x": 0.06, "y": 0.65, "size": 0.19, "deadzone": 0.15, "sensitivity": 10.0},
        "right_stick": {"enabled": True, "mode": "mouse", "x": 0.56, "y": 0.25, "size": 0.18, "deadzone": 0.12, "sensitivity": 10.0},
        "controls": [
            {"id": "l1", "bit_index": 0, "label": "L", "key": "MouseRight", "x": 0.02, "y": 0.03, "width": 0.14, "height": 0.10, "color": 0xFF9CA3AF, "shape": "rect"},
            {"id": "r1", "bit_index": 1, "label": "R", "key": "MouseLeft",  "x": 0.84, "y": 0.03, "width": 0.14, "height": 0.10, "color": 0xFF9CA3AF, "shape": "rect"},
            {"id": "up",    "bit_index": 2, "label": "△", "key": "ArrowUp",    "x": 0.115, "y": 0.26, "width": 0.065, "height": 0.12, "color": 0xFF9CA3AF, "shape": "rect"},
            {"id": "left",  "bit_index": 3, "label": "◁", "key": "ArrowLeft",  "x": 0.045, "y": 0.39, "width": 0.065, "height": 0.12, "color": 0xFF9CA3AF, "shape": "rect"},
            {"id": "right", "bit_index": 4, "label": "▷", "key": "ArrowRight", "x": 0.185, "y": 0.39, "width": 0.065, "height": 0.12, "color": 0xFF9CA3AF, "shape": "rect"},
            {"id": "down",  "bit_index": 5, "label": "▽", "key": "ArrowDown",  "x": 0.115, "y": 0.51, "width": 0.065, "height": 0.12, "color": 0xFF9CA3AF, "shape": "rect"},
            {"id": "play",   "bit_index": 6, "label": "▷",      "key": "Tab",    "x": 0.31, "y": 0.84, "width": 0.10, "height": 0.09, "color": 0xFF9CA3AF, "shape": "rect"},
            {"id": "select", "bit_index": 7, "label": "SELECT", "key": "KeyM",   "x": 0.45, "y": 0.84, "width": 0.10, "height": 0.09, "color": 0xFF9CA3AF, "shape": "rect"},
            {"id": "start",  "bit_index": 8, "label": "START",  "key": "Escape", "x": 0.59, "y": 0.84, "width": 0.10, "height": 0.09, "color": 0xFF9CA3AF, "shape": "rect"},
            {"id": "tri", "bit_index": 9,  "label": "△", "key": "KeyE",     "x": 0.835, "y": 0.57, "width": 0.075, "height": 0.15, "color": 0xFFD1D5DB, "shape": "circle"},
            {"id": "sqr", "bit_index": 10, "label": "□", "key": "KeyR",     "x": 0.755, "y": 0.71, "width": 0.075, "height": 0.15, "color": 0xFFD1D5DB, "shape": "circle"},
            {"id": "cir", "bit_index": 11, "label": "○", "key": "CtrlLeft", "x": 0.915, "y": 0.71, "width": 0.075, "height": 0.15, "color": 0xFFD1D5DB, "shape": "circle"},
            {"id": "crs", "bit_index": 12, "label": "✕", "key": "Space",    "x": 0.835, "y": 0.84, "width": 0.075, "height": 0.15, "color": 0xFFD1D5DB, "shape": "circle"},
        ],
    }


def draw_rounded_rect(canvas, x1, y1, x2, y2, r, **kwargs):
    r = max(2, min(r, (x2 - x1) / 2, (y2 - y1) / 2))
    points = [
        x1 + r, y1, x2 - r, y1, x2, y1, x2, y1 + r,
        x2, y2 - r, x2, y2, x2 - r, y2, x1 + r, y2,
        x1, y2, x1, y2 - r, x1, y1 + r, x1, y1,
    ]
    return canvas.create_polygon(points, smooth=True, **kwargs)


def _symbol_and_color(cid, label, raw_color=0xFF9CA3AF):
    k = str(label or "").strip().upper()
    i = str(cid or "").strip().lower()
    mapping = {
        "TRI": ("△", "#4ADE80"), "△": ("△", "#4ADE80"),
        "SQR": ("□", "#F472B6"), "□": ("□", "#F472B6"),
        "CIR": ("○", "#FB7185"), "○": ("○", "#FB7185"),
        "X": ("✕", "#60A5FA"), "✕": ("✕", "#60A5FA"),
        "UP": ("▲", "#E2E8F0"), "DN": ("▼", "#E2E8F0"), "DOWN": ("▼", "#E2E8F0"),
        "LT": ("◀", "#E2E8F0"), "LEFT": ("◀", "#E2E8F0"),
        "RT": ("▶", "#E2E8F0"), "RIGHT": ("▶", "#E2E8F0"),
        "PLAY": ("▶", "#E2E8F0"), "PAUSE": ("⏸", "#E2E8F0"),
        "SCOPE": ("⊕", "#38BDF8"), "AIM": ("⊕", "#38BDF8"), "FIRE": ("⌖", "#FB7185"),
        "MED": ("✚", "#4ADE80"), "RELOAD": ("↻", "#38BDF8"), "BAG": ("▤", "#E2E8F0"),
        "JUMP": ("⬆", "#E2E8F0"), "CROUCH": ("⬇", "#E2E8F0"), "PRONE": ("▬", "#E2E8F0"),
        "RUN": ("»", "#E2E8F0"), "SPRINT": ("»", "#E2E8F0"), "GLOO": ("⛨", "#38BDF8"),
        "NADE": ("◉", "#F59E0B"), "MELEE": ("⚔", "#E2E8F0"),
        "GAS": ("⏫", "#4ADE80"), "BRAKE": ("⏹", "#FB7185"), "BRK": ("⏹", "#FB7185"),
        "NITRO": ("⚡", "#38BDF8"), "DRIFT": ("↷", "#F59E0B"),
        "HORN": ("♪", "#E2E8F0"), "CAM": ("◎", "#38BDF8"),
    }
    id_map = {
        "tri": ("△", "#4ADE80"), "triangle": ("△", "#4ADE80"),
        "sqr": ("□", "#F472B6"), "square": ("□", "#F472B6"),
        "cir": ("○", "#FB7185"), "circle": ("○", "#FB7185"),
        "crs": ("✕", "#60A5FA"), "cross": ("✕", "#60A5FA"),
        "up": ("▲", "#E2E8F0"), "dpad_up": ("▲", "#E2E8F0"),
        "down": ("▼", "#E2E8F0"), "dpad_down": ("▼", "#E2E8F0"),
        "left": ("◀", "#E2E8F0"), "dpad_left": ("◀", "#E2E8F0"),
        "right": ("▶", "#E2E8F0"), "dpad_right": ("▶", "#E2E8F0"),
        "play": ("▶", "#E2E8F0"), "pause": ("⏸", "#E2E8F0"),
        "scope": ("⊕", "#38BDF8"), "ads": ("⊕", "#38BDF8"),
        "l_fire": ("⌖", "#FB7185"), "r_fire": ("⌖", "#FB7185"), "fire": ("⌖", "#FB7185"),
        "medkit": ("✚", "#4ADE80"), "reload": ("↻", "#38BDF8"), "bag": ("▤", "#E2E8F0"),
        "jump": ("⬆", "#E2E8F0"), "crouch": ("⬇", "#E2E8F0"), "prone": ("▬", "#E2E8F0"),
        "sprint": ("»", "#E2E8F0"), "gloo": ("⛨", "#38BDF8"), "nade": ("◉", "#F59E0B"),
        "melee": ("⚔", "#E2E8F0"), "gas": ("⏫", "#4ADE80"), "brake": ("⏹", "#FB7185"),
        "nitro": ("⚡", "#38BDF8"), "hbrake": ("↷", "#F59E0B"), "horn": ("♪", "#E2E8F0"), "cam": ("◎", "#38BDF8"),
    }
    if k in mapping:
        return mapping[k]
    if i in id_map:
        return id_map[i]
    try:
        rgb = int(raw_color) & 0xFFFFFF
        hex_col = f"#{rgb:06x}" if rgb else "#CBD5E1"
    except Exception:
        hex_col = "#CBD5E1"
    return str(label or ""), hex_col


class AeroPadDesktopApp:
    def __init__(self, root):
        self.root = root
        self.root.title("AeroPad Studio — Flagship Controller Hub")
        self.root.geometry("1180x820")
        self.root.minsize(980, 680)
        self.root.configure(bg=BG_DEEP)

        self.proc = None
        self.qr_photo = None
        self.phone_ip = None
        self.profiles_map = {}
        self.current_file = None
        self.profile = default_ps5_profile()
        self.selected = None
        self.drag_offset = (0.0, 0.0)
        self.down_pos = (0, 0)
        self.did_drag = False
        self.last_redraw = 0.0
        self.sens_after_id = None
        self.sync_version = 0
        self.server_running = True
        self.pending_update = None

        os.makedirs(PROFILES_DIR, exist_ok=True)
        if not any(f.endswith(".json") for f in os.listdir(PROFILES_DIR)):
            with open(os.path.join(PROFILES_DIR, "ps5-oled.json"), "w", encoding="utf-8") as f:
                json.dump(default_ps5_profile(), f, indent=2)

        self._setup_dark_ttk()
        self.build_ui()
        self.refresh_ip()
        self.reload_profile_list(select_first=True)
        self.start_pull_server()
        self.start_all_profiles_server()
        self.start_library_sync_server()
        self._start_update_check()
        self.root.protocol("WM_DELETE_WINDOW", self.on_close)

    def _setup_dark_ttk(self):
        style = ttk.Style()
        try:
            style.theme_use("clam")
        except Exception:
            pass
        style.configure(
            "Dark.TCombobox",
            fieldbackground=BG_CARD,
            background=BG_INPUT,
            foreground=TEXT_PRIMARY,
            arrowcolor=ACCENT_CYAN,
            bordercolor="#334155",
            lightcolor="#334155",
            darkcolor="#334155",
            padding=5,
        )
        style.map(
            "Dark.TCombobox",
            fieldbackground=[("readonly", BG_CARD)],
            foreground=[("readonly", TEXT_PRIMARY)],
            selectbackground=[("readonly", BG_CARD)],
            selectforeground=[("readonly", TEXT_PRIMARY)],
        )
        self.root.option_add("*TCombobox*Listbox.background", BG_CARD)
        self.root.option_add("*TCombobox*Listbox.foreground", TEXT_PRIMARY)
        self.root.option_add("*TCombobox*Listbox.selectBackground", "#0284C7")
        self.root.option_add("*TCombobox*Listbox.selectForeground", "#FFFFFF")

    def normalize_profile(self, data):
        base = default_ps5_profile()
        base.update(data)
        m = default_motion()
        m.update(data.get("motion", {}))
        base["motion"] = m
        ls = {"enabled": False, "mode": "off", "x": 0.06, "y": 0.65, "size": 0.19, "deadzone": 0.15, "sensitivity": 12.0}
        ls.update(data.get("left_stick", {}))
        base["left_stick"] = ls
        rs = {"enabled": False, "mode": "off", "x": 0.56, "y": 0.25, "size": 0.18, "deadzone": 0.12, "sensitivity": 12.0}
        rs.update(data.get("right_stick", {}))
        base["right_stick"] = rs

        for i, c in enumerate(base.get("controls", [])):
            c.setdefault("id", f"b{i}")
            c.setdefault("bit_index", i)
            c.setdefault("label", c.get("key", "KEY")[:5])
            c.setdefault("x", 0.45)
            c.setdefault("y", 0.45)
            c.setdefault("width", 0.09)
            c.setdefault("height", 0.14)
            c.setdefault("color", 0xFF9CA3AF)
            c.setdefault("shape", "circle" if c.get("id") in ("tri", "sqr", "cir", "crs") else "rect")
        return base

    def reload_profile_list(self, select_name=None, select_first=False, select_id=None):
        self.profiles_map.clear()
        for fname in sorted(os.listdir(PROFILES_DIR)):
            if not fname.endswith(".json"):
                continue
            fpath = os.path.join(PROFILES_DIR, fname)
            try:
                with open(fpath, "r", encoding="utf-8-sig") as f:
                    data = json.load(f)
                name = data.get("name") or fname[:-5]
                if name in self.profiles_map:
                    name = f"{name} ({fname[:-5]})"
                self.profiles_map[name] = fpath
            except Exception:
                continue

        names = list(self.profiles_map.keys())
        self.profile_cb["values"] = names
        if select_id:
            for nm, fp in self.profiles_map.items():
                try:
                    with open(fp, "r", encoding="utf-8-sig") as f:
                        if json.load(f).get("id") == select_id:
                            self.profile_cb.set(nm)
                            self.load_profile_file(fp)
                            return
                except Exception:
                    pass
        if select_name and select_name in self.profiles_map:
            self.profile_cb.set(select_name)
            self.load_profile_file(self.profiles_map[select_name])
        elif select_first and names:
            preferred = next((n for n in names if "PS5" in n), names[0])
            self.profile_cb.set(preferred)
            self.load_profile_file(self.profiles_map[preferred])

    def load_profile_file(self, fpath):
        try:
            with open(fpath, "r", encoding="utf-8-sig") as f:
                data = json.load(f)
            self.current_file = fpath
            self.profile = self.normalize_profile(data)
            self.selected = None
            self.sync_controls_to_ui()
            self.log(f"Loaded profile: {self.profile.get('name')}")
        except Exception as e:
            messagebox.showerror("Load Error", f"Could not load profile:\n{e}")

    def _pill_btn(self, parent, text, cmd, bg=BG_INPUT, fg=TEXT_PRIMARY, border="#334155", padx=12, pady=5, bold=True):
        font = ("Segoe UI", 9, "bold" if bold else "normal")
        return tk.Button(
            parent, text=text, command=cmd, bg=bg, fg=fg,
            activebackground=bg, activeforeground=fg,
            highlightbackground=border, highlightthickness=1,
            relief="flat", bd=0, padx=padx, pady=pady, font=font, cursor="hand2"
        )

    def build_ui(self):
        # 1. Top Flagship OLED Telemetry Header
        top = tk.Frame(self.root, bg=BG_PANEL, padx=16, pady=12, highlightbackground="#1E293B", highlightthickness=1)
        top.pack(fill="x", padx=14, pady=(12, 8))

        qr_wrap = tk.Frame(top, bg="white", padx=3, pady=3)
        qr_wrap.pack(side="left", padx=(0, 16))
        self.qr_label = tk.Label(qr_wrap, bg="white", bd=0)
        self.qr_label.pack()

        info = tk.Frame(top, bg=BG_PANEL)
        info.pack(side="left")
        tk.Label(info, text="AEROPAD STUDIO · PRO CONTROLLER HUB", bg=BG_PANEL, fg=ACCENT_CYAN, font=("Segoe UI", 8, "bold")).pack(anchor="w")
        self.ip_var = tk.StringVar(value="Detecting...")
        tk.Label(info, textvariable=self.ip_var, bg=BG_PANEL, fg=TEXT_PRIMARY, font=("Consolas", 22, "bold")).pack(anchor="w")
        self.status_var = tk.StringVar(value="○ Receiver offline — click START RECEIVER")
        self.status_lbl = tk.Label(info, textvariable=self.status_var, bg=BG_PANEL, fg=TEXT_MUTED, font=("Segoe UI", 9, "bold"))
        self.status_lbl.pack(anchor="w", pady=(2, 0))

        right_btns = tk.Frame(top, bg=BG_PANEL)
        right_btns.pack(side="right")

        self.update_btn = tk.Button(
            right_btns, text=f"CHECK UPDATE (v{updater.APP_VERSION})",
            bg=BG_CARD, fg=TEXT_MUTED, activebackground=BG_INPUT, activeforeground="white",
            highlightbackground="#334155", highlightthickness=1,
            relief="flat", bd=0, padx=12, pady=7, font=("Segoe UI", 9, "bold"),
            cursor="hand2", command=self.on_update_click
        )
        self.update_btn.pack(side="left", padx=5)

        self._pill_btn(right_btns, "↻ IP", self.refresh_ip, bg=BG_INPUT, pady=7).pack(side="left", padx=5)
        self.toggle_btn = self._pill_btn(right_btns, "▶ START RECEIVER", self.toggle_receiver, bg="#16A34A", fg="white", border="#4ADE80", padx=18, pady=7)
        self.toggle_btn.pack(side="left", padx=(5, 0))

        # 2. Unified Command & Studio Toolbar (Clean Single-Line Actions + Hardware Bar)
        pbar = tk.Frame(self.root, bg=BG_PANEL, padx=14, pady=9, highlightbackground="#1E293B", highlightthickness=1)
        pbar.pack(fill="x", padx=14, pady=(0, 8))

        tk.Label(pbar, text="PROFILE", bg=BG_PANEL, fg=ACCENT_CYAN, font=("Segoe UI", 9, "bold")).pack(side="left", padx=(0, 8))
        self.profile_cb = ttk.Combobox(pbar, width=24, state="readonly", style="Dark.TCombobox", font=("Segoe UI", 9, "bold"))
        self.profile_cb.pack(side="left", padx=(0, 10))
        self.profile_cb.bind("<<ComboboxSelected>>", self.on_profile_selected)

        self._pill_btn(pbar, "+ KEY", self.add_new_key, bg="#0F766E", border="#2DD4BF").pack(side="left", padx=4)
        self._pill_btn(pbar, "EDIT SELECTED", self.edit_selected_popup, bg="#1E293B", border="#38BDF8").pack(side="left", padx=4)
        self._pill_btn(pbar, "SAVE", self.save_current_profile, bg="#16A34A", border="#4ADE80").pack(side="left", padx=4)
        self._pill_btn(pbar, "+ NEW PROFILE", self.save_as_new_profile, bg="#0284C7", border="#38BDF8").pack(side="left", padx=4)
        self._pill_btn(pbar, "DELETE", self.delete_current_profile, bg="#7F1D1D", border="#EF4444", bold=False).pack(side="left", padx=4)

        self._pill_btn(pbar, "SYNC TO PHONE & PC ▶", self.apply_to_phone_and_pc, bg=ACCENT_AMBER, fg="#04070E", border="#FCD34D", padx=16).pack(side="right")

        # 3. Hardware & Sensitivity Bar
        bar2 = tk.Frame(self.root, bg=BG_CARD, padx=14, pady=7, highlightbackground="#1E293B", highlightthickness=1)
        bar2.pack(fill="x", padx=14, pady=(0, 8))

        tk.Label(bar2, text="L-STICK", bg=BG_CARD, fg=ACCENT_CYAN, font=("Segoe UI", 8, "bold")).pack(side="left")
        self.l_mode = ttk.Combobox(bar2, values=STICK_MODES, width=8, state="readonly", style="Dark.TCombobox")
        self.l_mode.pack(side="left", padx=(5, 14))
        self.l_mode.bind("<<ComboboxSelected>>", lambda _e: self.update_hardware_from_ui(push_pc=True))

        tk.Label(bar2, text="R-STICK", bg=BG_CARD, fg=ACCENT_PURPLE, font=("Segoe UI", 8, "bold")).pack(side="left")
        self.r_mode = ttk.Combobox(bar2, values=STICK_MODES, width=8, state="readonly", style="Dark.TCombobox")
        self.r_mode.pack(side="left", padx=(5, 16))
        self.r_mode.bind("<<ComboboxSelected>>", lambda _e: self.update_hardware_from_ui(push_pc=True))

        self.gyro_var = tk.BooleanVar()
        tk.Checkbutton(
            bar2, text="Tilt Wheel", variable=self.gyro_var,
            command=lambda: self.update_hardware_from_ui(push_pc=True),
            bg=BG_CARD, fg=TEXT_PRIMARY, selectcolor=BG_DEEP,
            activebackground=BG_CARD, activeforeground=TEXT_PRIMARY, font=("Segoe UI", 9, "bold")
        ).pack(side="left", padx=(0, 8))

        self.invert_var = tk.BooleanVar()
        tk.Checkbutton(
            bar2, text="Invert", variable=self.invert_var,
            command=lambda: self.update_hardware_from_ui(push_pc=True),
            bg=BG_CARD, fg=TEXT_MUTED, selectcolor=BG_DEEP,
            activebackground=BG_CARD, activeforeground=TEXT_PRIMARY, font=("Segoe UI", 8, "bold")
        ).pack(side="left", padx=(0, 14))

        tk.Label(bar2, text="STEER SENS", bg=BG_CARD, fg=ACCENT_AMBER, font=("Segoe UI", 8, "bold")).pack(side="left")
        self.steer_sens_var = tk.DoubleVar(value=1.0)
        tk.Scale(
            bar2, from_=0.5, to=2.5, resolution=0.1, orient="horizontal",
            variable=self.steer_sens_var, length=110, showvalue=True,
            bg=BG_CARD, fg=TEXT_PRIMARY, troughcolor=BG_INPUT,
            highlightthickness=0, bd=0, sliderrelief="flat",
            command=self.on_sens_change
        ).pack(side="left", padx=(4, 14))

        tk.Label(bar2, text="MOUSE SENS", bg=BG_CARD, fg=ACCENT_CYAN, font=("Segoe UI", 8, "bold")).pack(side="left")
        self.sens_var = tk.DoubleVar(value=10.0)
        tk.Scale(
            bar2, from_=1, to=25, resolution=1, orient="horizontal",
            variable=self.sens_var, length=110, showvalue=True,
            bg=BG_CARD, fg=TEXT_PRIMARY, troughcolor=BG_INPUT,
            highlightthickness=0, bd=0, sliderrelief="flat",
            command=self.on_sens_change
        ).pack(side="left", padx=(4, 14))

        self._pill_btn(bar2, "Size+", lambda: self.resize_selected(0.015, 0.02), bg=BG_INPUT, padx=8, pady=3).pack(side="right", padx=2)
        self._pill_btn(bar2, "Size-", lambda: self.resize_selected(-0.015, -0.02), bg=BG_INPUT, padx=8, pady=3).pack(side="right", padx=2)
        tk.Label(bar2, text="Click key to bind · Drag to move", bg=BG_CARD, fg=TEXT_MUTED, font=("Segoe UI", 8)).pack(side="right", padx=(0, 8))

        # 4. OLED Interactive Controller Canvas
        canvas_wrap = tk.Frame(self.root, bg="#1E293B", padx=1, pady=1)
        canvas_wrap.pack(fill="both", expand=True, padx=14, pady=(0, 8))

        self.canvas = tk.Canvas(canvas_wrap, bg="#040812", highlightthickness=0, cursor="hand2")
        self.canvas.pack(fill="both", expand=True)
        self.canvas.bind("<Configure>", lambda _e: self.redraw_canvas())
        self.canvas.bind("<ButtonPress-1>", self.on_canvas_down)
        self.canvas.bind("<B1-Motion>", self.on_canvas_drag)
        self.canvas.bind("<ButtonRelease-1>", self.on_canvas_up)

        # 5. Telemetry Log Console
        self.log_text = tk.Text(
            self.root, bg="#020408", fg="#4ADE80", font=("Consolas", 8),
            state="disabled", height=4, relief="flat", bd=0, padx=10, pady=5
        )
        self.log_text.pack(fill="x", padx=14, pady=(0, 12))

    def _start_update_check(self, manual=False):
        def _run():
            res = updater.check_for_update()
            if res:
                ver, url = res
                self.pending_update = (ver, url)
                self.root.after(0, lambda: self._show_update_button(ver, url))
            else:
                self.pending_update = None
                self.root.after(0, lambda: self._show_latest_button(manual))
        threading.Thread(target=_run, daemon=True).start()

    def _show_latest_button(self, notify=False):
        self.update_btn.configure(
            text=f"LATEST v{updater.APP_VERSION}",
            bg=BG_CARD, fg=TEXT_MUTED, highlightbackground="#1E293B", state="normal"
        )
        if notify:
            messagebox.showinfo("AeroPad Up to Date", f"You are running the latest version (v{updater.APP_VERSION}).", parent=self.root)

    def _show_update_button(self, ver, url):
        self.update_btn.configure(
            text=f"⬇ UPDATE TO v{ver}",
            bg="#16A34A", fg="white", highlightbackground="#4ADE80", state="normal"
        )

    def on_update_click(self):
        if not self.pending_update:
            self.update_btn.configure(text="CHECKING...")
            self._start_update_check(manual=True)
            return
        ver, url = self.pending_update
        self.update_btn.configure(text="DOWNLOADING...", state="disabled")
        def _worker():
            updater.download_and_apply_update(
                url,
                on_progress=lambda pct: self.root.after(0, lambda p=pct: self.update_btn.configure(text=f"UPDATING {p}%")),
                on_error=lambda err: self.root.after(0, lambda: self._on_update_error(ver, err))
            )
        threading.Thread(target=_worker, daemon=True).start()

    def _on_update_error(self, ver, err):
        self.update_btn.configure(text=f"⬇ UPDATE TO v{ver}", state="normal")
        messagebox.showerror("Update Failed", f"Could not install v{ver}:\n{err}", parent=self.root)

    def log(self, msg):
        self.log_text.configure(state="normal")
        self.log_text.insert("end", msg.rstrip() + "\n")
        self.log_text.see("end")
        self.log_text.configure(state="disabled")

    def refresh_ip(self):
        ip = get_local_ip()
        self.ip_var.set(ip)
        qr = qrcode.QRCode(box_size=3, border=1)
        qr.add_data(f"aeropad://{ip}")
        qr.make(fit=True)
        img = qr.make_image(fill_color="black", back_color="white").resize((76, 76))
        self.qr_photo = ImageTk.PhotoImage(img)
        self.qr_label.configure(image=self.qr_photo)

    def start_pull_server(self):
        def _serve():
            try:
                srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                srv.bind(("0.0.0.0", PULL_PORT))
                srv.listen(5)
                srv.settimeout(1.0)
                while self.server_running:
                    try:
                        conn, _ = srv.accept()
                        try:
                            data = json.dumps({"version": self.sync_version, "profile": self.profile}).encode("utf-8")
                            conn.sendall(data)
                        finally:
                            conn.close()
                    except socket.timeout:
                        continue
                    except Exception:
                        pass
                srv.close()
            except Exception as e:
                self.root.after(0, self.log, f"Pull server notice: {e}")
        threading.Thread(target=_serve, daemon=True).start()

    def start_all_profiles_server(self):
        def _serve():
            srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            try:
                srv.bind(("0.0.0.0", ALL_PROFILES_PORT))
                srv.listen(5)
                srv.settimeout(1.0)
            except Exception:
                return
            while self.server_running:
                try:
                    conn, _ = srv.accept()
                    items = []
                    for p in sorted(glob.glob(os.path.join(PROFILES_DIR, "*.json"))):
                        try:
                            with open(p, "r", encoding="utf-8-sig") as f:
                                items.append(json.load(f))
                        except Exception:
                            pass
                    conn.sendall(json.dumps(items).encode("utf-8"))
                    conn.close()
                except socket.timeout:
                    continue
                except Exception:
                    pass
            srv.close()
        threading.Thread(target=_serve, daemon=True).start()

    def start_library_sync_server(self):
        def _serve():
            srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            try:
                srv.bind(("0.0.0.0", LIB_SYNC_PORT))
                srv.listen(5)
                srv.settimeout(1.0)
            except Exception:
                return
            while self.server_running:
                try:
                    conn, _ = srv.accept()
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
                        pid = slugify(prof.get("id") or prof.get("name", "custom"))
                        prof["id"] = pid
                        fpath = os.path.join(PROFILES_DIR, f"{pid}.json")
                        with open(fpath, "w", encoding="utf-8") as f:
                            json.dump(prof, f, indent=2)
                        self.root.after(0, lambda p=prof, fp=fpath: self._apply_phone_library_save(p, fp))
                    elif action == "delete" and msg.get("id"):
                        pid = slugify(msg["id"])
                        fpath = os.path.join(PROFILES_DIR, f"{pid}.json")
                        if os.path.exists(fpath) and len(os.listdir(PROFILES_DIR)) > 1:
                            os.remove(fpath)
                            self.root.after(0, lambda: self.reload_profile_list(select_first=True))
                except socket.timeout:
                    continue
                except Exception:
                    pass
            srv.close()
        threading.Thread(target=_serve, daemon=True).start()

    def _apply_phone_library_save(self, prof, fpath):
        is_current = (self.profile.get("id") == prof.get("id"))
        self.reload_profile_list(select_id=prof["id"] if is_current else None)
        if is_current:
            self.current_file = fpath
            self.profile = prof
            self.sync_controls_to_ui()
        self.log(f"Synced from phone library: {prof.get('name')}")

    def on_sens_change(self, _val):
        if self.sens_after_id:
            self.root.after_cancel(self.sens_after_id)
        self.sens_after_id = self.root.after(140, lambda: self.update_hardware_from_ui(push_pc=True))

    def on_profile_selected(self, _event):
        fpath = self.profiles_map.get(self.profile_cb.get())
        if fpath:
            self.load_profile_file(fpath)

    def save_current_profile(self):
        if not self.current_file:
            return self.save_as_new_profile()
        try:
            self.profile["updated_at"] = int(time.time() * 1000)
            with open(self.current_file, "w", encoding="utf-8") as f:
                json.dump(self.profile, f, indent=2)
            self.log(f"Saved layout to {os.path.basename(self.current_file)}")
        except Exception as e:
            messagebox.showerror("Save Error", str(e))

    def save_as_new_profile(self):
        name = simpledialog.askstring("New Game Profile", "Enter profile / game name:", parent=self.root)
        if not name or not name.strip():
            return
        clean_name = name.strip()
        slug = slugify(clean_name)
        fpath = os.path.join(PROFILES_DIR, f"{slug}.json")
        self.profile["id"] = slug
        self.profile["name"] = clean_name
        self.profile["updated_at"] = int(time.time() * 1000)
        self.current_file = fpath
        with open(fpath, "w", encoding="utf-8") as f:
            json.dump(self.profile, f, indent=2)
        self.reload_profile_list(select_name=clean_name)
        self.log(f"Created & saved new profile: {clean_name}")

    def delete_current_profile(self):
        if len(self.profiles_map) <= 1:
            messagebox.showwarning("Cannot Delete", "You must keep at least one profile.")
            return
        name = self.profile.get("name", "this profile")
        if not messagebox.askyesno("Delete Profile", f"Delete '{name}' permanently?"):
            return
        if self.current_file and os.path.exists(self.current_file):
            os.remove(self.current_file)
        self.reload_profile_list(select_first=True)
        self.log(f"Deleted profile: {name}")

    def apply_to_phone_and_pc(self):
        self.save_current_profile()
        self.sync_version = int(time.time() * 1000)
        payload = json.dumps(self.profile).encode("utf-8")

        def _send():
            try:
                with socket.create_connection(("127.0.0.1", PC_SYNC_PORT), timeout=1.0) as s:
                    s.sendall(payload)
                self.root.after(0, self.log, f"Applied '{self.profile['name']}' — Phone & PC synced!")
            except Exception:
                self.root.after(0, self.log, f"Saved '{self.profile['name']}' (start receiver to apply live).")
        threading.Thread(target=_send, daemon=True).start()

    def sync_controls_to_ui(self):
        ls = self.profile.get("left_stick", {})
        rs = self.profile.get("right_stick", {})
        m = self.profile.get("motion", default_motion())
        self.l_mode.set(ls.get("mode", "wasd") if ls.get("enabled", False) else "off")
        self.r_mode.set(rs.get("mode", "mouse") if rs.get("enabled", False) else "off")
        self.gyro_var.set(bool(m.get("enabled", False)))
        self.invert_var.set(bool(m.get("invert", False)))
        self.steer_sens_var.set(max(0.5, min(2.5, float(m.get("sensitivity", 1.0)))))
        sens = rs.get("sensitivity", ls.get("sensitivity", 10.0))
        self.sens_var.set(max(1.0, min(25.0, float(sens))))
        self.redraw_canvas()

    def update_hardware_from_ui(self, push_pc=False):
        lm = self.l_mode.get()
        rm = self.r_mode.get()
        sens = float(self.sens_var.get())
        steer_sens = round(float(self.steer_sens_var.get()), 2)

        self.profile.setdefault("left_stick", {"x": 0.06, "y": 0.65, "size": 0.19, "deadzone": 0.15, "sensitivity": sens})
        self.profile.setdefault("right_stick", {"x": 0.56, "y": 0.25, "size": 0.18, "deadzone": 0.12, "sensitivity": sens})
        self.profile["left_stick"].update({"enabled": lm != "off", "mode": lm, "sensitivity": sens})
        self.profile["right_stick"].update({"enabled": rm != "off", "mode": rm, "sensitivity": sens})

        m = default_motion()
        m.update(self.profile.get("motion", {}))
        m["enabled"] = bool(self.gyro_var.get())
        m["invert"] = bool(self.invert_var.get())
        m["sensitivity"] = steer_sens
        self.profile["motion"] = m
        self.profile["updated_at"] = int(time.time() * 1000)

        self.redraw_canvas()
        if push_pc:
            payload = json.dumps(self.profile).encode("utf-8")
            def _push():
                try:
                    with socket.create_connection(("127.0.0.1", PC_SYNC_PORT), timeout=0.5) as s:
                        s.sendall(payload)
                except Exception:
                    pass
            threading.Thread(target=_push, daemon=True).start()

    def _draw_steering_wheel(self, c, w, h):
        m = self.profile.get("motion", {})
        if not m.get("enabled", False):
            return
        diam = w * float(m.get("wheel_size", 0.22))
        x1 = float(m.get("wheel_x", 0.39)) * w
        y1 = float(m.get("wheel_y", 0.28)) * h
        cx, cy = x1 + diam / 2, y1 + diam / 2
        rim_r = max(24.0, diam / 2 - 8)
        is_sel = self.selected == ("wheel", "motion")

        pad = 4
        c.create_oval(x1 + pad, y1 + pad, x1 + diam - pad, y1 + diam - pad, outline="#1E293B", width=3)
        c.create_arc(x1 + pad, y1 + pad, x1 + diam - pad, y1 + diam - pad, start=45, extent=90, style="arc", outline=ACCENT_AMBER if is_sel else ACCENT_CYAN, width=3.5)

        c.create_oval(cx - rim_r, cy - rim_r, cx + rim_r, cy + rim_r, outline="#1E293B", width=13)
        c.create_oval(cx - rim_r, cy - rim_r, cx + rim_r, cy + rim_r, outline=ACCENT_AMBER if is_sel else ACCENT_CYAN, width=2)
        c.create_arc(cx - rim_r, cy - rim_r, cx + rim_r, cy + rim_r, start=150, extent=60, style="arc", outline="#334155", width=16)
        c.create_arc(cx - rim_r, cy - rim_r, cx + rim_r, cy + rim_r, start=-30, extent=60, style="arc", outline="#334155", width=16)

        c.create_line(cx, cy - rim_r - 6, cx, cy - rim_r + 7, fill="#EF4444", width=6, capstyle="round")
        c.create_line(cx - rim_r + 7, cy, cx + rim_r - 7, cy, fill="#64748B", width=7, capstyle="round")
        c.create_line(cx, cy, cx, cy + rim_r - 7, fill="#64748B", width=7, capstyle="round")

        hub_r = max(16.0, diam * 0.18)
        c.create_oval(cx - hub_r, cy - hub_r, cx + hub_r, cy + hub_r, fill="#090D16", outline=ACCENT_AMBER, width=2)
        c.create_text(cx, cy - 3, text=f"{m.get('sensitivity', 1.0):.1f}x", fill="white", font=("Segoe UI", 8, "bold"))
        c.create_text(cx, cy + 8, text="360°", fill=ACCENT_AMBER, font=("Segoe UI", 6, "bold"))

    def redraw_canvas(self):
        c = self.canvas
        c.delete("all")
        w = max(c.winfo_width(), 640)
        h = max(c.winfo_height(), 320)

        step = 48
        for gx in range(step, w, step):
            c.create_line(gx, 0, gx, h, fill="#0A1222")
        for gy in range(step, h, step):
            c.create_line(0, gy, w, gy, fill="#0A1222")

        c.create_text(w / 2, h / 2 - 12, text="AEROPAD", fill="#131C31", font=("Segoe UI", 28, "bold"))
        c.create_text(w / 2, h / 2 + 16, text=self.profile.get("name", "").upper(), fill="#334155", font=("Segoe UI", 9, "bold"))

        self._draw_steering_wheel(c, w, h)

        for key_name, tag, accent in (("left_stick", "L", ACCENT_CYAN), ("right_stick", "R", ACCENT_PURPLE)):
            st = self.profile.get(key_name, {})
            if not st.get("enabled", False):
                continue
            diam = w * st.get("size", 0.19)
            x1 = st.get("x", 0.06) * w
            y1 = st.get("y", 0.65) * h
            cx, cy = x1 + diam / 2, y1 + diam / 2
            is_sel = self.selected == ("stick", key_name)
            ring_col = ACCENT_AMBER if is_sel else "#334155"
            c.create_oval(x1, y1, x1 + diam, y1 + diam, fill="#080D18", outline=ring_col, width=2.5 if is_sel else 2.0)
            kr = diam * 0.30
            c.create_oval(cx - kr, cy - kr, cx + kr, cy + kr, fill="#111827", outline=accent, width=2.0)
            for ring in (1, 2):
                rr = kr * (ring / 3.0)
                dots = ring * 6
                for i in range(dots):
                    ang = 2 * math.pi * i / dots
                    dx, dy = math.cos(ang) * rr, math.sin(ang) * rr
                    c.create_oval(cx + dx - 1, cy + dy - 1, cx + dx + 1, cy + dy + 1, fill="#64748B", outline="")
            c.create_text(cx, y1 + diam - 11, text=f"{tag}:{st.get('mode', '').upper()}", fill=accent, font=("Segoe UI", 8, "bold"))

        for btn in self.profile.get("controls", []):
            x1, y1 = btn["x"] * w, btn["y"] * h
            bw, bh = btn["width"] * w, btn["height"] * h
            x2, y2 = x1 + bw, y1 + bh
            is_sel = self.selected == ("btn", btn["id"])
            sym_text, sym_color = _symbol_and_color(btn.get("id", ""), btn.get("label", ""), btn.get("color", 0xFF9CA3AF))
            outline = ACCENT_AMBER if is_sel else sym_color
            lw = 2.6 if is_sel else 1.4
            shape = btn.get("shape", "rect")

            # Outer subtle halo + inner glossy OLED keycap
            if shape == "circle":
                c.create_oval(x1 - 2, y1 - 2, x2 + 2, y2 + 2, fill="", outline="#17223B", width=3)
                c.create_oval(x1, y1, x2, y2, fill="#0D1526", outline=outline, width=lw)
            elif shape == "pill":
                draw_rounded_rect(c, x1 - 2, y1 - 2, x2 + 2, y2 + 2, r=min(bw, bh) / 2, fill="", outline="#17223B", width=3)
                draw_rounded_rect(c, x1, y1, x2, y2, r=min(bw, bh) / 2, fill="#0D1526", outline=outline, width=lw)
            else:
                draw_rounded_rect(c, x1 - 2, y1 - 2, x2 + 2, y2 + 2, r=12, fill="", outline="#17223B", width=3)
                draw_rounded_rect(c, x1, y1, x2, y2, r=10, fill="#0D1526", outline=outline, width=lw)

            cx, cy = (x1 + x2) / 2, (y1 + y2) / 2
            c.create_text(cx, cy - 6, text=sym_text, fill=sym_color, font=("Segoe UI", 12, "bold"))
            c.create_text(cx, cy + 11, text=short_combo_label(btn.get("key", ""))[:10], fill=ACCENT_AMBER if is_sel else "#64748B", font=("Consolas", 7, "bold"))

    def on_canvas_down(self, event):
        w = max(self.canvas.winfo_width(), 1)
        h = max(self.canvas.winfo_height(), 1)
        mx, my = event.x, event.y
        self.down_pos = (mx, my)
        self.did_drag = False

        for btn in reversed(self.profile.get("controls", [])):
            x1, y1 = btn["x"] * w, btn["y"] * h
            x2, y2 = x1 + btn["width"] * w, y1 + btn["height"] * h
            if x1 <= mx <= x2 and y1 <= my <= y2:
                self.selected = ("btn", btn["id"])
                self.drag_offset = (mx - x1, my - y1)
                self.redraw_canvas()
                return

        for key_name in ("left_stick", "right_stick"):
            st = self.profile.get(key_name, {})
            if not st.get("enabled", False):
                continue
            diam = w * st.get("size", 0.19)
            x1, y1 = st.get("x", 0.06) * w, st.get("y", 0.65) * h
            if x1 <= mx <= x1 + diam and y1 <= my <= y1 + diam:
                self.selected = ("stick", key_name)
                self.drag_offset = (mx - x1, my - y1)
                self.redraw_canvas()
                return

        m = self.profile.get("motion", {})
        if m.get("enabled", False):
            diam = w * float(m.get("wheel_size", 0.22))
            x1 = float(m.get("wheel_x", 0.39)) * w
            y1 = float(m.get("wheel_y", 0.28)) * h
            if x1 <= mx <= x1 + diam and y1 <= my <= y1 + diam:
                self.selected = ("wheel", "motion")
                self.drag_offset = (mx - x1, my - y1)
                self.redraw_canvas()
                return

        self.selected = None
        self.redraw_canvas()

    def on_canvas_drag(self, event):
        if not self.selected:
            return
        if math.hypot(event.x - self.down_pos[0], event.y - self.down_pos[1]) > 5:
            self.did_drag = True
        now = time.monotonic()
        if now - self.last_redraw < 0.016:
            return
        self.last_redraw = now

        w = max(self.canvas.winfo_width(), 1)
        h = max(self.canvas.winfo_height(), 1)
        ox, oy = self.drag_offset
        nx = (event.x - ox) / w
        ny = (event.y - oy) / h

        kind, target_id = self.selected
        if kind == "btn":
            for btn in self.profile.get("controls", []):
                if btn["id"] == target_id:
                    btn["x"] = max(0.0, min(1.0 - btn["width"], nx))
                    btn["y"] = max(0.0, min(1.0 - btn["height"], ny))
                    break
        elif kind == "stick":
            st = self.profile.get(target_id)
            if st:
                st["x"] = max(0.0, min(1.0 - st.get("size", 0.19), nx))
                st["y"] = max(0.0, min(0.80, ny))
        elif kind == "wheel":
            m = self.profile.setdefault("motion", default_motion())
            ws = float(m.get("wheel_size", 0.22))
            m["wheel_x"] = max(0.0, min(1.0 - ws, nx))
            m["wheel_y"] = max(0.0, min(0.78, ny))

        self.redraw_canvas()

    def on_canvas_up(self, _event):
        if not self.did_drag and self.selected and self.selected[0] == "btn":
            bid = self.selected[1]
            btn = next((b for b in self.profile.get("controls", []) if b["id"] == bid), None)
            if btn:
                self.open_key_capture_popup(btn)

    def edit_selected_popup(self):
        if not self.selected or self.selected[0] != "btn":
            messagebox.showinfo("Select a Key", "Click any button on the controller canvas to edit its keys.", parent=self.root)
            return
        bid = self.selected[1]
        btn = next((b for b in self.profile.get("controls", []) if b["id"] == bid), None)
        if btn:
            self.open_key_capture_popup(btn)

    def open_key_capture_popup(self, btn):
        pop = tk.Toplevel(self.root)
        pop.title(f"Bind Key — {btn.get('label', 'KEY')}")
        pop.geometry("500x430")
        pop.minsize(480, 410)
        pop.configure(bg=BG_PANEL)
        pop.transient(self.root)
        pop.grab_set()

        captured = [p for p in str(btn.get("key", "")).split("+") if p.strip()]
        append_mode = tk.BooleanVar(value=False)
        held_mods = set()

        # Pin bottom SAVE / CANCEL / DELETE bar FIRST so it can never be clipped
        actions = tk.Frame(pop, bg=BG_CARD, padx=16, pady=12, highlightbackground="#1E293B", highlightthickness=1)
        actions.pack(side="bottom", fill="x")

        body = tk.Frame(pop, bg=BG_PANEL)
        body.pack(side="top", fill="both", expand=True)

        tk.Label(body, text="PRESS ANY KEY OR COMBO ON YOUR KEYBOARD", bg=BG_PANEL, fg=ACCENT_CYAN, font=("Segoe UI", 9, "bold")).pack(pady=(14, 6))

        capture_box = tk.Frame(body, bg="#040812", highlightbackground=ACCENT_CYAN, highlightthickness=2, padx=14, pady=16)
        capture_box.pack(fill="x", padx=20)
        combo_var = tk.StringVar(value=" + ".join(short_combo_label(k) for k in captured) or "Waiting for keypress...")
        raw_var = tk.StringVar(value="+".join(captured))
        tk.Label(capture_box, textvariable=combo_var, bg="#040812", fg="white", font=("Segoe UI", 16, "bold")).pack()
        tk.Label(capture_box, textvariable=raw_var, bg="#040812", fg=TEXT_MUTED, font=("Consolas", 8)).pack(pady=(4, 0))

        def refresh_display():
            combo_var.set(" + ".join(short_combo_label(k) for k in captured) if captured else "Press any key...")
            raw_var.set("+".join(captured))

        def add_code(code_val):
            if not code_val:
                return
            if append_mode.get():
                if code_val not in captured:
                    captured.append(code_val)
            else:
                if code_val in ("ShiftLeft", "CtrlLeft", "AltLeft"):
                    held_mods.add(code_val)
                    captured[:] = sorted(list(held_mods))
                else:
                    captured[:] = sorted(list(held_mods)) + ([code_val] if code_val not in held_mods else [])
            refresh_display()

        def on_key_press(event):
            add_code(tk_event_to_logical_key(event))
            return "break"

        def on_key_release(event):
            c = tk_event_to_logical_key(event)
            if c in held_mods:
                held_mods.discard(c)
            return "break"

        opts = tk.Frame(body, bg=BG_PANEL)
        opts.pack(fill="x", padx=20, pady=(10, 4))
        tk.Checkbutton(
            opts, text="Multi-Key Mode (tap multiple keys one by one to combine)", variable=append_mode,
            bg=BG_PANEL, fg=ACCENT_AMBER, selectcolor=BG_DEEP,
            activebackground=BG_PANEL, activeforeground=ACCENT_AMBER, font=("Segoe UI", 8, "bold")
        ).pack(anchor="w")

        m_row = tk.Frame(body, bg=BG_PANEL)
        m_row.pack(fill="x", padx=20, pady=(2, 10))
        for label_txt, mcode in (("L-Click", "MouseLeft"), ("M-Click", "MouseMiddle"), ("R-Click", "MouseRight")):
            self._pill_btn(m_row, label_txt, lambda mc=mcode: add_code(mc), bg="#1E1B4B", border="#4F46E5", padx=10, pady=4).pack(side="left", padx=(0, 6))
        self._pill_btn(m_row, "Clear", lambda: (captured.clear(), held_mods.clear(), refresh_display()), bg=BG_INPUT, padx=10, pady=4).pack(side="right")

        meta = tk.Frame(body, bg=BG_CARD, padx=12, pady=10, highlightbackground="#1E293B", highlightthickness=1)
        meta.pack(fill="x", padx=20, pady=(0, 8))
        tk.Label(meta, text="Label:", bg=BG_CARD, fg=TEXT_MUTED, font=("Segoe UI", 8, "bold")).pack(side="left")
        lbl_e = tk.Entry(meta, width=10, bg=BG_INPUT, fg="white", insertbackground=ACCENT_CYAN, relief="flat", font=("Segoe UI", 9, "bold"))
        lbl_e.insert(0, btn.get("label", ""))
        lbl_e.pack(side="left", padx=(6, 14), ipady=3)

        tk.Label(meta, text="Shape:", bg=BG_CARD, fg=TEXT_MUTED, font=("Segoe UI", 8, "bold")).pack(side="left")
        shp_cb = ttk.Combobox(meta, values=SHAPES, width=8, state="readonly", style="Dark.TCombobox")
        shp_cb.set(btn.get("shape", "rect"))
        shp_cb.pack(side="left", padx=(6, 0))

        def _dispatch_key(ev):
            if ev.widget is lbl_e:
                return None
            return on_key_press(ev)

        def _dispatch_release(ev):
            if ev.widget is lbl_e:
                return None
            return on_key_release(ev)

        pop.bind("<KeyPress>", _dispatch_key)
        pop.bind("<KeyRelease>", _dispatch_release)

        def do_delete():
            self.profile["controls"] = [c for c in self.profile.get("controls", []) if c["id"] != btn["id"]]
            self.selected = None
            self.apply_to_phone_and_pc()
            self.redraw_canvas()
            pop.destroy()

        def do_save():
            if captured:
                btn["key"] = "+".join(captured)
            new_lbl = lbl_e.get().strip()
            if new_lbl:
                btn["label"] = new_lbl
            elif captured:
                btn["label"] = short_combo_label(btn["key"])[:7]
            btn["shape"] = shp_cb.get() or btn.get("shape", "rect")
            self.apply_to_phone_and_pc()
            self.redraw_canvas()
            pop.destroy()

        self._pill_btn(actions, "DELETE KEY", do_delete, bg="#991B1B", border="#EF4444", padx=12, pady=6).pack(side="left")
        self._pill_btn(actions, "SAVE & SYNC", do_save, bg="#16A34A", border="#4ADE80", padx=20, pady=6).pack(side="right")
        self._pill_btn(actions, "Cancel", pop.destroy, bg=BG_INPUT, padx=12, pady=6).pack(side="right", padx=(0, 8))

        pop.focus_force()

    def resize_selected(self, dw, dh):
        if not self.selected:
            return
        kind, tid = self.selected
        if kind == "btn":
            for btn in self.profile.get("controls", []):
                if btn["id"] == tid:
                    btn["width"] = max(0.05, min(0.32, btn["width"] + dw))
                    btn["height"] = max(0.07, min(0.45, btn["height"] + dh))
                    break
        elif kind == "stick":
            st = self.profile.get(tid)
            if st:
                st["size"] = max(0.12, min(0.32, st.get("size", 0.19) + dw))
        elif kind == "wheel":
            m = self.profile.setdefault("motion", default_motion())
            m["wheel_size"] = max(0.14, min(0.36, float(m.get("wheel_size", 0.22)) + dw))
        self.redraw_canvas()

    def add_new_key(self):
        used_bits = {c["bit_index"] for c in self.profile.get("controls", [])}
        next_bit = next((b for b in range(32) if b not in used_bits), None)
        if next_bit is None:
            messagebox.showwarning("Limit Reached", "Maximum 32 buttons supported per profile.")
            return
        new_btn = {
            "id": f"btn_{int(time.time() * 1000)}",
            "bit_index": next_bit,
            "label": "F",
            "key": "KeyF",
            "x": 0.45,
            "y": 0.42,
            "width": 0.085,
            "height": 0.14,
            "color": 0xFF38BDF8,
            "shape": "circle",
        }
        self.profile.setdefault("controls", []).append(new_btn)
        self.selected = ("btn", new_btn["id"])
        self.redraw_canvas()
        self.open_key_capture_popup(new_btn)

    def handle_receiver_line(self, line):
        text = line.strip()
        if text.startswith("PHONE_IP:"):
            self.phone_ip = text.split(":", 1)[1].strip()
            self.status_var.set(f"● CONNECTED TO PHONE ({self.phone_ip})")
            self.status_lbl.configure(fg=ACCENT_GREEN)
            return
        if text.startswith("PROFILE_FROM_PHONE:"):
            if os.path.exists(ACTIVE_LAYOUT_FILE):
                try:
                    with open(ACTIVE_LAYOUT_FILE, "r", encoding="utf-8") as f:
                        data = json.load(f)
                    prof = self.normalize_profile(data)
                    pid = slugify(prof.get("id") or prof.get("name", "custom"))
                    prof["id"] = pid
                    fpath = os.path.join(PROFILES_DIR, f"{pid}.json")
                    with open(fpath, "w", encoding="utf-8") as f:
                        json.dump(prof, f, indent=2)
                    self._apply_phone_library_save(prof, fpath)
                except Exception:
                    pass
            return
        if text == "PHONE_DISCONNECTED":
            self.status_var.set("○ Signal paused — waiting for phone")
            self.status_lbl.configure(fg=ACCENT_AMBER)
            return
        self.log(text)

    def toggle_receiver(self):
        if self.proc and self.proc.poll() is None:
            self.stop_receiver()
        else:
            self.start_receiver()

    def start_receiver(self):
        if not os.path.exists(RECEIVER_BIN):
            messagebox.showerror("Missing Binary", "Run 'cargo build --release' in ~/aeropad/pc-receiver first.")
            return
        if os.name == "nt":
            subprocess.run(["taskkill", "/F", "/IM", "aeropad-receiver.exe"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            cmd = [RECEIVER_BIN, self.current_file or os.path.join(PROFILES_DIR, "ps5-oled.json")]
        else:
            subprocess.run(["pkill", "-9", "-f", "aeropad-receiver"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            profile_arg = self.current_file or os.path.join(PROFILES_DIR, "ps5-oled.json")
            cmd = [RECEIVER_BIN, profile_arg]
            if not os.access("/dev/uinput", os.W_OK):
                cmd = ["pkexec", RECEIVER_BIN, profile_arg]

        self.log("Starting AeroPad receiver...")
        self.proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1)
        self.toggle_btn.configure(text="■ STOP RECEIVER", bg=ACCENT_RED, highlightbackground="#F87171")
        self.status_var.set("● Receiver running — waiting for phone")
        self.status_lbl.configure(fg=ACCENT_CYAN)

        def reader():
            for line in self.proc.stdout:
                self.root.after(0, self.handle_receiver_line, line)
            self.root.after(0, self.on_receiver_exit)

        threading.Thread(target=reader, daemon=True).start()

    def stop_receiver(self):
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(timeout=1.5)
            except Exception:
                self.proc.kill()
            self.proc = None
        if os.name == "nt":
            subprocess.run(["taskkill", "/F", "/IM", "aeropad-receiver.exe"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        else:
            subprocess.run(["pkill", "-9", "-f", "aeropad-receiver"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.on_receiver_exit()

    def on_receiver_exit(self):
        self.toggle_btn.configure(text="▶ START RECEIVER", bg="#16A34A", highlightbackground="#4ADE80")
        self.status_var.set("○ Receiver offline")
        self.status_lbl.configure(fg=TEXT_MUTED)

    def on_close(self):
        self.server_running = False
        if self.proc and self.proc.poll() is None:
            self.stop_receiver()
        self.root.destroy()


if __name__ == "__main__":
    root = tk.Tk()
    app = AeroPadDesktopApp(root)
    root.mainloop()
