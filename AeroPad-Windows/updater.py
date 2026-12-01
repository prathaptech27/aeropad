import json
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

GITHUB_REPO = "prathaptech27/aeropad"
APP_VERSION = "1.2.4"

def _base_dir():
    return os.path.dirname(sys.executable) if getattr(sys, "frozen", False) else os.path.dirname(os.path.abspath(__file__))

def _parse_ver(v):
    nums = []
    for part in str(v).lstrip("vV").strip().split("."):
        digits = "".join(c for c in part if c.isdigit())
        nums.append(int(digits) if digits else 0)
    return tuple(nums)

def check_for_update():
    # Primary: follow github.com /releases/latest redirect (zero API rate limits)
    try:
        req = urllib.request.Request(
            f"https://github.com/{GITHUB_REPO}/releases/latest",
            headers={"User-Agent": "AeroPad-PC"}
        )
        with urllib.request.urlopen(req, timeout=6) as resp:
            final_url = resp.geturl()
        if "/releases/tag/" in final_url:
            tag = final_url.rsplit("/releases/tag/", 1)[1].split("?")[0].strip("/")
            latest = tag.lstrip("vV").strip()
            if latest and _parse_ver(latest) > _parse_ver(APP_VERSION):
                zip_url = f"https://github.com/{GITHUB_REPO}/releases/download/{tag}/AeroPad-Windows.zip"
                return latest, zip_url
            return None
    except Exception:
        pass

    # Fallback: GitHub API
    try:
        req = urllib.request.Request(
            f"https://api.github.com/repos/{GITHUB_REPO}/releases/latest",
            headers={"Accept": "application/vnd.github+json", "User-Agent": "AeroPad-PC"}
        )
        with urllib.request.urlopen(req, timeout=6) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        latest = data.get("tag_name", "").lstrip("vV").strip()
        if not latest or _parse_ver(latest) <= _parse_ver(APP_VERSION):
            return None
        for asset in data.get("assets", []):
            if asset.get("name", "").lower().endswith(".zip"):
                return latest, asset["browser_download_url"]
    except Exception:
        pass
    return None

def download_and_apply_update(zip_url, on_progress=None, on_error=None):
    try:
        tmp_dir = tempfile.mkdtemp(prefix="aeropad_upd_")
        zip_path = os.path.join(tmp_dir, "update.zip")
        req = urllib.request.Request(zip_url, headers={"User-Agent": "AeroPad-PC"})
        with urllib.request.urlopen(req, timeout=25) as resp, open(zip_path, "wb") as out:
            total = int(resp.headers.get("Content-Length") or 0)
            done = 0
            while True:
                chunk = resp.read(16384)
                if not chunk:
                    break
                out.write(chunk)
                done += len(chunk)
                if on_progress and total > 0:
                    on_progress(min(100, int(done * 100 / total)))

        extract_dir = os.path.join(tmp_dir, "extracted")
        with zipfile.ZipFile(zip_path, "r") as zf:
            zf.extractall(extract_dir)

        src_dir = extract_dir
        entries = os.listdir(extract_dir)
        if len(entries) == 1 and os.path.isdir(os.path.join(extract_dir, entries[0])):
            src_dir = os.path.join(extract_dir, entries[0])

        target_dir = _base_dir()

        if os.name == "nt":
            has_new_exe = os.path.exists(os.path.join(src_dir, "AeroPad-PC.exe"))
            bat_launcher = os.path.join(target_dir, "Launch_AeroPad.bat")
            exe_launcher = os.path.join(target_dir, "AeroPad-PC.exe")
            relaunch = exe_launcher if (has_new_exe or not os.path.exists(bat_launcher)) else bat_launcher

            bat_path = os.path.join(tmp_dir, "apply_update.bat")
            with open(bat_path, "w", encoding="utf-8") as f:
                f.write(
                    "@echo off\n"
                    "timeout /t 2 /nobreak >nul\n"
                    f'xcopy /E /Y /I "{src_dir}\\*" "{target_dir}\\" >nul\n'
                    f'start "" "{relaunch}"\n'
                    f'rmdir /S /Q "{tmp_dir}"\n'
                )
            flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
            subprocess.Popen(["cmd", "/c", bat_path], creationflags=flags)
            os._exit(0)
        else:
            for item in os.listdir(src_dir):
                s = os.path.join(src_dir, item)
                if item in ("aeropad_gui.py", "updater.py"):
                    shutil.copy2(s, os.path.join(target_dir, item))
                elif item == "profiles" and os.path.isdir(s):
                    prof_target = os.path.join(os.path.dirname(target_dir), "profiles")
                    if not os.path.isdir(prof_target):
                        prof_target = os.path.join(target_dir, "profiles")
                    os.makedirs(prof_target, exist_ok=True)
                    for pf in os.listdir(s):
                        if pf.endswith(".json"):
                            shutil.copy2(os.path.join(s, pf), os.path.join(prof_target, pf))
            shutil.rmtree(tmp_dir, ignore_errors=True)
            os.execv(sys.executable, [sys.executable, os.path.join(target_dir, "aeropad_gui.py")])
    except Exception as e:
        if on_error:
            on_error(str(e))
