#!/usr/bin/env python3
"""
SUBCOLAB v3.1.6 — Subprocess-Isolated Colab T4 Audiobook Sync & Podcast Transcript Driver.

Architecture:
  The Jupyter kernel runs ONLY this lightweight pure-stdlib driver. It NEVER imports
  `torch`, `torchaudio`, `whisper`, `numpy`, or `pymupdf` inside the kernel process so a
  Linux OOM-kill (SIGKILL / -9) or native segfault (SIGSEGV / -11) can NEVER crash the
  Jupyter kernel or erase crash diagnostics.

  Each heavy stage runs in its own isolated `subprocess.run([sys.executable, worker_py, ...])`
  so exiting a stage frees 100% of its CPU RAM and CUDA VRAM before the next stage starts:
    - Stage PDF (optional): PyMuPDF / pypdf text extraction isolated from the kernel.
    - Stage A   (optional): 3-min intro probe using `openai-whisper` "base" (10x smaller
                            than "turbo", enough to locate Chapter 1 and detect language).
    - Stage B   (optional): `torchaudio.pipelines.MMS_FA` forced alignment loaded ALONE,
                            streaming audio in <= 30s slices via ffmpeg (no full 30-min
                            float32 buffer on CPU RAM), 30s/2s emission windows offloaded
                            to CPU, 60s sub-blocks + recursive trellis subdivision so
                            forced_align never exceeds MAX_TRELLIS_CELLS, torch.inference_mode().
    - Stage C   (fallback / audio-only / scanned PDF / Podcast): `openai-whisper` "turbo"
                            loaded ALONE directly onto CUDA (fp16=True).

  Memory & crash telemetry:
    - Logs /proc/meminfo MemAvailable MB and CUDA allocated/reserved MB before & after
      every model load and every chunk.
    - Tees subprocess stdout+stderr live to a log file and keeps the last 30 lines.
    - On non-zero exit (-9 SIGKILL / OOM, -11 SIGSEGV, etc.), immediately emits the
      exact returncode, signal meaning, free RAM, and last 30 lines of worker output.
    - Emits explicit `@@SUBCOLAB_MMS_FA_FALLBACK@@` reason whenever Stage B skips or
      falls back to Stage C, plus compact `@@SUBCOLAB_SYNC_SUMMARY@@` before completion.

Strictly ZERO Gemini API usage.
Zero CTranslate2 / PyAV / torchaudio.load / torchaudio.save / torchaudio.info / third-party aligners.
"""

import collections
import difflib
import html
import json
import math
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time
import traceback
import xml.etree.ElementTree as ET
import zipfile
from urllib.parse import unquote

SCANNED_PDF_MIN_CHARS_PER_PAGE = 50
SAMPLE_RATE_HZ = 16000
WINDOW_SECONDS = 30.0
WINDOW_OVERLAP_SECONDS = 2.0
INTRO_PROBE_SECONDS = 180.0
INTRO_PROBE_MODEL = "base"
FULL_WHISPER_MODEL = "turbo"
MAX_TAIL_LINES = 30

TAG_STATUS = "@@SUBCOLAB_STATUS@@"
TAG_HEARTBEAT = "@@SUBCOLAB_HEARTBEAT@@"
TAG_SCANNED = "@@SUBCOLAB_SCANNED_PDF_FALLBACK@@"
TAG_CTC_STATUS = "@@SUBCOLAB_CTC_STATUS@@"
TAG_MMS_FALLBACK = "@@SUBCOLAB_MMS_FA_FALLBACK@@"
TAG_SYNC_SUMMARY = "@@SUBCOLAB_SYNC_SUMMARY@@"
TAG_READY = "@@SUBCOLAB_SYNC_RESULT_READY@@"
TAG_ERROR = "@@SUBCOLAB_ERROR@@"

# Avoid headless Colab userdata.get('HF_TOKEN') timeout warnings and telemetry overhead.
os.environ.setdefault("HF_HUB_DISABLE_TELEMETRY", "1")
os.environ.setdefault("HF_HUB_DISABLE_IMPLICIT_TOKEN", "1")

_current_stage = "INIT"

_SCRIPT_STYLE_RE = re.compile(r"<(script|style|head|noscript|svg)[^>]*>[\s\S]*?</\1>", re.I)
_BLOCK_TAG_RE = re.compile(r"</?(p|div|br|h[1-6]|li|tr|blockquote|section|article|hr)[^>]*>", re.I)
_ANY_TAG_RE = re.compile(r"<[^>]+>")
_WS_RE = re.compile(r"\s+")
_SENT_SPLIT_RE = re.compile(r"(?<=[.!?…])\s+(?=[\"'“‘(\[]?[A-Z0-9])")


# ---------------------------------------------------------------------------
# Embedded self-contained subprocess worker scripts
# ---------------------------------------------------------------------------

COMMON_UTILS_SCRIPT = r'''#!/usr/bin/env python3
import gc
import json
import math
import os
import re
import subprocess
import sys
import unicodedata

SAMPLE_RATE_HZ = 16000
TAG_STATUS = "@@SUBCOLAB_STATUS@@"
TAG_HEARTBEAT = "@@SUBCOLAB_HEARTBEAT@@"
TAG_ERROR = "@@SUBCOLAB_ERROR@@"
_WS_RE = re.compile(r"\s+")

os.environ.setdefault("HF_HUB_DISABLE_TELEMETRY", "1")
os.environ.setdefault("HF_HUB_DISABLE_IMPLICIT_TOKEN", "1")


def log_status(msg: str) -> None:
    print(f"{TAG_STATUS} {msg}", flush=True)


def set_stage(stage: str) -> None:
    print(f"STAGE={stage}", flush=True)


def safe_finite_float(val, fallback: float = 0.0) -> float:
    try:
        f = float(val)
        return f if math.isfinite(f) else fallback
    except (TypeError, ValueError):
        return fallback


def sanitize_json_payload(obj):
    if isinstance(obj, float):
        return safe_finite_float(obj, 0.0)
    if isinstance(obj, dict):
        return {str(k): sanitize_json_payload(v) for k, v in obj.items()}
    if isinstance(obj, (list, tuple)):
        return [sanitize_json_payload(v) for v in obj]
    return obj


def read_ram_available_mb() -> float:
    try:
        avail_kb = None
        free_kb = None
        with open("/proc/meminfo", "r", encoding="utf-8", errors="ignore") as f:
            for line in f:
                if line.startswith("MemAvailable:"):
                    parts = line.split()
                    if len(parts) >= 2:
                        avail_kb = float(parts[1])
                        break
                elif line.startswith("MemFree:") and free_kb is None:
                    parts = line.split()
                    if len(parts) >= 2:
                        free_kb = float(parts[1])
        kb = avail_kb if avail_kb is not None else free_kb
        if kb is not None:
            return round(kb / 1024.0, 1)
    except Exception:
        pass
    return -1.0


def read_cuda_memory_mb(torch_mod=None) -> tuple[float, float]:
    try:
        t = torch_mod
        if t is None and "torch" in sys.modules:
            t = sys.modules["torch"]
        if t is not None and t.cuda.is_available():
            alloc_mb = t.cuda.memory_allocated() / (1024.0 * 1024.0)
            resv_mb = t.cuda.memory_reserved() / (1024.0 * 1024.0)
            return round(alloc_mb, 1), round(resv_mb, 1)
    except Exception:
        pass
    return 0.0, 0.0


def log_mem_telemetry(label: str, torch_mod=None) -> None:
    ram_mb = read_ram_available_mb()
    alloc_mb, resv_mb = read_cuda_memory_mb(torch_mod)
    print(
        f"[mem] {label} | ram_avail_mb={ram_mb:.1f} | "
        f"vram_alloc_mb={alloc_mb:.1f} | vram_reserved_mb={resv_mb:.1f}",
        flush=True,
    )


def release_memory(torch_mod=None) -> None:
    gc.collect()
    try:
        t = torch_mod
        if t is None and "torch" in sys.modules:
            t = sys.modules["torch"]
        if t is not None and t.cuda.is_available():
            t.cuda.empty_cache()
    except Exception:
        pass


def run_pip(packages: list[str]) -> bool:
    cmd = [
        sys.executable,
        "-m",
        "pip",
        "install",
        "-q",
        "--no-input",
        "--disable-pip-version-check",
        "--prefer-binary",
    ] + packages
    print(f"[pip] running: {' '.join(cmd)}", flush=True)
    res = subprocess.run(cmd, check=False, capture_output=True, text=True)
    if res.returncode != 0:
        err_tail = (res.stderr or res.stdout or "").strip()[-1500:]
        print(f"[pip] FAILED (exit={res.returncode}) for {packages}:\n{err_tail}", file=sys.stderr, flush=True)
        return False
    return True


def ensure_openai_whisper():
    try:
        import whisper
        return whisper
    except ImportError:
        set_stage("INSTALL")
        log_status("Installing openai-whisper for native PyTorch GPU transcription…")
        if not run_pip(["openai-whisper"]):
            raise RuntimeError("pip install openai-whisper failed on Colab runtime.")
        import whisper
        return whisper


def probe_media_duration_sec(path: str) -> float:
    cmd = [
        "ffprobe",
        "-v",
        "error",
        "-show_entries",
        "format=duration",
        "-of",
        "default=noprint_wrappers=1:nokey=1",
        path,
    ]
    res = subprocess.run(cmd, check=False, capture_output=True, text=True)
    if res.returncode == 0 and res.stdout.strip():
        try:
            d = float(res.stdout.strip())
            if math.isfinite(d) and d > 0:
                return d
        except ValueError:
            pass
    return 0.0


def decode_audio_to_float32_np(path: str, max_seconds: float | None = None, start_seconds: float = 0.0):
    """
    Decode audio (or a bounded slice) directly to a writable 16 kHz mono float32 NumPy array
    via ffmpeg stdout pipe. Zero PyAV or TorchCodec dependency across Python 3.13 / CUDA 13.
    """
    import numpy as np

    cmd = ["ffmpeg", "-nostdin", "-loglevel", "error"]
    if start_seconds and start_seconds > 0:
        cmd += ["-ss", f"{start_seconds:.3f}"]
    cmd += ["-i", path]
    if max_seconds is not None and max_seconds > 0:
        cmd += ["-t", f"{max_seconds:.3f}"]
    cmd += ["-f", "f32le", "-ac", "1", "-ar", "16000", "pipe:1"]

    res = subprocess.run(cmd, check=False, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if res.returncode != 0:
        err_tail = (res.stderr.decode("utf-8", errors="ignore") if res.stderr else "").strip()[-800:]
        raise RuntimeError(f"ffmpeg decode failed (exit={res.returncode}) for {path}: {err_tail}")

    pcm = res.stdout or b""
    audio_np = np.frombuffer(pcm, dtype=np.float32).copy()
    if audio_np.size == 0:
        raise RuntimeError(f"Decoded audio is empty (0 samples) for {path}.")
    return audio_np


def normalize_for_mms_fa(text: str) -> str:
    if not text:
        return ""
    folded = (
        text.replace("\u2019", "'")
        .replace("\u2018", "'")
        .replace("\u2032", "'")
        .replace("\u2014", " ")
        .replace("\u2013", " ")
        .replace("-", " ")
    )
    nfkd = unicodedata.normalize("NFKD", folded)
    no_accents = "".join(ch for ch in nfkd if not unicodedata.combining(ch))
    cleaned = re.sub(r"[^a-z' ]+", " ", no_accents.lower())
    return _WS_RE.sub(" ", cleaned).strip()


def interpolate_missing_sentence_timings(
    chunk_sents: list[dict],
    sent_times: dict[int, list[float]],
    chunk_start_ms: float,
    chunk_end_ms: float,
) -> list[dict]:
    count = len(chunk_sents)
    if count == 0:
        return []
    safe_start = safe_finite_float(chunk_start_ms, 0.0)
    safe_end = max(safe_start, safe_finite_float(chunk_end_ms, safe_start))
    out: list[dict] = []
    for i, s in enumerate(chunk_sents):
        if i in sent_times:
            s_ms, e_ms, conf = sent_times[i]
            s_ms = safe_finite_float(s_ms, safe_start)
            e_ms = max(s_ms, safe_finite_float(e_ms, s_ms))
            conf = max(0.0, min(1.0, safe_finite_float(conf, 0.5)))
        else:
            prev_i = next((j for j in range(i - 1, -1, -1) if j in sent_times), None)
            next_i = next((j for j in range(i + 1, count) if j in sent_times), None)
            if prev_i is not None and next_i is not None and next_i > prev_i:
                t_left = safe_finite_float(sent_times[prev_i][1], safe_start)
                t_right = max(t_left, safe_finite_float(sent_times[next_i][0], t_left))
                frac = float(i - prev_i) / float(next_i - prev_i)
                s_ms = t_left + (t_right - t_left) * frac
                e_ms = min(t_right, s_ms + 300.0)
            elif prev_i is not None:
                t_left = safe_finite_float(sent_times[prev_i][1], safe_start)
                s_ms = t_left
                e_ms = max(s_ms, min(safe_end, s_ms + 300.0))
            elif next_i is not None:
                t_right = safe_finite_float(sent_times[next_i][0], safe_start)
                e_ms = t_right
                s_ms = max(safe_start, e_ms - 300.0)
            else:
                frac = float(i) / float(max(count, 1))
                s_ms = safe_start + (safe_end - safe_start) * frac
                e_ms = max(s_ms, min(safe_end, s_ms + 300.0))
            conf = 0.0

        out.append(
            {
                "id": s["id"],
                "chapterIndex": s["chapterIndex"],
                "sentenceIndex": s["sentenceIndex"],
                "text": s["text"],
                "pageIndex": s.get("pageIndex"),
                "bbox": s.get("bbox"),
                "startMs": int(round(safe_finite_float(s_ms, 0.0))),
                "endMs": int(round(max(safe_finite_float(s_ms, 0.0), safe_finite_float(e_ms, 0.0)))),
                "confidence": round(max(0.0, min(1.0, safe_finite_float(conf, 0.0))), 3),
            }
        )
    return out


def write_json_strict(path: str, payload: dict) -> None:
    clean = sanitize_json_payload(payload)
    os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(clean, f, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
'''

STAGE_PREFLIGHT_SCRIPT = r'''#!/usr/bin/env python3
"""Lightweight isolated CUDA/torch probe so the Jupyter kernel never imports torch."""
import json
import sys

def main() -> int:
    out_path = sys.argv[1]
    import torch
    cuda_avail = bool(torch.cuda.is_available())
    cuda_ver = getattr(torch.version, "cuda", None) or "none"
    gpu_name = torch.cuda.get_device_name(0) if cuda_avail else "NONE"
    info = {
        "torchVersion": str(torch.__version__),
        "cudaVersion": str(cuda_ver),
        "cudaAvailable": cuda_avail,
        "gpuName": str(gpu_name),
    }
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(info, f)
    print(
        f"[preflight] torch={info['torchVersion']} cuda={info['cudaVersion']} "
        f"cuda_available={cuda_avail} gpu={gpu_name}",
        flush=True,
    )
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
'''

STAGE_PDF_EXTRACT_SCRIPT = r'''#!/usr/bin/env python3
"""Isolated PDF sentence extraction (pymupdf primary, pypdf fallback)."""
import json
import re
import sys
import traceback

from _subcolab_common import log_mem_telemetry, log_status, run_pip, safe_finite_float, set_stage, write_json_strict

SCANNED_PDF_MIN_CHARS_PER_PAGE = 50
_WS_RE = re.compile(r"\s+")
_SENT_SPLIT_RE = re.compile(r"(?<=[.!?…])\s+(?=[\"'“‘(\[]?[A-Z0-9])")


def split_sentences(text: str, chapter_idx: int, page_idx=None, bbox=None) -> list[dict]:
    out = []
    idx = 0
    for line in text.splitlines():
        line = _WS_RE.sub(" ", line).strip()
        if not line:
            continue
        parts = [line] if len(line) <= 140 else [p.strip() for p in _SENT_SPLIT_RE.split(line) if p.strip()]
        for part in parts:
            if not part:
                continue
            out.append(
                {
                    "id": f"c{chapter_idx}_s{idx}",
                    "chapterIndex": chapter_idx,
                    "sentenceIndex": idx,
                    "text": part,
                    "pageIndex": page_idx,
                    "bbox": bbox,
                }
            )
            idx += 1
    return out


def main() -> int:
    pdf_path, out_path = sys.argv[1], sys.argv[2]
    set_stage("EXTRACT_TEXT")
    log_mem_telemetry("pdf_extract_start")

    fitz = None
    try:
        import fitz
    except ImportError:
        set_stage("INSTALL")
        log_status("Installing PyMuPDF for PDF text + bbox extraction…")
        run_pip(["pymupdf"])
        try:
            import fitz
        except ImportError:
            log_status("PyMuPDF unavailable — falling back to pypdf.")
            fitz = None

    if fitz is not None:
        doc = fitz.open(pdf_path)
        try:
            page_count = len(doc)
            total_chars = 0
            entries = []
            for p_idx in range(page_count):
                page = doc[p_idx]
                rect = page.rect
                pw = max(float(rect.width), 1.0)
                ph = max(float(rect.height), 1.0)
                blocks = page.get_text("blocks") or []
                p_sent_idx = 0
                for blk in blocks:
                    if len(blk) < 5:
                        continue
                    x0, y0, x1, y1, text = blk[0], blk[1], blk[2], blk[3], blk[4]
                    cleaned = _WS_RE.sub(" ", str(text or "")).strip()
                    if not cleaned:
                        continue
                    total_chars += len(re.sub(r"\s+", "", cleaned))
                    bbox = [
                        safe_finite_float(max(0.0, min(1.0, float(x0) / pw)), 0.0),
                        safe_finite_float(max(0.0, min(1.0, float(y0) / ph)), 0.0),
                        safe_finite_float(max(0.0, min(1.0, float(x1) / pw)), 1.0),
                        safe_finite_float(max(0.0, min(1.0, float(y1) / ph)), 1.0),
                    ]
                    if bbox[2] <= bbox[0] or bbox[3] <= bbox[1]:
                        bbox = None
                    parts = [cleaned] if len(cleaned) <= 140 else [p.strip() for p in _SENT_SPLIT_RE.split(cleaned) if p.strip()]
                    for part in parts:
                        entries.append(
                            {
                                "id": f"p{p_idx}_s{p_sent_idx}",
                                "chapterIndex": p_idx,
                                "sentenceIndex": p_sent_idx,
                                "text": part,
                                "pageIndex": p_idx,
                                "bbox": bbox,
                            }
                        )
                        p_sent_idx += 1
            avg_chars = (total_chars / page_count) if page_count > 0 else 0.0
            is_scanned = page_count > 0 and avg_chars < SCANNED_PDF_MIN_CHARS_PER_PAGE
            notice = (
                f"Scanned PDF detected ({avg_chars:.1f} chars/page < {SCANNED_PDF_MIN_CHARS_PER_PAGE}). Switched automatically to Whisper Turbo."
                if is_scanned
                else ""
            )
            write_json_strict(out_path, {"sentences": [] if is_scanned else entries, "isScanned": is_scanned, "notice": notice})
            log_mem_telemetry("pdf_extract_done")
            return 0
        finally:
            doc.close()

    try:
        from pypdf import PdfReader
    except ImportError:
        set_stage("INSTALL")
        if not run_pip(["pypdf"]):
            raise RuntimeError("Failed to install both pymupdf and pypdf on Colab runtime.")
        from pypdf import PdfReader

    reader = PdfReader(pdf_path)
    page_count = len(reader.pages)
    total_chars = 0
    entries = []
    for p_idx, page in enumerate(reader.pages):
        txt = page.extract_text() or ""
        total_chars += len(re.sub(r"\s+", "", txt))
        entries.extend(split_sentences(txt, chapter_idx=p_idx, page_idx=p_idx, bbox=None))
    avg_chars = (total_chars / page_count) if page_count > 0 else 0.0
    is_scanned = page_count > 0 and avg_chars < SCANNED_PDF_MIN_CHARS_PER_PAGE
    notice = (
        f"Scanned PDF detected ({avg_chars:.1f} chars/page < {SCANNED_PDF_MIN_CHARS_PER_PAGE}). Switched automatically to Whisper Turbo."
        if is_scanned
        else "PDF aligned with pypdf fallback (text highlight boxes unavailable)."
    )
    write_json_strict(out_path, {"sentences": [] if is_scanned else entries, "isScanned": is_scanned, "notice": notice})
    log_mem_telemetry("pdf_extract_done")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception:
        traceback.print_exc(file=sys.stderr)
        sys.stderr.flush()
        raise SystemExit(1)
'''

STAGE_A_INTRO_PROBE_SCRIPT = r'''#!/usr/bin/env python3
"""
Stage A (isolated subprocess): 3-minute intro probe using `openai-whisper` "base".
10x smaller RAM/VRAM than "turbo"; exits immediately after writing intro JSON so
100% of CPU RAM and CUDA VRAM are freed before Stage B (`MMS_FA`) loads.
"""
import json
import sys
import traceback

from _subcolab_common import (
    _WS_RE,
    decode_audio_to_float32_np,
    ensure_openai_whisper,
    log_mem_telemetry,
    log_status,
    release_memory,
    safe_finite_float,
    set_stage,
    write_json_strict,
)


def main() -> int:
    cfg_path, out_path = sys.argv[1], sys.argv[2]
    with open(cfg_path, "r", encoding="utf-8") as f:
        cfg = json.load(f)

    audio_path = cfg["audioPath"]
    device = cfg.get("device", "cuda")
    lang_hint = (cfg.get("languageHint") or "").strip() or None
    max_sec = float(cfg.get("maxSeconds", 180.0))

    import torch

    set_stage("STAGE_A_INTRO")
    log_mem_telemetry("stage_a_before_model_load", torch)
    whisper = ensure_openai_whisper()
    log_status("Stage A: loading lightweight Whisper base for 3-min intro probe…")
    model = whisper.load_model("base", device=device)
    log_mem_telemetry("stage_a_after_model_load", torch)

    use_fp16 = bool(device == "cuda" and torch.cuda.is_available())
    audio_np = decode_audio_to_float32_np(audio_path, max_seconds=max_sec)
    log_mem_telemetry("stage_a_after_decode", torch)

    try:
        with torch.inference_mode():
            result = model.transcribe(
                audio_np,
                language=lang_hint,
                fp16=use_fp16,
                condition_on_previous_text=False,
                verbose=False,
            )
        detected_lang = str(result.get("language") or "").strip() or (lang_hint or "")
        entries = []
        for idx, seg in enumerate(result.get("segments") or []):
            txt = _WS_RE.sub(" ", str(seg.get("text") or "")).strip()
            if not txt:
                continue
            s_sec = safe_finite_float(seg.get("start"), 0.0)
            e_sec = max(s_sec, safe_finite_float(seg.get("end"), s_sec))
            entries.append(
                {
                    "id": f"intro_{idx}",
                    "text": txt,
                    "startMs": int(round(s_sec * 1000.0)),
                    "endMs": int(round(e_sec * 1000.0)),
                }
            )
        write_json_strict(out_path, {"entries": entries, "detectedLanguage": detected_lang})
        log_status(f"Stage A complete ({len(entries)} intro lines, lang={detected_lang or 'auto'}).")
    finally:
        del audio_np, model
        release_memory(torch)
        log_mem_telemetry("stage_a_after_cleanup", torch)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception:
        traceback.print_exc(file=sys.stderr)
        sys.stderr.flush()
        raise SystemExit(1)
'''

STAGE_B_MMS_ALIGN_SCRIPT = r'''#!/usr/bin/env python3
"""
Stage B (isolated subprocess): `torchaudio.pipelines.MMS_FA` forced alignment loaded ALONE.
- Streams audio in <= 30s slices via ffmpeg (never allocates a full 30-min float32 buffer on CPU RAM).
- Computes wav2vec2 emissions in <= 30s windows with 2s overlap under `torch.inference_mode()`.
- Bounds `forced_align` Viterbi trellis size by partitioning oversized chunks into sub-blocks.
"""
import json
import os
import sys
import traceback

from _subcolab_common import (
    SAMPLE_RATE_HZ,
    decode_audio_to_float32_np,
    interpolate_missing_sentence_timings,
    log_mem_telemetry,
    log_status,
    normalize_for_mms_fa,
    probe_media_duration_sec,
    release_memory,
    safe_finite_float,
    set_stage,
    write_json_strict,
)

WINDOW_SECONDS = 30.0
WINDOW_OVERLAP_SECONDS = 2.0
SUB_BLOCK_SECONDS = 60.0  # 60s * 50Hz = 3,000 frames; ~950 tokens -> ~2.85M cells (5.6x under MAX_TRELLIS_CELLS).
MAX_TRELLIS_CELLS = 16_000_000  # ~64 MB float32 upper bound for forced_align.
MAX_SUBDIVIDE_DEPTH = 4


def compute_chunk_emissions_streaming(
    audio_path: str,
    model,
    device,
    torchaudio_mod,
    target_sr: int,
    block_start_sec: float,
    block_duration_sec: float,
    chunk_label: str,
):
    """
    Decodes strictly <= 30s windows directly via `ffmpeg -ss <t> -t 30.0` so full chunk PCM
    is never duplicated in CPU RAM. Moves each window emission immediately to CPU.
    """
    import torch

    ov_sec = WINDOW_OVERLAP_SECONDS
    win_sec = min(WINDOW_SECONDS, 30.0)
    step_sec = max(5.0, win_sec - 2.0 * ov_sec)
    block_end_sec = block_start_sec + block_duration_sec

    cpu_slices = []
    cur_sec = block_start_sec
    win_idx = 0
    est_windows = max(1, int((block_duration_sec + step_sec - 0.01) // step_sec))

    while cur_sec < block_end_sec:
        req_len = min(win_sec, block_end_sec - cur_sec)
        if req_len < 0.25:
            break
        seg_np = decode_audio_to_float32_np(audio_path, max_seconds=req_len, start_seconds=cur_sec)
        try:
            with torch.inference_mode():
                wav = torch.from_numpy(seg_np).unsqueeze(0)
                if target_sr != SAMPLE_RATE_HZ:
                    wav = torchaudio_mod.functional.resample(wav, SAMPLE_RATE_HZ, target_sr)
                wav = wav.to(device)
                if device.type == "cuda":
                    wav = wav.half()
                em, _ = model(wav)
                em_cpu = torch.log_softmax(em.float(), dim=-1).cpu()
                del wav, em
        finally:
            del seg_np

        n_frames = int(em_cpu.shape[1])
        is_first = cur_sec <= block_start_sec + 1e-3
        is_last = (cur_sec + req_len) >= (block_end_sec - 1e-3)
        trim_left = 0 if is_first else int(round((ov_sec / max(req_len, 0.001)) * n_frames))
        trim_right = 0 if is_last else int(round((ov_sec / max(req_len, 0.001)) * n_frames))
        keep_end = max(trim_left + 1, n_frames - trim_right)
        cpu_slices.append(em_cpu[:, trim_left:keep_end, :])

        win_idx += 1
        if win_idx == 1 or is_last:
            log_status(f"CTC emissions {chunk_label} window {win_idx}/{est_windows}…")

        if is_last:
            break
        cur_sec += step_sec

    if not cpu_slices:
        return None
    return torch.cat(cpu_slices, dim=1)


def align_block_bounded(
    emission,
    chunk_sents,
    dictionary,
    block_start_ms: float,
    block_end_ms: float,
    torchaudio_mod,
    skip_reasons: list[str] | None = None,
    _depth: int = 0,
):
    import torch

    def _record_skip(reason: str) -> None:
        if skip_reasons is not None and len(skip_reasons) < 12 and reason not in skip_reasons:
            skip_reasons.append(reason)

    num_frames = int(emission.shape[1])
    block_dur_ms = max(1.0, block_end_ms - block_start_ms)
    frame_dur_ms = block_dur_ms / float(max(num_frames, 1))

    words: list[str] = []
    word_owner: list[int] = []
    for local_si, s in enumerate(chunk_sents):
        cleaned = normalize_for_mms_fa(s["text"])
        for w in cleaned.split():
            filtered = "".join(ch for ch in w if ch in dictionary)
            if filtered:
                words.append(filtered)
                word_owner.append(local_si)

    sent_times: dict[int, list[float]] = {}
    if not words:
        _record_skip("no_valid_dict_words")
        return interpolate_missing_sentence_timings(chunk_sents, sent_times, block_start_ms, block_end_ms), False

    tokens = [dictionary[ch] for w in words for ch in w]
    trellis_cells = num_frames * len(tokens)
    if (trellis_cells > MAX_TRELLIS_CELLS or len(tokens) >= num_frames) and _depth < MAX_SUBDIVIDE_DEPTH:
        if len(chunk_sents) >= 2 and num_frames >= 8:
            mid_frame = max(1, num_frames // 2)
            mid_sent = max(1, len(chunk_sents) // 2)
            mid_ms = block_start_ms + mid_frame * frame_dur_ms
            left_entries, left_used = align_block_bounded(
                emission[:, :mid_frame, :],
                chunk_sents[:mid_sent],
                dictionary,
                block_start_ms,
                mid_ms,
                torchaudio_mod,
                skip_reasons=skip_reasons,
                _depth=_depth + 1,
            )
            right_entries, right_used = align_block_bounded(
                emission[:, mid_frame:, :],
                chunk_sents[mid_sent:],
                dictionary,
                mid_ms,
                block_end_ms,
                torchaudio_mod,
                skip_reasons=skip_reasons,
                _depth=_depth + 1,
            )
            return left_entries + right_entries, bool(left_used or right_used)

    if 0 < len(tokens) < num_frames and trellis_cells <= MAX_TRELLIS_CELLS:
        try:
            with torch.inference_mode():
                targets = torch.tensor([tokens], dtype=torch.int32)
                alignments, scores = torchaudio_mod.functional.forced_align(emission, targets, blank=0)
                token_spans = torchaudio_mod.functional.merge_tokens(alignments[0], scores[0])
            tok_pos = 0
            for w_idx, w in enumerate(words):
                w_len = len(w)
                if w_len == 0 or tok_pos >= len(token_spans):
                    continue
                end_pos = min(len(token_spans) - 1, tok_pos + w_len - 1)
                s_ms = block_start_ms + safe_finite_float(token_spans[tok_pos].start, 0.0) * frame_dur_ms
                e_ms = block_start_ms + safe_finite_float(token_spans[end_pos].end, 0.0) * frame_dur_ms
                score_val = safe_finite_float(token_spans[tok_pos].score, 0.5)
                owner = word_owner[w_idx]
                if owner not in sent_times:
                    sent_times[owner] = [s_ms, max(s_ms, e_ms), score_val]
                else:
                    sent_times[owner][1] = max(sent_times[owner][1], e_ms)
                tok_pos += w_len
            del targets, alignments, scores, token_spans
            if not sent_times:
                _record_skip("empty_token_spans")
        except Exception as exc:
            err_msg = f"forced_align_error={type(exc).__name__}: {exc}"
            _record_skip(err_msg)
            print(f"[align] {err_msg}", flush=True)
            traceback.print_exc(file=sys.stderr)
            sys.stderr.flush()
    elif trellis_cells > MAX_TRELLIS_CELLS:
        reason = f"oversized_trellis({num_frames}x{len(tokens)}={trellis_cells}>{MAX_TRELLIS_CELLS})"
        _record_skip(reason)
        print(f"[align] skipping {reason}; interpolating safely.", flush=True)
    elif len(tokens) >= num_frames:
        reason = f"tokens_exceed_frames(tokens={len(tokens)}>=frames={num_frames})"
        _record_skip(reason)
        print(f"[align] skipping {reason}; interpolating safely.", flush=True)

    entries = interpolate_missing_sentence_timings(chunk_sents, sent_times, block_start_ms, block_end_ms)
    return entries, bool(sent_times)


def main() -> int:
    cfg_path, out_path = sys.argv[1], sys.argv[2]
    with open(cfg_path, "r", encoding="utf-8") as f:
        cfg = json.load(f)

    audio_chunks = cfg["audioChunks"]
    active_sents = cfg["sentences"]
    device_str = cfg.get("device", "cuda")

    import torch
    import torchaudio

    if not (
        hasattr(torchaudio, "pipelines")
        and hasattr(torchaudio.pipelines, "MMS_FA")
        and hasattr(torchaudio, "functional")
        and hasattr(torchaudio.functional, "forced_align")
        and hasattr(torchaudio.functional, "merge_tokens")
    ):
        raise RuntimeError("torchaudio MMS_FA / forced_align / merge_tokens API unavailable.")

    set_stage("STAGE_B_MMS_FA")
    log_mem_telemetry("stage_b_before_model_load", torch)
    bundle = torchaudio.pipelines.MMS_FA
    device = torch.device(device_str if (device_str == "cuda" and torch.cuda.is_available()) else "cpu")
    log_status(f"Stage B: loading MMS_FA alone ({device}, <=30s streaming windows, 60s sub-blocks)…")
    with torch.inference_mode():
        model = bundle.get_model().to(device)
        if device.type == "cuda":
            model = model.half()
        model.eval()
    dictionary = bundle.get_dict()
    target_sr = int(bundle.sample_rate or SAMPLE_RATE_HZ)
    log_mem_telemetry("stage_b_after_model_load", torch)

    aligned_entries: list[dict] = []
    chunk_bounds: list[dict] = []
    used_ctc = False
    sent_cursor = 0
    aligned_blocks = 0
    total_blocks = 0
    skip_reasons: list[str] = []

    try:
        for c_idx, chunk in enumerate(audio_chunks):
            path = chunk["path"]
            offset_ms = max(0, int(chunk.get("offsetMs", 0)))
            if not os.path.exists(path) or sent_cursor >= len(active_sents):
                continue

            dur_sec = float(chunk.get("durationMs", 0)) / 1000.0
            if dur_sec <= 0:
                dur_sec = probe_media_duration_sec(path)
            if dur_sec <= 0:
                dur_sec = 1800.0
            chunk_dur_ms = int(round(dur_sec * 1000.0))
            chunk_end_ms = offset_ms + chunk_dur_ms
            chunk_bounds.append(
                {
                    "path": path,
                    "offsetMs": offset_ms,
                    "durationMs": chunk_dur_ms,
                }
            )
            log_status(
                f"Stage B chunk {c_idx + 1}/{len(audio_chunks)}: "
                f"chunk_start_ms={offset_ms} chunk_dur_ms={chunk_dur_ms} chunk_end_ms={chunk_end_ms}"
            )

            block_start = 0.0
            block_idx = 0
            while block_start < dur_sec and sent_cursor < len(active_sents):
                block_dur = min(SUB_BLOCK_SECONDS, dur_sec - block_start)
                if block_dur < 0.5:
                    break
                total_blocks += 1
                block_label = f"chunk {c_idx + 1}/{len(audio_chunks)} blk {block_idx + 1}"

                est_words = max(25, int((block_dur / 60.0) * 185))
                block_sents: list[dict] = []
                w_count = 0
                while sent_cursor + len(block_sents) < len(active_sents) and w_count < est_words:
                    s = active_sents[sent_cursor + len(block_sents)]
                    block_sents.append(s)
                    w_count += max(1, len(s["text"].split()))
                if not block_sents:
                    break

                emission = compute_chunk_emissions_streaming(
                    audio_path=path,
                    model=model,
                    device=device,
                    torchaudio_mod=torchaudio,
                    target_sr=target_sr,
                    block_start_sec=block_start,
                    block_duration_sec=block_dur,
                    chunk_label=block_label,
                )
                release_memory(torch)
                if emission is None or int(emission.shape[1]) == 0:
                    if "empty_emission" not in skip_reasons:
                        skip_reasons.append("empty_emission")
                    block_start += block_dur
                    block_idx += 1
                    continue

                b_start_ms = float(offset_ms) + block_start * 1000.0
                b_end_ms = min(float(chunk_end_ms), float(offset_ms) + (block_start + block_dur) * 1000.0)
                if b_end_ms <= b_start_ms:
                    block_start += block_dur
                    block_idx += 1
                    continue
                block_entries, block_used = align_block_bounded(
                    emission=emission,
                    chunk_sents=block_sents,
                    dictionary=dictionary,
                    block_start_ms=b_start_ms,
                    block_end_ms=b_end_ms,
                    torchaudio_mod=torchaudio,
                    skip_reasons=skip_reasons,
                )
                del emission
                release_memory(torch)

                # Hard per-chunk bounds clamp so no entry can drift outside [offset_ms, chunk_end_ms].
                for ent in block_entries:
                    s_clamped = max(offset_ms, min(chunk_end_ms, int(ent.get("startMs", offset_ms))))
                    e_clamped = max(s_clamped, min(chunk_end_ms, int(ent.get("endMs", s_clamped))))
                    ent["startMs"] = s_clamped
                    ent["endMs"] = e_clamped

                aligned_entries.extend(block_entries)
                sent_cursor += len(block_sents)
                if block_used:
                    used_ctc = True
                    aligned_blocks += 1

                block_start += block_dur
                block_idx += 1
            log_mem_telemetry(f"stage_b_after_chunk_{c_idx + 1}", torch)
            log_status(f"CTC aligned chunk {c_idx + 1}/{len(audio_chunks)} ({len(aligned_entries)} sentences, {aligned_blocks}/{total_blocks} blocks).")
    finally:
        del model
        release_memory(torch)
        log_mem_telemetry("stage_b_after_cleanup", torch)

    write_json_strict(
        out_path,
        {
            "entries": aligned_entries,
            "chunkBounds": chunk_bounds,
            "usedCtc": used_ctc,
            "alignedBlocks": aligned_blocks,
            "totalBlocks": total_blocks,
            "skipReasons": skip_reasons[:12],
        },
    )
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception:
        traceback.print_exc(file=sys.stderr)
        sys.stderr.flush()
        raise SystemExit(1)
'''

STAGE_C_WHISPER_TURBO_SCRIPT = r'''#!/usr/bin/env python3
"""
Stage C (isolated subprocess): Native PyTorch `openai-whisper` "turbo" loaded ALONE onto CUDA.
Used only for no-eBook, scanned PDF, Podcast transcripts, or Stage B non-fatal API fallback.
"""
import json
import os
import sys
import traceback

from _subcolab_common import (
    _WS_RE,
    decode_audio_to_float32_np,
    ensure_openai_whisper,
    log_mem_telemetry,
    log_status,
    release_memory,
    safe_finite_float,
    set_stage,
    write_json_strict,
)


def main() -> int:
    cfg_path, out_path = sys.argv[1], sys.argv[2]
    with open(cfg_path, "r", encoding="utf-8") as f:
        cfg = json.load(f)

    audio_chunks = cfg["audioChunks"]
    device = cfg.get("device", "cuda")
    active_lang = (cfg.get("languageHint") or "").strip() or None
    detected_lang = active_lang or ""

    import torch

    set_stage("STAGE_C_WHISPER_TURBO")
    log_mem_telemetry("stage_c_before_model_load", torch)
    whisper = ensure_openai_whisper()
    log_status(f"Stage C: loading openai-whisper turbo alone ({device})…")
    model = whisper.load_model("turbo", device=device)
    log_mem_telemetry("stage_c_after_model_load", torch)

    use_fp16 = bool(device == "cuda" and torch.cuda.is_available())
    entries: list[dict] = []
    seg_global_idx = 0

    try:
        for c_idx, chunk in enumerate(audio_chunks):
            path = chunk["path"]
            offset_ms = int(chunk.get("offsetMs", 0))
            if not os.path.exists(path):
                continue
            log_mem_telemetry(f"stage_c_before_chunk_{c_idx + 1}", torch)
            log_status(f"Transcribing chunk {c_idx + 1}/{len(audio_chunks)} with Whisper turbo…")
            audio_np = decode_audio_to_float32_np(path, max_seconds=None)
            try:
                with torch.inference_mode():
                    result = model.transcribe(
                        audio_np,
                        language=active_lang,
                        fp16=use_fp16,
                        condition_on_previous_text=False,
                        verbose=False,
                    )
                if not active_lang:
                    lang_val = str(result.get("language") or "").strip()
                    if lang_val:
                        active_lang = lang_val
                        detected_lang = lang_val
                        log_status(f"Detected language: {detected_lang} (reusing for remaining chunks).")
                for seg in result.get("segments") or []:
                    txt = _WS_RE.sub(" ", str(seg.get("text") or "")).strip()
                    if not txt:
                        continue
                    s_sec = safe_finite_float(seg.get("start"), 0.0)
                    e_sec = max(s_sec, safe_finite_float(seg.get("end"), s_sec))
                    no_speech = safe_finite_float(seg.get("no_speech_prob"), 0.1)
                    conf = max(0.0, min(1.0, 1.0 - no_speech))
                    entries.append(
                        {
                            "id": f"w_{seg_global_idx}",
                            "chapterIndex": 0,
                            "sentenceIndex": seg_global_idx,
                            "text": txt,
                            "pageIndex": None,
                            "bbox": None,
                            "startMs": offset_ms + int(round(s_sec * 1000.0)),
                            "endMs": offset_ms + int(round(e_sec * 1000.0)),
                            "confidence": round(safe_finite_float(conf, 0.90), 3),
                        }
                    )
                    seg_global_idx += 1
            finally:
                del audio_np
                release_memory(torch)
                log_mem_telemetry(f"stage_c_after_chunk_{c_idx + 1}", torch)
    finally:
        del model
        release_memory(torch)
        log_mem_telemetry("stage_c_after_cleanup", torch)

    write_json_strict(out_path, {"entries": entries, "detectedLanguage": detected_lang})
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception:
        traceback.print_exc(file=sys.stderr)
        sys.stderr.flush()
        raise SystemExit(1)
'''


# ---------------------------------------------------------------------------
# Pure-stdlib driver helpers (zero torch/whisper/numpy imports in kernel!)
# ---------------------------------------------------------------------------

def log_status(msg: str) -> None:
    print(f"{TAG_STATUS} {msg}", flush=True)


def set_stage(stage: str) -> None:
    global _current_stage
    _current_stage = stage
    print(f"STAGE={stage}", flush=True)


def emit_error(msg: str) -> None:
    print(f"{TAG_ERROR} {msg}", flush=True)


def safe_finite_float(val, fallback: float = 0.0) -> float:
    try:
        f = float(val)
        return f if math.isfinite(f) else fallback
    except (TypeError, ValueError):
        return fallback


def sanitize_json_payload(obj):
    if isinstance(obj, float):
        return safe_finite_float(obj, 0.0)
    if isinstance(obj, dict):
        return {str(k): sanitize_json_payload(v) for k, v in obj.items()}
    if isinstance(obj, (list, tuple)):
        return [sanitize_json_payload(v) for v in obj]
    return obj


def read_ram_available_mb() -> float:
    try:
        avail_kb = None
        free_kb = None
        with open("/proc/meminfo", "r", encoding="utf-8", errors="ignore") as f:
            for line in f:
                if line.startswith("MemAvailable:"):
                    parts = line.split()
                    if len(parts) >= 2:
                        avail_kb = float(parts[1])
                        break
                elif line.startswith("MemFree:") and free_kb is None:
                    parts = line.split()
                    if len(parts) >= 2:
                        free_kb = float(parts[1])
        kb = avail_kb if avail_kb is not None else free_kb
        if kb is not None:
            return round(kb / 1024.0, 1)
    except Exception:
        pass
    return -1.0


def describe_exit_code(returncode: int) -> str:
    if returncode == 0:
        return "OK"
    if returncode < 0:
        sig_num = -returncode
        try:
            sig_name = signal.Signals(sig_num).name
        except ValueError:
            sig_name = f"SIG{sig_num}"
        if sig_num == 9:
            return "SIGKILL (likely Linux OOM killer)"
        if sig_num == 11:
            return "SIGSEGV (native segfault)"
        if sig_num == 6:
            return "SIGABRT (native abort)"
        if sig_num == 15:
            return "SIGTERM (terminated)"
        return f"{sig_name} (killed by signal {sig_num})"
    return f"exit code {returncode}"


def is_fatal_signal_exit(returncode: int) -> bool:
    return returncode in (-9, -11, -6, 137, 139)


def write_stage_scripts(work_dir: str) -> dict[str, str]:
    os.makedirs(work_dir, exist_ok=True)
    files = {
        "common": (os.path.join(work_dir, "_subcolab_common.py"), COMMON_UTILS_SCRIPT),
        "preflight": (os.path.join(work_dir, "stage_preflight.py"), STAGE_PREFLIGHT_SCRIPT),
        "pdf": (os.path.join(work_dir, "stage_pdf_extract.py"), STAGE_PDF_EXTRACT_SCRIPT),
        "stage_a": (os.path.join(work_dir, "stage_a_intro_probe.py"), STAGE_A_INTRO_PROBE_SCRIPT),
        "stage_b": (os.path.join(work_dir, "stage_b_mms_align.py"), STAGE_B_MMS_ALIGN_SCRIPT),
        "stage_c": (os.path.join(work_dir, "stage_c_whisper_turbo.py"), STAGE_C_WHISPER_TURBO_SCRIPT),
    }
    paths: dict[str, str] = {}
    for key, (path, content) in files.items():
        with open(path, "w", encoding="utf-8") as f:
            f.write(content)
        paths[key] = path
    return paths


def run_stage_subprocess(
    stage_label: str,
    script_path: str,
    args: list[str],
    work_dir: str,
) -> tuple[int, list[str], str]:
    """
    Runs a heavy ML stage inside an isolated Python subprocess, teeing stdout+stderr live
    to a log file and forwarding every line to Jupyter stdout. On non-zero exit, prints
    exact returncode, signal meaning, /proc/meminfo MemAvailable MB, and last 30 lines.
    """
    log_path = os.path.join(work_dir, f"{stage_label}.log")
    tail: collections.deque[str] = collections.deque(maxlen=MAX_TAIL_LINES)
    env = dict(os.environ)
    env["PYTHONUNBUFFERED"] = "1"
    env.setdefault("HF_HUB_DISABLE_TELEMETRY", "1")
    env.setdefault("HF_HUB_DISABLE_IMPLICIT_TOKEN", "1")
    existing_pp = env.get("PYTHONPATH", "")
    env["PYTHONPATH"] = f"{work_dir}:{existing_pp}" if existing_pp else work_dir

    ram_before = read_ram_available_mb()
    print(f"[driver] launching {stage_label} subprocess | ram_avail_mb={ram_before:.1f}", flush=True)
    started = time.monotonic()

    with open(log_path, "w", encoding="utf-8", errors="replace") as log_f:
        proc = subprocess.Popen(
            [sys.executable, "-u", script_path] + args,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            bufsize=1,
            env=env,
        )
        assert proc.stdout is not None
        for raw_line in proc.stdout:
            line = raw_line.rstrip("\r\n")
            log_f.write(line + "\n")
            log_f.flush()
            tail.append(line)
            print(line, flush=True)
        returncode = proc.wait()

    elapsed = time.monotonic() - started
    ram_after = read_ram_available_mb()
    meaning = describe_exit_code(returncode)
    tail_list = list(tail)
    print(
        f"[driver] {stage_label} exited rc={returncode} ({meaning}) in {elapsed:.1f}s | ram_avail_mb={ram_after:.1f}",
        flush=True,
    )
    if returncode != 0:
        print(
            f"[driver] CRASH REPORT [{stage_label}]: exit={returncode} ({meaning}) | ram_avail_mb={ram_after:.1f}",
            file=sys.stderr,
            flush=True,
        )
        print(f"[driver] Last {len(tail_list)} lines from {stage_label}:", file=sys.stderr, flush=True)
        for tl in tail_list:
            print(f"  | {tl}", file=sys.stderr, flush=True)
        sys.stderr.flush()
    return returncode, tail_list, meaning


def resolve_remote_path(raw_path: str) -> tuple[str | None, list[str]]:
    raw = (raw_path or "").strip()
    if not raw:
        return None, []
    clean = raw.lstrip("/")
    candidates = [raw]
    for base in (os.getcwd(), "/content", "/"):
        cand = os.path.normpath(os.path.join(base, clean))
        if cand not in candidates:
            candidates.append(cand)
    for cand in candidates:
        if os.path.exists(cand) and os.path.isfile(cand) and os.path.getsize(cand) > 0:
            return cand, candidates
    return None, candidates


def start_heartbeat(stop_event: threading.Event) -> threading.Thread:
    def _loop() -> None:
        while not stop_event.wait(20.0):
            print(TAG_HEARTBEAT, flush=True)

    t = threading.Thread(target=_loop, daemon=True)
    t.start()
    return t


def run_preflight(
    raw_audio_chunks: list[dict],
    raw_ebook_path: str,
    scripts: dict[str, str],
    work_dir: str,
) -> tuple[list[dict], str | None, str]:
    set_stage("PREFLIGHT")
    py_ver = sys.version.replace("\n", " ")
    cwd = os.getcwd()
    print(f"[preflight] python={py_ver} executable={sys.executable} cwd={cwd}", flush=True)
    print(f"[mem] driver_preflight_start | ram_avail_mb={read_ram_available_mb():.1f}", flush=True)

    ffmpeg_bin = shutil.which("ffmpeg")
    print(f"[preflight] ffmpeg={ffmpeg_bin or 'MISSING'}", flush=True)
    if not ffmpeg_bin:
        raise RuntimeError(f"[{_current_stage}] ffmpeg binary not found on PATH.")

    probe_out = os.path.join(work_dir, "preflight.json")
    rc, tail, meaning = run_stage_subprocess("preflight", scripts["preflight"], [probe_out], work_dir)
    if rc != 0 or not os.path.exists(probe_out):
        raise RuntimeError(
            f"[{_current_stage}] torch/CUDA preflight subprocess failed exit={rc} ({meaning}): "
            + " | ".join(tail[-5:])
        )
    with open(probe_out, "r", encoding="utf-8") as f:
        info = json.load(f)
    cuda_avail = bool(info.get("cudaAvailable"))
    cuda_ver = info.get("cudaVersion", "none")
    gpu_name = info.get("gpuName", "NONE")
    torch_ver = info.get("torchVersion", "unknown")

    allow_cpu = os.environ.get("AUDIOBOOK_SYNC_ALLOW_CPU", "0").strip() == "1"
    if not cuda_avail and not allow_cpu:
        raise RuntimeError(
            f"[{_current_stage}] No CUDA GPU detected on Colab runtime "
            f"(torch={torch_ver}, cuda={cuda_ver}). Check Colab GPU quota/runtime type."
        )
    device_str = "cuda" if cuda_avail else "cpu"

    if not raw_audio_chunks:
        raise RuntimeError(f"[{_current_stage}] No audio chunks provided in AUDIOBOOK_SYNC_AUDIO_LIST.")

    resolved_chunks: list[dict] = []
    missing_entries: list[str] = []
    for ch in raw_audio_chunks:
        raw_p = str(ch.get("path", "")).strip()
        found_p, cands = resolve_remote_path(raw_p)
        if found_p:
            resolved = dict(ch)
            resolved["path"] = found_p
            resolved_chunks.append(resolved)
        else:
            missing_entries.append(f"{raw_p} (checked={cands})")

    if len(resolved_chunks) != len(raw_audio_chunks):
        root_ls = []
        for d in (cwd, "/content", "/"):
            if os.path.isdir(d):
                try:
                    items = [x for x in os.listdir(d) if "subcolab" in x.lower()][:8]
                    if items:
                        root_ls.append(f"{d}: {items}")
                except OSError:
                    pass
        raise RuntimeError(
            f"[{_current_stage}] Missing or empty uploaded audio chunks: "
            f"found {len(resolved_chunks)}/{len(raw_audio_chunks)}. "
            f"cwd={cwd}. Missing: {missing_entries[:4]}. Visible subcolab dirs: {root_ls}"
        )

    total_mb = sum(os.path.getsize(c["path"]) for c in resolved_chunks) / (1024.0 * 1024.0)
    print(f"[preflight] audio_chunks_ok={len(resolved_chunks)} total_mb={total_mb:.2f}", flush=True)
    log_status(f"Preflight OK ({gpu_name}, {len(resolved_chunks)} chunk(s), {total_mb:.1f} MB).")

    resolved_ebook_path = None
    if raw_ebook_path:
        resolved_ebook_path, ebook_cands = resolve_remote_path(raw_ebook_path)
        if resolved_ebook_path:
            eb_kb = os.path.getsize(resolved_ebook_path) / 1024.0
            print(f"[preflight] ebook_ok={resolved_ebook_path} size_kb={eb_kb:.1f}", flush=True)
        else:
            print(
                f"[preflight] WARNING: attached eBook missing or empty ({raw_ebook_path}, checked={ebook_cands}); "
                "falling back to audio-only Whisper Turbo.",
                file=sys.stderr,
                flush=True,
            )

    return resolved_chunks, resolved_ebook_path, device_str


def clean_html_to_text(raw_html: str) -> str:
    txt = _SCRIPT_STYLE_RE.sub(" ", raw_html)
    txt = _BLOCK_TAG_RE.sub("\n", txt)
    txt = _ANY_TAG_RE.sub("", txt)
    txt = html.unescape(txt)
    lines = [_WS_RE.sub(" ", ln).strip() for ln in txt.splitlines()]
    return "\n".join(ln for ln in lines if ln)


def split_sentences(text: str, chapter_idx: int, page_idx=None, bbox=None) -> list[dict]:
    out = []
    idx = 0
    for line in text.splitlines():
        line = _WS_RE.sub(" ", line).strip()
        if not line:
            continue
        parts = [line] if len(line) <= 140 else [p.strip() for p in _SENT_SPLIT_RE.split(line) if p.strip()]
        for part in parts:
            if not part:
                continue
            out.append(
                {
                    "id": f"c{chapter_idx}_s{idx}",
                    "chapterIndex": chapter_idx,
                    "sentenceIndex": idx,
                    "text": part,
                    "pageIndex": page_idx,
                    "bbox": bbox,
                }
            )
            idx += 1
    return out


def extract_txt_sentences(path: str) -> list[dict]:
    with open(path, "r", encoding="utf-8", errors="ignore") as f:
        return split_sentences(f.read(), chapter_idx=0)


def _extract_html_heading_or_title(raw_html: str) -> str:
    m = re.search(r"<h[1-3][^>]*>(.*?)</h[1-3]>", raw_html or "", flags=re.IGNORECASE | re.DOTALL)
    if m:
        heading = _WS_RE.sub(" ", clean_html_to_text(m.group(1))).strip()
        if heading:
            return heading[:160]
    tm = re.search(r"<title[^>]*>(.*?)</title>", raw_html or "", flags=re.IGNORECASE | re.DOTALL)
    if tm:
        title = _WS_RE.sub(" ", html.unescape(_ANY_TAG_RE.sub("", tm.group(1)))).strip()
        if title:
            return title[:160]
    return ""


def extract_epub_sentences(path: str) -> list[dict]:
    sentences: list[dict] = []
    with zipfile.ZipFile(path, "r") as zf:
        names_map = {unquote(n).lstrip("/").lower(): n for n in zf.namelist()}
        container_key = names_map.get("meta-inf/container.xml")
        if not container_key:
            raise ValueError("EPUB missing META-INF/container.xml")
        container_root = ET.fromstring(zf.read(container_key))
        opf_path = None
        for elem in container_root.iter():
            if elem.tag.lower().endswith("rootfile"):
                opf_path = elem.attrib.get("full-path") or elem.attrib.get("FULL-PATH")
                if opf_path:
                    break
        if not opf_path:
            raise ValueError("EPUB missing OPF rootfile path")
        opf_norm = unquote(opf_path).lstrip("/")
        opf_key = names_map.get(opf_norm.lower())
        if not opf_key:
            raise ValueError(f"EPUB missing OPF file: {opf_norm}")
        opf_dir = os.path.dirname(opf_norm).replace("\\", "/")
        opf_root = ET.fromstring(zf.read(opf_key))

        manifest = {}
        spine_ids = []
        for elem in opf_root.iter():
            tag = elem.tag.lower()
            if tag.endswith("item"):
                item_id = elem.attrib.get("id", "")
                href = elem.attrib.get("href", "")
                mtype = elem.attrib.get("media-type", "")
                if item_id and href:
                    manifest[item_id] = (href, mtype)
            elif tag.endswith("itemref"):
                idref = elem.attrib.get("idref", "")
                if idref:
                    spine_ids.append(idref)

        ch_idx = 0
        for sid in spine_ids:
            info = manifest.get(sid)
            if not info:
                continue
            href, mtype = info
            if not (
                "html" in mtype.lower()
                or "xml" in mtype.lower()
                or href.lower().endswith((".xhtml", ".html", ".htm"))
            ):
                continue
            decoded_href = unquote(href.split("#")[0].split("?")[0]).replace("\\", "/")
            joined = f"{opf_dir}/{decoded_href}" if opf_dir else decoded_href
            norm_zip = os.path.normpath(joined).replace("\\", "/").lstrip("/")
            zkey = names_map.get(norm_zip.lower())
            if not zkey:
                continue
            raw_html = zf.read(zkey).decode("utf-8", errors="ignore")
            ch_title = _extract_html_heading_or_title(raw_html) or os.path.splitext(os.path.basename(decoded_href))[0]
            ch_sents = split_sentences(clean_html_to_text(raw_html), chapter_idx=ch_idx)
            if ch_sents:
                for cs in ch_sents:
                    cs["chapterTitle"] = ch_title
                    cs["chapterHref"] = decoded_href
                sentences.extend(ch_sents)
                ch_idx += 1
    return sentences


def normalize_for_match(text: str) -> str:
    import unicodedata

    nfkd = unicodedata.normalize("NFKD", text or "")
    ascii_txt = "".join(ch for ch in nfkd if not unicodedata.combining(ch))
    return re.sub(r"[^a-z0-9 ]+", " ", ascii_txt.lower()).strip()


_BOILERPLATE_SUBSTRINGS = (
    "version_",
    "copyright",
    "©",
    "isbn",
    "all rights reserved",
    "rights reserved",
    "cover design",
    "jacket design",
    "interior design",
    "published by",
    "printed in",
    "printed on",
    "typeset in",
    "library of congress",
    "cataloging-in-publication",
    "cataloguing-in-publication",
    "www.",
    "http://",
    "https://",
    "ebook edition",
    "kindle edition",
    "digital edition",
    "first published",
    "table of contents",
    "permission of the publisher",
    "all names, characters",
    "doi:",
)


def is_boilerplate_or_metadata_sentence(text: str) -> bool:
    raw = str(text or "").strip()
    if not raw:
        return True
    lower = raw.lower()
    if any(marker in lower for marker in _BOILERPLATE_SUBSTRINGS):
        return True
    norm = normalize_for_match(raw)
    if not norm:
        return True
    tokens = norm.split()
    # Skip short headings, labels, version tags, and metadata fragments (< 8 words).
    if len(tokens) < 8:
        return True
    # Skip numeric/punctuation-dominated lines (e.g. dates, ISBN blocks, page markers).
    alpha_tokens = [t for t in tokens if any("a" <= ch <= "z" for ch in t)]
    if len(alpha_tokens) < 6:
        return True
    return False


def _score_probe_window_against_book(probe_tokens: list[str], book_tokens: list[str]) -> tuple[float, float, float]:
    """Returns (combined_score, precision, recall) using normalized token overlap + ordered bigrams."""
    if not probe_tokens or not book_tokens:
        return 0.0, 0.0, 0.0
    p_set = set(probe_tokens)
    b_set = set(book_tokens)
    overlap = len(p_set & b_set)
    if overlap == 0:
        return 0.0, 0.0, 0.0
    recall = overlap / float(len(b_set))
    precision = overlap / float(len(p_set))
    f1 = (2.0 * precision * recall) / max(precision + recall, 1e-6)
    p_bigrams = {(probe_tokens[i], probe_tokens[i + 1]) for i in range(len(probe_tokens) - 1)}
    b_bigrams = {(book_tokens[i], book_tokens[i + 1]) for i in range(len(book_tokens) - 1)}
    bigram_score = (len(p_bigrams & b_bigrams) / float(len(b_bigrams))) if b_bigrams else 0.0
    combined = 0.65 * f1 + 0.35 * bigram_score
    return combined, precision, recall


_FRONT_MATTER_CHAPTER_RE = re.compile(
    r"\b(title\s*page|titlepage|half[- ]?title|cover|copyright|contents|toc|dedication|epigraph|front[- ]?matter|also\s+by|about\s+the\s+author|praise)\b",
    re.IGNORECASE,
)


def is_front_matter_chapter(chapter_title: str | None, chapter_href: str | None) -> bool:
    clean_title = str(chapter_title or "").strip()
    raw_base = os.path.splitext(os.path.basename(str(chapter_href or "")))[0].strip()
    clean_href = raw_base.replace("_", " ").replace("-", " ")
    if clean_title.lower() == "title" or clean_href.lower() == "title":
        return True
    return bool(
        (clean_title and _FRONT_MATTER_CHAPTER_RE.search(clean_title))
        or (clean_href and _FRONT_MATTER_CHAPTER_RE.search(clean_href))
    )


def find_chapter1_anchor_detail(
    book_sentences: list[dict],
    intro_entries: list[dict],
    scan_all: bool = False,
) -> dict:
    """
    Finds the strongest contiguous multi-sentence prose anchor between Stage A Whisper probe
    and eBook sentences, strictly excluding front-matter chapters (Titlepage, Cover, Copyright,
    Contents, Dedication, Epigraph, Half-title, etc.) and copyright/metadata boilerplate.
    Never returns a low-confidence false anchor.
    """
    first_content_idx = 0
    for idx, s in enumerate(book_sentences):
        if is_front_matter_chapter(s.get("chapterTitle"), s.get("chapterHref")):
            continue
        if not is_boilerplate_or_metadata_sentence(s.get("text", "")):
            first_content_idx = idx
            break

    first_sent = book_sentences[first_content_idx] if book_sentences else {}
    empty_detail = {
        "anchorIndex": first_content_idx,
        "anchorChapterIndex": int(first_sent.get("chapterIndex", 0)) if first_sent else 0,
        "anchorSentenceIndex": int(first_sent.get("sentenceIndex", 0)) if first_sent else 0,
        "matched": False,
        "sentenceId": str(first_sent.get("id", f"s{first_content_idx}")) if first_sent else "none",
        "score": 0.0,
        "precision": 0.0,
        "recall": 0.0,
        "rawAnchorAudioMs": 0,
        "previewText": _WS_RE.sub(" ", str(first_sent.get("text", ""))).strip()[:60] if first_sent else "",
        "whisperPreview": "",
        "firstContentIndex": first_content_idx,
    }
    if not book_sentences or not intro_entries:
        return empty_detail

    # Build sliding contiguous 2-3 spoken-sentence probe windows (with real raw startMs + text preview).
    probe_windows: list[tuple[list[str], int, str]] = []
    usable_intro = []
    for e in intro_entries[:40]:
        raw_txt = _WS_RE.sub(" ", str(e.get("text", ""))).strip()
        toks = normalize_for_match(raw_txt).split()
        if len(toks) >= 3:
            usable_intro.append((toks, max(0, int(e.get("startMs", 0))), raw_txt))
    for i in range(len(usable_intro)):
        for w_len in (2, 3):
            if i + w_len <= len(usable_intro):
                merged: list[str] = []
                merged_txt_parts: list[str] = []
                for t_list, _, r_txt in usable_intro[i : i + w_len]:
                    merged.extend(t_list)
                    merged_txt_parts.append(r_txt)
                if len(merged) >= 12:
                    probe_windows.append((merged, usable_intro[i][1], " ".join(merged_txt_parts)[:60]))
    if not probe_windows:
        for toks, s_ms, r_txt in usable_intro:
            if len(toks) >= 8:
                probe_windows.append((toks, s_ms, r_txt[:60]))
    if not probe_windows:
        return empty_detail

    scan_limit = len(book_sentences) if scan_all else min(len(book_sentences), 600)
    best_score = 0.0
    best_precision = 0.0
    best_recall = 0.0
    best_idx = first_content_idx
    best_audio_ms = 0
    best_whisper_preview = probe_windows[0][2]

    for i in range(scan_limit):
        # Strictly skip front-matter chapters AND boilerplate/metadata/short lines!
        if is_front_matter_chapter(book_sentences[i].get("chapterTitle"), book_sentences[i].get("chapterHref")):
            continue
        if is_boilerplate_or_metadata_sentence(book_sentences[i].get("text", "")):
            continue
        b_tokens: list[str] = []
        included = 0
        for s in book_sentences[i : i + 4]:
            if is_front_matter_chapter(s.get("chapterTitle"), s.get("chapterHref")):
                continue
            s_text = s.get("text", "")
            if included > 0 and is_boilerplate_or_metadata_sentence(s_text):
                continue
            b_tokens.extend(normalize_for_match(s_text).split())
            included += 1
            if included >= 3:
                break
        if len(b_tokens) < 12:
            continue

        for p_tokens, p_start_ms, p_preview in probe_windows:
            score, prec, rec = _score_probe_window_against_book(p_tokens, b_tokens)
            if score > best_score:
                best_score = score
                best_precision = prec
                best_recall = rec
                best_idx = i
                best_audio_ms = p_start_ms
                best_whisper_preview = p_preview

    # Require strong normalized precision + recall + combined score before moving the anchor.
    is_strong = best_score >= 0.58 and best_precision >= 0.45 and best_recall >= 0.45
    chosen_idx = best_idx if is_strong else first_content_idx
    chosen_sent = book_sentences[chosen_idx]
    best_sent = book_sentences[best_idx]
    ref_sent = chosen_sent if is_strong else best_sent
    return {
        "anchorIndex": chosen_idx,
        "anchorChapterIndex": int(chosen_sent.get("chapterIndex", 0)),
        "anchorSentenceIndex": int(chosen_sent.get("sentenceIndex", 0)),
        "matched": is_strong,
        "sentenceId": str(ref_sent.get("id", f"s{best_idx}")),
        "score": round(best_score, 4),
        "precision": round(best_precision, 4),
        "recall": round(best_recall, 4),
        "rawAnchorAudioMs": int(best_audio_ms) if is_strong else 0,
        "previewText": _WS_RE.sub(" ", str(ref_sent.get("text", ""))).strip()[:60],
        "whisperPreview": best_whisper_preview[:60],
        "firstContentIndex": first_content_idx,
    }


def find_chapter1_anchor_index(book_sentences: list[dict], intro_entries: list[dict], scan_all: bool = False) -> int:
    return int(find_chapter1_anchor_detail(book_sentences, intro_entries, scan_all=scan_all)["anchorIndex"])


def validate_and_clamp_entries_to_chunks(
    entries: list[dict],
    chunk_bounds: list[dict],
    tolerance_ms: int = 500,
) -> tuple[list[dict], int]:
    """
    Validates every aligned entry satisfies:
      min_chunk_start_ms <= startMs <= endMs <= max_chunk_end_ms + tolerance_ms
    Clamps any out-of-range timestamps instead of silently saving shifted entries.
    Returns (entries, violation_count).
    """
    if not entries or not chunk_bounds:
        return entries, 0
    min_start_ms = min(max(0, int(c.get("offsetMs", 0))) for c in chunk_bounds)
    max_end_ms = max(
        max(0, int(c.get("offsetMs", 0))) + max(0, int(c.get("durationMs", 0)))
        for c in chunk_bounds
    )
    if max_end_ms <= min_start_ms:
        return entries, 0
    upper_limit = max_end_ms + max(0, int(tolerance_ms))
    lower_limit = max(0, min_start_ms - max(0, int(tolerance_ms)))
    violations = 0
    for ent in entries:
        raw_s = int(ent.get("startMs", min_start_ms))
        raw_e = int(ent.get("endMs", raw_s))
        clamped_s = max(lower_limit, min(max_end_ms, raw_s))
        clamped_e = max(clamped_s, min(upper_limit, raw_e))
        if clamped_s != raw_s or clamped_e != raw_e:
            violations += 1
            ent["startMs"] = clamped_s
            ent["endMs"] = clamped_e
    return entries, violations


def emit_mms_fallback(reason: str) -> None:
    clean = _WS_RE.sub(" ", str(reason or "unknown")).strip()[:400]
    print(f"{TAG_MMS_FALLBACK} {clean}", flush=True)


def emit_ctc_status(status: str, reason: str) -> None:
    clean_status = _WS_RE.sub("_", str(status or "unknown")).strip()
    clean_reason = _WS_RE.sub(" ", str(reason or "none")).strip()[:400]
    print(f"{TAG_CTC_STATUS} status={clean_status} reason={clean_reason}", flush=True)
    if clean_status != "ok":
        print(f"CTC_REASON={clean_reason}", flush=True)


def classify_ctc_reason(raw_reason: str) -> str:
    lower = (raw_reason or "").lower()
    if "scanned" in lower:
        return f"SCANNED_PDF: {raw_reason}"
    if "api unavailable" in lower or "no attribute" in lower or "forced_align" in lower and "unavailable" in lower:
        return f"TORCHAUDIO_NO_FORCED_ALIGN: {raw_reason}"
    if "low_confidence" in lower or "aligned 0/" in lower or "no_tokens" in lower:
        return f"LOW_CONFIDENCE: {raw_reason}"
    return raw_reason or "UNKNOWN_CTC_FAILURE"


def run_stage_c_turbo(
    audio_chunks: list[dict],
    device_str: str,
    language_hint: str,
    scripts: dict[str, str],
    work_dir: str,
    scanned_fallback: bool = False,
    notice: str | None = None,
    ctc_status: str = "skipped",
    ctc_reason: str = "USER_REQUESTED_WHISPER",
) -> dict:
    set_stage("STAGE_C_WHISPER_TURBO")
    cfg_path = os.path.join(work_dir, "stage_c_cfg.json")
    out_path = os.path.join(work_dir, "stage_c_out.json")
    with open(cfg_path, "w", encoding="utf-8") as f:
        json.dump(
            {
                "audioChunks": audio_chunks,
                "device": device_str,
                "languageHint": language_hint,
            },
            f,
        )
    rc, tail, meaning = run_stage_subprocess("stage_c_whisper_turbo", scripts["stage_c"], [cfg_path, out_path], work_dir)
    if rc != 0 or not os.path.exists(out_path):
        ram_mb = read_ram_available_mb()
        raise RuntimeError(
            f"[STAGE_C_WHISPER_TURBO] exit={rc} ({meaning}) ram_avail_mb={ram_mb:.1f} | "
            + " | ".join(tail[-6:])
        )
    with open(out_path, "r", encoding="utf-8") as f:
        data = json.load(f)
    whisper_entries = data.get("entries") or []
    first_ms = whisper_entries[0]["startMs"] if whisper_entries else 0
    last_ms = whisper_entries[-1]["endMs"] if whisper_entries else 0
    return {
        "version": 1,
        "mode": "whisper_turbo",
        "isTranscriptOnly": True,
        "ctcStatus": ctc_status,
        "ctcReason": ctc_reason,
        "firstMatchedAudioMs": first_ms,
        "lastMatchedAudioMs": last_ms,
        "firstMatchedRef": whisper_entries[0]["id"] if whisper_entries else None,
        "scannedPdfFallback": scanned_fallback,
        "notice": notice,
        "totalEbookSentences": 0,
        "entries": whisper_entries,
    }


def align_with_isolated_stages(
    audio_chunks: list[dict],
    book_sentences: list[dict],
    device_str: str,
    language_hint: str,
    scripts: dict[str, str],
    work_dir: str,
    allow_whisper_fallback: bool = False,
) -> dict:
    # Stage A: optional intro probe with lightweight Whisper "base" in its own subprocess.
    intro_entries = []
    detected_lang = ""
    if audio_chunks and book_sentences:
        set_stage("STAGE_A_INTRO")
        a_cfg = os.path.join(work_dir, "stage_a_cfg.json")
        a_out = os.path.join(work_dir, "stage_a_out.json")
        with open(a_cfg, "w", encoding="utf-8") as f:
            json.dump(
                {
                    "audioPath": audio_chunks[0]["path"],
                    "device": device_str,
                    "languageHint": language_hint,
                    "maxSeconds": INTRO_PROBE_SECONDS,
                },
                f,
            )
        rc_a, tail_a, meaning_a = run_stage_subprocess("stage_a_intro_probe", scripts["stage_a"], [a_cfg, a_out], work_dir)
        if rc_a == 0 and os.path.exists(a_out):
            with open(a_out, "r", encoding="utf-8") as f:
                a_data = json.load(f)
            intro_entries = a_data.get("entries") or []
            detected_lang = str(a_data.get("detectedLanguage") or "").strip()
        elif is_fatal_signal_exit(rc_a):
            ram_mb = read_ram_available_mb()
            raise RuntimeError(
                f"[STAGE_A_INTRO] exit={rc_a} ({meaning_a}) ram_avail_mb={ram_mb:.1f} | "
                + " | ".join(tail_a[-6:])
            )
        else:
            log_status(f"Stage A intro probe skipped (exit={rc_a}); aligning from sentence #0.")

    lang_for_run = (language_hint or "").strip() or detected_lang
    first_chunk_start_ms = max(0, int(audio_chunks[0].get("offsetMs", 0))) if audio_chunks else 0
    first_chunk_dur_ms = max(0, int(audio_chunks[0].get("durationMs", 0))) if audio_chunks else 0
    mid_book_slice = first_chunk_start_ms > 0
    anchor_info = find_chapter1_anchor_detail(book_sentences, intro_entries, scan_all=mid_book_slice)
    start_sent_idx = int(anchor_info["anchorIndex"])
    if anchor_info["matched"]:
        log_status(
            f"STAGE_A_ANCHOR encode_start_ms={first_chunk_start_ms} chunk_dur_ms={first_chunk_dur_ms} "
            f"raw_anchor_audio_ms={anchor_info['rawAnchorAudioMs']} anchor_ch={anchor_info['anchorChapterIndex']} "
            f"anchor_s={anchor_info['anchorSentenceIndex']} anchor_score={anchor_info['score']:.3f} "
            f"sentenceId={anchor_info['sentenceId']} index={start_sent_idx} "
            f"prec={anchor_info['precision']:.3f} rec={anchor_info['recall']:.3f} "
            f"anchor_ebook_preview=\"{anchor_info['previewText']}\" "
            f"anchor_whisper_preview=\"{anchor_info['whisperPreview']}\""
        )
    else:
        log_status(
            f"NO_STRONG_ANCHOR encode_start_ms={first_chunk_start_ms} chunk_dur_ms={first_chunk_dur_ms} "
            f"raw_anchor_audio_ms={anchor_info['rawAnchorAudioMs']} anchor_ch={anchor_info['anchorChapterIndex']} "
            f"anchor_s={anchor_info['anchorSentenceIndex']} anchor_score={anchor_info['score']:.3f} "
            f"best_sentenceId={anchor_info['sentenceId']} first_content_idx={anchor_info['firstContentIndex']} "
            f"anchor_ebook_preview=\"{anchor_info['previewText']}\" "
            f"anchor_whisper_preview=\"{anchor_info['whisperPreview']}\""
        )

    # Stage B: MMS_FA forced alignment ALONE in a fresh subprocess (100% RAM/VRAM freed after Stage A!).
    set_stage("STAGE_B_MMS_FA")
    b_cfg = os.path.join(work_dir, "stage_b_cfg.json")
    b_out = os.path.join(work_dir, "stage_b_out.json")
    with open(b_cfg, "w", encoding="utf-8") as f:
        json.dump(
            {
                "audioChunks": audio_chunks,
                "sentences": book_sentences[start_sent_idx:],
                "device": device_str,
            },
            f,
        )
    rc_b, tail_b, meaning_b = run_stage_subprocess("stage_b_mms_align", scripts["stage_b"], [b_cfg, b_out], work_dir)
    if is_fatal_signal_exit(rc_b):
        ram_mb = read_ram_available_mb()
        raise RuntimeError(
            f"[STAGE_B_MMS_FA] exit={rc_b} ({meaning_b}) ram_avail_mb={ram_mb:.1f} | "
            + " | ".join(tail_b[-6:])
        )

    aligned_entries = []
    chunk_bounds = audio_chunks
    used_ctc = False
    fallback_reason = None
    if rc_b == 0 and os.path.exists(b_out):
        with open(b_out, "r", encoding="utf-8") as f:
            b_data = json.load(f)
        aligned_entries = b_data.get("entries") or []
        chunk_bounds = b_data.get("chunkBounds") or audio_chunks
        used_ctc = bool(b_data.get("usedCtc"))
        skip_reasons = b_data.get("skipReasons") or []
        aligned_blocks = int(b_data.get("alignedBlocks", 0))
        total_blocks = int(b_data.get("totalBlocks", 0))
        low_conf = total_blocks > 0 and (aligned_blocks / float(total_blocks)) < 0.05
        if not used_ctc or not aligned_entries or low_conf:
            detail = ", ".join(str(r) for r in skip_reasons[:4]) if skip_reasons else "LOW_CONFIDENCE"
            fallback_reason = classify_ctc_reason(f"MMS_FA aligned {aligned_blocks}/{total_blocks} blocks ({detail})")
    else:
        tail_err = " | ".join(t.strip() for t in tail_b[-3:] if t.strip())
        fallback_reason = classify_ctc_reason(f"MMS_FA exit={rc_b} ({meaning_b})" + (f" :: {tail_err}" if tail_err else ""))

    if used_ctc and aligned_entries and fallback_reason is None:
        aligned_entries, bounds_violations = validate_and_clamp_entries_to_chunks(
            aligned_entries,
            chunk_bounds,
            tolerance_ms=500,
        )
        if bounds_violations > 0:
            log_status(
                f"TIMESTAMP_BOUNDS_VIOLATION clamped={bounds_violations} "
                f"chunk_start_ms={first_chunk_start_ms} chunk_dur_ms={first_chunk_dur_ms}"
            )
        emit_ctc_status("ok", "ALIGNED")
        anchor_notice = None if anchor_info["matched"] else "No strong intro anchor found — use Re-anchor Here if needed."
        return {
            "version": 1,
            "mode": "ctc_alignment",
            "isTranscriptOnly": False,
            "ctcStatus": "ok",
            "ctcReason": "ALIGNED",
            "firstMatchedAudioMs": aligned_entries[0]["startMs"],
            "lastMatchedAudioMs": aligned_entries[-1]["endMs"],
            "firstMatchedRef": aligned_entries[0]["id"],
            "scannedPdfFallback": False,
            "notice": anchor_notice,
            "totalEbookSentences": len(book_sentences),
            "entries": aligned_entries,
        }

    reason_text = fallback_reason or "LOW_CONFIDENCE: MMS_FA produced no aligned tokens"
    emit_ctc_status("failed", reason_text)
    emit_mms_fallback(reason_text)

    if not allow_whisper_fallback:
        log_status(f"CTC alignment failed ({reason_text}). eBook sync NOT overwritten with Whisper output.")
        return {
            "version": 1,
            "mode": "ctc_failed",
            "isTranscriptOnly": False,
            "ctcStatus": "failed",
            "ctcReason": reason_text,
            "firstMatchedAudioMs": 0,
            "lastMatchedAudioMs": 0,
            "firstMatchedRef": None,
            "scannedPdfFallback": False,
            "notice": f"CTC alignment failed: {reason_text}",
            "totalEbookSentences": len(book_sentences),
            "entries": [],
        }

    # Explicit Whisper fallback only when requested (never silently disguised as ebook_sync.json!).
    log_status(f"CTC alignment unavailable ({reason_text}); launching Stage C Whisper turbo…")
    return run_stage_c_turbo(
        audio_chunks=audio_chunks,
        device_str=device_str,
        language_hint=lang_for_run,
        scripts=scripts,
        work_dir=work_dir,
        scanned_fallback=False,
        notice=f"Whisper Turbo transcript generated ({reason_text}).",
        ctc_status="failed",
        ctc_reason=reason_text,
    )


def main() -> int:
    stop_event = threading.Event()
    start_heartbeat(stop_event)
    work_dir = tempfile.mkdtemp(prefix="subcolab_sync_stages_")
    try:
        scripts = write_stage_scripts(work_dir)
        raw_audio_list = os.environ.get("AUDIOBOOK_SYNC_AUDIO_LIST", "[]")
        raw_audio_chunks = json.loads(raw_audio_list)
        raw_ebook_path = (os.environ.get("AUDIOBOOK_SYNC_EBOOK_PATH") or "").strip()
        ebook_format = (os.environ.get("AUDIOBOOK_SYNC_EBOOK_FORMAT") or "").strip().lower()
        output_path = (os.environ.get("AUDIOBOOK_SYNC_OUTPUT_PATH") or "/content/audiobook_sync_map.json").strip()
        lang_hint = (os.environ.get("AUDIOBOOK_SYNC_LANG") or "").strip()
        sync_mode = (os.environ.get("AUDIOBOOK_SYNC_MODE") or "").strip().lower()
        try:
            window_offset_ms = max(0, int((os.environ.get("AUDIOBOOK_SYNC_WINDOW_OFFSET_MS") or "0").strip()))
        except ValueError:
            window_offset_ms = 0

        audio_chunks, resolved_ebook_path, device_str = run_preflight(
            raw_audio_chunks,
            raw_ebook_path,
            scripts,
            work_dir,
        )

        # Defensive window offset: NEVER double-add when caller already embedded offsetMs in chunks.
        if window_offset_ms > 0 and audio_chunks:
            if all(int(c.get("offsetMs", 0)) == 0 for c in audio_chunks):
                log_status(f"Applying AUDIOBOOK_SYNC_WINDOW_OFFSET_MS={window_offset_ms} to chunk offsets.")
                for c in audio_chunks:
                    c["offsetMs"] = window_offset_ms
            else:
                log_status(
                    f"Skipping AUDIOBOOK_SYNC_WINDOW_OFFSET_MS={window_offset_ms} "
                    f"(chunk already carries offsetMs={int(audio_chunks[0].get('offsetMs', 0))})."
                )

        result_payload = None
        ebook_sentence_count = 0
        if sync_mode == "transcript_whisper":
            emit_ctc_status("skipped", "USER_REQUESTED_WHISPER")
            log_status("Generating standalone Whisper Turbo transcript…")
            result_payload = run_stage_c_turbo(
                audio_chunks=audio_chunks,
                device_str=device_str,
                language_hint=lang_hint,
                scripts=scripts,
                work_dir=work_dir,
                scanned_fallback=False,
                notice=None,
                ctc_status="skipped",
                ctc_reason="USER_REQUESTED_WHISPER",
            )
        elif resolved_ebook_path:
            set_stage("EXTRACT_TEXT")
            log_status(f"Extracting {ebook_format or 'eBook'} text on Colab…")
            if ebook_format == "pdf" or resolved_ebook_path.lower().endswith(".pdf"):
                pdf_out = os.path.join(work_dir, "pdf_out.json")
                rc_p, tail_p, meaning_p = run_stage_subprocess(
                    "stage_pdf_extract",
                    scripts["pdf"],
                    [resolved_ebook_path, pdf_out],
                    work_dir,
                )
                if rc_p != 0 or not os.path.exists(pdf_out):
                    ram_mb = read_ram_available_mb()
                    raise RuntimeError(
                        f"[EXTRACT_TEXT] exit={rc_p} ({meaning_p}) ram_avail_mb={ram_mb:.1f} | "
                        + " | ".join(tail_p[-6:])
                    )
                with open(pdf_out, "r", encoding="utf-8") as f:
                    pdf_data = json.load(f)
                sents = pdf_data.get("sentences") or []
                ebook_sentence_count = len(sents)
                is_scanned = bool(pdf_data.get("isScanned"))
                notice = pdf_data.get("notice") or ""
                if is_scanned:
                    reason = classify_ctc_reason(f"SCANNED_PDF ({notice})")
                    emit_ctc_status("failed", reason)
                    emit_mms_fallback(reason)
                    print(f"{TAG_SCANNED} {notice}", flush=True)
                    result_payload = {
                        "version": 1,
                        "mode": "ctc_failed",
                        "isTranscriptOnly": False,
                        "ctcStatus": "failed",
                        "ctcReason": reason,
                        "firstMatchedAudioMs": 0,
                        "lastMatchedAudioMs": 0,
                        "firstMatchedRef": None,
                        "scannedPdfFallback": True,
                        "notice": notice or "Scanned PDF detected — use Get Transcript (Whisper) instead.",
                        "totalEbookSentences": 0,
                        "entries": [],
                    }
                else:
                    result_payload = align_with_isolated_stages(
                        audio_chunks=audio_chunks,
                        book_sentences=sents,
                        device_str=device_str,
                        language_hint=lang_hint,
                        scripts=scripts,
                        work_dir=work_dir,
                        allow_whisper_fallback=False,
                    )
                    if notice and not result_payload.get("notice"):
                        result_payload["notice"] = notice
            elif ebook_format == "epub" or resolved_ebook_path.lower().endswith(".epub"):
                sents = extract_epub_sentences(resolved_ebook_path)
                ebook_sentence_count = len(sents)
                result_payload = align_with_isolated_stages(
                    audio_chunks=audio_chunks,
                    book_sentences=sents,
                    device_str=device_str,
                    language_hint=lang_hint,
                    scripts=scripts,
                    work_dir=work_dir,
                    allow_whisper_fallback=False,
                )
            else:
                sents = extract_txt_sentences(resolved_ebook_path)
                ebook_sentence_count = len(sents)
                result_payload = align_with_isolated_stages(
                    audio_chunks=audio_chunks,
                    book_sentences=sents,
                    device_str=device_str,
                    language_hint=lang_hint,
                    scripts=scripts,
                    work_dir=work_dir,
                    allow_whisper_fallback=False,
                )
        else:
            emit_ctc_status("skipped", "NO_EBOOK_ATTACHED")
            emit_mms_fallback("no_ebook_attached")
            log_status("No eBook attached — launching Stage C Whisper Turbo audio-only transcript…")
            result_payload = run_stage_c_turbo(
                audio_chunks=audio_chunks,
                device_str=device_str,
                language_hint=lang_hint,
                scripts=scripts,
                work_dir=work_dir,
                scanned_fallback=False,
                notice=None,
                ctc_status="skipped",
                ctc_reason="NO_EBOOK_ATTACHED",
            )

        set_stage("WRITE_OUTPUT")
        clean_payload = sanitize_json_payload(result_payload)
        out_entries = clean_payload.get("entries") or []
        first_ref = out_entries[0].get("id") if out_entries else "none"
        last_ref = out_entries[-1].get("id") if out_entries else "none"
        first_audio_ms = int(clean_payload.get("firstMatchedAudioMs") or 0)
        ctc_status_val = str(clean_payload.get("ctcStatus") or "unknown")
        ctc_reason_val = str(clean_payload.get("ctcReason") or "none")
        print(
            f"{TAG_SYNC_SUMMARY} mode={clean_payload.get('mode', 'unknown')} "
            f"ctc_status={ctc_status_val} reason={ctc_reason_val} "
            f"entries={len(out_entries)} ebookSentences={ebook_sentence_count} "
            f"isTranscriptOnly={bool(clean_payload.get('isTranscriptOnly', False))} "
            f"firstEntry={first_ref} lastEntry={last_ref} firstMatchedAudioMs={first_audio_ms}",
            flush=True,
        )
        os.makedirs(os.path.dirname(output_path) or ".", exist_ok=True)
        with open(output_path, "w", encoding="utf-8") as f:
            json.dump(clean_payload, f, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
        log_status(f"Sync complete ({len(out_entries)} entries).")
        print(f"{TAG_READY} {output_path}", flush=True)
        return 0
    except Exception as exc:
        traceback.print_exc(file=sys.stderr)
        sys.stderr.flush()
        emit_error(f"[{_current_stage}] {type(exc).__name__}: {exc}")
        return 1
    finally:
        stop_event.set()
        shutil.rmtree(work_dir, ignore_errors=True)
        sys.stdout.flush()
        sys.stderr.flush()


if __name__ == "__main__":
    _exit_code = main()
    if _exit_code != 0:
        raise SystemExit(_exit_code)
