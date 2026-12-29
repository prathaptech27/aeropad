import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

GITHUB_REPO = "prathaptech27/aeropad"
APP_VERSION = "1.5.4"


def _base_dir():
    return os.path.dirname(sys.executable) if getattr(sys, "frozen", False) else os.path.dirname(os.path.abspath(__file__))


def _parse_ver(v):
    nums = []
    for part in str(v).lstrip("vV").strip().split("."):
        digits = "".join(c for c in part if c.isdigit())
        nums.append(int(digits) if digits else 0)
    return tuple(nums)


def _check_via_curl():
    curl_bin = "curl.exe" if os.name == "nt" else "curl"
    flags = getattr(subprocess, "CREATE_NO_WINDOW", 0) if os.name == "nt" else 0
    try:
        out = subprocess.check_output(
            [curl_bin, "-sI", f"https://github.com/{GITHUB_REPO}/releases/latest"],
            stderr=subprocess.DEVNULL,
            timeout=7,
            text=True,
            creationflags=flags,
        )
        m = re.search(r"(?im)^location:\s*\S+/releases/tag/([^\s\r\n?]+)", out)
        if m:
            tag = m.group(1).strip("/")
            latest = tag.lstrip("vV").strip()
            if latest and _parse_ver(latest) > _parse_ver(APP_VERSION):
                return latest, f"https://github.com/{GITHUB_REPO}/releases/download/{tag}/AeroPad-Windows.zip"
            return False
    except Exception:
        pass
    return None


def check_for_update():
    # 1. Primary: github.com /releases/latest redirect (no API rate limit)
    try:
        req = urllib.request.Request(
            f"https://github.com/{GITHUB_REPO}/releases/latest",
            headers={"User-Agent": "AeroPad-PC"},
        )
        with urllib.request.urlopen(req, timeout=6) as resp:
            final_url = resp.geturl()
        if "/releases/tag/" in final_url:
            tag = final_url.rsplit("/releases/tag/", 1)[1].split("?")[0].strip("/")
            latest = tag.lstrip("vV").strip()
            if latest and _parse_ver(latest) > _parse_ver(APP_VERSION):
                return latest, f"https://github.com/{GITHUB_REPO}/releases/download/{tag}/AeroPad-Windows.zip"
            return None
    except Exception:
        pass

    # 2. Fallback: native curl / curl.exe
    curl_res = _check_via_curl()
    if curl_res is False:
        return None
    if curl_res:
        return curl_res

    # 3. Final fallback: GitHub REST API
    try:
        req = urllib.request.Request(
            f"https://api.github.com/repos/{GITHUB_REPO}/releases/latest",
            headers={
                "Accept": "application/vnd.github+json",
                "X-GitHub-Api-Version": "2026-03-10",
                "User-Agent": "AeroPad-PC",
            },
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


def _download_zip(zip_url, zip_path, on_progress=None):
    try:
        req = urllib.request.Request(zip_url, headers={"User-Agent": "AeroPad-PC"})
        with urllib.request.urlopen(req, timeout=30) as resp, open(zip_path, "wb") as out:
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
        return
    except Exception:
        curl_bin = "curl.exe" if os.name == "nt" else "curl"
        flags = getattr(subprocess, "CREATE_NO_WINDOW", 0) if os.name == "nt" else 0
        subprocess.check_call([curl_bin, "-fSL", "-o", zip_path, zip_url], creationflags=flags)
        if on_progress:
            on_progress(100)


def download_and_apply_update(zip_url, on_progress=None, on_error=None, on_status=None, before_restart=None):
    tmp_dir = None
    try:
        target_dir = _base_dir()
        repo_root = os.path.dirname(target_dir)

        # On Linux Git clones, pull & rebuild Rust receiver cleanly first
        if os.name != "nt" and os.path.isdir(os.path.join(repo_root, ".git")) and shutil.which("git"):
            if on_status:
                on_status("Pulling latest AeroPad from GitHub...")
            if on_progress:
                on_progress(35)
            pull = subprocess.run(
                ["git", "pull", "--ff-only", "origin", "main"],
                cwd=repo_root,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                timeout=45,
            )
            if pull.returncode == 0:
                if on_progress:
                    on_progress(75)
                rx_dir = os.path.join(repo_root, "pc-receiver")
                if os.path.isdir(rx_dir) and shutil.which("cargo"):
                    if on_status:
                        on_status("Rebuilding PC receiver...")
                    subprocess.run(["cargo", "build", "--release"], cwd=rx_dir, timeout=180)
                    built_bin = os.path.join(rx_dir, "target", "release", "aeropad-receiver")
                    link_bin = os.path.join(target_dir, "aeropad-receiver")
                    if os.path.exists(built_bin):
                        if os.path.islink(link_bin) or os.path.exists(link_bin):
                            os.remove(link_bin)
                        os.symlink(built_bin, link_bin)
                if on_progress:
                    on_progress(100)
                if on_status:
                    on_status("Restarting AeroPad Studio...")
                if before_restart:
                    before_restart()
                subprocess.Popen(
                    [sys.executable, os.path.join(target_dir, "aeropad_gui.py")],
                    cwd=target_dir,
                    start_new_session=True,
                )
                os._exit(0)

        # Zip update flow (Windows always, Linux fallback when not a clean git clone)
        tmp_dir = tempfile.mkdtemp(prefix="aeropad_upd_")
        zip_path = os.path.join(tmp_dir, "update.zip")
        if on_status:
            on_status("Downloading update package...")
        _download_zip(zip_url, zip_path, on_progress=on_progress)

        extract_dir = os.path.join(tmp_dir, "extracted")
        with zipfile.ZipFile(zip_path, "r") as zf:
            zf.extractall(extract_dir)

        src_dir = extract_dir
        entries = os.listdir(extract_dir)
        if len(entries) == 1 and os.path.isdir(os.path.join(extract_dir, entries[0])):
            src_dir = os.path.join(extract_dir, entries[0])

        if os.name == "nt":
            if on_status:
                on_status("Applying Windows update & restarting...")
            if before_restart:
                before_restart()
            bat_launcher = os.path.join(target_dir, "Launch_AeroPad.bat")
            bat_path = os.path.join(tmp_dir, "apply_update.bat")
            with open(bat_path, "w", encoding="utf-8", newline="") as f:
                f.write(
                    "@echo off\r\n"
                    "timeout /t 2 /nobreak >nul\r\n"
                    "taskkill /F /IM aeropad-receiver.exe >nul 2>&1\r\n"
                    f'if exist "{src_dir}\\aeropad_gui.py" copy /Y "{src_dir}\\aeropad_gui.py" "{target_dir}\\aeropad_gui.py" >nul 2>&1\r\n'
                    f'if exist "{src_dir}\\updater.py" copy /Y "{src_dir}\\updater.py" "{target_dir}\\updater.py" >nul 2>&1\r\n'
                    f'if exist "{src_dir}\\Launch_AeroPad.bat" copy /Y "{src_dir}\\Launch_AeroPad.bat" "{target_dir}\\Launch_AeroPad.bat" >nul 2>&1\r\n'
                    f'for %%E in ("{src_dir}\\*.exe") do copy /Y "%%E" "{target_dir}\\" >nul 2>&1\r\n'
                    f'if not exist "{target_dir}\\profiles" mkdir "{target_dir}\\profiles"\r\n'
                    f'if exist "{src_dir}\\profiles" (\r\n'
                    f'  for %%F in ("{src_dir}\\profiles\\*.json") do (\r\n'
                    f'    if not exist "{target_dir}\\profiles\\%%~nxF" copy /Y "%%F" "{target_dir}\\profiles\\" >nul 2>&1\r\n'
                    "  )\r\n"
                    ")\r\n"
                    f'if exist "{bat_launcher}" (\r\n'
                    f'  start "" "{bat_launcher}"\r\n'
                    ") else (\r\n"
                    f'  start "" python "{target_dir}\\aeropad_gui.py"\r\n'
                    ")\r\n"
                    f'rmdir /S /Q "{tmp_dir}" >nul 2>&1\r\n'
                )
            flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
            subprocess.Popen(["cmd", "/c", bat_path], creationflags=flags)
            os._exit(0)
        else:
            if on_status:
                on_status("Copying updated files & restarting...")
            for item in ("aeropad_gui.py", "updater.py"):
                s = os.path.join(src_dir, item)
                if os.path.exists(s):
                    shutil.copy2(s, os.path.join(target_dir, item))
            src_profs = os.path.join(src_dir, "profiles")
            if os.path.isdir(src_profs):
                prof_target = os.path.join(target_dir, "profiles")
                os.makedirs(prof_target, exist_ok=True)
                for pf in os.listdir(src_profs):
                    dst = os.path.join(prof_target, pf)
                    if pf.endswith(".json") and not os.path.exists(dst):
                        shutil.copy2(os.path.join(src_profs, pf), dst)
            shutil.rmtree(tmp_dir, ignore_errors=True)
            tmp_dir = None
            if before_restart:
                before_restart()
            subprocess.Popen(
                [sys.executable, os.path.join(target_dir, "aeropad_gui.py")],
                cwd=target_dir,
                start_new_session=True,
            )
            os._exit(0)
    except Exception as e:
        if tmp_dir and os.name != "nt":
            shutil.rmtree(tmp_dir, ignore_errors=True)
        if on_error:
            on_error(str(e))
