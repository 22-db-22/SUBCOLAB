#!/usr/bin/env python3
"""
SUBCOLAB v3.1.4 — Hardened All-in-Colab T4 Audiobook Sync & Podcast Transcript Worker.

Strictly ZERO Gemini API usage.
Engine: Native PyTorch `openai-whisper` ("turbo") on Colab CUDA 13 / PyTorch 2.9+
        (zero CTranslate2 / CUDA-12 dependency, zero PyAV dependency).
Audio:  100% decoded via `ffmpeg` subprocess to 16 kHz mono float32 NumPy PCM.
Align:  `torchaudio.pipelines.MMS_FA` with 30s/2s windowed emissions + CPU offload,
        safe Unicode normalization, empty-sentence interpolation, and automatic fallback
        to `openai-whisper` "turbo" + fuzzy sentence matching if MMS_FA is unavailable.
JSON:   Finite-value sanitization + `allow_nan=False` serialization.

Supported Modes (via env vars):
  AUDIOBOOK_SYNC_AUDIO_LIST   : JSON array of {"path": "...", "offsetMs": 0, "durationMs": 0}
  AUDIOBOOK_SYNC_EBOOK_PATH   : Optional path to attached .epub / .pdf / .txt
  AUDIOBOOK_SYNC_EBOOK_FORMAT : Optional "epub" | "pdf" | "txt"
  AUDIOBOOK_SYNC_OUTPUT_PATH  : Remote output JSON path (default: /content/audiobook_sync_map.json)
  AUDIOBOOK_SYNC_LANG         : Optional language hint (empty = auto, detected once on chunk 0)

Emits standard SUBCOLAB tags:
  @@SUBCOLAB_STATUS@@ <message>
  @@SUBCOLAB_HEARTBEAT@@
  @@SUBCOLAB_SCANNED_PDF_FALLBACK@@ <message>
  @@SUBCOLAB_SYNC_RESULT_READY@@ <remote_json_path>
  @@SUBCOLAB_ERROR@@ <message>
"""

import difflib
import gc
import html
import json
import math
import os
import re
import shutil
import subprocess
import sys
import threading
import traceback
import unicodedata
import xml.etree.ElementTree as ET
import zipfile
from urllib.parse import unquote

SCANNED_PDF_MIN_CHARS_PER_PAGE = 50
SAMPLE_RATE_HZ = 16000
WINDOW_SECONDS = 30.0
WINDOW_OVERLAP_SECONDS = 2.0

TAG_STATUS = "@@SUBCOLAB_STATUS@@"
TAG_HEARTBEAT = "@@SUBCOLAB_HEARTBEAT@@"
TAG_SCANNED = "@@SUBCOLAB_SCANNED_PDF_FALLBACK@@"
TAG_READY = "@@SUBCOLAB_SYNC_RESULT_READY@@"
TAG_ERROR = "@@SUBCOLAB_ERROR@@"

# Avoid headless Colab userdata.get('HF_TOKEN') timeout warnings and telemetry overhead.
os.environ.setdefault("HF_HUB_DISABLE_TELEMETRY", "1")
os.environ.setdefault("HF_HUB_DISABLE_IMPLICIT_TOKEN", "1")

_current_stage = "INIT"
_whisper_model_cache = None
_whisper_device_cache = None

_SCRIPT_STYLE_RE = re.compile(r"<(script|style|head|noscript|svg)[^>]*>[\s\S]*?</\1>", re.I)
_BLOCK_TAG_RE = re.compile(r"</?(p|div|br|h[1-6]|li|tr|blockquote|section|article|hr)[^>]*>", re.I)
_ANY_TAG_RE = re.compile(r"<[^>]+>")
_WS_RE = re.compile(r"\s+")
_SENT_SPLIT_RE = re.compile(r"(?<=[.!?…])\s+(?=[\"'“‘(\[]?[A-Z0-9])")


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
    if isinstance(obj, list):
        return [sanitize_json_payload(v) for v in obj]
    if isinstance(obj, tuple):
        return [sanitize_json_payload(v) for v in obj]
    return obj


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


def resolve_remote_path(raw_path: str) -> tuple[str | None, list[str]]:
    """
    Resolve a Jupyter Contents API upload path against the kernel's actual filesystem.
    Colab uploads can land under `/`, `/content`, or `os.getcwd()` depending on Jupyter root_dir.
    Verifies the resolved file exists and is non-empty.
    """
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


def run_pip(packages: list[str]) -> bool:
    """
    Install lightweight pure-Python/compatible dependencies without disturbing Colab's
    preinstalled PyTorch / CUDA 13 stack. Logs non-zero exit codes and stderr tail explicitly.
    """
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


def run_preflight(raw_audio_chunks: list[dict], raw_ebook_path: str) -> tuple[list[dict], str | None, str]:
    """
    Fast preflight executed BEFORE any pip install or model download.
    Prints exact Python/torch/CUDA/GPU/ffmpeg diagnostics and verifies every expected file exists
    and is non-empty across os.getcwd(), /content/, and /.
    Returns (resolved_audio_chunks, resolved_ebook_path, device_str).
    """
    set_stage("PREFLIGHT")
    py_ver = sys.version.replace("\n", " ")
    cwd = os.getcwd()
    print(f"[preflight] python={py_ver} executable={sys.executable} cwd={cwd}", flush=True)

    ffmpeg_bin = shutil.which("ffmpeg")
    print(f"[preflight] ffmpeg={ffmpeg_bin or 'MISSING'}", flush=True)
    if not ffmpeg_bin:
        raise RuntimeError(f"[{_current_stage}] ffmpeg binary not found on PATH.")

    import torch

    cuda_avail = bool(torch.cuda.is_available())
    cuda_ver = getattr(torch.version, "cuda", None) or "none"
    gpu_name = torch.cuda.get_device_name(0) if cuda_avail else "NONE"
    print(
        f"[preflight] torch={torch.__version__} cuda={cuda_ver} "
        f"cuda_available={cuda_avail} gpu={gpu_name}",
        flush=True,
    )
    allow_cpu = os.environ.get("AUDIOBOOK_SYNC_ALLOW_CPU", "0").strip() == "1"
    if not cuda_avail and not allow_cpu:
        raise RuntimeError(
            f"[{_current_stage}] No CUDA GPU detected on Colab runtime "
            f"(torch={torch.__version__}, cuda={cuda_ver}). Check Colab GPU quota/runtime type."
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
        raw = f.read()
    return split_sentences(raw, chapter_idx=0)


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
            plain = clean_html_to_text(raw_html)
            ch_sents = split_sentences(plain, chapter_idx=ch_idx)
            if ch_sents:
                sentences.extend(ch_sents)
                ch_idx += 1
    return sentences


def extract_pdf_sentences(path: str) -> tuple[list[dict], bool, str]:
    """
    Returns (sentences, is_scanned_pdf, notice).
    Uses pymupdf/fitz primary (normalized 0..1 sentence bboxes), falling back to pypdf.
    """
    try:
        import fitz  # PyMuPDF
    except ImportError:
        set_stage("INSTALL")
        log_status("Installing PyMuPDF for PDF text + bbox extraction…")
        ok = run_pip(["pymupdf"])
        try:
            import fitz
        except ImportError:
            if not ok:
                log_status("PyMuPDF unavailable — falling back to pypdf.")
            fitz = None

    if fitz is not None:
        doc = fitz.open(path)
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
            if page_count > 0 and avg_chars < SCANNED_PDF_MIN_CHARS_PER_PAGE:
                return (
                    [],
                    True,
                    f"Scanned PDF detected ({avg_chars:.1f} chars/page < {SCANNED_PDF_MIN_CHARS_PER_PAGE}). Switched automatically to Whisper Turbo.",
                )
            return entries, False, ""
        finally:
            doc.close()

    try:
        from pypdf import PdfReader
    except ImportError:
        set_stage("INSTALL")
        if not run_pip(["pypdf"]):
            raise RuntimeError("Failed to install both pymupdf and pypdf on Colab runtime.")
        from pypdf import PdfReader

    reader = PdfReader(path)
    page_count = len(reader.pages)
    total_chars = 0
    entries = []
    for p_idx, page in enumerate(reader.pages):
        txt = page.extract_text() or ""
        total_chars += len(re.sub(r"\s+", "", txt))
        ch_sents = split_sentences(txt, chapter_idx=p_idx, page_idx=p_idx, bbox=None)
        entries.extend(ch_sents)
    avg_chars = (total_chars / page_count) if page_count > 0 else 0.0
    if page_count > 0 and avg_chars < SCANNED_PDF_MIN_CHARS_PER_PAGE:
        return (
            [],
            True,
            f"Scanned PDF detected ({avg_chars:.1f} chars/page < {SCANNED_PDF_MIN_CHARS_PER_PAGE}). Switched automatically to Whisper Turbo.",
        )
    return entries, False, "PDF aligned with pypdf fallback (text highlight boxes unavailable)."


def ensure_openai_whisper():
    """
    Loads native PyTorch `openai-whisper` without touching Colab's preinstalled CUDA 13 PyTorch stack.
    """
    try:
        import whisper
        return whisper
    except ImportError:
        set_stage("INSTALL")
        log_status("Installing openai-whisper for native PyTorch GPU transcription…")
        ok = run_pip(["openai-whisper"])
        if not ok:
            raise RuntimeError("pip install openai-whisper failed on Colab runtime (see stderr above).")
        import whisper
        return whisper


def get_whisper_turbo_model(device: str):
    global _whisper_model_cache, _whisper_device_cache
    if _whisper_model_cache is not None and _whisper_device_cache == device:
        return _whisper_model_cache
    whisper = ensure_openai_whisper()
    set_stage("WHISPER")
    log_status(f"Loading openai-whisper turbo ({device})…")
    _whisper_model_cache = whisper.load_model("turbo", device=device)
    _whisper_device_cache = device
    return _whisper_model_cache


def decode_audio_to_float32_np(path: str, max_seconds: float | None = None):
    """
    Decode audio directly to a writable 16 kHz mono float32 NumPy array via ffmpeg stdout.
    Zero PyAV or TorchCodec dependency across Python 3.13 / CUDA 13 / PyTorch 2.9+.
    """
    import numpy as np

    cmd = ["ffmpeg", "-nostdin", "-loglevel", "error", "-i", path]
    if max_seconds is not None and max_seconds > 0:
        cmd += ["-t", str(max_seconds)]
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


def run_whisper_turbo(
    audio_chunks: list[dict],
    device: str = "cuda",
    language_hint: str = "",
    max_seconds_first_chunk: float = 0.0,
) -> tuple[list[dict], str]:
    """
    Transcribe one 30-min chunk at a time with native PyTorch `openai-whisper` ("turbo").
    Detects language once from the first chunk and reuses it across remaining chunks.
    Returns (entries, detected_language).
    """
    import torch

    model = get_whisper_turbo_model(device)
    set_stage("WHISPER")
    use_fp16 = bool(device == "cuda" and torch.cuda.is_available())
    active_lang = (language_hint or "").strip() or None
    detected_lang = active_lang or ""

    entries: list[dict] = []
    seg_global_idx = 0
    for c_idx, chunk in enumerate(audio_chunks):
        path = chunk["path"]
        offset_ms = int(chunk.get("offsetMs", 0))
        if not os.path.exists(path):
            continue
        limit_sec = float(max_seconds_first_chunk) if (max_seconds_first_chunk > 0 and c_idx == 0) else None
        log_status(f"Transcribing chunk {c_idx + 1}/{len(audio_chunks)} with Whisper turbo…")
        audio_np = decode_audio_to_float32_np(path, max_seconds=limit_sec)
        try:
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
        if max_seconds_first_chunk > 0:
            break
    return entries, detected_lang


def normalize_for_match(text: str) -> str:
    nfkd = unicodedata.normalize("NFKD", text or "")
    ascii_txt = "".join(ch for ch in nfkd if not unicodedata.combining(ch))
    return re.sub(r"[^a-z0-9 ]+", " ", ascii_txt.lower()).strip()


def normalize_for_mms_fa(text: str) -> str:
    """
    Normalize arbitrary eBook text safely for MMS_FA vocabulary (a-z and apostrophe only).
    Smart quotes, em/en dashes, hyphens, and accented letters are folded cleanly.
    """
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
    """
    Builds aligned entries for every sentence in chunk_sents, cleanly interpolating timestamps
    for sentences that normalized to empty (e.g., '1984', '***', 'Chapter 1') between neighbors.
    """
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


def find_chapter1_anchor_index(book_sentences: list[dict], intro_whisper_entries: list[dict]) -> int:
    """Fuzzy-match first ~3 min Whisper snippet against book sentences to skip unmatched intro/foreword."""
    if not book_sentences or not intro_whisper_entries:
        return 0
    best_idx = 0
    best_score = 0.0
    whisper_blob = " ".join(normalize_for_match(e["text"]) for e in intro_whisper_entries[:25])
    if len(whisper_blob) < 20:
        return 0
    scan_limit = min(len(book_sentences), 400)
    for i in range(scan_limit):
        window = " ".join(normalize_for_match(s["text"]) for s in book_sentences[i : i + 3])
        if len(window) < 15:
            continue
        score = difflib.SequenceMatcher(None, window[:160], whisper_blob[:320]).quick_ratio()
        if score > best_score:
            best_score = score
            best_idx = i
    return best_idx if best_score >= 0.45 else 0


def compute_windowed_emissions_cpu(
    audio_np,
    model,
    device,
    sample_rate: int = SAMPLE_RATE_HZ,
    window_sec: float = WINDOW_SECONDS,
    overlap_sec: float = WINDOW_OVERLAP_SECONDS,
    chunk_label: str = "",
):
    """
    Computes MMS_FA acoustic emissions over 30s windows with 2s overlap to bound GPU VRAM
    even on very long chunks. Moves each window's emission to CPU immediately.
    """
    import torch

    total_samples = int(audio_np.shape[0])
    win_samples = max(sample_rate, int(round(window_sec * sample_rate)))
    ov_samples = max(0, min(win_samples // 4, int(round(overlap_sec * sample_rate))))
    step_samples = max(sample_rate, win_samples - 2 * ov_samples)

    if total_samples <= win_samples:
        with torch.inference_mode():
            wav = torch.from_numpy(audio_np).unsqueeze(0).to(device)
            if device.type == "cuda":
                wav = wav.half()
            em, _ = model(wav)
            em_cpu = torch.log_softmax(em.float(), dim=-1).cpu()
            del wav, em
        return em_cpu

    cpu_slices = []
    start = 0
    win_idx = 0
    est_windows = max(1, (total_samples + step_samples - 1) // step_samples)
    while start < total_samples:
        end = min(total_samples, start + win_samples)
        seg_np = audio_np[start:end]
        if seg_np.shape[0] < 400:
            break
        with torch.inference_mode():
            wav = torch.from_numpy(seg_np).unsqueeze(0).to(device)
            if device.type == "cuda":
                wav = wav.half()
            em, _ = model(wav)
            em_cpu = torch.log_softmax(em.float(), dim=-1).cpu()
            del wav, em

        n_frames = int(em_cpu.shape[1])
        seg_len = max(1, end - start)
        trim_left = 0 if start == 0 else int(round((float(ov_samples) / float(seg_len)) * n_frames))
        trim_right = 0 if end >= total_samples else int(round((float(ov_samples) / float(seg_len)) * n_frames))
        keep_end = max(trim_left + 1, n_frames - trim_right)
        cpu_slices.append(em_cpu[:, trim_left:keep_end, :])

        win_idx += 1
        if win_idx % 10 == 0 or end >= total_samples:
            log_status(f"CTC emissions {chunk_label} window {win_idx}/{est_windows}…")

        if end >= total_samples:
            break
        start += step_samples

    if not cpu_slices:
        return None
    return torch.cat(cpu_slices, dim=1)


def align_sentences_ctc_or_whisper(
    audio_chunks: list[dict],
    book_sentences: list[dict],
    device_str: str = "cuda",
    language_hint: str = "",
) -> dict:
    """
    Hardened Path 1 alignment:
      1. Quick 3-min intro probe via native PyTorch `openai-whisper` ("turbo") to anchor Chapter 1
         and detect language once.
      2. Probe `torchaudio.pipelines.MMS_FA` + `forced_align` + `merge_tokens` (using only built-in
         torchaudio APIs, zero third-party aligner packages). Process one chunk at a time using 30s/2s windows
         offloaded to CPU immediately, normalizing text safely and interpolating empty sentences.
      3. On any MMS_FA incompatibility/failure, fall back cleanly to `openai-whisper` "turbo".
    """
    set_stage("ALIGN")
    log_status("Checking opening audio for intro / Chapter 1 anchor…")
    intro_whisper, detected_lang = run_whisper_turbo(
        audio_chunks[:1],
        device=device_str,
        language_hint=language_hint,
        max_seconds_first_chunk=180.0,
    )
    lang_for_run = (language_hint or "").strip() or detected_lang
    start_sent_idx = find_chapter1_anchor_index(book_sentences, intro_whisper)
    if start_sent_idx > 0:
        log_status(f"Detected intro offset — anchoring alignment at sentence #{start_sent_idx}.")

    aligned_entries: list[dict] = []
    used_ctc = False
    fallback_reason = None
    try:
        import torch
        import torchaudio

        if not (
            hasattr(torchaudio, "pipelines")
            and hasattr(torchaudio.pipelines, "MMS_FA")
            and hasattr(torchaudio, "functional")
            and hasattr(torchaudio.functional, "forced_align")
            and hasattr(torchaudio.functional, "merge_tokens")
        ):
            raise RuntimeError("torchaudio MMS_FA / forced_align / merge_tokens API not available in this runtime.")

        set_stage("ALIGN")
        bundle = torchaudio.pipelines.MMS_FA
        device = torch.device(device_str if (device_str == "cuda" and torch.cuda.is_available()) else "cpu")
        log_status(f"Running MMS_FA CTC forced alignment ({device}, 30s/2s windows)…")
        model = bundle.get_model().to(device)
        if device.type == "cuda":
            model = model.half()
        model.eval()
        dictionary = bundle.get_dict()
        sample_rate = int(bundle.sample_rate or SAMPLE_RATE_HZ)

        active_sents = book_sentences[start_sent_idx:]
        sent_cursor = 0

        try:
            for c_idx, chunk in enumerate(audio_chunks):
                path = chunk["path"]
                offset_ms = int(chunk.get("offsetMs", 0))
                if not os.path.exists(path) or sent_cursor >= len(active_sents):
                    continue

                chunk_label = f"chunk {c_idx + 1}/{len(audio_chunks)}"
                log_status(f"Decoding {chunk_label} via ffmpeg for CTC alignment…")
                audio_np = decode_audio_to_float32_np(path, max_seconds=None)
                total_audio_sec = float(audio_np.shape[0]) / float(SAMPLE_RATE_HZ)
                chunk_end_ms = offset_ms + total_audio_sec * 1000.0

                # Estimate sentence slice proportional to ~190 wpm for this chunk.
                est_words = max(120, int((total_audio_sec / 60.0) * 190))
                chunk_sents: list[dict] = []
                w_count = 0
                while sent_cursor + len(chunk_sents) < len(active_sents) and w_count < est_words:
                    s = active_sents[sent_cursor + len(chunk_sents)]
                    chunk_sents.append(s)
                    w_count += max(1, len(s["text"].split()))

                if not chunk_sents:
                    del audio_np
                    release_memory(torch)
                    break

                if sample_rate != SAMPLE_RATE_HZ:
                    wav_t = torch.from_numpy(audio_np).unsqueeze(0)
                    wav_t = torchaudio.functional.resample(wav_t, SAMPLE_RATE_HZ, sample_rate)
                    audio_np = wav_t.squeeze(0).numpy().copy()
                    del wav_t

                emission = compute_windowed_emissions_cpu(
                    audio_np=audio_np,
                    model=model,
                    device=device,
                    sample_rate=sample_rate,
                    window_sec=WINDOW_SECONDS,
                    overlap_sec=WINDOW_OVERLAP_SECONDS,
                    chunk_label=chunk_label,
                )
                del audio_np
                release_memory(torch)

                if emission is None or int(emission.shape[1]) == 0:
                    continue

                num_frames = int(emission.shape[1])
                frame_dur_ms = (total_audio_sec * 1000.0) / float(max(num_frames, 1))

                # Build normalized word/token list while safely skipping empty post-norm sentences.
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
                if words:
                    tokens = [dictionary[ch] for w in words for ch in w]
                    if 0 < len(tokens) < num_frames:
                        targets = torch.tensor([tokens], dtype=torch.int32)
                        alignments, scores = torchaudio.functional.forced_align(emission, targets, blank=0)
                        token_spans = torchaudio.functional.merge_tokens(alignments[0], scores[0])
                        tok_pos = 0
                        for w_idx, w in enumerate(words):
                            w_len = len(w)
                            if w_len == 0 or tok_pos >= len(token_spans):
                                continue
                            end_pos = min(len(token_spans) - 1, tok_pos + w_len - 1)
                            s_ms = offset_ms + safe_finite_float(token_spans[tok_pos].start, 0.0) * frame_dur_ms
                            e_ms = offset_ms + safe_finite_float(token_spans[end_pos].end, 0.0) * frame_dur_ms
                            score_val = safe_finite_float(token_spans[tok_pos].score, 0.5)
                            owner = word_owner[w_idx]
                            if owner not in sent_times:
                                sent_times[owner] = [s_ms, max(s_ms, e_ms), score_val]
                            else:
                                sent_times[owner][1] = max(sent_times[owner][1], e_ms)
                            tok_pos += w_len

                del emission
                release_memory(torch)

                chunk_entries = interpolate_missing_sentence_timings(
                    chunk_sents=chunk_sents,
                    sent_times=sent_times,
                    chunk_start_ms=offset_ms,
                    chunk_end_ms=chunk_end_ms,
                )
                aligned_entries.extend(chunk_entries)
                sent_cursor += len(chunk_sents)
                if sent_times:
                    used_ctc = True
                log_status(f"CTC aligned {chunk_label} ({len(aligned_entries)} sentences total).")
        finally:
            del model
            release_memory(torch)
    except Exception as exc:
        fallback_reason = f"{type(exc).__name__}: {exc}"
        log_status(f"CTC alignment unavailable ({fallback_reason}); falling back to Whisper turbo.")
        traceback.print_exc(file=sys.stderr)
        release_memory()

    if not used_ctc or len(aligned_entries) == 0:
        whisper_entries, _ = run_whisper_turbo(
            audio_chunks,
            device=device_str,
            language_hint=lang_for_run,
        )
        first_ms = whisper_entries[0]["startMs"] if whisper_entries else 0
        last_ms = whisper_entries[-1]["endMs"] if whisper_entries else 0
        notice = (
            f"Aligned using Whisper Turbo transcript ({fallback_reason})."
            if fallback_reason
            else "Aligned using Whisper Turbo transcript."
        )
        return {
            "version": 1,
            "mode": "whisper_turbo",
            "firstMatchedAudioMs": first_ms,
            "lastMatchedAudioMs": last_ms,
            "firstMatchedRef": whisper_entries[0]["id"] if whisper_entries else None,
            "scannedPdfFallback": False,
            "notice": notice,
            "entries": whisper_entries,
        }

    first_ms = aligned_entries[0]["startMs"]
    last_ms = aligned_entries[-1]["endMs"]
    return {
        "version": 1,
        "mode": "ctc_alignment",
        "firstMatchedAudioMs": first_ms,
        "lastMatchedAudioMs": last_ms,
        "firstMatchedRef": aligned_entries[0]["id"],
        "scannedPdfFallback": False,
        "notice": None,
        "entries": aligned_entries,
    }


def main() -> int:
    stop_event = threading.Event()
    start_heartbeat(stop_event)
    try:
        raw_audio_list = os.environ.get("AUDIOBOOK_SYNC_AUDIO_LIST", "[]")
        raw_audio_chunks = json.loads(raw_audio_list)
        raw_ebook_path = (os.environ.get("AUDIOBOOK_SYNC_EBOOK_PATH") or "").strip()
        ebook_format = (os.environ.get("AUDIOBOOK_SYNC_EBOOK_FORMAT") or "").strip().lower()
        output_path = (os.environ.get("AUDIOBOOK_SYNC_OUTPUT_PATH") or "/content/audiobook_sync_map.json").strip()
        lang_hint = (os.environ.get("AUDIOBOOK_SYNC_LANG") or "").strip()

        audio_chunks, resolved_ebook_path, device_str = run_preflight(raw_audio_chunks, raw_ebook_path)

        result_payload = None
        if resolved_ebook_path:
            set_stage("EXTRACT_TEXT")
            log_status(f"Extracting {ebook_format or 'eBook'} text on Colab…")
            if ebook_format == "pdf" or resolved_ebook_path.lower().endswith(".pdf"):
                sents, is_scanned, notice = extract_pdf_sentences(resolved_ebook_path)
                if is_scanned:
                    print(f"{TAG_SCANNED} {notice}", flush=True)
                    whisper_entries, _ = run_whisper_turbo(audio_chunks, device=device_str, language_hint=lang_hint)
                    result_payload = {
                        "version": 1,
                        "mode": "whisper_turbo",
                        "firstMatchedAudioMs": whisper_entries[0]["startMs"] if whisper_entries else 0,
                        "lastMatchedAudioMs": whisper_entries[-1]["endMs"] if whisper_entries else 0,
                        "firstMatchedRef": whisper_entries[0]["id"] if whisper_entries else None,
                        "scannedPdfFallback": True,
                        "notice": notice,
                        "entries": whisper_entries,
                    }
                else:
                    result_payload = align_sentences_ctc_or_whisper(
                        audio_chunks,
                        sents,
                        device_str=device_str,
                        language_hint=lang_hint,
                    )
                    if notice and not result_payload.get("notice"):
                        result_payload["notice"] = notice
            elif ebook_format == "epub" or resolved_ebook_path.lower().endswith(".epub"):
                sents = extract_epub_sentences(resolved_ebook_path)
                result_payload = align_sentences_ctc_or_whisper(
                    audio_chunks,
                    sents,
                    device_str=device_str,
                    language_hint=lang_hint,
                )
            else:
                sents = extract_txt_sentences(resolved_ebook_path)
                result_payload = align_sentences_ctc_or_whisper(
                    audio_chunks,
                    sents,
                    device_str=device_str,
                    language_hint=lang_hint,
                )
        else:
            log_status("No eBook attached — running Whisper Turbo audio-only transcript…")
            whisper_entries, _ = run_whisper_turbo(audio_chunks, device=device_str, language_hint=lang_hint)
            result_payload = {
                "version": 1,
                "mode": "whisper_turbo",
                "firstMatchedAudioMs": whisper_entries[0]["startMs"] if whisper_entries else 0,
                "lastMatchedAudioMs": whisper_entries[-1]["endMs"] if whisper_entries else 0,
                "firstMatchedRef": whisper_entries[0]["id"] if whisper_entries else None,
                "scannedPdfFallback": False,
                "notice": None,
                "entries": whisper_entries,
            }

        set_stage("WRITE_OUTPUT")
        clean_payload = sanitize_json_payload(result_payload)
        os.makedirs(os.path.dirname(output_path) or ".", exist_ok=True)
        with open(output_path, "w", encoding="utf-8") as f:
            json.dump(clean_payload, f, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
        log_status(f"Sync complete ({len(clean_payload.get('entries', []))} entries).")
        print(f"{TAG_READY} {output_path}", flush=True)
        return 0
    except Exception as exc:
        traceback.print_exc(file=sys.stderr)
        sys.stderr.flush()
        emit_error(f"[{_current_stage}] {type(exc).__name__}: {exc}")
        return 1
    finally:
        stop_event.set()
        release_memory()
        sys.stdout.flush()
        sys.stderr.flush()


if __name__ == "__main__":
    _exit_code = main()
    if _exit_code != 0:
        raise SystemExit(_exit_code)
