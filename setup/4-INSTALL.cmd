@echo off
setlocal
title New TV home screen
cd /d "%~dp0"
set "TVIP=192.168.1.50"
if not "%~1"=="" set "TVIP=%~1"
set "REPO=%USERPROFILE%\Documents\cleanyourtv"
"%REPO%\tools\venv\Scripts\python.exe" -I "%~dp0install.py" %TVIP%
echo.
pause
