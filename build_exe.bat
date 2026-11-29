@echo off
setlocal enabledelayedexpansion

title StudioChain Acoustic — Build EXE (with Demucs)
echo.
echo  ============================================================
echo   StudioChain Acoustic — EXE Builder  (Full / with Demucs)
echo.
echo   NOTE: PyTorch CPU wheels are large.
echo         Expected build time : 5-15 minutes
echo         Expected .exe size  : 700 MB - 1.2 GB
echo  ============================================================
echo.

:: ── Check venv ───────────────────────────────────────────────────────────────
set VENV_DIR=%~dp0.venv
if not exist "%VENV_DIR%\Scripts\activate.bat" (
    echo [ERROR] No .venv found.  Run run.bat first to set up core dependencies.
    pause
    exit /b 1
)
call "%VENV_DIR%\Scripts\activate.bat"
echo [OK] Virtual environment activated.
echo.

:: ── Upgrade pip ──────────────────────────────────────────────────────────────
echo [Setup] Upgrading pip...
python -m pip install --upgrade pip
echo.

:: ── Install PyTorch CPU ───────────────────────────────────────────────────────
echo [Setup] Installing PyTorch 2.x (CPU-only)...
echo         This downloads ~200-400 MB — please wait.
pip install torch torchaudio --index-url https://download.pytorch.org/whl/cpu
if errorlevel 1 (
    echo [ERROR] PyTorch install failed.  Check your internet connection.
    pause
    exit /b 1
)
echo [OK] PyTorch installed.
echo.

:: ── Install Demucs ────────────────────────────────────────────────────────────
echo [Setup] Installing demucs and its dependencies...
pip install demucs
if errorlevel 1 (
    echo [ERROR] demucs install failed.
    pause
    exit /b 1
)
echo [OK] demucs installed.
echo.

:: ── Install PyInstaller ───────────────────────────────────────────────────────
echo [Setup] Installing PyInstaller...
pip install "pyinstaller>=6.0.0"
if errorlevel 1 (
    echo [ERROR] PyInstaller install failed.
    pause
    exit /b 1
)
echo [OK] PyInstaller ready.
echo.

:: ── UPX warning (must NOT be used with torch) ────────────────────────────────
where upx >nul 2>&1
if not errorlevel 1 (
    echo [INFO] UPX found on PATH but is DISABLED in the spec — torch DLLs
    echo        are incompatible with UPX compression.
    echo.
)

:: ── Clean previous build ──────────────────────────────────────────────────────
echo [Build] Cleaning previous build artifacts...
if exist "%~dp0build"                    rmdir /s /q "%~dp0build"
if exist "%~dp0dist"                     rmdir /s /q "%~dp0dist"
if exist "%~dp0StudioChainAcoustic"      rmdir /s /q "%~dp0StudioChainAcoustic"
if exist "%~dp0StudioChainAcoustic.exe"  del   /q   "%~dp0StudioChainAcoustic.exe"
echo [OK] Clean.
echo.

:: ── Run PyInstaller ───────────────────────────────────────────────────────────
echo [Build] Running PyInstaller with Demucs + PyTorch...
echo         Go grab a coffee — this takes a while.
echo.
cd /d "%~dp0"
pyinstaller StudioChain.spec --noconfirm

if errorlevel 1 (
    echo.
    echo ======================================================
    echo  [ERROR] Build failed.
    echo.
    echo  Things to try:
    echo    1. Read the warnings file:
    echo       build\StudioChainAcoustic\warn-StudioChainAcoustic.txt
    echo    2. Run manually for full output:
    echo       pyinstaller StudioChain.spec --noconfirm
    echo    3. Make sure torch installed correctly:
    echo       python -c "import torch; print(torch.__version__)"
    echo    4. Make sure demucs installed:
    echo       python -c "import demucs; print(demucs.__version__)"
    echo ======================================================
    pause
    exit /b 1
)

:: ── Move app folder to project root & create shortcut ─────────────────────────
if exist "%~dp0dist\StudioChainAcoustic\StudioChainAcoustic.exe" (
    robocopy "%~dp0dist\StudioChainAcoustic" "%~dp0StudioChainAcoustic" /E /MOVE /NFL /NDL /NJH /NJS >nul
    powershell -NoProfile -Command "$ws = New-Object -ComObject WScript.Shell; $s = $ws.CreateShortcut('%~dp0StudioChain Acoustic.lnk'); $s.TargetPath = '%~dp0StudioChainAcoustic\StudioChainAcoustic.exe'; $s.WorkingDirectory = '%~dp0StudioChainAcoustic'; $s.IconLocation = '%~dp0assets\icon.ico'; $s.Save()"

    echo.
    echo  ============================================================
    echo   [OK] Build complete!
    echo.
    echo   Shortcut : %~dp0StudioChain Acoustic.lnk
    echo   App EXE  : %~dp0StudioChainAcoustic\StudioChainAcoustic.exe
    echo.
    echo   FIRST LAUNCH NOTE:
    echo     The htdemucs model (~100 MB) is downloaded from the
    echo     internet the very first time you use Split-Stem mode.
    echo     It is cached in:
    echo       %%USERPROFILE%%\.cache\torch\hub\
    echo     Subsequent runs use the cache — no re-download needed.
    echo  ============================================================
) else (
    echo [WARN] EXE not found in dist\StudioChainAcoustic\ — check PyInstaller output above.
)

echo.
pause
endlocal
