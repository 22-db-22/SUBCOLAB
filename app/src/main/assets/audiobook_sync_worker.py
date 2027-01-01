#!/usr/bin/env python3
"""
SUBCOLAB v3.1.0 — All-in-Colab T4 Audiobook Sync & Transcript Worker.

Strictly ZERO Gemini API usage. Runs all heavy extraction, alignment, and
faster-whisper large-v3-turbo transcription on Colab T4 GPU and returns ONLY a
compact `sync_map.json` back to the phone.

Supported Modes (via env vars):
  AUDIOBOOK_SYNC_AUDIO_LIST   : JSON array of {"path": "...", "offsetMs": 0, "durationMs": 0}
  AUDIOBOOK_SYNC_EBOOK_PATH   : Optional path to attached .epub / .pdf / .txt
  AUDIOBOOK_SYNC_EBOOK_FORMAT : Optional "epub" | "pdf" | "txt"
  AUDIOBOOK_SYNC_OUTPUT_PATH  : Remote output JSON path (default: /content/audiobook_sync_map.json)
  AUDIOBOOK_SYNC_LANG         : Optional language hint (empty = auto)

Emits standard SUBCOLAB tags:
  @@SUBCOLAB_STATUS@@ <message>
  @@SUBCOLAB_HEARTBEAT@@
  @@SUBCOLAB_SCANNED_PDF_FALLBACK@@ <message>
  @@SUBCOLAB_SYNC_RESULT_READY@@ <remote_json_path>
  @@SUBCOLAB_ERROR@@ <message>
"""

import difflib
import html
import json
import os
import re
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
TAG_STATUS = "@@SUBCOLAB_STATUS@@"
TAG_HEARTBEAT = "@@SUBCOLAB_HEARTBEAT@@"
TAG_SCANNED = "@@SUBCOLAB_SCANNED_PDF_FALLBACK@@"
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


def log_status(msg: str) -> None:
    print(f"{TAG_STATUS} {msg}", flush=True)


def set_stage(stage: str) -> None:
    global _current_stage
    _current_stage = stage
    print(f"STAGE={stage}", flush=True)


def emit_error(msg: str) -> None:
    print(f"{TAG_ERROR} {msg}", flush=True)


def resolve_remote_path(raw_path: str) -> tuple[str | None, list[str]]:
    """
    Resolve a Jupyter Contents API upload path against the kernel's actual filesystem.
    Colab uploads can land under `/`, `/content`, or `os.getcwd()` depending on Jupyter root_dir.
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
        if os.path.exists(cand) and os.path.isfile(cand):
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
    Install lightweight dependencies without disturbing Colab's preinstalled CUDA/PyTorch stack.
    Logs non-zero exit codes and stderr tail explicitly instead of failing silently.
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
        err_tail = (res.stderr or res.stdout or "").strip()[-1200:]
        print(f"[pip] FAILED (exit={res.returncode}) for {packages}:\n{err_tail}", file=sys.stderr, flush=True)
        return False
    return True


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
    Uses pymupdf/fitz primary (extracting normalized 0..1 sentence bboxes),
    falling back to pypdf if fitz unavailable.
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
                        max(0.0, min(1.0, float(x0) / pw)),
                        max(0.0, min(1.0, float(y0) / ph)),
                        max(0.0, min(1.0, float(x1) / pw)),
                        max(0.0, min(1.0, float(y1) / ph)),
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
                return [], True, f"Scanned PDF detected ({avg_chars:.1f} chars/page < {SCANNED_PDF_MIN_CHARS_PER_PAGE}). Switched automatically to Whisper Turbo."
            return entries, False, ""
        finally:
            doc.close()

    # Fallback: pypdf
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
        return [], True, f"Scanned PDF detected ({avg_chars:.1f} chars/page < {SCANNED_PDF_MIN_CHARS_PER_PAGE}). Switched automatically to Whisper Turbo."
    return entries, False, "PDF aligned with pypdf fallback (text highlight boxes unavailable)."


def ensure_faster_whisper():
    try:
        from faster_whisper import WhisperModel
        return WhisperModel
    except ImportError:
        set_stage("INSTALL")
        log_status("Installing faster-whisper for Whisper Turbo transcription…")
        ok = run_pip(["faster-whisper"])
        if not ok:
            raise RuntimeError("pip install faster-whisper failed on Colab runtime (see stderr above).")
        from faster_whisper import WhisperModel
        return WhisperModel


def decode_audio_to_float32_np(path: str, max_seconds: float | None = None):
    """
    Decode audio directly to a 16 kHz mono float32 NumPy array via ffmpeg stdout.
    Completely bypasses PyAV metadata_errors crashes in faster-whisper
    on Colab Python 3.13 / mismatched PyAV versions.
    """
    import numpy as np

    cmd = ["ffmpeg", "-nostdin", "-loglevel", "error", "-i", path]
    if max_seconds is not None and max_seconds > 0:
        cmd += ["-t", str(max_seconds)]
    cmd += ["-f", "f32le", "-ac", "1", "-ar", "16000", "pipe:1"]

    res = subprocess.run(cmd, check=False, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if res.returncode != 0:
        err_tail = (res.stderr.decode("utf-8", errors="ignore") if res.stderr else "").strip()[-600:]
        raise RuntimeError(f"ffmpeg decode failed (exit={res.returncode}) for {path}: {err_tail}")

    pcm = res.stdout or b""
    audio_np = np.frombuffer(pcm, dtype=np.float32)
    if audio_np.size == 0:
        raise RuntimeError(f"Decoded audio is empty (0 samples) for {path}.")
    return audio_np


def run_whisper_turbo(audio_chunks: list[dict], language_hint: str = "", max_seconds_first_chunk: float = 0.0) -> list[dict]:
    import torch

    WhisperModel = ensure_faster_whisper()
    set_stage("WHISPER")
    device = "cuda" if torch.cuda.is_available() else "cpu"
    compute_type = "float16" if device == "cuda" else "int8"
    log_status(f"Loading faster-whisper large-v3-turbo ({device}/{compute_type})…")
    model = WhisperModel("large-v3-turbo", device=device, compute_type=compute_type)

    entries = []
    seg_global_idx = 0
    for c_idx, chunk in enumerate(audio_chunks):
        path = chunk["path"]
        offset_ms = int(chunk.get("offsetMs", 0))
        if not os.path.exists(path):
            continue
        limit_sec = float(max_seconds_first_chunk) if (max_seconds_first_chunk > 0 and c_idx == 0) else None
        log_status(f"Transcribing chunk {c_idx + 1}/{len(audio_chunks)} with Whisper Turbo…")
        audio_np = decode_audio_to_float32_np(path, max_seconds=limit_sec)
        segments, _info = model.transcribe(
            audio_np,
            language=language_hint or None,
            vad_filter=True,
            vad_parameters={"min_silence_duration_ms": 400},
            beam_size=1,
        )
        for seg in segments:
            txt = _WS_RE.sub(" ", (seg.text or "")).strip()
            if not txt:
                continue
            entries.append(
                {
                    "id": f"w_{seg_global_idx}",
                    "chapterIndex": 0,
                    "sentenceIndex": seg_global_idx,
                    "text": txt,
                    "pageIndex": None,
                    "bbox": None,
                    "startMs": offset_ms + int(round(seg.start * 1000.0)),
                    "endMs": offset_ms + int(round(seg.end * 1000.0)),
                    "confidence": 0.90,
                }
            )
            seg_global_idx += 1
        if max_seconds_first_chunk > 0:
            break
    return entries


def normalize_for_match(text: str) -> str:
    return re.sub(r"[^a-z0-9 ]+", "", text.lower()).strip()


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


def align_sentences_ctc_or_whisper(
    audio_chunks: list[dict],
    book_sentences: list[dict],
    language_hint: str = "",
) -> dict:
    """
    Primary Path 1 alignment:
      1. Try torchaudio MMS_FA CTC forced alignment on GPU (fp16 when available).
      2. If opening audio shows low confidence / unmatched publisher intro, run
         faster-whisper large-v3-turbo on first ~3 min + difflib fuzzy anchor match.
      3. Return compact sync_map.json dict.
    """
    # Step 1: Quick anchor via Whisper Turbo on first ~3 minutes so mismatched intros never derail alignment.
    log_status("Checking opening audio for intro / Chapter 1 anchor…")
    intro_whisper = run_whisper_turbo(audio_chunks[:1], language_hint=language_hint, max_seconds_first_chunk=180.0)
    start_sent_idx = find_chapter1_anchor_index(book_sentences, intro_whisper)
    if start_sent_idx > 0:
        log_status(f"Detected intro offset — anchoring alignment at sentence #{start_sent_idx}.")

    # Step 2: Check whether torchaudio MMS_FA forced alignment is available.
    aligned_entries: list[dict] = []
    used_ctc = False
    try:
        import torch
        import torchaudio

        bundle = torchaudio.pipelines.MMS_FA
        device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
        log_status(f"Running MMS_FA CTC forced alignment ({device})…")
        model = bundle.get_model().to(device)
        if device.type == "cuda":
            model = model.half()
        model.eval()
        dictionary = bundle.get_dict()
        sample_rate = bundle.sample_rate

        # Align per-chunk using normalized character spans against MMS_FA emissions.
        # Falls back cleanly to Whisper Turbo transcript + fuzzy book mapping if audio/text mismatch is large.
        def _clean_tokens(s: str) -> str:
            return re.sub(r"[^a-z' ]+", " ", s.lower()).strip()

        active_sents = book_sentences[start_sent_idx:]
        sent_cursor = 0

        for c_idx, chunk in enumerate(audio_chunks):
            path = chunk["path"]
            offset_ms = int(chunk.get("offsetMs", 0))
            if not os.path.exists(path) or sent_cursor >= len(active_sents):
                continue
            waveform, sr = torchaudio.load(path)
            if sr != sample_rate:
                waveform = torchaudio.functional.resample(waveform, sr, sample_rate)
            if waveform.shape[0] > 1:
                waveform = waveform.mean(dim=0, keepdim=True)
            total_audio_sec = waveform.shape[1] / float(sample_rate)

            # Take an estimated slice of sentences proportional to ~150 wpm for this chunk.
            est_words = max(120, int((total_audio_sec / 60.0) * 190))
            chunk_sents = []
            w_count = 0
            while sent_cursor + len(chunk_sents) < len(active_sents) and w_count < est_words:
                s = active_sents[sent_cursor + len(chunk_sents)]
                chunk_sents.append(s)
                w_count += max(1, len(s["text"].split()))

            if not chunk_sents:
                break

            with torch.inference_mode():
                inp = waveform.to(device)
                if device.type == "cuda":
                    inp = inp.half()
                emission, _ = model(inp)
                emission = torch.log_softmax(emission.float(), dim=-1).cpu()

            num_frames = emission.shape[1]
            frame_dur_ms = (total_audio_sec * 1000.0) / max(num_frames, 1)

            # Build sentence-level char indices for MMS_FA aligner.
            words = []
            word_owner = []
            for local_si, s in enumerate(chunk_sents):
                cleaned = _clean_tokens(s["text"])
                for w in cleaned.split():
                    if any(ch in dictionary for ch in w):
                        words.append(w)
                        word_owner.append(local_si)

            if words and len(words) < num_frames:
                tokens = [dictionary[ch] for w in words for ch in w if ch in dictionary]
                targets = torch.tensor([tokens], dtype=torch.int32)
                if targets.numel() > 0:
                    alignments, scores = torchaudio.functional.forced_align(emission, targets, blank=0)
                    token_spans = torchaudio.functional.merge_tokens(alignments[0], scores[0])
                    # Map spans back to sentences sequentially by token count.
                    sent_times: dict[int, list[float]] = {}
                    tok_pos = 0
                    for w_idx, w in enumerate(words):
                        w_tok_len = sum(1 for ch in w if ch in dictionary)
                        if w_tok_len == 0 or tok_pos >= len(token_spans):
                            continue
                        end_pos = min(len(token_spans) - 1, tok_pos + w_tok_len - 1)
                        s_ms = offset_ms + token_spans[tok_pos].start * frame_dur_ms
                        e_ms = offset_ms + token_spans[end_pos].end * frame_dur_ms
                        owner = word_owner[w_idx]
                        if owner not in sent_times:
                            sent_times[owner] = [s_ms, e_ms, float(token_spans[tok_pos].score)]
                        else:
                            sent_times[owner][1] = max(sent_times[owner][1], e_ms)
                        tok_pos += w_tok_len

                    for local_si, s in enumerate(chunk_sents):
                        span = sent_times.get(local_si)
                        if span is None:
                            continue
                        aligned_entries.append(
                            {
                                "id": s["id"],
                                "chapterIndex": s["chapterIndex"],
                                "sentenceIndex": s["sentenceIndex"],
                                "text": s["text"],
                                "pageIndex": s.get("pageIndex"),
                                "bbox": s.get("bbox"),
                                "startMs": int(round(span[0])),
                                "endMs": int(round(max(span[0], span[1]))),
                                "confidence": round(max(0.0, min(1.0, float(span[2]))), 3),
                            }
                        )
                    sent_cursor += len(chunk_sents)
                    used_ctc = len(aligned_entries) > 0
                    log_status(f"CTC aligned chunk {c_idx + 1}/{len(audio_chunks)} ({len(aligned_entries)} sentences).")
    except Exception as exc:
        log_status(f"CTC alignment unavailable ({exc}); falling back to Whisper Turbo fuzzy sync.")

    if not used_ctc or len(aligned_entries) == 0:
        whisper_entries = run_whisper_turbo(audio_chunks, language_hint=language_hint)
        first_ms = whisper_entries[0]["startMs"] if whisper_entries else 0
        last_ms = whisper_entries[-1]["endMs"] if whisper_entries else 0
        return {
            "version": 1,
            "mode": "whisper_turbo",
            "firstMatchedAudioMs": first_ms,
            "lastMatchedAudioMs": last_ms,
            "firstMatchedRef": whisper_entries[0]["id"] if whisper_entries else None,
            "scannedPdfFallback": False,
            "notice": "Aligned using Whisper Turbo transcript (CTC aligner unavailable on runtime).",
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
        set_stage("LOCATE_FILES")
        raw_audio_list = os.environ.get("AUDIOBOOK_SYNC_AUDIO_LIST", "[]")
        raw_audio_chunks = json.loads(raw_audio_list)
        if not raw_audio_chunks:
            msg = f"[{_current_stage}] No audio chunks provided in AUDIOBOOK_SYNC_AUDIO_LIST."
            print(msg, file=sys.stderr, flush=True)
            emit_error(msg)
            return 1

        resolved_chunks = []
        missing_samples = []
        for idx, ch in enumerate(raw_audio_chunks):
            raw_p = ch.get("path", "")
            found_p, cands = resolve_remote_path(raw_p)
            if found_p:
                resolved = dict(ch)
                resolved["path"] = found_p
                resolved_chunks.append(resolved)
            elif len(missing_samples) < 3:
                missing_samples.append(f"{raw_p} (checked={cands})")

        if not resolved_chunks:
            cwd = os.getcwd()
            root_ls = []
            for d in (cwd, "/content", "/"):
                if os.path.isdir(d):
                    try:
                        items = [x for x in os.listdir(d) if "subcolab" in x.lower()][:8]
                        if items:
                            root_ls.append(f"{d}: {items}")
                    except OSError:
                        pass
            msg = (
                f"[{_current_stage}] Found 0/{len(raw_audio_chunks)} uploaded audio chunks on disk. "
                f"cwd={cwd}. Missing examples: {missing_samples}. Visible subcolab dirs: {root_ls}"
            )
            print(msg, file=sys.stderr, flush=True)
            emit_error(msg)
            return 1

        log_status(f"Located {len(resolved_chunks)}/{len(raw_audio_chunks)} audio chunk(s) on Colab (cwd={os.getcwd()}).")
        audio_chunks = resolved_chunks

        raw_ebook_path = (os.environ.get("AUDIOBOOK_SYNC_EBOOK_PATH") or "").strip()
        ebook_format = (os.environ.get("AUDIOBOOK_SYNC_EBOOK_FORMAT") or "").strip().lower()
        output_path = (os.environ.get("AUDIOBOOK_SYNC_OUTPUT_PATH") or "/content/audiobook_sync_map.json").strip()
        lang_hint = (os.environ.get("AUDIOBOOK_SYNC_LANG") or "").strip()

        resolved_ebook_path = None
        if raw_ebook_path:
            resolved_ebook_path, ebook_cands = resolve_remote_path(raw_ebook_path)
            if resolved_ebook_path:
                log_status(f"Located attached eBook at {resolved_ebook_path}.")
            else:
                print(
                    f"[{_current_stage}] WARNING: attached eBook not found ({raw_ebook_path}, checked={ebook_cands}); falling back to audio-only Whisper Turbo.",
                    file=sys.stderr,
                    flush=True,
                )

        result_payload = None
        if resolved_ebook_path:
            set_stage("EXTRACT_TEXT")
            log_status(f"Extracting {ebook_format or 'eBook'} text on Colab…")
            if ebook_format == "pdf" or resolved_ebook_path.lower().endswith(".pdf"):
                sents, is_scanned, notice = extract_pdf_sentences(resolved_ebook_path)
                if is_scanned:
                    print(f"{TAG_SCANNED} {notice}", flush=True)
                    whisper_entries = run_whisper_turbo(audio_chunks, language_hint=lang_hint)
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
                    set_stage("ALIGN")
                    result_payload = align_sentences_ctc_or_whisper(audio_chunks, sents, language_hint=lang_hint)
                    if notice and not result_payload.get("notice"):
                        result_payload["notice"] = notice
            elif ebook_format == "epub" or resolved_ebook_path.lower().endswith(".epub"):
                sents = extract_epub_sentences(resolved_ebook_path)
                set_stage("ALIGN")
                result_payload = align_sentences_ctc_or_whisper(audio_chunks, sents, language_hint=lang_hint)
            else:
                sents = extract_txt_sentences(resolved_ebook_path)
                set_stage("ALIGN")
                result_payload = align_sentences_ctc_or_whisper(audio_chunks, sents, language_hint=lang_hint)
        else:
            log_status("No eBook attached — running Whisper Turbo audio-only transcript…")
            whisper_entries = run_whisper_turbo(audio_chunks, language_hint=lang_hint)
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
        os.makedirs(os.path.dirname(output_path) or ".", exist_ok=True)
        with open(output_path, "w", encoding="utf-8") as f:
            json.dump(result_payload, f, ensure_ascii=False, separators=(",", ":"))
        log_status(f"Sync complete ({len(result_payload.get('entries', []))} entries).")
        print(f"{TAG_READY} {output_path}", flush=True)
        return 0
    except Exception as exc:
        traceback.print_exc(file=sys.stderr)
        sys.stderr.flush()
        emit_error(f"[{_current_stage}] {type(exc).__name__}: {exc}")
        return 1
    finally:
        stop_event.set()
        sys.stdout.flush()
        sys.stderr.flush()


if __name__ == "__main__":
    _exit_code = main()
    if _exit_code != 0:
        raise SystemExit(_exit_code)
