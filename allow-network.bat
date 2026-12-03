@echo off
chcp 65001 >nul
title BeamDash - allow network access

net session >nul 2>&1
if errorlevel 1 goto noadmin

echo.
echo   Adding firewall rule for the BeamDash relay...
echo.
netsh advfirewall firewall add rule name="BeamDash relay" dir=in action=allow program="C:\Users\pk\.workbuddy-ai\binaries\python\versions\3.13.12\python.exe" enable=yes profile=any protocol=any
echo.
echo   Checking what we got:
echo.
netsh advfirewall firewall show rule name="BeamDash relay"
echo.
echo   If the rule is listed above with Profiles: Any - it worked.
echo   Now start BeamDash.bat and open the app on the phone.
echo.
pause
exit /b 0

:noadmin
echo.
echo   This file needs administrator rights.
echo.
echo   Close this window, then:
echo     1. Right-click this file
echo     2. Choose "Run as administrator"
echo     3. Click Yes in the Windows prompt
echo.
pause
exit /b 1
