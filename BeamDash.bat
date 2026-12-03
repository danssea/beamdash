@echo off
chcp 65001 >nul
title BeamDash

set PY=C:\Users\pk\.workbuddy-ai\binaries\python\versions\3.13.12\python.exe

echo.
echo   BeamDash
echo.
echo   Checking cable link...
"F:\sdk\platform-tools\adb.exe" reverse tcp:4445 tcp:4445 >nul 2>&1
echo   Done. If the phone is on cable it will use it, otherwise Wi-Fi.
echo.
echo   Starting relay. KEEP THIS WINDOW OPEN while you play.
echo.

set PYTHONUTF8=1
set PYTHONIOENCODING=utf-8
"%PY%" "%~dp0relay\relay.py"

echo.
echo --- relay stopped ---
pause
