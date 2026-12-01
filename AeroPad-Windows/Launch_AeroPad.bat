@echo off
cd /d "%~dp0"
python -c "import qrcode, PIL" 2>nul || pip install qrcode pillow
start "" pythonw aeropad_gui.py
