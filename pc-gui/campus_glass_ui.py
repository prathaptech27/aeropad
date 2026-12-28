import json
import os
import tkinter as tk
from tkinter import ttk

THEME_FILE = os.path.join(os.path.expanduser("~"), ".aeropad_ui_theme.json")

THEMES = {
    "dark": {
        "name": "Dark Glass",
        "bg_root": "#0B1120",
        "bg_card": "#131C31",
        "bg_elevated": "#1B2742",
        "bg_canvas": "#0D1528",
        "border": "#2E4066",
        "border_glow": "#6366F1",
        "text_main": "#F8FAFC",
        "text_sub": "#94A3B8",
        "indigo": "#4F46E5",
        "indigo_hover": "#6366F1",
        "indigo_border": "#818CF8",
        "indigo_fg": "#FFFFFF",
        "emerald_bg": "#063B2D",
        "emerald_hover": "#0A523F",
        "emerald_fg": "#34D399",
        "emerald_border": "#10B981",
        "amber_bg": "#3A2509",
        "amber_hover": "#52350E",
        "amber_fg": "#FBBF24",
        "amber_border": "#F59E0B",
        "rose_bg": "#3D131D",
        "rose_hover": "#571B2A",
        "rose_fg": "#FCA5A5",
        "rose_border": "#EF4444",
        "btn_bg": "#1A2540",
        "btn_hover": "#253459",
        "btn_fg": "#E2E8F0",
        "btn_border": "#33476E",
    },
    "light": {
        "name": "Light Glass",
        "bg_root": "#EEF2FF",
        "bg_card": "#FFFFFF",
        "bg_elevated": "#F1F5F9",
        "bg_canvas": "#F8FAFC",
        "border": "#CBD5E1",
        "border_glow": "#4F46E5",
        "text_main": "#0F172A",
        "text_sub": "#475569",
        "indigo": "#4F46E5",
        "indigo_hover": "#4338CA",
        "indigo_border": "#6366F1",
        "indigo_fg": "#FFFFFF",
        "emerald_bg": "#D1FAE5",
        "emerald_hover": "#A7F3D0",
        "emerald_fg": "#065F46",
        "emerald_border": "#10B981",
        "amber_bg": "#FEF3C7",
        "amber_hover": "#FDE68A",
        "amber_fg": "#92400E",
        "amber_border": "#F59E0B",
        "rose_bg": "#FEE2E2",
        "rose_hover": "#FECACA",
        "rose_fg": "#991B1B",
        "rose_border": "#EF4444",
        "btn_bg": "#F8FAFC",
        "btn_hover": "#E2E8F0",
        "btn_fg": "#0F172A",
        "btn_border": "#CBD5E1",
    },
}

ACTIVE_ACCENT_HEXES = {
    "#4f46e5", "#6366f1", "#818cf8", "#38bdf8",
    "#0ea5e9", "#0284c7", "#2563eb", "#1d4ed8",
}

_STATE = {
    "mode": "dark",
    "bar": None,
    "debounce_id": None,
}


def _load_mode():
    try:
        if os.path.exists(THEME_FILE):
            with open(THEME_FILE, "r", encoding="utf-8") as f:
                data = json.load(f)
            if data.get("mode") in THEMES:
                _STATE["mode"] = data["mode"]
    except Exception:
        pass


def _save_mode():
    try:
        data = {}
        if os.path.exists(THEME_FILE):
            with open(THEME_FILE, "r", encoding="utf-8") as f:
                loaded = json.load(f)
            if isinstance(loaded, dict):
                data = loaded
        data["mode"] = _STATE["mode"]
        with open(THEME_FILE, "w", encoding="utf-8") as f:
            json.dump(data, f, indent=2)
    except Exception:
        pass


def _safe_cget(widget, opt):
    try:
        return str(widget.cget(opt))
    except Exception:
        return ""


def _safe_cfg(widget, **kwargs):
    for k, v in kwargs.items():
        try:
            widget.configure(**{k: v})
        except Exception:
            pass


def _is_white_qr_widget(widget):
    bg = _safe_cget(widget, "bg").lower()
    if bg in ("white", "#ffffff", "#fff"):
        if widget.winfo_class() == "Label" and _safe_cget(widget, "image"):
            return True
        if widget.winfo_class() == "Frame":
            for ch in widget.winfo_children():
                if ch.winfo_class() == "Label" and _safe_cget(ch, "image"):
                    return True
    return False


def _classify_button(widget, text):
    t = text.upper()
    cur_bg = _safe_cget(widget, "bg").lower()

    if any(k in t for k in ("STOP", "DELETE", "REMOVE", "CLEAR", "DISCONNECT")):
        return "rose"
    if any(k in t for k in ("START RECEIVER", "SAVE", "PUSH TO PHONE", "CREATE", "APPLY", "NEW PROFILE", "ADD ", "BIND", "CAPTURE", "PRESS KEY")):
        return "indigo"
    if any(k in t for k in ("UPDATE", "CONNECTED", "ONLINE", "LIVE", "RUNNING")):
        return "emerald"
    if any(k in t for k in ("QR", "REFRESH", "CALIBRATE", "RECENTER", "RESET", "PRESET", "ENLARGE")):
        return "amber"
    if cur_bg in ACTIVE_ACCENT_HEXES:
        return "indigo"
    return "neutral"


def _bind_hover(btn, base_bg, hover_bg, base_fg, hover_fg):
    btn._cg_colors = (base_bg, hover_bg, base_fg, hover_fg)
    if getattr(btn, "_cg_hover_bound", False):
        return

    def _on_enter(_e):
        if btn.winfo_exists():
            _, hbg, _, hfg = getattr(btn, "_cg_colors", (base_bg, hover_bg, base_fg, hover_fg))
            _safe_cfg(btn, bg=hbg, fg=hfg)

    def _on_leave(_e):
        if btn.winfo_exists():
            bbg, _, bfg, _ = getattr(btn, "_cg_colors", (base_bg, hover_bg, base_fg, hover_fg))
            _safe_cfg(btn, bg=bbg, fg=bfg)

    btn.bind("<Enter>", _on_enter, add="+")
    btn.bind("<Leave>", _on_leave, add="+")
    btn._cg_hover_bound = True


def _apply_ttk_theme(root, pal):
    try:
        style = ttk.Style(root)
        if "clam" in style.theme_names():
            style.theme_use("clam")
        style.configure(
            "TCombobox",
            fieldbackground=pal["bg_elevated"],
            background=pal["bg_card"],
            foreground=pal["text_main"],
            bordercolor=pal["border"],
            arrowcolor=pal["indigo_border"],
        )
        style.map(
            "TCombobox",
            fieldbackground=[("readonly", pal["bg_elevated"])],
            foreground=[("readonly", pal["text_main"])],
        )
        style.configure(
            "TScrollbar",
            background=pal["bg_elevated"],
            troughcolor=pal["bg_root"],
            bordercolor=pal["border"],
            arrowcolor=pal["text_sub"],
        )
        style.configure(
            "TScale",
            background=pal["bg_card"],
            troughcolor=pal["bg_elevated"],
        )
    except Exception:
        pass


def _style_tree(widget, pal, depth=0):
    if not widget.winfo_exists() or getattr(widget, "_cg_managed", False):
        return

    wclass = widget.winfo_class()

    # Keep pure white QR cards untouched for instant phone scanning
    if _is_white_qr_widget(widget):
        if wclass == "Frame":
            _safe_cfg(widget, highlightbackground=pal["border_glow"], highlightthickness=2)
        return

    if wclass in ("Tk", "Toplevel"):
        _safe_cfg(widget, bg=pal["bg_root"])
    elif wclass in ("Frame", "Labelframe"):
        bg = pal["bg_card"] if depth <= 2 else pal["bg_elevated"]
        cur_hl = _safe_cget(widget, "highlightthickness")
        _safe_cfg(widget, bg=bg)
        if cur_hl and cur_hl != "0":
            _safe_cfg(widget, highlightbackground=pal["border"], highlightthickness=1)
        if wclass == "Labelframe":
            _safe_cfg(widget, fg=pal["indigo_border"])
    elif wclass == "Label":
        parent_bg = _safe_cget(widget.master, "bg") or pal["bg_card"]
        txt = _safe_cget(widget, "text")
        upper = txt.upper()
        if "AEROPAD STUDIO" in upper or "SCAN WITH AEROPAD" in upper:
            fg = pal["indigo_border"]
        elif any(k in upper for k in ("CONNECTED", "LIVE", "ONLINE", "RUNNING")):
            fg = pal["emerald_fg"]
        elif any(k in upper for k in ("PRESS ANY KEY", "LISTENING", "WAITING FOR KEY")):
            fg = pal["amber_fg"]
        elif any(k in upper for k in ("OFFLINE", "PORTS:", "CLICK QR", "TIP", "POWERED BY")):
            fg = pal["text_sub"]
        else:
            fg = pal["text_main"]
        _safe_cfg(widget, bg=parent_bg, fg=fg)
    elif wclass == "Button":
        txt = _safe_cget(widget, "text")
        role = _classify_button(widget, txt)
        if role == "indigo":
            bg, hbg, fg, bdr = pal["indigo"], pal["indigo_hover"], pal["indigo_fg"], pal["indigo_border"]
        elif role == "emerald":
            bg, hbg, fg, bdr = pal["emerald_bg"], pal["emerald_hover"], pal["emerald_fg"], pal["emerald_border"]
        elif role == "amber":
            bg, hbg, fg, bdr = pal["amber_bg"], pal["amber_hover"], pal["amber_fg"], pal["amber_border"]
        elif role == "rose":
            bg, hbg, fg, bdr = pal["rose_bg"], pal["rose_hover"], pal["rose_fg"], pal["rose_border"]
        else:
            bg, hbg, fg, bdr = pal["btn_bg"], pal["btn_hover"], pal["btn_fg"], pal["btn_border"]
        _safe_cfg(
            widget,
            bg=bg,
            fg=fg,
            activebackground=hbg,
            activeforeground=fg,
            highlightbackground=bdr,
            highlightthickness=1,
            relief="flat",
            bd=0,
            cursor="hand2",
        )
        _bind_hover(widget, bg, hbg, fg, fg)
    elif wclass == "Checkbutton":
        parent_bg = _safe_cget(widget.master, "bg") or pal["bg_card"]
        _safe_cfg(
            widget,
            bg=parent_bg,
            fg=pal["text_main"],
            activebackground=parent_bg,
            activeforeground=pal["text_main"],
            selectcolor=pal["bg_elevated"],
        )
    elif wclass in ("Entry", "Spinbox", "Text", "Listbox"):
        _safe_cfg(
            widget,
            bg=pal["bg_elevated"],
            fg=pal["text_main"],
            insertbackground=pal["indigo_border"],
            highlightbackground=pal["border"],
            highlightcolor=pal["border_glow"],
            highlightthickness=1,
            relief="flat",
            bd=4,
        )
    elif wclass == "Canvas":
        _safe_cfg(
            widget,
            bg=pal["bg_canvas"],
            highlightbackground=pal["border"],
            highlightthickness=1,
        )
    elif wclass == "Scale":
        parent_bg = _safe_cget(widget.master, "bg") or pal["bg_card"]
        _safe_cfg(
            widget,
            bg=parent_bg,
            fg=pal["text_main"],
            troughcolor=pal["bg_elevated"],
            activebackground=pal["indigo"],
            highlightthickness=0,
        )

    for child in widget.winfo_children():
        _style_tree(child, pal, depth + 1)


def _build_theme_bar(root):
    pal = THEMES[_STATE["mode"]]
    old = _STATE.get("bar")
    if old and old.winfo_exists():
        old.destroy()

    bar = tk.Frame(
        root,
        bg=pal["bg_card"],
        padx=14,
        pady=6,
        highlightbackground=pal["border"],
        highlightthickness=1,
    )
    bar._cg_managed = True
    bar.pack(side="bottom", fill="x", padx=10, pady=(2, 6))
    _STATE["bar"] = bar

    tk.Label(
        bar,
        text="CAMPUS GLASS UI",
        bg=pal["bg_card"],
        fg=pal["indigo_border"],
        font=("Segoe UI", 8, "bold"),
    ).pack(side="left", padx=(0, 10))

    def _set_mode(mode_key):
        _STATE["mode"] = mode_key
        _save_mode()
        apply_campus_glass(root)

    for key, label in (("dark", "🌙 Dark Glass"), ("light", "☀ Light Glass")):
        active = _STATE["mode"] == key
        bg = pal["indigo"] if active else pal["btn_bg"]
        fg = pal["indigo_fg"] if active else pal["btn_fg"]
        bdr = pal["indigo_border"] if active else pal["btn_border"]
        b = tk.Button(
            bar,
            text=label,
            command=lambda k=key: _set_mode(k),
            bg=bg,
            fg=fg,
            activebackground=pal["indigo_hover"] if active else pal["btn_hover"],
            activeforeground=fg,
            highlightbackground=bdr,
            highlightthickness=1,
            relief="flat",
            bd=0,
            padx=11,
            pady=3,
            font=("Segoe UI", 8, "bold"),
            cursor="hand2",
        )
        b._cg_managed = True
        b.pack(side="left", padx=(0, 6))

    badge = tk.Label(
        bar,
        text="● All Studio Settings, Key-Capture & Profiles Preserved",
        bg=pal["emerald_bg"],
        fg=pal["emerald_fg"],
        padx=10,
        pady=3,
        font=("Segoe UI", 8, "bold"),
        highlightbackground=pal["emerald_border"],
        highlightthickness=1,
    )
    badge._cg_managed = True
    badge.pack(side="right")


def apply_campus_glass(root):
    if not root or not root.winfo_exists():
        return
    pal = THEMES[_STATE["mode"]]
    _apply_ttk_theme(root, pal)
    _style_tree(root, pal, depth=0)
    _build_theme_bar(root)


def _schedule_refresh(root):
    if not root or not root.winfo_exists():
        return
    prev = _STATE.get("debounce_id")
    if prev:
        try:
            root.after_cancel(prev)
        except Exception:
            pass
    _STATE["debounce_id"] = root.after(60, lambda: _style_tree(root, THEMES[_STATE["mode"]], depth=0))


def install(root):
    _load_mode()
    # Apply after VPIQ startup hook completes so CampusBites Glass wins cleanly
    root.after(150, lambda: apply_campus_glass(root))
    root.after(600, lambda: apply_campus_glass(root))
    root.after(1200, lambda: apply_campus_glass(root))
    # Re-skin dynamically opened popups and tab switches without intercepting keyboard events
    root.bind("<ButtonRelease-1>", lambda _e: _schedule_refresh(root), add="+")
