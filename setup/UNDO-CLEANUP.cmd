@echo off
setlocal
title Undo TV cleanup
cd /d "%~dp0"
set "TVIP=192.168.1.50"
if not "%~1"=="" set "TVIP=%~1"
set "REPO=%USERPROFILE%\Documents\cleanyourtv"
powershell -NoProfile -ExecutionPolicy Bypass -File "%REPO%\tools\restore.ps1" -TvHost %TVIP% -Stock com.google.android.apps.tv.launcherx "%~dp0debloat.txt"
echo.
pause
