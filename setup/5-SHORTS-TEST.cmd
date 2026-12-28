@echo off
setlocal
title Shorts test
cd /d "%~dp0"
set "TVIP=192.168.1.50"
if not "%~1"=="" set "TVIP=%~1"
set "REPO=%USERPROFILE%\Documents\cleanyourtv"
"%REPO%\tools\venv\Scripts\python.exe" -I "%~dp0shorts.py" %TVIP%
echo.
pause
