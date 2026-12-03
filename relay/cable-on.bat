@echo off
chcp 65001 >nul
title BeamDash cable link
set ADB=F:\sdk\platform-tools\adb.exe

if not exist "%ADB%" (
  echo ADB not found at %ADB%
  echo.
  pause
  exit /b 1
)

echo Devices seen by adb:
"%ADB%" devices
echo.

"%ADB%" reverse tcp:4445 tcp:4445
if errorlevel 1 (
  echo.
  echo FAILED. Check the USB cable and that USB debugging is allowed.
  echo.
  pause
  exit /b 1
)

echo.
echo OK: phone 127.0.0.1:4445  forwards to  PC 127.0.0.1:4445
echo Now start start-relay.bat and open the app in TCP mode.
echo.
pause
