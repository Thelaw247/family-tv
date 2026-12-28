@echo off
setlocal
title Start the TV fresh
cd /d "%~dp0"
set "TVIP=192.168.1.50"
if not "%~1"=="" set "TVIP=%~1"
set "REPO=%USERPROFILE%\Documents\cleanyourtv"
"%REPO%\tools\venv\Scripts\python.exe" -I "%~dp0fresh.py" %TVIP%
echo.
pause
