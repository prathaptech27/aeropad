#!/usr/bin/env bash
set -e

VER="${1:?Usage: ./publish.sh <version> [notes]}"
NOTES="${2:-AeroPad v$VER update}"
IFS="." read -r _MAJ _MIN _PAT <<< "$VER"; CODE=$(( _MAJ * 10000 + _MIN * 100 + _PAT ))

echo "=== Bumping AeroPad to v$VER (versionCode $CODE) ==="
python3 - "$VER" "$CODE" << 'PY'
import os, re, sys
ver, code = sys.argv[1], sys.argv[2]

for rel in ["android-app/app/build.gradle.kts", "android-app/app/build.gradle"]:
    if os.path.exists(rel):
        with open(rel, "r", encoding="utf-8") as f:
            t = f.read()
        t = re.sub(r'(versionCode\s*=?\s*)\d+', rf'\g<1>{code}', t, count=1)
        t = re.sub(r'(versionName\s*=?\s*")[^"]+(")', rf'\g<1>{ver}\2', t, count=1)
        with open(rel, "w", encoding="utf-8") as f:
            f.write(t)

for pyu in ["pc-gui/updater.py", "AeroPad-Windows/updater.py"]:
    if os.path.exists(pyu):
        with open(pyu, "r", encoding="utf-8") as f:
            t = f.read()
        t = re.sub(r'APP_VERSION\s*=\s*"[^"]+"', f'APP_VERSION = "{ver}"', t, count=1)
        with open(pyu, "w", encoding="utf-8") as f:
            f.write(t)
PY

echo "=== Building Android APK (no USB/ADB) ==="
(cd android-app && gradle assembleDebug --no-daemon)
mkdir -p AeroPad-Release
cp android-app/app/build/outputs/apk/debug/app-debug.apk AeroPad-Release/AeroPad.apk

echo "=== Packing AeroPad-Windows.zip ==="
mkdir -p AeroPad-Windows/profiles
cp pc-gui/aeropad_gui.py AeroPad-Windows/aeropad_gui.py
cp pc-gui/updater.py AeroPad-Windows/updater.py
cp profiles/*.json AeroPad-Windows/profiles/ 2>/dev/null || true
cp pc-gui/profiles/*.json AeroPad-Windows/profiles/ 2>/dev/null || true
rm -f AeroPad-Windows.zip && zip -rq AeroPad-Windows.zip AeroPad-Windows -x "*__pycache__*" "*.pyc" "*.bak"
cp AeroPad-Windows.zip AeroPad-Release/AeroPad-Windows.zip

echo "=== Publishing GitHub Release v$VER ==="
if gh release view "v$VER" --repo prathaptech27/aeropad >/dev/null 2>&1; then
  gh release upload "v$VER" AeroPad-Release/AeroPad.apk AeroPad-Release/AeroPad-Windows.zip --repo prathaptech27/aeropad --clobber
  gh release edit "v$VER" --repo prathaptech27/aeropad --draft=false --latest
else
  gh release create "v$VER" \
    AeroPad-Release/AeroPad.apk \
    AeroPad-Release/AeroPad-Windows.zip \
    --repo prathaptech27/aeropad \
    --title "AeroPad v$VER" \
    --notes "$NOTES" \
    --latest
fi

echo "=== Syncing source to GitHub ==="
git add .
git commit -m "v$VER: $NOTES" || true
git push -u origin main
echo "DONE: v$VER is live. Open AeroPad on your phone and Windows PC to update automatically."
