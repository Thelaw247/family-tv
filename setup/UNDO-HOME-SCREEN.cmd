@echo off
setlocal
title Remove the new home screen
cd /d "%~dp0"
set "TVIP=192.168.1.50"
if not "%~1"=="" set "TVIP=%~1"
set "REPO=%USERPROFILE%\Documents\cleanyourtv"
set "TV_HOST=%TVIP%"
"%REPO%\tools\venv\Scripts\python.exe" -I "%REPO%\tools\tv.py" "pm uninstall com.gathin.tvhome"
echo If it says Success, press Home: Google TV is back.
echo.
pause
