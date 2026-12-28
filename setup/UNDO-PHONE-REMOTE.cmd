@echo off
setlocal
title Remove the phone remote
cd /d "%~dp0"
set "TVIP=192.168.1.50"
if not "%~1"=="" set "TVIP=%~1"
set "REPO=%USERPROFILE%\Documents\cleanyourtv"
set "TV_HOST=%TVIP%"
"%REPO%\tools\venv\Scripts\python.exe" -I "%REPO%\tools\tv.py" "pkill -f 'tvremote-key[s]'; pm uninstall com.dewetluus.tvremote"
echo If it says Success, the remote, the Shorts limit and the app closing are gone.
echo.
pause
