@echo off
setlocal
title Publish to the TV
cd /d "%~dp0"
set "REPO=%USERPROFILE%\Documents\cleanyourtv"
"%REPO%\tools\venv\Scripts\python.exe" -I "%~dp0publish.py"
echo.
pause
