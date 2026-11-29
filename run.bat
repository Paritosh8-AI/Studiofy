@echo off
setlocal enabledelayedexpansion

title StudioChain Acoustic — Launcher
echo.
echo  =====================================
echo   StudioChain Acoustic  v1.0.0
echo   by StudioChain  /  Python + DSP
echo  =====================================
echo.

:: ---- locate Python ----
where python >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Python not found on PATH.
    echo         Download from https://www.python.org/downloads/
    echo         Make sure to tick "Add Python to PATH" during install.
    pause
    exit /b 1
)

for /f "tokens=*" %%v in ('python --version 2^>^&1') do set PYVER=%%v
echo [OK] Found: %PYVER%

:: ---- virtualenv ----
set VENV_DIR=%~dp0.venv

if not exist "%VENV_DIR%\Scripts\activate.bat" (
    echo [Setup] Creating virtual environment in .venv ...
    python -m venv "%VENV_DIR%"
    if errorlevel 1 (
        echo [ERROR] Failed to create venv. Try running as Administrator.
        pause
        exit /b 1
    )
    echo [Setup] Virtual environment created.
)

:: ---- activate ----
call "%VENV_DIR%\Scripts\activate.bat"
echo [OK] Virtual environment activated.

:: ---- upgrade pip ----
echo [Setup] Upgrading pip...
python -m pip install --upgrade pip
if errorlevel 1 (
    echo [WARN] pip upgrade had issues, continuing anyway...
)

:: ============================================================
:: Install packages one-by-one with visible output
:: ============================================================
echo.
echo [Setup] Installing core UI (customtkinter)...
pip install "customtkinter>=5.2.2"
if errorlevel 1 ( echo [ERROR] customtkinter failed & pause & exit /b 1 )

echo [Setup] Installing audio I/O (soundfile)...
pip install "soundfile>=0.12.1"
if errorlevel 1 ( echo [ERROR] soundfile failed & pause & exit /b 1 )

echo [Setup] Installing DSP engine (pedalboard)...
pip install "pedalboard>=0.9.9"
if errorlevel 1 ( echo [ERROR] pedalboard failed & pause & exit /b 1 )

echo [Setup] Installing loudness meter (pyloudnorm)...
pip install "pyloudnorm>=0.1.1"
if errorlevel 1 ( echo [ERROR] pyloudnorm failed & pause & exit /b 1 )

echo [Setup] Installing numpy...
pip install "numpy>=1.24.0"
if errorlevel 1 ( echo [ERROR] numpy failed & pause & exit /b 1 )

echo [Setup] Installing ffmpeg wrapper (imageio-ffmpeg)...
pip install "imageio-ffmpeg>=0.4.9"
if errorlevel 1 ( echo [ERROR] imageio-ffmpeg failed & pause & exit /b 1 )

echo [Setup] Installing audio playback (sounddevice)...
pip install "sounddevice>=0.4.6"
if errorlevel 1 ( echo [WARN] sounddevice failed - preview playback disabled, continuing... )

echo.
echo [OK] All core dependencies ready!
echo [INFO] Demucs / Split-Stem mode can be installed inside the app
echo        via the Settings panel after launch.
echo.

:: ---- launch ----
echo  =====================================
echo   [Launch] Starting StudioChain...
echo  =====================================
echo.
cd /d "%~dp0"
python main.py
set APP_EXIT=%errorlevel%

echo.
if %APP_EXIT% neq 0 (
    echo ======================================================
    echo  [ERROR] App crashed ^(exit code %APP_EXIT%^)
    echo  Likely fixes:
    echo    1. Delete the .venv folder and re-run run.bat
    echo    2. Run manually:  python main.py
    echo       to see the full Python traceback
    echo    3. Make sure you have Python 3.9 - 3.14
    echo ======================================================
) else (
    echo  [OK] StudioChain closed normally.
)
echo.
pause
endlocal
