# -*- mode: python ; coding: utf-8 -*-
# StudioChain Acoustic — PyInstaller spec (with Demucs / PyTorch CPU)
#
# Expected exe size: ~700 MB – 1.2 GB (PyTorch CPU wheels are large)
# Build time:        5–15 minutes depending on machine speed
#
# Run via:  build_exe.bat   (installs deps then calls this spec)
#   or:     pyinstaller StudioChain.spec --noconfirm

from PyInstaller.utils.hooks import collect_all, collect_submodules, copy_metadata

# ── Core UI / audio packages ──────────────────────────────────────────────────
ctk_d,  ctk_b,  ctk_h  = collect_all("customtkinter")
pb_d,   pb_b,   pb_h   = collect_all("pedalboard")
iio_d,  iio_b,  iio_h  = collect_all("imageio_ffmpeg")
sd_d,   sd_b,   sd_h   = collect_all("sounddevice")
sf_d,   sf_b,   sf_h   = collect_all("soundfile")

# ── PyTorch (CPU) ─────────────────────────────────────────────────────────────
torch_d,   torch_b,   torch_h   = collect_all("torch")
torcha_d,  torcha_b,  torcha_h  = collect_all("torchaudio")

# ── Demucs + its deps ─────────────────────────────────────────────────────────
demucs_d,  demucs_b,  demucs_h  = collect_all("demucs")

try:
    julius_d, julius_b, julius_h = collect_all("julius")
except Exception:
    julius_d = julius_b = julius_h = []

try:
    openunmix_d, openunmix_b, openunmix_h = collect_all("openunmix")
except Exception:
    openunmix_d = openunmix_b = openunmix_h = []

try:
    diffq_d, diffq_b, diffq_h = collect_all("diffq")
except Exception:
    diffq_d = diffq_b = diffq_h = []

try:
    treetable_d, treetable_b, treetable_h = collect_all("treetable")
except Exception:
    treetable_d = treetable_b = treetable_h = []

# ── Metadata needed by torch / torchaudio at runtime ─────────────────────────
meta = []
for pkg in ["torch", "torchaudio", "numpy", "demucs", "filelock",
            "packaging", "setuptools", "typing_extensions"]:
    try:
        meta += copy_metadata(pkg)
    except Exception:
        pass

# ── Merge everything ──────────────────────────────────────────────────────────
all_datas = (
    ctk_d + pb_d + iio_d + sd_d + sf_d
    + torch_d + torcha_d
    + demucs_d + julius_d + openunmix_d + diffq_d + treetable_d
    + meta
    + [("assets/icon.ico", "assets")]
)
all_binaries = (
    ctk_b + pb_b + iio_b + sd_b + sf_b
    + torch_b + torcha_b
    + demucs_b + julius_b + openunmix_b + diffq_b + treetable_b
)
all_hidden = (
    ctk_h + pb_h + iio_h + sd_h + sf_h
    + torch_h + torcha_h
    + demucs_h + julius_h + openunmix_h + diffq_h + treetable_h
    + collect_submodules("numpy")
    + collect_submodules("pyloudnorm")
    + collect_submodules("scipy")       # demucs dependency
    + collect_submodules("einops")      # demucs dependency
    + [
        "tkinter", "tkinter.ttk", "_tkinter",
        "numpy", "soundfile", "pyloudnorm",
        "imageio_ffmpeg", "sounddevice", "pedalboard",
        "torch", "torch.jit", "torch.nn", "torch.nn.functional",
        "torchaudio", "torchaudio.functional",
        "demucs", "demucs.apply", "demucs.pretrained",
        "demucs.htdemucs", "demucs.hdemucs",
        "demucs.states", "demucs.repo",
        "julius", "einops", "diffq", "openunmix",
        "dora",          # demucs experiment manager
        "hydra",         # demucs config system
        "omegaconf",     # hydra dependency
        "submitit",
    ]
)

a = Analysis(
    ["main.py"],
    pathex=["."],
    binaries=all_binaries,
    datas=all_datas,
    hiddenimports=all_hidden,
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[
        # GPU CUDA — not needed for CPU-only build
        "torch.cuda", "torch.distributed",
        # Unneeded large packages
        "matplotlib", "cv2",
        "IPython", "notebook", "jupyter",
        "sklearn", "pandas",
    ],
    noarchive=False,
    optimize=0,
)

pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    [],
    exclude_binaries=True,
    name="StudioChainAcoustic",
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=False,          # UPX breaks torch DLLs — keep off
    console=False,      # no terminal — pure GUI
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon="assets/icon.ico",
)

coll = COLLECT(
    exe,
    a.binaries,
    a.datas,
    strip=False,
    upx=False,
    upx_exclude=[],
    name="StudioChainAcoustic",
)
