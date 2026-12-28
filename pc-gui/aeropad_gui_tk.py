import platform
import webbrowser
#!/usr/bin/env python3
import ctypes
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
from PIL import Image, ImageTk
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

BG_DEEP = "#04070E"
BG_HEADER = "#131C31"
BG_PANEL = "#0D1424"
BG_BAR = "#131C31"
BG_INPUT = "#1A2540"
BORDER_SUBTLE = "#2E4066"
ACCENT_CYAN = "#818CF8"
ACCENT_INDIGO = "#6366F1"
ACCENT_PURPLE = "#A855F7"
ACCENT_GREEN = "#22C55E"
ACCENT_AMBER = "#F59E0B"
ACCENT_RED = "#EF4444"
TEXT_MAIN = "#F8FAFC"
TEXT_SUB = "#94A3B8"

COLOR_SWATCHES = [
    ("Cyan", 0xFF38BDF8, "#38BDF8"),
    ("Emerald", 0xFF22C55E, "#22C55E"),
    ("Amber", 0xFFF59E0B, "#F59E0B"),
    ("Rose", 0xFFFB7185, "#FB7185"),
    ("Purple", 0xFFA855F7, "#A855F7"),
    ("Blue", 0xFF60A5FA, "#60A5FA"),
    ("Teal", 0xFF2DD4BF, "#2DD4BF"),
    ("Silver", 0xFFCBD5E1, "#CBD5E1"),
]


def enable_windows_dpi_awareness():
    if os.name != "nt":
        return
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(1)
    except Exception:
        try:
            ctypes.windll.user32.SetProcessDPIAware()
        except Exception:
            pass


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
        "Escape": "Escape", "Tab": "Tab", "ISO_Left_Tab": "Tab",
        "BackSpace": "Backspace", "Return": "Enter", "KP_Enter": "Enter",
        "space": "Space", "Shift_L": "ShiftLeft", "Shift_R": "ShiftLeft",
        "Control_L": "CtrlLeft", "Control_R": "CtrlLeft",
        "Alt_L": "AltLeft", "Alt_R": "AltLeft",
        "Up": "ArrowUp", "Down": "ArrowDown", "Left": "ArrowLeft", "Right": "ArrowRight",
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
        "enabled": False, "invert": False, "deadzone": 0.08, "sensitivity": 1.0,
        "negative_key": "KeyA", "positive_key": "KeyD",
        "wheel_x": 0.39, "wheel_y": 0.28, "wheel_size": 0.22,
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
            {"id": "l1", "bit_index": 0, "label": "L", "key": "MouseRight", "x": 0.02, "y": 0.03, "width": 0.14, "height": 0.10, "color": 0xFF818CF8, "shape": "rect"},
            {"id": "r1", "bit_index": 1, "label": "R", "key": "MouseLeft",  "x": 0.84, "y": 0.03, "width": 0.14, "height": 0.10, "color": 0xFF818CF8, "shape": "rect"},
            {"id": "up",    "bit_index": 2, "label": "△", "key": "ArrowUp",    "x": 0.115, "y": 0.26, "width": 0.065, "height": 0.12, "color": 0xFF38BDF8, "shape": "rect"},
            {"id": "left",  "bit_index": 3, "label": "◁", "key": "ArrowLeft",  "x": 0.045, "y": 0.39, "width": 0.065, "height": 0.12, "color": 0xFF38BDF8, "shape": "rect"},
            {"id": "right", "bit_index": 4, "label": "▷", "key": "ArrowRight", "x": 0.185, "y": 0.39, "width": 0.065, "height": 0.12, "color": 0xFF38BDF8, "shape": "rect"},
            {"id": "down",  "bit_index": 5, "label": "▽", "key": "ArrowDown",  "x": 0.115, "y": 0.51, "width": 0.065, "height": 0.12, "color": 0xFF38BDF8, "shape": "rect"},
            {"id": "play",   "bit_index": 6, "label": "▷",      "key": "Tab",    "x": 0.31, "y": 0.84, "width": 0.10, "height": 0.09, "color": 0xFFA78BFA, "shape": "rect"},
            {"id": "select", "bit_index": 7, "label": "SELECT", "key": "KeyM",   "x": 0.45, "y": 0.84, "width": 0.10, "height": 0.09, "color": 0xFFA78BFA, "shape": "rect"},
            {"id": "start",  "bit_index": 8, "label": "START",  "key": "Escape", "x": 0.59, "y": 0.84, "width": 0.10, "height": 0.09, "color": 0xFFA78BFA, "shape": "rect"},
            {"id": "tri", "bit_index": 9,  "label": "△", "key": "KeyE",     "x": 0.835, "y": 0.57, "width": 0.075, "height": 0.15, "color": 0xFF4ADE80, "shape": "circle"},
            {"id": "sqr", "bit_index": 10, "label": "□", "key": "KeyR",     "x": 0.755, "y": 0.71, "width": 0.075, "height": 0.15, "color": 0xFFF472B6, "shape": "circle"},
            {"id": "cir", "bit_index": 11, "label": "○", "key": "CtrlLeft", "x": 0.915, "y": 0.71, "width": 0.075, "height": 0.15, "color": 0xFFFB7185, "shape": "circle"},
            {"id": "crs", "bit_index": 12, "label": "✕", "key": "Space",    "x": 0.835, "y": 0.84, "width": 0.075, "height": 0.15, "color": 0xFF60A5FA, "shape": "circle"},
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


def _blend_dark(hex_col, ratio=0.25):
    try:
        h = hex_col.lstrip("#")
        r, g, b = int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)
        br, bg, bb = 11, 17, 32
        return f"#{int(br + (r - br) * ratio):02x}{int(bg + (g - bg) * ratio):02x}{int(bb + (b - bb) * ratio):02x}"
    except Exception:
        return "#111827"


def _symbol_and_color(cid, label, raw_color=0xFF9CA3AF):
    k = str(label or "").strip().upper()
    i = str(cid or "").strip().lower()
    mapping = {
        "TRI": ("△", "#4ADE80"), "△": ("△", "#4ADE80"),
        "SQR": ("□", "#F472B6"), "□": ("□", "#F472B6"),
        "CIR": ("○", "#FB7185"), "○": ("○", "#FB7185"),
        "X": ("✕", "#60A5FA"), "✕": ("✕", "#60A5FA"),
        "UP": ("▲", "#38BDF8"), "DN": ("▼", "#38BDF8"), "DOWN": ("▼", "#38BDF8"),
        "LT": ("◀", "#38BDF8"), "LEFT": ("◀", "#38BDF8"),
        "RT": ("▶", "#38BDF8"), "RIGHT": ("▶", "#38BDF8"),
        "PLAY": ("▶", "#A78BFA"), "PAUSE": ("⏸", "#A78BFA"),
        "SCOPE": ("⊕", "#38BDF8"), "AIM": ("⊕", "#38BDF8"), "FIRE": ("⌖", "#FB7185"),
        "MED": ("✚", "#4ADE80"), "RELOAD": ("↻", "#38BDF8"), "BAG": ("▤", "#CBD5E1"),
        "JUMP": ("⬆", "#38BDF8"), "CROUCH": ("⬇", "#A78BFA"), "PRONE": ("▬", "#CBD5E1"),
        "RUN": ("»", "#2DD4BF"), "SPRINT": ("»", "#2DD4BF"), "GLOO": ("⛨", "#38BDF8"),
        "NADE": ("◉", "#F59E0B"), "MELEE": ("⚔", "#CBD5E1"),
        "GAS": ("⏫", "#4ADE80"), "BRAKE": ("⏹", "#FB7185"), "BRK": ("⏹", "#FB7185"),
        "NITRO": ("⚡", "#38BDF8"), "DRIFT": ("↷", "#F59E0B"),
        "HORN": ("♪", "#CBD5E1"), "CAM": ("◎", "#38BDF8"),
    }
    id_map = {
        "tri": ("△", "#4ADE80"), "triangle": ("△", "#4ADE80"),
        "sqr": ("□", "#F472B6"), "square": ("□", "#F472B6"),
        "cir": ("○", "#FB7185"), "circle": ("○", "#FB7185"),
        "crs": ("✕", "#60A5FA"), "cross": ("✕", "#60A5FA"),
        "up": ("▲", "#38BDF8"), "dpad_up": ("▲", "#38BDF8"),
        "down": ("▼", "#38BDF8"), "dpad_down": ("▼", "#38BDF8"),
        "left": ("◀", "#38BDF8"), "dpad_left": ("◀", "#38BDF8"),
        "right": ("▶", "#38BDF8"), "dpad_right": ("▶", "#38BDF8"),
        "play": ("▶", "#A78BFA"), "pause": ("⏸", "#A78BFA"),
        "l1": ("L", "#818CF8"), "r1": ("R", "#818CF8"),
        "select": ("SELECT", "#A78BFA"), "start": ("START", "#A78BFA"),
        "scope": ("⊕", "#38BDF8"), "ads": ("⊕", "#38BDF8"),
        "l_fire": ("⌖", "#FB7185"), "r_fire": ("⌖", "#FB7185"), "fire": ("⌖", "#FB7185"),
        "medkit": ("✚", "#4ADE80"), "reload": ("↻", "#38BDF8"), "bag": ("▤", "#CBD5E1"),
        "jump": ("⬆", "#38BDF8"), "crouch": ("⬇", "#A78BFA"), "prone": ("▬", "#CBD5E1"),
        "sprint": ("»", "#2DD4BF"), "gloo": ("⛨", "#38BDF8"), "nade": ("◉", "#F59E0B"),
        "melee": ("⚔", "#CBD5E1"), "gas": ("⏫", "#4ADE80"), "brake": ("⏹", "#FB7185"),
        "nitro": ("⚡", "#38BDF8"), "hbrake": ("↷", "#F59E0B"), "horn": ("♪", "#CBD5E1"), "cam": ("◎", "#38BDF8"),
    }
    sym = str(label or "")
    default_col = "#38BDF8"
    if k in mapping:
        sym, default_col = mapping[k]
    elif i in id_map:
        sym, default_col = id_map[i]

    try:
        raw_int = int(raw_color)
        if raw_int not in (0xFF9CA3AF, 0xFFD1D5DB, 0):
            return sym, f"#{raw_int & 0xFFFFFF:06x}"
    except Exception:
        pass
    return sym, default_col


class AeroPadDesktopApp:
    def __init__(self, root):
        self.root = root
        self.root.title(f"AeroPad Studio v{updater.APP_VERSION}")
        self.root.configure(bg=BG_DEEP)

        sw = self.root.winfo_screenwidth()
        sh = self.root.winfo_screenheight()
        win_w = min(1140, max(880, int(sw * 0.88)))
        win_h = min(720, max(540, int(sh * 0.85)))
        pos_x = max(0, (sw - win_w) // 2)
        pos_y = max(0, (sh - win_h) // 2 - 15)
        self.root.geometry(f"{win_w}x{win_h}+{pos_x}+{pos_y}")
        self.root.minsize(840, 520)

        self.proc = None
        self.qr_photo = None
        self.qr_popup = None
        self.qr_popup_photo = None
        self.qr_popup_label = None
        self.qr_popup_ip_var = None
        self.current_ip = ""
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
        self.active_tab = "PROFILES"
        self.logs_expanded = False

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
            fieldbackground=BG_INPUT,
            background=BG_INPUT,
            foreground=TEXT_MAIN,
            arrowcolor=ACCENT_CYAN,
            bordercolor="#1E293B",
            lightcolor="#1E293B",
            darkcolor="#1E293B",
            padding=4,
        )
        style.map(
            "Dark.TCombobox",
            fieldbackground=[("readonly", BG_INPUT)],
            foreground=[("readonly", TEXT_MAIN)],
            selectbackground=[("readonly", BG_INPUT)],
            selectforeground=[("readonly", TEXT_MAIN)],
        )
        self.root.option_add("*TCombobox*Listbox.background", BG_PANEL)
        self.root.option_add("*TCombobox*Listbox.foreground", TEXT_MAIN)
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

    def _btn(self, parent, text, cmd, bg=BG_INPUT, fg=TEXT_MAIN, border="#1E293B", padx=11, pady=5, bold=True):
        return tk.Button(
            parent, text=text, command=cmd, bg=bg, fg=fg,
            activebackground=bg, activeforeground=fg,
            highlightbackground=border, highlightthickness=1,
            relief="flat", bd=0, padx=padx, pady=pady,
            font=("Segoe UI", 9, "bold" if bold else "normal"), cursor="hand2"
        )

    def build_ui(self):
        # 1. Clean Top Header Bar
        top = tk.Frame(self.root, bg=BG_HEADER, padx=14, pady=9, highlightbackground=BORDER_SUBTLE, highlightthickness=1)
        top.pack(fill="x", padx=10, pady=(8, 5))

        qr_wrap = tk.Frame(
            top, bg="white", padx=4, pady=4,
            highlightbackground=ACCENT_CYAN, highlightthickness=1, cursor="hand2"
        )
        qr_wrap.pack(side="left", padx=(0, 12))
        self.qr_label = tk.Label(qr_wrap, bg="white", bd=0, cursor="hand2")
        self.qr_label.pack()
        qr_wrap.bind("<Button-1>", self.open_qr_popup)
        self.qr_label.bind("<Button-1>", self.open_qr_popup)

        info = tk.Frame(top, bg=BG_HEADER)
        info.pack(side="left")
        tk.Label(info, text="AEROPAD STUDIO · CLICK QR TO ENLARGE OR ENTER IP", bg=BG_HEADER, fg=ACCENT_CYAN, font=("Segoe UI", 8, "bold")).pack(anchor="w")
        self.ip_var = tk.StringVar(value="Detecting...")
        tk.Label(info, textvariable=self.ip_var, bg=BG_HEADER, fg=TEXT_MAIN, font=("Consolas", 17, "bold")).pack(anchor="w")
        self.status_var = tk.StringVar(value="○ Receiver offline — click START RECEIVER")
        self.status_lbl = tk.Label(info, textvariable=self.status_var, bg=BG_HEADER, fg=TEXT_SUB, font=("Segoe UI", 8, "bold"))
        self.status_lbl.pack(anchor="w")

        right_btns = tk.Frame(top, bg=BG_HEADER)
        right_btns.pack(side="right")

        self.update_btn = tk.Button(
            right_btns, text=f"CHECK UPDATE (v{updater.APP_VERSION})",
            bg=BG_PANEL, fg=ACCENT_CYAN, activebackground=BG_INPUT, activeforeground="white",
            highlightbackground=ACCENT_CYAN, highlightthickness=1,
            relief="flat", bd=0, padx=11, pady=7, font=("Segoe UI", 9, "bold"),
            cursor="hand2", command=self.on_update_click
        )
        self.update_btn.pack(side="left", padx=4)

        self._btn(right_btns, "SYNC TO PHONE ▶", self.apply_to_phone_and_pc, bg=ACCENT_AMBER, fg="#04070E", border="#FCD34D", padx=13, pady=7).pack(side="left", padx=4)
        self.toggle_btn = self._btn(right_btns, "▶ START RECEIVER", self.toggle_receiver, bg="#16A34A", fg="white", border="#4ADE80", padx=15, pady=7)
        self.toggle_btn.pack(side="left", padx=(4, 0))

        # 2. Phone-Matched 4-Tab Category Strip
        tab_strip = tk.Frame(self.root, bg=BG_PANEL, padx=10, pady=6, highlightbackground=BORDER_SUBTLE, highlightthickness=1)
        tab_strip.pack(fill="x", padx=10, pady=(0, 4))

        self.tab_buttons = {}
        tabs = [
            ("PROFILES", "PROFILES", ACCENT_CYAN),
            ("EDIT", "EDIT KEYS", ACCENT_AMBER),
            ("SETTINGS", "SETTINGS & STEERING", ACCENT_PURPLE),
            ("CONNECT", "CONNECT & UPDATE", ACCENT_GREEN),
        ]
        for tid, label, accent in tabs:
            b = tk.Button(
                tab_strip, text=label, command=lambda t=tid: self.switch_tab(t),
                bg=BG_BAR, fg=TEXT_SUB, activebackground=BG_INPUT, activeforeground="white",
                highlightbackground=BORDER_SUBTLE, highlightthickness=1,
                relief="flat", bd=0, padx=14, pady=5, font=("Segoe UI", 9, "bold"), cursor="hand2"
            )
            b.pack(side="left", padx=(0, 6))
            self.tab_buttons[tid] = (b, accent)

        self.active_prof_badge = tk.StringVar(value="Active: PS5 — OLED")
        tk.Label(tab_strip, textvariable=self.active_prof_badge, bg=BG_PANEL, fg=TEXT_SUB, font=("Segoe UI", 9, "bold")).pack(side="right", padx=6)

        # 3. Single Dynamic Sub-Toolbar
        self.sub_container = tk.Frame(self.root, bg=BG_BAR, padx=12, pady=7, highlightbackground=BORDER_SUBTLE, highlightthickness=1)
        self.sub_container.pack(fill="x", padx=10, pady=(0, 6))

        self.tab_frames = {}

        f_prof = tk.Frame(self.sub_container, bg=BG_BAR)
        tk.Label(f_prof, text="GAME PROFILE:", bg=BG_BAR, fg=ACCENT_CYAN, font=("Segoe UI", 9, "bold")).pack(side="left", padx=(0, 8))
        self.profile_cb = ttk.Combobox(f_prof, width=26, state="readonly", style="Dark.TCombobox", font=("Segoe UI", 9, "bold"))
        self.profile_cb.pack(side="left", padx=(0, 10))
        self.profile_cb.bind("<<ComboboxSelected>>", self.on_profile_selected)
        self._btn(f_prof, "SAVE", self.save_current_profile, bg="#16A34A", border="#4ADE80").pack(side="left", padx=4)
        self._btn(f_prof, "+ NEW PROFILE", self.save_as_new_profile, bg="#0284C7", border=ACCENT_CYAN).pack(side="left", padx=4)
        self._btn(f_prof, "DELETE", self.delete_current_profile, bg="#7F1D1D", border=ACCENT_RED, bold=False).pack(side="left", padx=4)
        self.tab_frames["PROFILES"] = f_prof

        f_edit = tk.Frame(self.sub_container, bg=BG_BAR)
        self._btn(f_edit, "+ ADD KEY", self.add_new_key, bg="#0F766E", border="#2DD4BF").pack(side="left", padx=(0, 6))
        self._btn(f_edit, "BIND / COLOR KEY", self.edit_selected_popup, bg=BG_INPUT, border=ACCENT_CYAN).pack(side="left", padx=4)
        self._btn(f_edit, "SIZE -", lambda: self.resize_selected(-0.015, -0.02), bg=BG_INPUT).pack(side="left", padx=4)
        self._btn(f_edit, "SIZE +", lambda: self.resize_selected(0.015, 0.02), bg=BG_INPUT).pack(side="left", padx=4)
        self._btn(f_edit, "DELETE KEY", self.delete_selected_key, bg="#991B1B", border=ACCENT_RED).pack(side="left", padx=4)
        tk.Label(f_edit, text="Tip: Click any button on canvas to bind keys & color · Drag to move", bg=BG_BAR, fg=TEXT_SUB, font=("Segoe UI", 8)).pack(side="right")
        self.tab_frames["EDIT"] = f_edit

        f_set = tk.Frame(self.sub_container, bg=BG_BAR)
        tk.Label(f_set, text="L-STICK:", bg=BG_BAR, fg=ACCENT_CYAN, font=("Segoe UI", 8, "bold")).pack(side="left")
        self.l_mode = ttk.Combobox(f_set, values=STICK_MODES, width=8, state="readonly", style="Dark.TCombobox")
        self.l_mode.pack(side="left", padx=(4, 12))
        self.l_mode.bind("<<ComboboxSelected>>", lambda _e: self.update_hardware_from_ui(push_pc=True))

        tk.Label(f_set, text="R-STICK:", bg=BG_BAR, fg=ACCENT_PURPLE, font=("Segoe UI", 8, "bold")).pack(side="left")
        self.r_mode = ttk.Combobox(f_set, values=STICK_MODES, width=8, state="readonly", style="Dark.TCombobox")
        self.r_mode.pack(side="left", padx=(4, 14))
        self.r_mode.bind("<<ComboboxSelected>>", lambda _e: self.update_hardware_from_ui(push_pc=True))

        self.gyro_var = tk.BooleanVar()
        tk.Checkbutton(
            f_set, text="Tilt Wheel (L/R)", variable=self.gyro_var,
            command=lambda: self.update_hardware_from_ui(push_pc=True),
            bg=BG_BAR, fg=TEXT_MAIN, selectcolor=BG_DEEP,
            activebackground=BG_BAR, activeforeground=TEXT_MAIN, font=("Segoe UI", 9, "bold")
        ).pack(side="left", padx=(0, 6))

        self.invert_var = tk.BooleanVar()
        tk.Checkbutton(
            f_set, text="Invert", variable=self.invert_var,
            command=lambda: self.update_hardware_from_ui(push_pc=True),
            bg=BG_BAR, fg=TEXT_SUB, selectcolor=BG_DEEP,
            activebackground=BG_BAR, activeforeground=TEXT_MAIN, font=("Segoe UI", 8, "bold")
        ).pack(side="left", padx=(0, 12))

        tk.Label(f_set, text="STEER SENS:", bg=BG_BAR, fg=ACCENT_AMBER, font=("Segoe UI", 8, "bold")).pack(side="left")
        self.steer_sens_var = tk.DoubleVar(value=1.0)
        tk.Scale(
            f_set, from_=0.5, to=2.5, resolution=0.1, orient="horizontal",
            variable=self.steer_sens_var, length=100, showvalue=True,
            bg=BG_BAR, fg=TEXT_MAIN, troughcolor=BG_INPUT,
            highlightthickness=0, bd=0, sliderrelief="flat",
            command=self.on_sens_change
        ).pack(side="left", padx=(4, 12))

        tk.Label(f_set, text="MOUSE SENS:", bg=BG_BAR, fg=ACCENT_CYAN, font=("Segoe UI", 8, "bold")).pack(side="left")
        self.sens_var = tk.DoubleVar(value=10.0)
        tk.Scale(
            f_set, from_=1, to=25, resolution=1, orient="horizontal",
            variable=self.sens_var, length=100, showvalue=True,
            bg=BG_BAR, fg=TEXT_MAIN, troughcolor=BG_INPUT,
            highlightthickness=0, bd=0, sliderrelief="flat",
            command=self.on_sens_change
        ).pack(side="left", padx=(4, 0))
        self.tab_frames["SETTINGS"] = f_set

        f_conn = tk.Frame(self.sub_container, bg=BG_BAR)
        self._btn(f_conn, "↻ REFRESH IP & QR", self.refresh_ip, bg=BG_INPUT, border=ACCENT_CYAN).pack(side="left", padx=(0, 8))
        self._btn(f_conn, "⛶ ENLARGE QR", self.open_qr_popup, bg=BG_INPUT, border=ACCENT_CYAN).pack(side="left", padx=(0, 8))
        self.connect_upd_btn = self._btn(
            f_conn, f"CHECK FOR UPDATES (v{updater.APP_VERSION})", self.on_update_click,
            bg="#16A34A", fg="white", border="#4ADE80"
        )
        self.connect_upd_btn.pack(side="left", padx=4)
        tk.Label(f_conn, text="Ports: UDP 55123 (Input) · TCP 55124/55127-55129 (Sync)", bg=BG_BAR, fg=TEXT_SUB, font=("Consolas", 8)).pack(side="right")
        self.tab_frames["CONNECT"] = f_conn

        self.switch_tab("PROFILES")

        # 4. Full-Width Edge-to-Edge OLED Controller Canvas
        canvas_wrap = tk.Frame(self.root, bg="#111827", padx=1, pady=1)
        canvas_wrap.pack(fill="both", expand=True, padx=10, pady=(0, 6))

        self.canvas = tk.Canvas(canvas_wrap, bg="#040812", highlightthickness=0, cursor="hand2")
        self.canvas.pack(fill="both", expand=True)
        self.canvas.bind("<Configure>", lambda _e: self.redraw_canvas())
        self.canvas.bind("<ButtonPress-1>", self.on_canvas_down)
        self.canvas.bind("<B1-Motion>", self.on_canvas_drag)
        self.canvas.bind("<ButtonRelease-1>", self.on_canvas_up)

        # 5. Collapsible 1-Line Status & Console Footer
        footer = tk.Frame(self.root, bg=BG_HEADER, highlightbackground=BORDER_SUBTLE, highlightthickness=1)
        footer.pack(fill="x", padx=10, pady=(0, 8))

        f_top = tk.Frame(footer, bg=BG_HEADER, padx=10, pady=5)
        f_top.pack(fill="x")
        self.last_log_var = tk.StringVar(value="Ready — click START RECEIVER and connect from your phone.")
        tk.Label(f_top, textvariable=self.last_log_var, bg=BG_HEADER, fg="#4ADE80", font=("Consolas", 8, "bold")).pack(side="left")
        self.log_toggle_btn = tk.Button(
            f_top, text="Logs ▸", command=self.toggle_logs,
            bg=BG_INPUT, fg=TEXT_SUB, relief="flat", bd=0, padx=8, pady=2,
            font=("Segoe UI", 8, "bold"), cursor="hand2"
        )
        self.log_toggle_btn.pack(side="right")

        self.log_text = tk.Text(
            footer, bg="#020408", fg="#4ADE80", font=("Consolas", 8),
            state="disabled", height=4, relief="flat", bd=0, padx=10, pady=4
        )

    def switch_tab(self, tab_id):
        self.active_tab = tab_id
        for tid, frame in self.tab_frames.items():
            frame.pack_forget()
        self.tab_frames[tab_id].pack(fill="x")

        for tid, (btn, accent) in self.tab_buttons.items():
            if tid == tab_id:
                btn.configure(bg=_blend_dark(accent, 0.35), fg="white", highlightbackground=accent)
            else:
                btn.configure(bg=BG_BAR, fg=TEXT_SUB, highlightbackground=BORDER_SUBTLE)

    def toggle_logs(self):
        self.logs_expanded = not self.logs_expanded
        if self.logs_expanded:
            self.log_text.pack(fill="x")
            self.log_toggle_btn.configure(text="Logs ▾")
        else:
            self.log_text.pack_forget()
            self.log_toggle_btn.configure(text="Logs ▸")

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

    def on_profile_selected(self, _event):
        fpath = self.profiles_map.get(self.profile_cb.get())
        if fpath:
            self.load_profile_file(fpath)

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

    def show_update_popup(self, ver, url):
        if getattr(self, "_notified_ver", None) == ver:
            return
        self._notified_ver = ver
        pop = tk.Toplevel(self.root)
        pop.title(f"AeroPad Update Ready (v{ver})")
        pop.geometry("430x210")
        pop.resizable(False, False)
        pop.configure(bg="#0A101E")
        pop.transient(self.root)
        pop.grab_set()

        tk.Label(pop, text=f"AeroPad Update Available (v{ver})", bg="#0A101E", fg="#38BDF8", font=("Segoe UI", 13, "bold")).pack(anchor="w", padx=20, pady=(18, 6))
        tk.Label(
            pop,
            text=f"Current version: v{updater.APP_VERSION}  ->  Latest: v{ver}\nClick Update Now to download, install, and relaunch automatically.",
            bg="#0A101E", fg="#CBD5E1", font=("Segoe UI", 9), justify="left"
        ).pack(anchor="w", padx=20, pady=(0, 16))

        bar = tk.Frame(pop, bg="#0A101E")
        bar.pack(fill="x", padx=20, pady=(6, 16))

        def do_update():
            pop.destroy()
            if self.proc and self.proc.poll() is None:
                self.stop_receiver()
            self.on_update_click()

        tk.Button(
            bar, text="Update Now", command=do_update,
            bg="#16A34A", fg="white", activebackground="#15803D", activeforeground="white",
            relief="flat", bd=0, padx=18, pady=7, font=("Segoe UI", 9, "bold"), cursor="hand2"
        ).pack(side="right")
        tk.Button(
            bar, text="Later", command=pop.destroy,
            bg="#111827", fg="#94A3B8", activebackground="#1E293B", activeforeground="white",
            relief="flat", bd=0, padx=14, pady=7, font=("Segoe UI", 9, "bold"), cursor="hand2"
        ).pack(side="right", padx=(0, 8))

    def _start_update_check(self, manual=False):
        def _run():
            res = updater.check_for_update()
            if res:
                ver, url = res
                self.pending_update = (ver, url)
                self.root.after(0, lambda v=ver, u=url: (self._show_update_button(v, u), self.show_update_popup(v, u)))
            else:
                self.pending_update = None
                self.root.after(0, lambda: self._show_latest_button(manual))
        threading.Thread(target=_run, daemon=True).start()

    def _show_latest_button(self, notify=False):
        self.update_btn.configure(
            text=f"LATEST v{updater.APP_VERSION}",
            bg=BG_PANEL, fg=TEXT_SUB, highlightbackground="#1E293B", state="normal"
        )
        self.connect_upd_btn.configure(
            text=f"CHECK FOR UPDATES (v{updater.APP_VERSION})",
            bg=BG_INPUT, fg=TEXT_MAIN, highlightbackground=ACCENT_CYAN, state="normal"
        )
        if notify:
            messagebox.showinfo("AeroPad Up to Date", f"You are running the latest version (v{updater.APP_VERSION}).", parent=self.root)

    def _show_update_button(self, ver, url):
        self.update_btn.configure(
            text=f"⬇ UPDATE TO v{ver}",
            bg="#16A34A", fg="white", highlightbackground="#4ADE80", state="normal"
        )
        self.connect_upd_btn.configure(
            text=f"⬇ INSTALL UPDATE v{ver}",
            bg="#16A34A", fg="white", highlightbackground="#4ADE80", state="normal"
        )
        self.log(f"Update available: AeroPad v{ver} — click UPDATE TO v{ver} in the top bar.")

    def on_update_click(self):
        if not self.pending_update:
            self.update_btn.configure(text="CHECKING...")
            self._start_update_check(manual=True)
            return
        ver, url = self.pending_update
        self.update_btn.configure(text="DOWNLOADING...", state="disabled")
        self.connect_upd_btn.configure(text="DOWNLOADING...", state="disabled")

        def _worker():
            updater.download_and_apply_update(
                url,
                on_progress=lambda pct: self.root.after(0, lambda p=pct: self.update_btn.configure(text=f"UPDATING {p}%")),
                on_error=lambda err: self.root.after(0, lambda: self._on_update_error(ver, err))
            )
        threading.Thread(target=_worker, daemon=True).start()

    def _on_update_error(self, ver, err):
        self.update_btn.configure(text=f"⬇ UPDATE TO v{ver}", state="normal")
        self.connect_upd_btn.configure(text=f"⬇ INSTALL UPDATE v{ver}", state="normal")
        messagebox.showerror("Update Failed", f"Could not install v{ver}:\n{err}", parent=self.root)

    def log(self, msg):
        clean = msg.rstrip()
        self.last_log_var.set(clean[:100])
        self.log_text.configure(state="normal")
        self.log_text.insert("end", clean + "\n")
        self.log_text.see("end")
        self.log_text.configure(state="disabled")

    def _make_crisp_qr(self, payload, target_px, border_modules):
        qr = qrcode.QRCode(
            version=None,
            error_correction=qrcode.constants.ERROR_CORRECT_M,
            box_size=1,
            border=border_modules,
        )
        qr.add_data(payload)
        qr.make(fit=True)
        raw = qr.make_image(fill_color="black", back_color="white")
        pil_img = raw.get_image() if hasattr(raw, "get_image") else raw
        pil_img = pil_img.convert("RGB")
        # Exact integer pixel scaling prevents blurry gray edges on every screen
        scale = max(1, target_px // max(1, pil_img.size[0]))
        out_size = pil_img.size[0] * scale
        nearest = getattr(Image, "Resampling", Image).NEAREST
        return pil_img.resize((out_size, out_size), nearest)

    def refresh_ip(self):
        ip = get_local_ip()
        self.current_ip = ip
        self.ip_var.set(ip)
        payload = f"aeropad://{ip}"

        thumb = self._make_crisp_qr(payload, target_px=72, border_modules=2)
        self.qr_photo = ImageTk.PhotoImage(thumb)
        self.qr_label.configure(image=self.qr_photo)

        if self.qr_popup and self.qr_popup.winfo_exists() and self.qr_popup_label:
            large = self._make_crisp_qr(payload, target_px=380, border_modules=4)
            self.qr_popup_photo = ImageTk.PhotoImage(large)
            self.qr_popup_label.configure(image=self.qr_popup_photo)
            if self.qr_popup_ip_var:
                self.qr_popup_ip_var.set(f"{ip}  ·  {payload}")

    def open_qr_popup(self, _event=None):
        if self.qr_popup and self.qr_popup.winfo_exists():
            self.refresh_ip()
            self.qr_popup.lift()
            self.qr_popup.focus_force()
            return

        ip = self.current_ip or get_local_ip()
        payload = f"aeropad://{ip}"

        win = tk.Toplevel(self.root)
        win.title("Scan QR — AeroPad Studio")
        win.configure(bg=BG_HEADER)
        win.resizable(False, False)
        win.transient(self.root)
        self.qr_popup = win

        outer = tk.Frame(
            win, bg=BG_HEADER, padx=22, pady=18,
            highlightbackground=ACCENT_CYAN, highlightthickness=1
        )
        outer.pack(fill="both", expand=True)

        tk.Label(
            outer, text="SCAN WITH AEROPAD MOBILE", bg=BG_HEADER, fg=ACCENT_CYAN,
            font=("Segoe UI", 11, "bold")
        ).pack(pady=(0, 10))

        card = tk.Frame(outer, bg="white", padx=16, pady=16)
        card.pack()

        large = self._make_crisp_qr(payload, target_px=380, border_modules=4)
        self.qr_popup_photo = ImageTk.PhotoImage(large)
        self.qr_popup_label = tk.Label(card, image=self.qr_popup_photo, bg="white", bd=0, cursor="hand2")
        self.qr_popup_label.pack()

        self.qr_popup_ip_var = tk.StringVar(value=f"{ip}  ·  {payload}")
        tk.Label(
            outer, textvariable=self.qr_popup_ip_var, bg=BG_HEADER, fg=TEXT_MAIN,
            font=("Consolas", 12, "bold")
        ).pack(pady=(12, 4))

        tk.Label(
            outer, text="Click QR or press Esc to close", bg=BG_HEADER, fg=TEXT_SUB,
            font=("Segoe UI", 9)
        ).pack(pady=(0, 12))

        btns = tk.Frame(outer, bg=BG_HEADER)
        btns.pack()
        self._btn(btns, "↻ REFRESH IP", self.refresh_ip, bg=BG_INPUT, border=ACCENT_CYAN, padx=14, pady=6).pack(side="left", padx=6)
        self._btn(btns, "CLOSE", win.destroy, bg="#1E293B", fg=TEXT_MAIN, border="#475569", padx=18, pady=6).pack(side="left", padx=6)

        def _close(_e=None):
            if win.winfo_exists():
                win.destroy()

        self.qr_popup_label.bind("<Button-1>", _close)
        win.bind("<Escape>", _close)
        win.protocol("WM_DELETE_WINDOW", _close)

        win.update_idletasks()
        pw, ph = win.winfo_reqwidth(), win.winfo_reqheight()
        rx, ry = self.root.winfo_rootx(), self.root.winfo_rooty()
        rw, rh = self.root.winfo_width(), self.root.winfo_height()
        x = max(20, rx + (rw - pw) // 2)
        y = max(20, ry + (rh - ph) // 2)
        win.geometry(f"{pw}x{ph}+{x}+{y}")
        win.focus_force()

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
        self.log(f"Synced from phone: {prof.get('name')}")

    def on_sens_change(self, _val):
        if self.sens_after_id:
            self.root.after_cancel(self.sens_after_id)
        self.sens_after_id = self.root.after(140, lambda: self.update_hardware_from_ui(push_pc=True))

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
        self.log(f"Created new profile: {clean_name}")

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
                self.root.after(0, self.log, f"Synced '{self.profile['name']}' to Phone & PC!")
            except Exception:
                self.root.after(0, self.log, f"Saved '{self.profile['name']}' (start receiver to apply live).")
        threading.Thread(target=_send, daemon=True).start()

    def sync_controls_to_ui(self):
        self.active_prof_badge.set(f"Active: {self.profile.get('name', '')}")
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
        c.create_oval(x1 + pad, y1 + pad, x1 + diam - pad, y1 + diam - pad, outline="#111827", width=3)
        c.create_arc(x1 + pad, y1 + pad, x1 + diam - pad, y1 + diam - pad, start=45, extent=90, style="arc", outline=ACCENT_AMBER if is_sel else ACCENT_CYAN, width=3.5)
        c.create_oval(cx - rim_r, cy - rim_r, cx + rim_r, cy + rim_r, outline="#111827", width=13)
        c.create_oval(cx - rim_r, cy - rim_r, cx + rim_r, cy + rim_r, outline=ACCENT_AMBER if is_sel else ACCENT_CYAN, width=2)
        c.create_arc(cx - rim_r, cy - rim_r, cx + rim_r, cy + rim_r, start=150, extent=60, style="arc", outline="#1E293B", width=16)
        c.create_arc(cx - rim_r, cy - rim_r, cx + rim_r, cy + rim_r, start=-30, extent=60, style="arc", outline="#1E293B", width=16)
        c.create_line(cx, cy - rim_r - 6, cx, cy - rim_r + 7, fill="#EF4444", width=6, capstyle="round")
        c.create_line(cx - rim_r + 7, cy, cx + rim_r - 7, cy, fill="#64748B", width=7, capstyle="round")
        c.create_line(cx, cy, cx, cy + rim_r - 7, fill="#64748B", width=7, capstyle="round")
        hub_r = max(16.0, diam * 0.18)
        c.create_oval(cx - hub_r, cy - hub_r, cx + hub_r, cy + hub_r, fill="#090D16", outline=ACCENT_AMBER, width=2)
        c.create_text(cx, cy - 3, text=f"{m.get('sensitivity', 1.0):.1f}x", fill="white", font=("Segoe UI", 8, "bold"))
        c.create_text(cx, cy + 8, text="L/R", fill=ACCENT_AMBER, font=("Segoe UI", 6, "bold"))

    def redraw_canvas(self):
        c = self.canvas
        c.delete("all")
        w = max(c.winfo_width(), 640)
        h = max(c.winfo_height(), 320)

        step = 48
        for gx in range(step, w, step):
            c.create_line(gx, 0, gx, h, fill="#0A1324")
        for gy in range(step, h, step):
            c.create_line(0, gy, w, gy, fill="#0A1324")

        c.create_text(w / 2, h / 2 - 12, text="AEROPAD", fill="#131D33", font=("Segoe UI", 28, "bold"))
        c.create_text(w / 2, h / 2 + 16, text=self.profile.get("name", "").upper(), fill="#1E293B", font=("Segoe UI", 9, "bold"))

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
            c.create_oval(x1, y1, x1 + diam, y1 + diam, fill="#080D18", outline=ACCENT_AMBER if is_sel else _blend_dark(accent, 0.55), width=2.5 if is_sel else 2.0)
            kr = diam * 0.30
            c.create_oval(cx - kr, cy - kr, cx + kr, cy + kr, fill="#111827", outline=accent, width=2.2)
            for ring in (1, 2):
                rr = kr * (ring / 3.0)
                dots = ring * 6
                for i in range(dots):
                    ang = 2 * math.pi * i / dots
                    dx, dy = math.cos(ang) * rr, math.sin(ang) * rr
                    c.create_oval(cx + dx - 1, cy + dy - 1, cx + dx + 1, cy + dy + 1, fill=accent, outline="")
            c.create_text(cx, y1 + diam - 11, text=f"{tag}:{st.get('mode', '').upper()}", fill=accent, font=("Segoe UI", 8, "bold"))

        for btn in self.profile.get("controls", []):
            x1, y1 = btn["x"] * w, btn["y"] * h
            bw, bh = btn["width"] * w, btn["height"] * h
            x2, y2 = x1 + bw, y1 + bh
            is_sel = self.selected == ("btn", btn["id"])
            sym_text, sym_color = _symbol_and_color(btn.get("id", ""), btn.get("label", ""), btn.get("color", 0xFF9CA3AF))
            fill_col = _blend_dark(sym_color, 0.26)
            outline = ACCENT_AMBER if is_sel else sym_color
            lw = 2.6 if is_sel else 1.7
            shape = btn.get("shape", "rect")

            if shape == "circle":
                c.create_oval(x1 - 2, y1 - 2, x2 + 2, y2 + 2, fill="", outline=_blend_dark(sym_color, 0.35), width=2)
                c.create_oval(x1, y1, x2, y2, fill=fill_col, outline=outline, width=lw)
            elif shape == "pill":
                draw_rounded_rect(c, x1 - 2, y1 - 2, x2 + 2, y2 + 2, r=min(bw, bh) / 2, fill="", outline=_blend_dark(sym_color, 0.35), width=2)
                draw_rounded_rect(c, x1, y1, x2, y2, r=min(bw, bh) / 2, fill=fill_col, outline=outline, width=lw)
            else:
                draw_rounded_rect(c, x1 - 2, y1 - 2, x2 + 2, y2 + 2, r=12, fill="", outline=_blend_dark(sym_color, 0.35), width=2)
                draw_rounded_rect(c, x1, y1, x2, y2, r=10, fill=fill_col, outline=outline, width=lw)

            cx, cy = (x1 + x2) / 2, (y1 + y2) / 2
            c.create_text(cx, cy - 7, text=sym_text, fill=sym_color, font=("Segoe UI", 12, "bold"))
            c.create_text(cx, cy + 11, text=short_combo_label(btn.get("key", ""))[:10], fill=ACCENT_AMBER if is_sel else "#E2E8F0", font=("Consolas", 8, "bold"))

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
            messagebox.showinfo("Select a Key", "Click any button on the canvas to bind keys and pick a color.", parent=self.root)
            return
        bid = self.selected[1]
        btn = next((b for b in self.profile.get("controls", []) if b["id"] == bid), None)
        if btn:
            self.open_key_capture_popup(btn)

    def delete_selected_key(self):
        if not self.selected or self.selected[0] != "btn":
            return
        bid = self.selected[1]
        self.profile["controls"] = [c for c in self.profile.get("controls", []) if c["id"] != bid]
        self.selected = None
        self.apply_to_phone_and_pc()
        self.redraw_canvas()

    def open_key_capture_popup(self, btn):
        pop = tk.Toplevel(self.root)
        pop.title(f"Bind Key — {btn.get('label', 'KEY')}")
        pop.geometry("500x460")
        pop.minsize(480, 440)
        pop.configure(bg=BG_PANEL)
        pop.transient(self.root)
        pop.grab_set()

        captured = [p for p in str(btn.get("key", "")).split("+") if p.strip()]
        append_mode = tk.BooleanVar(value=False)
        held_mods = set()
        chosen_color = [int(btn.get("color", 0xFF38BDF8))]

        actions = tk.Frame(pop, bg=BG_HEADER, padx=16, pady=12, highlightbackground=BORDER_SUBTLE, highlightthickness=1)
        actions.pack(side="bottom", fill="x")

        body = tk.Frame(pop, bg=BG_PANEL)
        body.pack(side="top", fill="both", expand=True)

        tk.Label(body, text="PRESS ANY KEY OR COMBO ON YOUR KEYBOARD", bg=BG_PANEL, fg=ACCENT_CYAN, font=("Segoe UI", 9, "bold")).pack(pady=(12, 6))

        capture_box = tk.Frame(body, bg="#040812", highlightbackground=ACCENT_CYAN, highlightthickness=2, padx=14, pady=14)
        capture_box.pack(fill="x", padx=20)
        combo_var = tk.StringVar(value=" + ".join(short_combo_label(k) for k in captured) or "Waiting for keypress...")
        raw_var = tk.StringVar(value="+".join(captured))
        tk.Label(capture_box, textvariable=combo_var, bg="#040812", fg="white", font=("Segoe UI", 16, "bold")).pack()
        tk.Label(capture_box, textvariable=raw_var, bg="#040812", fg=TEXT_SUB, font=("Consolas", 8)).pack(pady=(3, 0))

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
            self._btn(m_row, label_txt, lambda mc=mcode: add_code(mc), bg="#1E1B4B", border=ACCENT_INDIGO, padx=10, pady=4).pack(side="left", padx=(0, 6))
        self._btn(m_row, "Clear", lambda: (captured.clear(), held_mods.clear(), refresh_display()), bg=BG_INPUT, padx=10, pady=4).pack(side="right")

        meta = tk.Frame(body, bg=BG_BAR, padx=12, pady=10, highlightbackground=BORDER_SUBTLE, highlightthickness=1)
        meta.pack(fill="x", padx=20, pady=(0, 10))
        tk.Label(meta, text="Label:", bg=BG_BAR, fg=TEXT_SUB, font=("Segoe UI", 8, "bold")).pack(side="left")
        lbl_e = tk.Entry(meta, width=10, bg=BG_INPUT, fg="white", insertbackground=ACCENT_CYAN, relief="flat", font=("Segoe UI", 9, "bold"))
        lbl_e.insert(0, btn.get("label", ""))
        lbl_e.pack(side="left", padx=(6, 14), ipady=3)

        tk.Label(meta, text="Shape:", bg=BG_BAR, fg=TEXT_SUB, font=("Segoe UI", 8, "bold")).pack(side="left")
        shp_cb = ttk.Combobox(meta, values=SHAPES, width=8, state="readonly", style="Dark.TCombobox")
        shp_cb.set(btn.get("shape", "rect"))
        shp_cb.pack(side="left", padx=(6, 0))

        sw_card = tk.Frame(body, bg=BG_BAR, padx=12, pady=8, highlightbackground=BORDER_SUBTLE, highlightthickness=1)
        sw_card.pack(fill="x", padx=20)
        tk.Label(sw_card, text="Button Color:", bg=BG_BAR, fg=TEXT_SUB, font=("Segoe UI", 8, "bold")).pack(side="left", padx=(0, 8))
        sw_btns = []

        def select_swatch(val_int):
            chosen_color[0] = val_int
            for b_ref, c_int in sw_btns:
                b_ref.configure(highlightthickness=2 if c_int == val_int else 0)

        for _name, c_int, c_hex in COLOR_SWATCHES:
            sb = tk.Button(
                sw_card, bg=c_hex, activebackground=c_hex, width=2, height=1,
                relief="flat", bd=0, highlightbackground="white",
                highlightthickness=2 if chosen_color[0] == c_int else 0,
                cursor="hand2", command=lambda ci=c_int: select_swatch(ci)
            )
            sb.pack(side="left", padx=3)
            sw_btns.append((sb, c_int))

        def _dispatch_key(ev):
            return None if ev.widget is lbl_e else on_key_press(ev)

        def _dispatch_release(ev):
            return None if ev.widget is lbl_e else on_key_release(ev)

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
            btn["color"] = chosen_color[0]
            self.apply_to_phone_and_pc()
            self.redraw_canvas()
            pop.destroy()

        self._btn(actions, "DELETE KEY", do_delete, bg="#991B1B", border=ACCENT_RED, padx=12, pady=6).pack(side="left")
        self._btn(actions, "SAVE & SYNC", do_save, bg="#16A34A", fg="white", border="#4ADE80", padx=20, pady=6).pack(side="right")
        self._btn(actions, "Cancel", pop.destroy, bg=BG_INPUT, padx=12, pady=6).pack(side="right", padx=(0, 8))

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
        self.status_lbl.configure(fg=TEXT_SUB)

    def on_close(self):
        self.server_running = False
        if self.proc and self.proc.poll() is None:
            self.stop_receiver()
        self.root.destroy()







# === VPIQ PREMIUM OLED STUDIO THEME ENGINE ===
_VPIQ_THEMES = {
    "Obsidian Neon": {
        "bg": "#070B14", "card": "#111827", "input": "#0B1120", "hover": "#1E293B",
        "border": "#1E293B", "accent": "#38BDF8", "accent_deep": "#0284C7",
        "highlight": "#22C55E", "text": "#F8FAFC", "muted": "#94A3B8", "badge_bg": "#0C4A6E",
    },
    "Crimson ROG": {
        "bg": "#0A0608", "card": "#160D11", "input": "#11090C", "hover": "#2A151D",
        "border": "#3B1823", "accent": "#FF2A5F", "accent_deep": "#BE123C",
        "highlight": "#F97316", "text": "#FFF1F2", "muted": "#FDA4AF", "badge_bg": "#4C0519",
    },
    "Cyberpunk Synth": {
        "bg": "#090614", "card": "#151029", "input": "#0E0A1D", "hover": "#251C47",
        "border": "#31235E", "accent": "#D946EF", "accent_deep": "#A21CAF",
        "highlight": "#06B6D4", "text": "#FAF5FF", "muted": "#C4B5FD", "badge_bg": "#4A044E",
    },
    "Stealth Carbon": {
        "bg": "#0D0F12", "card": "#171A20", "input": "#111318", "hover": "#232832",
        "border": "#2A303C", "accent": "#E2E8F0", "accent_deep": "#475569",
        "highlight": "#10B981", "text": "#F8FAFC", "muted": "#94A3B8", "badge_bg": "#1E293B",
    },
    "Emerald Matrix": {
        "bg": "#050D0A", "card": "#0C1A14", "input": "#07120E", "hover": "#142E23",
        "border": "#1B3B2D", "accent": "#10B981", "accent_deep": "#047857",
        "highlight": "#A3E635", "text": "#ECFDF5", "muted": "#6EE7B7", "badge_bg": "#064E3B",
    },
    "Solar Gold Luxury": {
        "bg": "#0B0A08", "card": "#181510", "input": "#12100C", "hover": "#2B241A",
        "border": "#3D3222", "accent": "#F59E0B", "accent_deep": "#B45309",
        "highlight": "#FDE047", "text": "#FFFBEB", "muted": "#FCD34D", "badge_bg": "#451A03",
    },
    "Arctic Frost": {
        "bg": "#0B1221", "card": "#131E33", "input": "#0E172A", "hover": "#1E2F4D",
        "border": "#253A5E", "accent": "#60A5FA", "accent_deep": "#2563EB",
        "highlight": "#A78BFA", "text": "#F0F9FF", "muted": "#93C5FD", "badge_bg": "#1E3A8A",
    },
}

_VPIQ_THEME_CFG = os.path.expanduser("~/.aeropad_vpiq_theme.json")

def _load_saved_vpiq_theme():
    try:
        if os.path.exists(_VPIQ_THEME_CFG):
            with open(_VPIQ_THEME_CFG, "r", encoding="utf-8") as f:
                name = json.load(f).get("theme", "Obsidian Neon")
                if name in _VPIQ_THEMES:
                    return name
    except Exception:
        pass
    return "Obsidian Neon"

def _save_vpiq_theme(name):
    try:
        with open(_VPIQ_THEME_CFG, "w", encoding="utf-8") as f:
            json.dump({"theme": name}, f)
    except Exception:
        pass

def _apply_vpiq_premium_ui(root):
    ui_font = "Segoe UI" if platform.system() == "Windows" else "Ubuntu"
    state = {"name": _load_saved_vpiq_theme(), "hdr": None, "hdr_widgets": {}}
    neutral_bgs = {
        "#070b14", "#0b1120", "#111827", "#172033", "#1e293b", "#253450", "#334155",
        "#0f172a", "#1f2937", "#27272a", "#0a0608", "#160d11", "#090614", "#151029",
        "#0d0f12", "#171a20", "#050d0a", "#0c1a14", "#0b0a08", "#181510", "#0b1221",
        "#131e33", "systembuttonface", "#d9d9d9", "gray",
    }

    def _apply_palette(theme_name, force=False):
        t = _VPIQ_THEMES.get(theme_name, _VPIQ_THEMES["Obsidian Neon"])
        state["name"] = theme_name
        _save_vpiq_theme(theme_name)

        BG_MAIN   = t["bg"]
        BG_CARD   = t["card"]
        BG_INPUT  = t["input"]
        BG_HOVER  = t["hover"]
        BORDER    = t["border"]
        ACCENT    = t["accent"]
        ACCENT_DP = t["accent_deep"]
        TEXT_PRI  = t["text"]
        TEXT_MUT  = t["muted"]
        BADGE_BG  = t["badge_bg"]

        try:
            root.configure(bg=BG_MAIN)
            root.title(f"AeroPad Studio  •  VPIQ ({theme_name})")
        except Exception:
            pass

        # Update top VPIQ header bar if already created
        if state["hdr"] is not None:
            try:
                state["hdr"].configure(bg=BG_INPUT, highlightbackground=ACCENT)
                state["hdr_widgets"]["title"].configure(bg=BG_INPUT, fg=TEXT_PRI)
                state["hdr_widgets"]["badge"].configure(bg=BADGE_BG, fg=ACCENT)
                state["hdr_widgets"]["lbl"].configure(bg=BG_INPUT, fg=TEXT_MUT)
            except Exception:
                pass

        # 1. Configure ttk widgets
        try:
            style = ttk.Style(root)
            if "clam" in style.theme_names():
                style.theme_use("clam")

            style.configure(".", background=BG_MAIN, foreground=TEXT_PRI, font=(ui_font, 10))
            style.configure("TFrame", background=BG_MAIN)
            style.configure("TLabel", background=BG_MAIN, foreground=TEXT_PRI, font=(ui_font, 10))
            style.configure("TLabelframe", background=BG_CARD, bordercolor=BORDER, relief="solid", borderwidth=1)
            style.configure("TLabelframe.Label", background=BG_CARD, foreground=ACCENT, font=(ui_font, 10, "bold"))

            style.configure(
                "TCheckbutton",
                background=BG_CARD,
                foreground=TEXT_PRI,
                font=(ui_font, 10, "bold"),
                indicatormargin=5,
                padding=(6, 4),
            )
            style.map(
                "TCheckbutton",
                background=[("active", BG_HOVER)],
                foreground=[("active", "#FFFFFF")],
                indicatorcolor=[("selected", ACCENT), ("!selected", BG_HOVER)],
            )
            style.configure(
                "TRadiobutton",
                background=BG_CARD,
                foreground=TEXT_PRI,
                font=(ui_font, 10, "bold"),
                indicatormargin=5,
                padding=(6, 4),
            )
            style.map(
                "TRadiobutton",
                background=[("active", BG_HOVER)],
                indicatorcolor=[("selected", ACCENT), ("!selected", BG_HOVER)],
            )
            style.configure("TNotebook", background=BG_MAIN, borderwidth=0, tabmargins=[4, 6, 4, 0])
            style.configure(
                "TNotebook.Tab",
                background=BG_CARD,
                foreground=TEXT_MUT,
                padding=(14, 7),
                font=(ui_font, 10, "bold"),
                borderwidth=0,
            )
            style.map(
                "TNotebook.Tab",
                background=[("selected", BG_HOVER), ("active", BG_CARD)],
                foreground=[("selected", ACCENT), ("active", TEXT_PRI)],
            )
            style.configure("TButton", background=BG_HOVER, foreground=TEXT_PRI, font=(ui_font, 10, "bold"), padding=(12, 6), borderwidth=0)
            style.map("TButton", background=[("active", ACCENT_DP)], foreground=[("active", "#FFFFFF")])
            style.configure("TCombobox", fieldbackground=BG_INPUT, background=BG_HOVER, foreground=TEXT_PRI, arrowcolor=ACCENT, bordercolor=BORDER)
            style.map("TCombobox", fieldbackground=[("readonly", BG_INPUT)], foreground=[("readonly", TEXT_PRI)])
            style.configure("TEntry", fieldbackground=BG_INPUT, foreground=TEXT_PRI, insertcolor=ACCENT, bordercolor=BORDER)
            style.configure("Vertical.TScrollbar", background=BG_HOVER, troughcolor=BG_MAIN, bordercolor=BG_MAIN, arrowcolor=TEXT_MUT)
            style.configure("Horizontal.TScrollbar", background=BG_HOVER, troughcolor=BG_MAIN, bordercolor=BG_MAIN, arrowcolor=TEXT_MUT)
        except Exception:
            pass

        # 2. Recursively style classic tk widgets
        def _style_tree(widget):
            if widget == state["hdr"]:
                return
            cls = widget.winfo_class()
            try:
                if cls in ("Checkbutton", "Radiobutton"):
                    parent_bg = BG_CARD
                    try:
                        parent_bg = widget.master.cget("bg")
                    except Exception:
                        pass
                    widget.configure(
                        bg=parent_bg,
                        fg=TEXT_PRI,
                        activebackground=BG_HOVER,
                        activeforeground="#FFFFFF",
                        selectcolor=ACCENT_DP,
                        font=(ui_font, 10, "bold"),
                        cursor="hand2",
                        highlightthickness=0,
                        bd=0,
                        padx=8,
                        pady=4,
                    )
                elif cls == "Button":
                    cur_bg = str(widget.cget("bg")).lower()
                    widget.configure(
                        relief="flat",
                        bd=0,
                        cursor="hand2",
                        activeforeground="#FFFFFF",
                        highlightthickness=1,
                        highlightbackground=BORDER,
                        padx=12,
                        pady=6,
                    )
                    if cur_bg in neutral_bgs or getattr(widget, "_vpiq_neutral", False):
                        widget._vpiq_neutral = True
                        widget.configure(bg=BG_CARD, fg=TEXT_PRI, activebackground=ACCENT_DP)
                        if not getattr(widget, "_vpiq_hover_bound", False):
                            widget._vpiq_hover_bound = True
                            def _on_enter(_e, w=widget):
                                try:
                                    t_now = _VPIQ_THEMES[state["name"]]
                                    w.configure(bg=t_now["hover"], highlightbackground=t_now["accent"])
                                except Exception:
                                    pass
                            def _on_leave(_e, w=widget):
                                try:
                                    t_now = _VPIQ_THEMES[state["name"]]
                                    w.configure(bg=t_now["card"], highlightbackground=t_now["border"])
                                except Exception:
                                    pass
                            widget.bind("<Enter>", _on_enter, add="+")
                            widget.bind("<Leave>", _on_leave, add="+")
                elif cls == "Labelframe":
                    widget.configure(
                        bg=BG_CARD,
                        fg=ACCENT,
                        font=(ui_font, 10, "bold"),
                        relief="flat",
                        bd=0,
                        highlightthickness=1,
                        highlightbackground=BORDER,
                        padx=10,
                        pady=8,
                    )
                elif cls == "Frame":
                    cur_bg = str(widget.cget("bg")).lower()
                    if cur_bg in neutral_bgs or getattr(widget, "_vpiq_frame", False):
                        widget._vpiq_frame = True
                        widget.configure(bg=BG_MAIN if widget.master == root else BG_CARD)
                elif cls == "Canvas":
                    widget.configure(bg=BG_MAIN, highlightbackground=BORDER, highlightthickness=1)
                elif cls in ("Entry", "Spinbox"):
                    widget.configure(
                        bg=BG_INPUT,
                        fg=TEXT_PRI,
                        insertbackground=ACCENT,
                        relief="flat",
                        bd=4,
                        highlightthickness=1,
                        highlightbackground=BORDER,
                        highlightcolor=ACCENT,
                        font=(ui_font, 10),
                    )
                elif cls in ("Text", "Listbox"):
                    widget.configure(
                        bg=BG_INPUT,
                        fg=TEXT_PRI,
                        selectbackground=ACCENT_DP,
                        selectforeground="#FFFFFF",
                        relief="flat",
                        bd=6,
                        highlightthickness=1,
                        highlightbackground=BORDER,
                        highlightcolor=ACCENT,
                    )
                elif cls == "Scale":
                    widget.configure(
                        bg=BG_CARD,
                        fg=TEXT_PRI,
                        troughcolor=BG_HOVER,
                        activebackground=ACCENT,
                        highlightthickness=0,
                        bd=0,
                        sliderrelief="flat",
                        cursor="hand2",
                    )
                elif cls == "Toplevel":
                    widget.configure(bg=BG_MAIN)
            except Exception:
                pass

            for child in widget.winfo_children():
                _style_tree(child)

        _style_tree(root)

    # Build top VPIQ Header Bar with live 7-Theme Switcher
    try:
        kids = root.winfo_children()
        if kids and kids[0].winfo_manager() == "pack":
            t0 = _VPIQ_THEMES[state["name"]]
            hdr = tk.Frame(root, bg=t0["input"], height=46, highlightthickness=1, highlightbackground=t0["accent"])
            hdr.pack(side="top", fill="x", padx=12, pady=(10, 6), before=kids[0])
            state["hdr"] = hdr

            lbl_title = tk.Label(hdr, text="  ⚡ AEROPAD STUDIO", bg=t0["input"], fg=t0["text"], font=(ui_font, 12, "bold"))
            lbl_title.pack(side="left", pady=8)

            lbl_badge = tk.Label(hdr, text="VPIQ EDITION", bg=t0["badge_bg"], fg=t0["accent"], font=(ui_font, 8, "bold"), padx=8, pady=3)
            lbl_badge.pack(side="left", padx=8)

            theme_var = tk.StringVar(value=state["name"])
            theme_box = ttk.Combobox(
                hdr,
                textvariable=theme_var,
                values=list(_VPIQ_THEMES.keys()),
                state="readonly",
                width=18,
            )
            theme_box.pack(side="right", padx=(6, 12), pady=8)
            theme_box.bind("<<ComboboxSelected>>", lambda _e: _apply_palette(theme_var.get(), force=True))

            lbl_theme = tk.Label(hdr, text="THEME:", bg=t0["input"], fg=t0["muted"], font=(ui_font, 8, "bold"))
            lbl_theme.pack(side="right", padx=(8, 0))

            state["hdr_widgets"] = {"title": lbl_title, "badge": lbl_badge, "lbl": lbl_theme}
    except Exception:
        pass

    _apply_palette(state["name"], force=True)

    # Auto-style any popups opened later
    def _watch_popups():
        try:
            for w in root.winfo_children():
                if w.winfo_class() == "Toplevel" and not getattr(w, "_vpiq_styled", False):
                    w._vpiq_styled = True
                    _apply_palette(state["name"])
            root.after(800, _watch_popups)
        except Exception:
            pass
    root.after(800, _watch_popups)
# === END VPIQ PREMIUM OLED STUDIO THEME ENGINE ===

# === VPIQ AUTO-HOOK ===
try:
    if not getattr(tk.Tk, "_vpiq_hooked", False):
        tk.Tk._vpiq_hooked = True
        _orig_tk_mainloop = tk.Tk.mainloop
        def _vpiq_hooked_mainloop(self, n=0):
            try:
                _apply_vpiq_premium_ui(self)
                print("[VPIQ] Premium OLED Theme Engine active!")
            except Exception as _e:
                print("[VPIQ THEME ERROR]", _e)
            return _orig_tk_mainloop(self, n)
        tk.Tk.mainloop = _vpiq_hooked_mainloop
except Exception as _he:
    print("[VPIQ HOOK ERROR]", _he)
# === END VPIQ AUTO-HOOK ===

# === VPIQ NEON CANVAS RENDERER ===
def _vpiq_blend_hex(fg_hex, bg_hex, alpha):
    try:
        fg = fg_hex.lstrip("#")
        bg = bg_hex.lstrip("#")
        if len(fg) != 6 or len(bg) != 6:
            return fg_hex
        fr, fg_c, fb = int(fg[0:2], 16), int(fg[2:4], 16), int(fg[4:6], 16)
        br, bg_c, bb = int(bg[0:2], 16), int(bg[2:4], 16), int(bg[4:6], 16)
        r = int(fr * alpha + br * (1.0 - alpha))
        g = int(fg_c * alpha + bg_c * (1.0 - alpha))
        b = int(fb * alpha + bb * (1.0 - alpha))
        return f"#{r:02x}{g:02x}{b:02x}"
    except Exception:
        return fg_hex

def _vpiq_install_neon_canvas():
    if getattr(tk.Canvas, "_vpiq_neon_patched", False):
        return
    tk.Canvas._vpiq_neon_patched = True

    _orig_oval   = tk.Canvas.create_oval
    _orig_rect   = tk.Canvas.create_rectangle
    _orig_text   = tk.Canvas.create_text
    _orig_delete = tk.Canvas.delete

    def _unpack_bbox(args):
        if len(args) == 1 and isinstance(args[0], (tuple, list)) and len(args[0]) == 4:
            return tuple(float(v) for v in args[0])
        if len(args) >= 4:
            return float(args[0]), float(args[1]), float(args[2]), float(args[3])
        return None

    def _neon_delete(self, *args):
        if "all" in args:
            self._vpiq_text_pts = []
        return _orig_delete(self, *args)

    def _neon_oval(self, *args, **kw):
        bbox = _unpack_bbox(args)
        outline = str(kw.get("outline", ""))
        if bbox and outline.startswith("#") and len(outline) == 7:
            x1, y1, x2, y2 = bbox
            w, h = abs(x2 - x1), abs(y2 - y1)
            if 24 <= w <= 520 and 24 <= h <= 520:
                bg = str(self.cget("bg"))
                if not (bg.startswith("#") and len(bg) == 7):
                    bg = "#070b14"
                tags = kw.get("tags", ())
                # Outer layered neon glow rings
                for pad, alpha, lw in ((7, 0.16, 4), (4, 0.32, 3), (2, 0.55, 2)):
                    _orig_oval(
                        self, x1 - pad, y1 - pad, x2 + pad, y2 + pad,
                        fill="", outline=_vpiq_blend_hex(outline, bg, alpha),
                        width=lw, tags=tags,
                    )
                # Deep frosted core + bright neon rim
                if kw.get("fill"):
                    kw["fill"] = _vpiq_blend_hex(outline, bg, 0.18)
                kw["width"] = max(2, int(kw.get("width", 2)))
                main_id = _orig_oval(self, x1, y1, x2, y2, **kw)
                # Subtle inner specular ring
                if w >= 42 and h >= 42:
                    _orig_oval(
                        self, x1 + 4, y1 + 4, x2 - 4, y2 - 4,
                        fill="", outline=_vpiq_blend_hex("#ffffff", outline, 0.28),
                        width=1, tags=tags,
                    )
                return main_id
        return _orig_oval(self, *args, **kw)

    def _neon_rect(self, *args, **kw):
        bbox = _unpack_bbox(args)
        outline = str(kw.get("outline", ""))
        if bbox and outline.startswith("#") and len(outline) == 7:
            x1, y1, x2, y2 = bbox
            w, h = abs(x2 - x1), abs(y2 - y1)
            if 24 <= w <= 520 and 24 <= h <= 360:
                bg = str(self.cget("bg"))
                if not (bg.startswith("#") and len(bg) == 7):
                    bg = "#070b14"
                tags = kw.get("tags", ())
                # Outer layered neon glow border
                for pad, alpha, lw in ((6, 0.15, 4), (3, 0.34, 3), (1, 0.58, 2)):
                    _orig_rect(
                        self, x1 - pad, y1 - pad, x2 + pad, y2 + pad,
                        fill="", outline=_vpiq_blend_hex(outline, bg, alpha),
                        width=lw, tags=tags,
                    )
                if kw.get("fill"):
                    kw["fill"] = _vpiq_blend_hex(outline, bg, 0.18)
                kw["width"] = max(2, int(kw.get("width", 2)))
                main_id = _orig_rect(self, x1, y1, x2, y2, **kw)
                # Inner glass rim
                if w >= 36 and h >= 28:
                    _orig_rect(
                        self, x1 + 3, y1 + 3, x2 - 3, y2 - 3,
                        fill="", outline=_vpiq_blend_hex("#ffffff", outline, 0.25),
                        width=1, tags=tags,
                    )
                return main_id
        return _orig_rect(self, *args, **kw)

    def _neon_text(self, *args, **kw):
        pts = getattr(self, "_vpiq_text_pts", None)
        if pts is None:
            pts = []
            self._vpiq_text_pts = pts

        if len(args) == 1 and isinstance(args[0], (tuple, list)) and len(args[0]) == 2:
            x, y = float(args[0][0]), float(args[0][1])
        elif len(args) >= 2:
            x, y = float(args[0]), float(args[1])
        else:
            return _orig_text(self, *args, **kw)

        # Detect overlapping dual labels on the same button and split vertically
        for idx, (px, py, pid) in enumerate(pts):
            if abs(x - px) < 10 and abs(y - py) < 10:
                try:
                    self.move(pid, 0, -10)
                    pts[idx] = (px, py - 10, pid)
                except Exception:
                    pass
                y = y + 11
                if "fill" not in kw or str(kw.get("fill", "")).lower() in ("#ffffff", "white"):
                    kw["fill"] = "#F8FAFC"
                break

        tid = _orig_text(self, x, y, **kw)
        pts.append((x, y, tid))
        return tid

    tk.Canvas.delete = _neon_delete
    tk.Canvas.create_oval = _neon_oval
    tk.Canvas.create_rectangle = _neon_rect
    tk.Canvas.create_text = _neon_text

_vpiq_install_neon_canvas()
# === END VPIQ NEON CANVAS RENDERER ===



if __name__ == "__main__":
    enable_windows_dpi_awareness()
    root = tk.Tk()
    app = AeroPadDesktopApp(root)

    # VPIQ Branded OLED Contact Footer
    _vpiq_bar = tk.Frame(root, bg="#0B1120", height=28)
    _vpiq_bar.pack(side="bottom", fill="x", padx=12, pady=(0, 6))
    tk.Label(
        _vpiq_bar,
        text="AeroPad Studio  •  Powered by VPIQ",
        bg="#0B1120",
        fg="#64748B",
        font=("Segoe UI", 9, "bold"),
    ).pack(side="left")
    _vpiq_link = tk.Label(
        _vpiq_bar,
        text="Contact & Downloads: vpiq-official.vercel.app ↗",
        bg="#0B1120",
        fg="#38BDF8",
        cursor="hand2",
        font=("Segoe UI", 9, "underline"),
    )
    _vpiq_link.pack(side="right")
    _vpiq_link.bind("<Button-1>", lambda _e: webbrowser.open("https://vpiq-official.vercel.app"))

    try:
        import campus_glass_ui
        campus_glass_ui.install(root)
    except Exception as _cg_err:
        print(f"[CampusGlass] Skipped: {_cg_err}")
    root.mainloop()
