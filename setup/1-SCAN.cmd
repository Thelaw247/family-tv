@echo off
setlocal
title TV scan (read-only)
cd /d "%~dp0"
set "REPO=%USERPROFILE%\Documents\cleanyourtv"
set "PY=%REPO%\tools\venv\Scripts\python.exe"
if exist "%PY%" goto deps
set "SYS="
py -3 --version >nul 2>&1 && set "SYS=py -3"
if not defined SYS python --version >nul 2>&1 && set "SYS=python"
if not defined SYS goto nopython
echo Setting up (one time only)...
%SYS% -m venv "%REPO%\tools\venv"
if errorlevel 1 goto failed
:deps
"%PY%" -m pip install -q --disable-pip-version-check -r "%REPO%\tools\requirements.txt"
if errorlevel 1 goto failed
"%PY%" -I "%~dp0scan.py" 192.168.1.50
goto end
:nopython
echo Python 3 is not installed. Open a terminal and run:
echo     winget install Python.Python.3.12
echo then double-click this file again.
goto end
:failed
echo Setup failed. The TV was not touched.
:end
echo.
pause
