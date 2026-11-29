"""
main.py — StudioChain Acoustic
CustomTkinter GUI: dark-mode, responsive, background-threaded audio processing.
"""

from __future__ import annotations

import os
import sys
import io
import threading
import queue
import time
from pathlib import Path
from tkinter import filedialog, messagebox
import tkinter as tk

# In PyInstaller --noconsole / windowed builds, sys.stdout and sys.stderr are None.
# Libraries like torch.hub, tqdm, and demucs call .write() on them and crash.
if sys.stdout is None:
    sys.stdout = open(os.devnull, "w", encoding="utf-8")
if sys.stderr is None:
    sys.stderr = open(os.devnull, "w", encoding="utf-8")

import customtkinter as ctk
import numpy as np

# ---------------------------------------------------------------------------
# sounddevice (optional for preview playback)
# ---------------------------------------------------------------------------
try:
    import sounddevice as sd
    SD_AVAILABLE = True
except ImportError:
    SD_AVAILABLE = False

import audio_engine


# ===================================================================
# Theme / palette
# ===================================================================
ctk.set_appearance_mode("dark")
ctk.set_default_color_theme("dark-blue")

BG_DARK   = "#0F0F13"
BG_PANEL  = "#16161E"
BG_CARD   = "#1C1C26"
ACCENT    = "#7B6CF6"          # purple-indigo
ACCENT2   = "#5BC4BF"          # teal for highlights
TEXT_PRI  = "#E8E8F0"
TEXT_SEC  = "#8888A8"
WARN      = "#F4A261"
SUCCESS   = "#4CAF73"
DANGER    = "#E06C75"

SLIDER_COLOR   = ACCENT
PROGRESS_COLOR = ACCENT2


# ===================================================================
# Utility widgets
# ===================================================================

class SectionLabel(ctk.CTkLabel):
    def __init__(self, parent, text, **kw):
        super().__init__(
            parent, text=text.upper(),
            font=ctk.CTkFont("Segoe UI", 10, "bold"),
            text_color=TEXT_SEC,
            **kw,
        )


class StatusLog(ctk.CTkTextbox):
    """Thread-safe scrolling log."""

    def __init__(self, parent, **kw):
        super().__init__(
            parent,
            font=ctk.CTkFont("Consolas", 11),
            text_color=TEXT_SEC,
            fg_color=BG_DARK,
            border_width=0,
            wrap="word",
            state="disabled",
            **kw,
        )
        self._q: queue.Queue[str] = queue.Queue()
        self._poll()

    def log(self, msg: str) -> None:
        self._q.put(msg)

    def _poll(self) -> None:
        try:
            while True:
                msg = self._q.get_nowait()
                self.configure(state="normal")
                self.insert("end", msg + "\n")
                self.see("end")
                self.configure(state="disabled")
        except queue.Empty:
            pass
        self.after(80, self._poll)


# ===================================================================
# Slider row helper
# ===================================================================

class LabeledSlider(ctk.CTkFrame):
    """A label + slider + value badge in one row."""

    def __init__(self, parent, label: str, unit: str = "%", **kw):
        super().__init__(parent, fg_color="transparent", **kw)
        self.columnconfigure(1, weight=1)

        self._lbl = ctk.CTkLabel(
            self, text=label,
            font=ctk.CTkFont("Segoe UI", 12),
            text_color=TEXT_PRI, width=160, anchor="w",
        )
        self._lbl.grid(row=0, column=0, padx=(0, 10), sticky="w")

        self._var = ctk.DoubleVar(value=50)
        self._slider = ctk.CTkSlider(
            self, from_=0, to=100,
            variable=self._var,
            button_color=ACCENT,
            button_hover_color=ACCENT2,
            progress_color=ACCENT,
        )
        self._slider.grid(row=0, column=1, sticky="ew", padx=(0, 10))

        self._badge = ctk.CTkLabel(
            self, textvariable=self._var,
            font=ctk.CTkFont("Consolas", 11, "bold"),
            text_color=ACCENT2, width=46, anchor="e",
        )
        # format as int%
        self._var.trace_add("write", self._fmt)
        self._badge_text = tk.StringVar(value="50%")
        self._badge.configure(textvariable=self._badge_text)
        self._badge.grid(row=0, column=2, sticky="e")
        self._unit = unit

    def _fmt(self, *_):
        self._badge_text.set(f"{int(self._var.get())}{self._unit}")

    @property
    def value(self) -> float:
        return self._var.get()

    def set(self, v: float):
        self._var.set(v)


def _resource_path(rel_path: str) -> str:
    """Resolve resource path for both source runs and PyInstaller bundles."""
    base = getattr(sys, "_MEIPASS", Path(__file__).resolve().parent)
    return str(Path(base) / rel_path)


# ===================================================================
# Main application window
# ===================================================================

class StudioChainApp(ctk.CTk):

    APP_NAME    = "StudioChain Acoustic"
    APP_VERSION = "1.0.0"
    MIN_W, MIN_H = 860, 720

    def __init__(self):
        super().__init__()

        self.title(f"{self.APP_NAME}  v{self.APP_VERSION}")
        icon_path = _resource_path("assets/icon.ico")
        if Path(icon_path).exists():
            try:
                self.iconbitmap(icon_path)
            except Exception:
                pass
        self.geometry(f"{self.MIN_W}x{self.MIN_H}")
        self.minsize(self.MIN_W, self.MIN_H)
        self.configure(fg_color=BG_DARK)

        # State
        self._input_path: str | None = None
        self._raw_clip:      np.ndarray | None = None
        self._mastered_clip: np.ndarray | None = None
        self._preview_sr:    int = 48000
        self._preview_mode:  str = "mastered"   # "raw" | "mastered"
        self._processing     = False
        self._analyzing      = False
        self._auto_profile:  dict | None = None
        self._playback_stream = None

        self._build_ui()
        self._bind_drop()

    # ------------------------------------------------------------------
    # UI construction
    # ------------------------------------------------------------------

    def _build_ui(self):
        # ---- top bar ----
        top = ctk.CTkFrame(self, fg_color=BG_PANEL, height=56, corner_radius=0)
        top.pack(fill="x", side="top")
        top.pack_propagate(False)
        ctk.CTkLabel(
            top, text="⬡  StudioChain Acoustic",
            font=ctk.CTkFont("Segoe UI", 16, "bold"),
            text_color=ACCENT,
        ).pack(side="left", padx=20, pady=14)
        ctk.CTkLabel(
            top, text=f"v{self.APP_VERSION}",
            font=ctk.CTkFont("Segoe UI", 10),
            text_color=TEXT_SEC,
        ).pack(side="left", pady=14)

        # ---- body layout: left panel + right log ----
        body = ctk.CTkFrame(self, fg_color="transparent")
        body.pack(fill="both", expand=True, padx=16, pady=(10, 10))
        body.columnconfigure(0, weight=3)
        body.columnconfigure(1, weight=2)
        body.rowconfigure(0, weight=1)

        left  = ctk.CTkScrollableFrame(body, fg_color="transparent", scrollbar_button_color=BG_CARD)
        left.grid(row=0, column=0, sticky="nsew", padx=(0, 8))
        right = ctk.CTkFrame(body, fg_color=BG_PANEL, corner_radius=12)
        right.grid(row=0, column=1, sticky="nsew")

        self._build_left(left)
        self._build_right(right)

        # ---- bottom bar ----
        bot = ctk.CTkFrame(self, fg_color=BG_PANEL, height=44, corner_radius=0)
        bot.pack(fill="x", side="bottom")
        bot.pack_propagate(False)
        self._status_var = tk.StringVar(value="Ready — drop a file or browse to get started.")
        ctk.CTkLabel(bot, textvariable=self._status_var,
                     font=ctk.CTkFont("Segoe UI", 11), text_color=TEXT_SEC,
                     anchor="w").pack(side="left", padx=16, pady=10)

    # ---- left panel ----
    def _build_left(self, parent):
        pad = dict(padx=4, pady=5)

        # == Drop zone ==
        SectionLabel(parent, "Input File").pack(fill="x", **pad)
        self._drop_zone = ctk.CTkFrame(
            parent, fg_color=BG_CARD, corner_radius=12,
            border_width=2, border_color=ACCENT,
            height=90,
        )
        self._drop_zone.pack(fill="x", **pad)
        self._drop_zone.pack_propagate(False)
        self._drop_lbl = ctk.CTkLabel(
            self._drop_zone,
            text="🎸  Drop .mp4 / .mov / .wav / .mp3 / .m4a here\n       or click Browse",
            font=ctk.CTkFont("Segoe UI", 12),
            text_color=TEXT_SEC,
        )
        self._drop_lbl.pack(expand=True)
        self._drop_zone.bind("<Button-1>", lambda _: self._browse())
        self._drop_lbl.bind("<Button-1>", lambda _: self._browse())

        ctk.CTkButton(
            parent, text="Browse File…", command=self._browse,
            fg_color=BG_CARD, hover_color=ACCENT, text_color=TEXT_PRI,
            corner_radius=8, border_width=1, border_color=ACCENT,
        ).pack(fill="x", **pad)

        # == Mode ==
        SectionLabel(parent, "Processing Mode").pack(fill="x", **pad)
        mode_row = ctk.CTkFrame(parent, fg_color="transparent")
        mode_row.pack(fill="x", **pad)
        self._mode_var = tk.StringVar(value="auto")

        auto_row = ctk.CTkFrame(mode_row, fg_color="transparent")
        auto_row.pack(fill="x", anchor="w")
        ctk.CTkRadioButton(
            auto_row, text="✨  Auto Mode  (Deep Analyze & Smart-Tune)",
            variable=self._mode_var, value="auto",
            command=self._on_mode_change,
            font=ctk.CTkFont("Segoe UI", 12, "bold"), text_color=ACCENT2,
            fg_color=ACCENT2, hover_color=ACCENT,
        ).pack(side="left", anchor="w", pady=2)

        self._analyze_btn = ctk.CTkButton(
            auto_row, text="Analyze",
            command=self._run_auto_analyze,
            fg_color=BG_CARD, hover_color=ACCENT, text_color=ACCENT2,
            border_width=1, border_color=ACCENT2,
            font=ctk.CTkFont("Segoe UI", 10, "bold"),
            corner_radius=6, width=78, height=24,
        )
        self._analyze_btn.pack(side="left", padx=(8, 0), anchor="w")

        ctk.CTkRadioButton(
            mode_row, text="⚡  Fast Single-Track Mode  (seconds)",
            variable=self._mode_var, value="fast",
            command=self._on_mode_change,
            font=ctk.CTkFont("Segoe UI", 12), text_color=TEXT_PRI,
            fg_color=ACCENT, hover_color=ACCENT2,
        ).pack(anchor="w", pady=2)

        stem_row = ctk.CTkFrame(mode_row, fg_color="transparent")
        stem_row.pack(fill="x", anchor="w")
        self._stem_radio = ctk.CTkRadioButton(
            stem_row,
            text="🎙  Split-Stem Studio Mode  (Demucs · CPU · slow)",
            variable=self._mode_var, value="stem",
            command=self._on_mode_change,
            font=ctk.CTkFont("Segoe UI", 12), text_color=TEXT_PRI,
            fg_color=ACCENT, hover_color=ACCENT2,
        )
        self._stem_radio.pack(side="left", anchor="w", pady=2)

        # Demucs install button — shown when demucs not installed
        self._demucs_btn = ctk.CTkButton(
            stem_row, text="Install Demucs",
            command=self._install_demucs,
            fg_color=WARN, hover_color="#D4883A", text_color=BG_DARK,
            font=ctk.CTkFont("Segoe UI", 10, "bold"),
            corner_radius=6, width=110, height=24,
        )
        self._refresh_demucs_btn()
        # == Tone sliders ==
        SectionLabel(parent, "Quick Tone Overrides").pack(fill="x", **pad)
        sliders_frame = ctk.CTkFrame(parent, fg_color=BG_CARD, corner_radius=10)
        sliders_frame.pack(fill="x", **pad)
        sliders_frame.columnconfigure(0, weight=1)

        def _row(label, tip=""):
            s = LabeledSlider(sliders_frame, label)
            s.pack(fill="x", padx=14, pady=6)
            return s

        self._sl_debox       = _row("Room De-Box (340 Hz cut)")
        self._sl_compression = _row("Vocal Compression")
        self._sl_brightness  = _row("Air & Brightness (8.5 kHz)")
        self._sl_reverb      = _row("Studio Reverb (wet mix)")

        # == Export options ==
        SectionLabel(parent, "Export").pack(fill="x", **pad)
        exp_frame = ctk.CTkFrame(parent, fg_color=BG_CARD, corner_radius=10)
        exp_frame.pack(fill="x", **pad)

        self._export_video_var = tk.BooleanVar(value=True)
        self._export_audio_var = tk.BooleanVar(value=True)

        ctk.CTkCheckBox(
            exp_frame, text="Export Mastered Video (.mp4)",
            variable=self._export_video_var,
            font=ctk.CTkFont("Segoe UI", 12), text_color=TEXT_PRI,
            fg_color=ACCENT, hover_color=ACCENT2, checkmark_color=BG_DARK,
        ).pack(anchor="w", padx=14, pady=6)
        ctk.CTkCheckBox(
            exp_frame, text="Export Mastered Audio (.wav)",
            variable=self._export_audio_var,
            font=ctk.CTkFont("Segoe UI", 12), text_color=TEXT_PRI,
            fg_color=ACCENT, hover_color=ACCENT2, checkmark_color=BG_DARK,
        ).pack(anchor="w", padx=14, pady=(0, 10))

        # == Preview ==
        SectionLabel(parent, "Preview (15s Clip)").pack(fill="x", **pad)
        prev_frame = ctk.CTkFrame(parent, fg_color=BG_CARD, corner_radius=10)
        prev_frame.pack(fill="x", **pad)

        btn_row = ctk.CTkFrame(prev_frame, fg_color="transparent")
        btn_row.pack(fill="x", padx=14, pady=8)
        btn_row.columnconfigure((0, 1, 2), weight=1)

        self._prev_render_btn = ctk.CTkButton(
            btn_row, text="▶  Render Preview",
            command=self._render_preview,
            fg_color=ACCENT, hover_color=ACCENT2,
            font=ctk.CTkFont("Segoe UI", 12, "bold"),
            corner_radius=8,
        )
        self._prev_render_btn.grid(row=0, column=0, columnspan=2, sticky="ew", padx=(0, 4))

        self._stop_btn = ctk.CTkButton(
            btn_row, text="■ Stop",
            command=self._stop_preview,
            fg_color=DANGER, hover_color="#C0535D",
            font=ctk.CTkFont("Segoe UI", 12, "bold"),
            corner_radius=8, width=70,
        )
        self._stop_btn.grid(row=0, column=2, sticky="ew")

        ab_row = ctk.CTkFrame(prev_frame, fg_color="transparent")
        ab_row.pack(fill="x", padx=14, pady=(0, 8))
        ctk.CTkLabel(ab_row, text="A/B:", font=ctk.CTkFont("Segoe UI", 11),
                     text_color=TEXT_SEC).pack(side="left")
        self._ab_var = tk.StringVar(value="mastered")
        ctk.CTkRadioButton(ab_row, text="Raw",     variable=self._ab_var, value="raw",
                           command=self._ab_switch,
                           font=ctk.CTkFont("Segoe UI", 11), text_color=TEXT_PRI,
                           fg_color=ACCENT, hover_color=ACCENT2).pack(side="left", padx=8)
        ctk.CTkRadioButton(ab_row, text="Mastered", variable=self._ab_var, value="mastered",
                           command=self._ab_switch,
                           font=ctk.CTkFont("Segoe UI", 11), text_color=TEXT_PRI,
                           fg_color=ACCENT, hover_color=ACCENT2).pack(side="left")

        # == Process button ==
        self._process_btn = ctk.CTkButton(
            parent,
            text="🚀  Process & Export",
            command=self._start_processing,
            fg_color=ACCENT,
            hover_color=ACCENT2,
            font=ctk.CTkFont("Segoe UI", 14, "bold"),
            corner_radius=10,
            height=46,
        )
        self._process_btn.pack(fill="x", padx=4, pady=(10, 4))

        # == Progress bar ==
        self._progress_var = tk.DoubleVar(value=0.0)
        self._progress_bar = ctk.CTkProgressBar(
            parent,
            variable=self._progress_var,
            progress_color=PROGRESS_COLOR,
            fg_color=BG_CARD,
            height=8,
            corner_radius=4,
        )
        self._progress_bar.pack(fill="x", padx=4, pady=2)

    # ---- right panel: log ----
    def _build_right(self, parent):
        parent.rowconfigure(1, weight=1)
        parent.columnconfigure(0, weight=1)

        ctk.CTkLabel(
            parent, text="Status Log",
            font=ctk.CTkFont("Segoe UI", 12, "bold"),
            text_color=ACCENT,
        ).grid(row=0, column=0, sticky="w", padx=14, pady=(12, 4))

        self._log = StatusLog(parent)
        self._log.grid(row=1, column=0, sticky="nsew", padx=10, pady=(0, 10))

        # clear button
        ctk.CTkButton(
            parent, text="Clear Log", width=90,
            fg_color=BG_CARD, hover_color=DANGER, text_color=TEXT_SEC,
            font=ctk.CTkFont("Segoe UI", 10),
            command=lambda: (
                self._log.configure(state="normal"),
                self._log.delete("1.0", "end"),
                self._log.configure(state="disabled"),
            ),
            corner_radius=6,
        ).grid(row=2, column=0, sticky="e", padx=14, pady=(0, 10))

    # ------------------------------------------------------------------
    # Drag-and-drop support (Windows TkDnD or fallback)
    # ------------------------------------------------------------------

    def _bind_drop(self):
        try:
            self.drop_target_register("*")
            self.dnd_bind("<<Drop>>", self._on_drop)
        except Exception:
            pass  # TkinterDnD2 not installed — browse button still works

    def _on_drop(self, event):
        raw = event.data.strip("{}")
        path = raw.split("} {")[0] if "} {" in raw else raw
        self._set_input(path)

    # ------------------------------------------------------------------
    # File browse
    # ------------------------------------------------------------------

    def _browse(self):
        path = filedialog.askopenfilename(
            title="Select audio/video file",
            filetypes=[
                ("Media files", "*.mp4 *.mov *.wav *.mp3 *.m4a *.mkv *.avi"),
                ("All files", "*.*"),
            ],
        )
        if path:
            self._set_input(path)

    def _set_input(self, path: str):
        self._input_path = path
        name = Path(path).name
        self._drop_lbl.configure(text=f"📁  {name}", text_color=ACCENT2)
        self._status_var.set(f"Loaded: {name}")
        self._log.log(f"[Input] {path}")
        # reset preview & cached auto analysis
        self._raw_clip = None
        self._mastered_clip = None
        self._auto_profile = None
        self._progress_var.set(0.0)
        if self._mode_var.get() == "auto":
            self._run_auto_analyze()

    # ------------------------------------------------------------------
    # Auto Mode — Deep Acoustic Analysis
    # ------------------------------------------------------------------

    def _on_mode_change(self):
        if self._mode_var.get() == "auto" and self._input_path and self._auto_profile is None:
            self._run_auto_analyze()

    def _run_auto_analyze(self):
        if not self._input_path:
            messagebox.showwarning("No Input", "Please select an input file first.")
            return
        if self._analyzing or self._processing:
            return

        self._analyzing = True
        self._analyze_btn.configure(state="disabled", text="Analyzing…")
        self._status_var.set("Analyzing audio spectrum, dynamics & room acoustics…")

        def task():
            try:
                profile = audio_engine.analyze_file(
                    self._input_path,
                    log=self._log.log,
                )
                self._auto_profile = profile

                def apply_ui():
                    self._sl_debox.set(profile["debox_pct"])
                    self._sl_compression.set(profile["compression_pct"])
                    self._sl_brightness.set(profile["brightness_pct"])
                    self._sl_reverb.set(profile["reverb_pct"])
                    eng = "Demucs Stem" if profile["recommended_engine"] == "stem" else "Fast Chain"
                    self._status_var.set(
                        f"✓ Auto-tuned ({eng}): De-Box {int(profile['debox_pct'])}%, "
                        f"Comp {int(profile['compression_pct'])}%, "
                        f"Air {int(profile['brightness_pct'])}%, "
                        f"Reverb {int(profile['reverb_pct'])}%"
                    )

                self.after(0, apply_ui)
            except Exception as exc:
                msg = str(exc)
                self._log.log(f"[Auto ERROR] {msg}")
                self.after(0, lambda: self._status_var.set(f"Auto-analyze error: {msg[:70]}"))
            finally:
                self._analyzing = False
                self.after(0, lambda: self._analyze_btn.configure(state="normal", text="Analyze"))

        threading.Thread(target=task, daemon=True).start()

    # ------------------------------------------------------------------
    # Slider helpers
    # ------------------------------------------------------------------

    @property
    def _slider_values(self) -> dict:
        return {
            "debox_pct":       self._sl_debox.value,
            "compression_pct": self._sl_compression.value,
            "brightness_pct":  self._sl_brightness.value,
            "reverb_pct":      self._sl_reverb.value,
        }

    # ------------------------------------------------------------------
    # Processing — background thread
    # ------------------------------------------------------------------

    def _start_processing(self):
        if not self._input_path:
            messagebox.showwarning("No Input", "Please select an input file first.")
            return
        if self._processing:
            messagebox.showinfo("Busy", "Processing is already running.")
            return
        if not self._export_video_var.get() and not self._export_audio_var.get():
            messagebox.showwarning("Nothing to export",
                                   "Please tick at least one export option.")
            return

        self._processing = True
        self._process_btn.configure(state="disabled")
        self._progress_var.set(0.0)
        self._status_var.set("Processing… please wait.")

        output_dir = str(Path(self._input_path).parent / "Output")

        def task():
            try:
                mode = self._mode_var.get()
                auto_prof = self._auto_profile if mode == "auto" else None
                audio_engine.run_pipeline(
                    input_path=self._input_path,
                    output_dir=output_dir,
                    mode=mode,
                    **self._slider_values,
                    export_video=self._export_video_var.get(),
                    export_audio=self._export_audio_var.get(),
                    log=self._log.log,
                    progress=lambda v: self._progress_var.set(v),
                    auto_profile=auto_prof,
                )
                self.after(0, lambda: self._status_var.set(
                    f"✓ Done! Files saved to: {output_dir}"
                ))
            except Exception as exc:
                msg = str(exc)
                self._log.log(f"[ERROR] {msg}")
                self.after(0, lambda: self._status_var.set(f"Error: {msg[:80]}"))
                self.after(0, lambda: messagebox.showerror("Processing Error", msg))
            finally:
                self._processing = False
                self.after(0, lambda: self._process_btn.configure(state="normal"))

        threading.Thread(target=task, daemon=True).start()

    # ------------------------------------------------------------------
    # Preview
    # ------------------------------------------------------------------

    def _render_preview(self):
        if not self._input_path:
            messagebox.showwarning("No Input", "Select a file first.")
            return
        if not SD_AVAILABLE:
            messagebox.showwarning("sounddevice missing",
                                   "Install sounddevice for preview playback:\n"
                                   "pip install sounddevice")
            return
        if self._processing:
            messagebox.showinfo("Busy", "Wait for current processing to finish.")
            return

        self._prev_render_btn.configure(state="disabled", text="Rendering…")
        self._status_var.set("Rendering 15s preview…")

        def task():
            try:
                mode = self._mode_var.get()
                auto_prof = self._auto_profile if mode == "auto" else None
                raw, mastered, sr = audio_engine.render_preview(
                    input_path=self._input_path,
                    mode=mode,
                    **self._slider_values,
                    clip_seconds=15.0,
                    start_seconds=0.0,
                    log=self._log.log,
                    auto_profile=auto_prof,
                )
                self._raw_clip      = raw
                self._mastered_clip = mastered
                self._preview_sr    = sr
                self.after(0, lambda: self._status_var.set(
                    "Preview ready. Press A/B to compare."
                ))
                self.after(0, self._play_current_clip)
            except Exception as exc:
                msg = str(exc)
                self._log.log(f"[Preview ERROR] {msg}")
                self.after(0, lambda: self._status_var.set(f"Preview error: {msg[:80]}"))
            finally:
                self.after(0, lambda: self._prev_render_btn.configure(
                    state="normal", text="▶  Render Preview"
                ))

        threading.Thread(target=task, daemon=True).start()

    def _play_current_clip(self):
        if not SD_AVAILABLE:
            return
        self._stop_preview()
        clip = (
            self._mastered_clip if self._ab_var.get() == "mastered"
            else self._raw_clip
        )
        if clip is None:
            return
        try:
            sd.play(clip, self._preview_sr)
            self._status_var.set(
                f"Playing {self._ab_var.get()} clip… ({clip.shape[0]/self._preview_sr:.1f}s)"
            )
        except Exception as exc:
            self._log.log(f"[Playback] {exc}")

    def _stop_preview(self):
        if SD_AVAILABLE:
            try:
                sd.stop()
            except Exception:
                pass
        self._status_var.set("Playback stopped.")

    def _ab_switch(self):
        if self._raw_clip is not None:
            self._play_current_clip()

    # ------------------------------------------------------------------
    # Demucs in-app installer
    # ------------------------------------------------------------------

    def _refresh_demucs_btn(self):
        """Show or hide the Install Demucs button based on whether demucs is importable."""
        try:
            import demucs  # noqa
            self._demucs_btn.pack_forget()
            self._stem_radio.configure(state="normal")
        except ImportError:
            self._demucs_btn.pack(side="left", padx=(8, 0), anchor="w")
            self._stem_radio.configure(state="disabled")
            if self._mode_var.get() == "stem":
                self._mode_var.set("fast")

    def _install_demucs(self):
        """Install PyTorch (CPU) + demucs in a background thread with live log output."""
        self._demucs_btn.configure(state="disabled", text="Installing…")
        self._log.log("[Demucs] Starting install — this may take several minutes…")
        self._log.log("[Demucs] Downloading PyTorch CPU (~200 MB) + demucs (~50 MB)")
        self._status_var.set("Installing Demucs… see log for progress.")

        def task():
            steps = [
                (
                    "PyTorch (CPU)",
                    [sys.executable, "-m", "pip", "install",
                     "torch", "torchaudio",
                     "--index-url", "https://download.pytorch.org/whl/cpu"],
                ),
                (
                    "demucs",
                    [sys.executable, "-m", "pip", "install", "demucs"],
                ),
            ]

            import subprocess as sp
            success = True
            for label, cmd in steps:
                self._log.log(f"[Demucs] pip install {label}…")
                try:
                    proc = sp.Popen(
                        cmd,
                        stdout=sp.PIPE, stderr=sp.STDOUT,
                        text=True, bufsize=1,
                    )
                    for line in proc.stdout:
                        line = line.rstrip()
                        if line:
                            self._log.log(f"  {line}")
                    proc.wait()
                    if proc.returncode != 0:
                        self._log.log(
                            f"[ERROR] {label} install failed (exit {proc.returncode})"
                        )
                        success = False
                        break
                    self._log.log(f"[OK] {label} installed.")
                except Exception as exc:
                    self._log.log(f"[ERROR] {exc}")
                    success = False
                    break

            if success:
                self._log.log(
                    "[Demucs] ✓ Done! Split-Stem mode is now available."
                )
                self.after(0, lambda: self._status_var.set(
                    "✓ Demucs installed. Split-Stem mode is ready."
                ))
                self.after(0, self._refresh_demucs_btn)
            else:
                self._log.log(
                    "[Demucs] ✗ Install failed — see log above.\n"
                    "         Fast Mode still works fine."
                )
                self.after(0, lambda: self._status_var.set(
                    "Demucs install failed — Fast Mode still works."
                ))
                self.after(0, lambda: self._demucs_btn.configure(
                    state="normal", text="Retry Install"
                ))

        threading.Thread(target=task, daemon=True).start()


# ===================================================================
# Entry point
# ===================================================================

def main():
    try:
        app = StudioChainApp()
        app.mainloop()
    except Exception:
        import traceback
        err = traceback.format_exc()
        try:
            exe_dir = Path(sys.executable).parent if getattr(sys, "frozen", False) else Path(__file__).parent
            (exe_dir / "startup_error.log").write_text(err, encoding="utf-8")
        except Exception:
            pass
        try:
            import ctypes
            ctypes.windll.user32.MessageBoxW(
                0,
                f"StudioChain Acoustic failed to start:\n\n{err[-1200:]}",
                "StudioChain Acoustic — Startup Error",
                0x10,
            )
        except Exception:
            pass
        raise


if __name__ == "__main__":
    main()
