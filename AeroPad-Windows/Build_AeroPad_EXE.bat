@echo off
cd /d "%~dp0"
pip install pyinstaller qrcode pillow
pyinstaller --noconfirm --onefile --windowed --name "AeroPad-PC" aeropad_gui.py
copy /Y dist\AeroPad-PC.exe .
echo.
echo Done! Double-click AeroPad-PC.exe to launch AeroPad.
pause
