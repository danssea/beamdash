@echo off
chcp 65001 >nul
title BeamDash relay
set PYTHONUTF8=1
set PYTHONIOENCODING=utf-8
"C:\Users\pk\.workbuddy-ai\binaries\python\versions\3.13.12\python.exe" "%~dp0relay.py"
echo.
echo --- relay stopped ---
pause
