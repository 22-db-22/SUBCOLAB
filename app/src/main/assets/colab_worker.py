#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
SUBCOLAB Android — Remote Colab T4 GPU Worker
- Emits BOTH English-translated subtitles AND original-language subtitles
- Supports advanced accuracy/audio cleanup options for re-translation:
  SUBCOLAB_CLEAN_AUDIO, SUBCOLAB_VOCAL_BOOST, SUBCOLAB_BEAM_SIZE, SUBCOLAB_INITIAL_PROMPT, SUBCOLAB_MODEL_ID
- Skips blocked YouTube download on Colab when SUBCOLAB_SKIP_COLAB_YT=True or SUBCOLAB_LOCAL_AUDIO is provided
"""

import ctypes
import fnmatch
import gc
import glob
import importlib
import importlib.abc
import importlib.machinery
import importlib.metadata
import json
import os
import re
import shutil
import signal
import site
import subprocess
import sys
import tarfile
import tempfile
import textwrap
import threading
import time
import traceback

# Force PyTorch-only runtime BEFORE any ML library is imported.
# Prevents Google Colab's preinstalled TensorFlow (built with protobuf 6.x gencode)
# from crashing transformers / qwen_asr / HF models with protobuf VersionError.
os.environ["USE_TF"] = "0"
os.environ["USE_FLAX"] = "0"
os.environ["USE_JAX"] = "0"
os.environ["USE_TORCH"] = "1"
os.environ["TRANSFORMERS_NO_TF"] = "1"
os.environ["TRANSFORMERS_NO_FLAX"] = "1"
os.environ["TF_CPP_MIN_LOG_LEVEL"] = "3"
os.environ["TOKENIZERS_PARALLELISM"] = "false"
# Enable Rust hf_transfer + Xet parallel downloads so 3B-7B models download in seconds instead of 9+ minutes
os.environ["HF_HUB_ENABLE_HF_TRANSFER"] = "1"
os.environ["HF_HUB_ENABLE_HF_XET"] = "1"
os.environ["HF_HUB_DOWNLOAD_TIMEOUT"] = "60"

_BLOCKED_NON_TORCH_PREFIXES = (
    "tensorflow",
    "tensorflow_core",
    "tensorflow_probability",
    "tensorboard",
    "tf_keras",
    "keras",
    "jax",
    "jaxlib",
    "flax",
)


class _BlockedFrameworkLoader(importlib.abc.Loader):
    def __init__(self, fullname: str):
        self.fullname = fullname

    def create_module(self, spec):
        raise ImportError(f"'{self.fullname}' is disabled in SUBCOLAB PyTorch-only runtime.")

    def exec_module(self, module):
        raise ImportError(f"'{self.fullname}' is disabled in SUBCOLAB PyTorch-only runtime.")


class _BlockUnwantedFrameworksFinder(importlib.abc.MetaPathFinder):
    def find_spec(self, fullname, path=None, target=None):
        if any(fullname == p or fullname.startswith(p + ".") for p in _BLOCKED_NON_TORCH_PREFIXES):
            return importlib.machinery.ModuleSpec(fullname, _BlockedFrameworkLoader(fullname))
        return None


def _activate_pytorch_only_shield() -> None:
    os.environ["USE_TF"] = "0"
    os.environ["USE_FLAX"] = "0"
    os.environ["USE_JAX"] = "0"
    os.environ["USE_TORCH"] = "1"
    os.environ["TRANSFORMERS_NO_TF"] = "1"
    os.environ["TRANSFORMERS_NO_FLAX"] = "1"
    os.environ["TF_CPP_MIN_LOG_LEVEL"] = "3"

    if not any(isinstance(f, _BlockUnwantedFrameworksFinder) for f in sys.meta_path):
        sys.meta_path.insert(0, _BlockUnwantedFrameworksFinder())

    # Purge any already-loaded broken TF/JAX/Flax modules in a warm Colab kernel
    for mod_name in list(sys.modules.keys()):
        if any(mod_name == p or mod_name.startswith(p + ".") for p in _BLOCKED_NON_TORCH_PREFIXES):
            sys.modules.pop(mod_name, None)

    # If transformers was already imported in a warm kernel with TF enabled, purge it so it reloads PyTorch-only
    iu = sys.modules.get("transformers.utils.import_utils")
    if iu is not None:
        tf_was_enabled = bool(
            getattr(iu, "_tensorflow_available", False)
            or getattr(iu, "_tf_available", False)
        )
        for attr in ("_tensorflow_available", "_tf_available", "_flax_available", "_jax_available"):
            if hasattr(iu, attr):
                try:
                    setattr(iu, attr, False)
                except Exception:
                    pass
        if tf_was_enabled:
            for mod_name in list(sys.modules.keys()):
                if mod_name == "transformers" or mod_name.startswith("transformers."):
                    sys.modules.pop(mod_name, None)


_activate_pytorch_only_shield()

VIDEO_URL        = os.environ.get("SUBCOLAB_VIDEO_URL", "").strip()
SOURCE_LANG      = os.environ.get("SUBCOLAB_SOURCE_LANG", "auto").strip() or "auto"
INITIAL_PROMPT   = os.environ.get("SUBCOLAB_INITIAL_PROMPT", "").strip()
CLEAN_AUDIO      = os.environ.get("SUBCOLAB_CLEAN_AUDIO", "False").lower() == "true"
VOCAL_BOOST      = os.environ.get("SUBCOLAB_VOCAL_BOOST", "False").lower() == "true"
BEAM_SIZE        = max(1, min(10, int(os.environ.get("SUBCOLAB_BEAM_SIZE", "5") or "5")))
MAX_LINE_WIDTH   = int(os.environ.get("SUBCOLAB_MAX_LINE_WIDTH", "42"))
MAX_LINE_COUNT   = int(os.environ.get("SUBCOLAB_MAX_LINE_COUNT", "2"))
PLAYER_CLIENT    = os.environ.get("SUBCOLAB_PLAYER_CLIENT", "default").strip() or "default"
MODEL_ID         = os.environ.get("SUBCOLAB_MODEL_ID", "large-v3").strip() or "large-v3"
ASR_MODEL_ID     = os.environ.get("SUBCOLAB_ASR_MODEL_ID", "").strip() or MODEL_ID
ASR_RECIPE_JSON  = os.environ.get("SUBCOLAB_ASR_RECIPE_JSON", "").strip()
TRANSLATE_MODEL_ID = os.environ.get("SUBCOLAB_TRANSLATE_MODEL_ID", "built-in").strip() or "built-in"
TRANSLATE_RECIPE_JSON = os.environ.get("SUBCOLAB_TRANSLATE_RECIPE_JSON", "").strip()
ALLOW_GTX_FALLBACK = os.environ.get("SUBCOLAB_ALLOW_GTX_FALLBACK", "True").lower() == "true"
EMIT_ORIGINAL    = os.environ.get("SUBCOLAB_EMIT_ORIGINAL", "False").lower() == "true"
EMIT_TRANSLIT    = os.environ.get("SUBCOLAB_EMIT_TRANSLIT", "False").lower() == "true"
SKIP_COLAB_YT    = os.environ.get("SUBCOLAB_SKIP_COLAB_YT", "False").lower() == "true"
STREAMING_QUEUE   = os.environ.get("SUBCOLAB_STREAMING_QUEUE", "False").lower() == "true"
COLAB_CHUNK_STREAM = os.environ.get("SUBCOLAB_COLAB_CHUNK_STREAM", "False").lower() == "true"
DOWNLOAD_MP4_ONLY = os.environ.get("SUBCOLAB_DOWNLOAD_MP4_ONLY", "False").lower() == "true"
MAX_HEIGHT        = max(360, min(1080, int(os.environ.get("SUBCOLAB_MAX_HEIGHT", "720") or "720")))
CHUNK_SEC         = max(12, min(60, int(os.environ.get("SUBCOLAB_CHUNK_SEC", "20") or "20")))
JOB_ID            = re.sub(r"[^A-Za-z0-9_-]", "", os.environ.get("SUBCOLAB_JOB_ID", "default").strip()) or "default"
TOTAL_DUR_HINT    = float(os.environ.get("SUBCOLAB_TOTAL_DURATION_SEC", "0") or "0")
RESUME_SEC        = max(0.0, float(os.environ.get("SUBCOLAB_RESUME_SEC", "0") or "0"))

WORKDIR          = "/content/subcolab_job"
QUEUE_DIR        = f"/content/subcolab_queue_{JOB_ID}"
COLAB_CHUNKS_DIR = f"/content/subcolab_chunks_{JOB_ID}"
MODEL_CACHE      = "/content/whisper_models"
COOKIES_PATH     = "/content/cookies.txt"
ABORT_PATH       = "/content/subcolab_abort"
EXPORT_MP4_PATH  = "/content/subcolab_mp4_export.mp4"
WORKER_PIDFILE     = "/content/subcolab_worker.pid"
PREFETCH_PIDFILE   = "/content/.subcolab_prefetch.pid"
PREFETCH_STAGE_FILE = "/content/.subcolab_prefetch_stage"
PREFETCH_LOG_FILE  = "/content/.subcolab_prefetch.log"
DEPS_MARKER        = "/content/.subcolab_deps_ok"
DESKTOP_UA     = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)


def _normalize_repo_id(raw: str) -> str:
    s = (raw or "").strip()
    for prefix in ("https://", "http://"):
        if s.lower().startswith(prefix):
            s = s[len(prefix):]
    if s.lower().startswith("www."):
        s = s[4:]
    for host in ("huggingface.co/", "hf.co/", "github.com/"):
        if s.lower().startswith(host):
            s = s[len(host):]
            break
    s = s.split("?", 1)[0].split("#", 1)[0].strip("/")
    parts = [p for p in s.split("/") if p]
    if len(parts) >= 2:
        repo = parts[1][:-4] if parts[1].lower().endswith(".git") else parts[1]
        return f"{parts[0]}/{repo}"
    return s


def _default_asr_recipe(model_id: str) -> dict:
    norm_id = _normalize_repo_id(model_id) if "/" in (model_id or "") else (model_id or "").strip()
    low = norm_id.lower()
    if "whisperjav" in low or "whisper-jav" in low:
        return {
            "id": norm_id or "meizhong986/WhisperJAV",
            "repoId": norm_id or "meizhong986/WhisperJAV",
            "adapterType": "WHISPER_JAV",
            "isJapaneseOnly": True,
            "asrOnlyRequiresTranslator": False,
            "preferredTranslatorId": None,
            "torchDtype": "float16",
            "pipPackages": ["faster-whisper", "ctranslate2", "hf_transfer"],
        }
    if "qwen3_asr" in low or "qwen3-asr" in low or "qwen3asr" in low:
        return {
            "id": norm_id,
            "repoId": norm_id,
            "adapterType": "QWEN3_ASR",
            "isJapaneseOnly": False,
            "asrOnlyRequiresTranslator": True,
            "preferredTranslatorId": "tencent/Hy-MT3-1.8B",
            "torchDtype": "float16",
            "pipPackages": ["qwen-asr", "transformers", "accelerate", "hf_transfer"],
        }
    if "haas" in low:
        return {
            "id": norm_id,
            "repoId": norm_id if "/" in norm_id else "third-intelligence/Haas-ja-v1.0",
            "adapterType": "HAAS_ASR",
            "isJapaneseOnly": True,
            "asrOnlyRequiresTranslator": True,
            "preferredTranslatorId": "cyberagent/CAT-Translate-3.3b",
            "torchDtype": "float32",
            "pipPackages": ["haas-asr @ git+https://github.com/third-intelligence/Haas-ASR.git", "hf_transfer"],
        }
    if "/" in norm_id and "faster-whisper" not in low:
        is_mono_whisper = any(k in low for k in ("kotoba", "reazonspeech", "anime-whisper", "thaki", "-ja-only", "japanese-asr")) or low.endswith(".en")
        is_multilingual_whisper = ("whisper" in low) and not is_mono_whisper
        is_asr_only = not is_multilingual_whisper
        return {
            "id": norm_id,
            "repoId": norm_id,
            "adapterType": "HF_ASR_PIPELINE",
            "isJapaneseOnly": False,
            "asrOnlyRequiresTranslator": is_asr_only,
            "preferredTranslatorId": (
                None if not is_asr_only else (
                    "tencent/Hy-MT3-1.8B" if ("-ko" in low or "_ko" in low or "korean" in low) else None
                )
            ),
            "torchDtype": "float16",
            "pipPackages": ["transformers", "accelerate", "hf_transfer"],
        }
    return {
        "id": norm_id or model_id,
        "repoId": norm_id or model_id,
        "adapterType": "FASTER_WHISPER",
        "isJapaneseOnly": False,
        "asrOnlyRequiresTranslator": False,
        "torchDtype": "float16",
        "pipPackages": [],
    }


def _default_translate_recipe(model_id: str) -> dict:
    norm_id = _normalize_repo_id(model_id) if "/" in (model_id or "") else (model_id or "built-in").strip()
    low = (norm_id or "built-in").lower()
    if low in ("built-in", "builtin", ""):
        return {"id": "built-in", "repoId": "built-in", "adapterType": "BUILT_IN_TRANSLATE"}
    if "gemini" in low:
        return {"id": norm_id, "repoId": norm_id, "adapterType": "GEMINI_TEXT_TRANSLATE"}
    if "gguf" in low or "sugoi" in low:
        return {
            "id": norm_id,
            "repoId": norm_id,
            "adapterType": "LLAMA_CPP_GGUF",
            "ggufFilename": "*Q4_K_M*.gguf",
            "pipPackages": ["llama-cpp-python", "huggingface_hub"],
            "promptTemplate": (
                "Translate the following line into natural English cleanly without commentary.\n\nSource: {source_text}\nEnglish:"
                if ("hy-mt" in low or "hy_mt" in low or "hymt" in low)
                else "Translate the following Japanese text to natural English cleanly without commentary.\n\nJapanese: {source_text}\nEnglish:"
            ),
        }
    if "hy-mt" in low or "hy_mt" in low or "hymt" in low:
        return {
            "id": norm_id,
            "repoId": norm_id,
            "adapterType": "HY_MT3",
            "torchDtype": "float16",
            "pipPackages": ["transformers", "accelerate", "sentencepiece"],
            "promptTemplate": (
                "Translate the following {source_lang} subtitle line into natural spoken English. "
                "Preserve slang, interjections, and conversational tone without commentary.\n\n"
                "{context_block}Line:\n{source_text}"
            ),
        }
    if "cat-translate" in low:
        return {
            "id": norm_id,
            "repoId": norm_id,
            "adapterType": "CAT_TRANSLATE",
            "torchDtype": "float16",
            "pipPackages": ["transformers", "accelerate"],
            "promptTemplate": "Translate the following Japanese text into English.\n\n{source_text}",
        }
    if "nllb" in low or "opus-mt" in low:
        return {
            "id": norm_id,
            "repoId": norm_id,
            "adapterType": "HF_SEQ2SEQ_MT",
            "pipPackages": ["transformers", "sentencepiece", "sacremoses"],
            "sourceLangCodeDefault": "jpn_Jpan",
            "targetLangCodeDefault": "eng_Latn",
        }
    return {
        "id": norm_id,
        "repoId": norm_id,
        "adapterType": "HF_CAUSAL_MT",
        "torchDtype": "float16",
        "pipPackages": ["transformers", "accelerate"],
        "promptTemplate": "Translate the following text into English.\n\n{source_text}",
    }


def _load_model_recipes():
    asr_rec = _default_asr_recipe(ASR_MODEL_ID)
    if ASR_RECIPE_JSON:
        try:
            parsed = json.loads(ASR_RECIPE_JSON)
            if isinstance(parsed, dict) and parsed.get("adapterType"):
                asr_rec.update(parsed)
        except Exception:
            pass

    # Normalize & auto-repair saved custom recipes (e.g. meizhong986/WhisperJAV saved earlier as HF_ASR_PIPELINE)
    if asr_rec.get("repoId"):
        asr_rec["repoId"] = _normalize_repo_id(str(asr_rec["repoId"]))
    asr_low_id = str(asr_rec.get("repoId") or asr_rec.get("id") or "").lower()
    if "whisperjav" in asr_low_id or "whisper-jav" in asr_low_id:
        asr_rec["adapterType"] = "WHISPER_JAV"
        asr_rec["isJapaneseOnly"] = True
        # WhisperJAV runs on faster-whisper large-v2 which HAS built-in English speech translation
        asr_rec["asrOnlyRequiresTranslator"] = False
        asr_rec["preferredTranslatorId"] = None
    elif ("qwen3_asr" in asr_low_id or "qwen3-asr" in asr_low_id) and asr_rec.get("adapterType") == "HF_ASR_PIPELINE":
        asr_rec["adapterType"] = "QWEN3_ASR"
    elif "haas" in asr_low_id and asr_rec.get("adapterType") == "HF_ASR_PIPELINE":
        asr_rec["adapterType"] = "HAAS_ASR"

    trans_rec = _default_translate_recipe(TRANSLATE_MODEL_ID)
    if TRANSLATE_RECIPE_JSON:
        try:
            parsed = json.loads(TRANSLATE_RECIPE_JSON)
            if isinstance(parsed, dict) and parsed.get("adapterType"):
                trans_rec.update(parsed)
        except Exception:
            pass
    if trans_rec.get("repoId") and "/" in str(trans_rec.get("repoId")):
        trans_rec["repoId"] = _normalize_repo_id(str(trans_rec["repoId"]))

    if asr_rec.get("asrOnlyRequiresTranslator") and trans_rec.get("adapterType") == "BUILT_IN_TRANSLATE":
        pref = (asr_rec.get("preferredTranslatorId") or "").strip()
        if pref:
            trans_rec = _default_translate_recipe(pref)
    return asr_rec, trans_rec

LANG_ALIASES = {
    "auto": None, "detect": None,
    "afrikaans": "af", "amharic": "am", "arabic": "ar", "assamese": "as",
    "azerbaijani": "az", "bashkir": "ba", "belarusian": "be", "bulgarian": "bg",
    "bengali": "bn", "bangla": "bn", "tibetan": "bo", "breton": "br",
    "bosnian": "bs", "catalan": "ca", "czech": "cs", "welsh": "cy",
    "danish": "da", "german": "de", "deutsch": "de", "greek": "el",
    "english": "en", "spanish": "es", "espanol": "es", "estonian": "et",
    "basque": "eu", "persian": "fa", "farsi": "fa", "finnish": "fi",
    "faroese": "fo", "french": "fr", "francais": "fr", "galician": "gl",
    "gujarati": "gu", "hausa": "ha", "hawaiian": "haw", "hebrew": "he",
    "iw": "he", "hindi": "hi", "croatian": "hr", "haitian": "ht",
    "hungarian": "hu", "armenian": "hy", "indonesian": "id", "in": "id",
    "icelandic": "is", "italian": "it", "italiano": "it",
    "japanese": "ja", "jp": "ja", "nihongo": "ja", "javanese": "jw",
    "georgian": "ka", "kazakh": "kk", "khmer": "km", "kannada": "kn",
    "korean": "ko", "kr": "ko", "hangul": "ko", "latin": "la",
    "luxembourgish": "lb", "lingala": "ln", "lao": "lo", "lithuanian": "lt",
    "latvian": "lv", "malagasy": "mg", "maori": "mi", "macedonian": "mk",
    "malayalam": "ml", "mongolian": "mn", "marathi": "mr", "malay": "ms",
    "maltese": "mt", "burmese": "my", "myanmar": "my", "nepali": "ne",
    "dutch": "nl", "flemish": "nl", "norwegian": "no", "occitan": "oc",
    "punjabi": "pa", "panjabi": "pa", "polish": "pl", "pashto": "ps",
    "portuguese": "pt", "romanian": "ro", "russian": "ru", "sanskrit": "sa",
    "sindhi": "sd", "sinhala": "si", "slovak": "sk", "slovenian": "sl",
    "shona": "sn", "somali": "so", "albanian": "sq", "serbian": "sr",
    "sundanese": "su", "swedish": "sv", "swahili": "sw", "tamil": "ta",
    "telugu": "te", "tajik": "tg", "thai": "th", "turkmen": "tk",
    "tagalog": "tl", "filipino": "tl", "turkish": "tr", "tatar": "tt",
    "ukrainian": "uk", "urdu": "ur", "uzbek": "uz", "vietnamese": "vi",
    "viet": "vi", "tiengviet": "vi", "yiddish": "yi", "yoruba": "yo",
    "chinese": "zh", "mandarin": "zh", "cn": "zh", "cantonese": "yue",
    "yue": "yue",
}


_PRINT_LOCK = threading.Lock()


def emit_line(line: str) -> None:
    with _PRINT_LOCK:
        print(line, flush=True)


def status(msg: str) -> None:
    emit_line(f"@@SUBCOLAB_STATUS@@ {msg}")


def abort_requested() -> bool:
    return os.path.isfile(ABORT_PATH)


def normalize_language(raw_lang: str, valid_codes=None):
    key = re.sub(r"[\s_-]+", "", (raw_lang or "").strip().lower())
    if not key or key in ("auto", "detect"):
        return None
    if key in LANG_ALIASES:
        code = LANG_ALIASES[key]
        if code is None:
            return None
        if valid_codes is not None and code not in valid_codes and code != "yue":
            return None
        return code
    if valid_codes is not None:
        if key in valid_codes:
            return key
        for vc, vname in (valid_codes.items() if isinstance(valid_codes, dict) else []):
            if re.sub(r"[\s_-]+", "", str(vname).lower()) == key:
                return vc
        status(f"Unrecognized language '{raw_lang}', falling back to auto-detect.")
        return None
    return key


def cleanup_temp_files(
    keep_abort: bool = False,
    keep_audio_path: str = "",
    keep_queue_dir: str = "",
    keep_chunks_dir: str = "",
    keep_export: bool = False,
) -> None:
    shutil.rmtree(WORKDIR, ignore_errors=True)
    keep_q_abs = os.path.abspath(keep_queue_dir) if keep_queue_dir else ""
    for q_dir in glob.glob("/content/subcolab_queue_*"):
        if keep_q_abs and os.path.abspath(q_dir) == keep_q_abs:
            continue
        shutil.rmtree(q_dir, ignore_errors=True)
    keep_c_abs = os.path.abspath(keep_chunks_dir) if keep_chunks_dir else ""
    for c_dir in glob.glob("/content/subcolab_chunks_*"):
        if keep_c_abs and os.path.abspath(c_dir) == keep_c_abs:
            continue
        shutil.rmtree(c_dir, ignore_errors=True)
    for p in ("/content/subcolab_seek.txt", "/content/audio_16k.wav"):
        if os.path.isfile(p):
            try:
                os.remove(p)
            except OSError:
                pass
    if not keep_abort and os.path.isfile(ABORT_PATH):
        try:
            os.remove(ABORT_PATH)
        except OSError:
            pass
    if not keep_export:
        for exp_file in glob.glob("/content/subcolab_mp4_export.*"):
            if os.path.isfile(exp_file):
                try:
                    os.remove(exp_file)
                except OSError:
                    pass
    keep_abs = os.path.abspath(keep_audio_path) if keep_audio_path else ""
    for relay_file in (
        glob.glob("/content/subcolab_relay_*")
        + glob.glob("/content/subcolab_relay_audio.*")
        + glob.glob("/content/subcolab_local_*")
    ):
        if keep_abs and os.path.abspath(relay_file) == keep_abs:
            continue
        if os.path.isfile(relay_file):
            try:
                os.remove(relay_file)
            except OSError:
                pass


def cleanup_stale_processes() -> None:
    for proc_name in ("ffmpeg", "yt-dlp"):
        subprocess.run(["pkill", "-9", "-x", proc_name], capture_output=True)

    if os.path.isfile(WORKER_PIDFILE):
        try:
            old_pid = int(open(WORKER_PIDFILE, encoding="utf-8").read().strip())
            if old_pid > 0 and old_pid != os.getpid() and old_pid != os.getppid():
                try:
                    os.kill(old_pid, signal.SIGKILL)
                except OSError:
                    pass
                time.sleep(0.2)
        except Exception:
            pass

    try:
        with open(WORKER_PIDFILE, "w", encoding="utf-8") as f:
            f.write(str(os.getpid()))
    except OSError:
        pass


def _handle_exit_signal(signum, _frame):
    cleanup_temp_files()
    sys.exit(128 + signum)


def _run_with_progress(cmd, label: str, interval: float = 12.0, shell: bool = False):
    t_start = time.time()
    proc = subprocess.Popen(
        cmd,
        shell=shell,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    output_tail = []

    def _drain():
        if proc.stdout is None:
            return
        for line in proc.stdout:
            s = line.strip()
            if s:
                output_tail.append(s)
                if len(output_tail) > 20:
                    output_tail.pop(0)

    t_reader = threading.Thread(target=_drain, daemon=True)
    t_reader.start()

    next_report = interval
    while proc.poll() is None:
        if abort_requested():
            proc.kill()
            raise RuntimeError("Job aborted by user during setup.")
        time.sleep(1.0)
        elapsed = time.time() - t_start
        if elapsed >= next_report:
            status(f"{label} ({elapsed:.0f}s elapsed)...")
            next_report = elapsed + interval

    t_reader.join(timeout=2.0)
    return proc.returncode, "\n".join(output_tail)


def _ensure_ytdlp(upgrade: bool = False) -> None:
    if not upgrade and shutil.which("yt-dlp") is not None:
        return
    status("Updating yt-dlp in Colab..." if upgrade else "Installing yt-dlp in Colab...")
    args = ["-U", "yt-dlp"] if upgrade else ["yt-dlp"]
    installed = False
    uv_bin = shutil.which("uv")
    if uv_bin:
        rc, _ = _run_with_progress(
            [uv_bin, "pip", "install", "--system", "-q", *args],
            "Installing yt-dlp",
        )
        installed = (rc == 0)
    if not installed:
        rc, tail = _run_with_progress(
            [sys.executable, "-m", "pip", "install", "-q", *args],
            "Installing yt-dlp via pip",
        )
        if rc != 0 and shutil.which("yt-dlp") is None:
            raise RuntimeError(f"yt-dlp install failed:\n{tail}")
    if shutil.which("yt-dlp") is None:
        raise RuntimeError("yt-dlp binary still not found after installation.")


def _ensure_ffmpeg() -> None:
    if shutil.which("ffmpeg") is not None:
        return
    status("Step 1/4: Installing ffmpeg...")
    rc, tail = _run_with_progress(
        "apt-get -qq update && apt-get -qq install -y ffmpeg",
        "Step 1/4: Installing ffmpeg",
        shell=True,
    )
    if rc != 0:
        raise RuntimeError(f"ffmpeg install failed:\n{tail}")


def _find_cuda_library_dirs():
    candidate_roots = list(site.getsitepackages())
    try:
        user_site = site.getusersitepackages()
        if user_site:
            candidate_roots.append(user_site)
    except Exception:
        pass

    search_dirs = []
    for root in candidate_roots:
        search_dirs.extend([
            os.path.join(root, "nvidia", "cublas", "lib"),
            os.path.join(root, "nvidia", "cudnn", "lib"),
            os.path.join(root, "torch", "lib"),
        ])
    search_dirs.extend([
        "/usr/local/cuda/lib64",
        "/usr/local/cuda-12/lib64",
        "/usr/lib/x86_64-linux-gnu",
    ])
    return [d for d in dict.fromkeys(search_dirs) if os.path.isdir(d)]


def _has_preinstalled_cuda_libs():
    has_cublas = False
    has_cudnn = False
    for d in _find_cuda_library_dirs():
        if glob.glob(os.path.join(d, "libcublas.so.12*")):
            has_cublas = True
        if glob.glob(os.path.join(d, "libcudnn.so.9*")):
            has_cudnn = True
    return has_cublas, has_cudnn


def _read_prefetch_stage() -> str:
    try:
        if os.path.isfile(PREFETCH_STAGE_FILE):
            return open(PREFETCH_STAGE_FILE, encoding="utf-8").read().strip()
    except OSError:
        pass
    return ""


def _cached_model_bytes(model_id: str = "") -> int:
    total = 0
    pattern = os.path.join(MODEL_CACHE, f"*{model_id}*") if model_id else os.path.join(MODEL_CACHE, "*")
    for root_dir in glob.glob(pattern):
        if not os.path.isdir(root_dir):
            continue
        for dirpath, _dirnames, filenames in os.walk(root_dir):
            for fn in filenames:
                fp = os.path.join(dirpath, fn)
                try:
                    total += os.path.getsize(fp)
                except OSError:
                    pass
    return total


def _terminate_prefetch_pid(pid: int) -> None:
    for sig in (signal.SIGTERM, signal.SIGKILL):
        try:
            os.kill(pid, sig)
        except OSError:
            break
        if sig == signal.SIGTERM:
            time.sleep(0.4)
    for p in (PREFETCH_PIDFILE, PREFETCH_STAGE_FILE):
        if os.path.isfile(p):
            try:
                os.remove(p)
            except OSError:
                pass


def _wait_for_prefetch_if_running(wait_for: str = "model", max_wait_sec: float = 165.0) -> bool:
    """Wait on background Colab pre-fetch with live status updates and stall protection.
    Returns True if pre-fetch appeared stalled and was aborted (so caller can use standard HTTP fallback).
    """
    if not os.path.isfile(PREFETCH_PIDFILE):
        return False
    try:
        pid = int(open(PREFETCH_PIDFILE, encoding="utf-8").read().strip())
    except Exception:
        pid = -1
    if pid <= 0 or pid == os.getpid():
        for p in (PREFETCH_PIDFILE, PREFETCH_STAGE_FILE):
            try:
                if os.path.isfile(p):
                    os.remove(p)
            except OSError:
                pass
        return False

    def _is_pid_alive() -> bool:
        try:
            os.kill(pid, 0)
            return True
        except OSError:
            return False

    stage = _read_prefetch_stage()
    if wait_for == "packages":
        if os.path.isfile(DEPS_MARKER) or (stage and stage != "packages"):
            return False
    elif wait_for == "model":
        if stage.startswith("model:") and stage.split(":", 1)[1].strip() != MODEL_ID:
            status(f"Switching pre-fetch to requested model ({MODEL_ID})...")
            _terminate_prefetch_pid(pid)
            return False
        if _has_cached_model_weights(MODEL_ID):
            return False

    t_start = time.time()
    last_progress_at = t_start
    last_bytes = _cached_model_bytes()
    last_log_size = os.path.getsize(PREFETCH_LOG_FILE) if os.path.isfile(PREFETCH_LOG_FILE) else 0
    next_report = 0.0
    stalled = False

    while (time.time() - t_start) < max_wait_sec:
        if abort_requested():
            return False
        if not _is_pid_alive():
            break

        cur_stage = _read_prefetch_stage()
        if wait_for == "packages":
            if os.path.isfile(DEPS_MARKER) or (cur_stage and cur_stage != "packages"):
                return False
        elif wait_for == "model":
            if cur_stage.startswith("model:") and cur_stage.split(":", 1)[1].strip() != MODEL_ID:
                status(f"Switching pre-fetch to requested model ({MODEL_ID})...")
                _terminate_prefetch_pid(pid)
                return False
            if _has_cached_model_weights(MODEL_ID):
                return False

        now = time.time()
        cur_bytes = _cached_model_bytes()
        cur_log_size = os.path.getsize(PREFETCH_LOG_FILE) if os.path.isfile(PREFETCH_LOG_FILE) else 0
        if cur_bytes > last_bytes + 1024 or cur_log_size > last_log_size:
            last_bytes = cur_bytes
            last_log_size = cur_log_size
            last_progress_at = now
        elif (now - last_progress_at) >= 45.0:
            stalled = True
            status("Background Colab pre-fetch stalled — resuming direct download...")
            _terminate_prefetch_pid(pid)
            break

        if now - t_start >= next_report:
            elapsed = now - t_start
            mb = cur_bytes / (1024.0 * 1024.0)
            if wait_for == "packages":
                status(f"Step 1/4: Finishing faster-whisper package setup in Colab ({elapsed:.0f}s)...")
            elif mb >= 1.0:
                status(f"Step 4/4: Downloading/loading faster-whisper {MODEL_ID} via pre-fetch ({elapsed:.0f}s, {mb:.0f} MB cached)...")
            else:
                status(f"Step 4/4: Preparing faster-whisper {MODEL_ID} via pre-fetch ({elapsed:.0f}s)...")
            emit_line("@@SUBCOLAB_HEARTBEAT@@")
            next_report = elapsed + 8.0

        time.sleep(1.0)

    if not _is_pid_alive():
        for p in (PREFETCH_PIDFILE, PREFETCH_STAGE_FILE):
            if os.path.isfile(p):
                try:
                    os.remove(p)
                except OSError:
                    pass
    elif (time.time() - t_start) >= max_wait_sec:
        stalled = True
        status("Background Colab pre-fetch timed out — resuming direct download...")
        _terminate_prefetch_pid(pid)

    return stalled


_STALE_ML_MODULE_PREFIXES = (
    "packaging",
    "huggingface_hub",
    "transformers",
    "tokenizers",
    "accelerate",
    "safetensors",
    "peft",
    "nemo",
    "haas_asr",
    "fla",
    "qwen_asr",
    "llama_cpp",
    "faster_whisper",
    "ctranslate2",
    "sentencepiece",
    "google.protobuf",
    "tensorflow",
    "tf_keras",
    "keras",
    "jax",
    "flax",
)

_ML_PACKAGE_MAP = {
    "llama_cpp": "llama-cpp-python",
    "huggingface_hub": "huggingface_hub",
    "hf_transfer": "hf_transfer",
    "haas_asr": "haas-asr @ git+https://github.com/third-intelligence/Haas-ASR.git",
    "faster_whisper": "faster-whisper",
    "ctranslate2": "ctranslate2",
    "qwen_asr": "qwen-asr",
    "nemo": "nemo_toolkit[asr]",
    "fla": "flash-linear-attention",
    "hydra": "hydra-core",
    "omegaconf": "omegaconf",
    "lhotse": "lhotse",
    "sentencepiece": "sentencepiece",
    "sacremoses": "sacremoses",
    "einops": "einops",
    "timm": "timm",
    "librosa": "librosa",
    "soundfile": "soundfile",
    "scipy": "scipy",
    "tiktoken": "tiktoken",
    "protobuf": "protobuf",
    "google": "protobuf",
    "accelerate": "accelerate",
    "transformers": "transformers",
    "tokenizers": "tokenizers",
    "safetensors": "safetensors",
    "peft": "peft",
    "bitsandbytes": "bitsandbytes",
    "silero_vad": "silero-vad",
    "pykakasi": "pykakasi",
    "korean_romanizer": "korean-romanizer",
    "fugashi": "fugashi",
    "unidic_lite": "unidic-lite",
    "opencc": "opencc-python-reimplemented",
    "soxr": "soxr",
    "resampy": "resampy",
    "pydub": "pydub",
    "noisereduce": "noisereduce",
    "whisper": "openai-whisper",
}


def _purge_python_import_caches() -> None:
    importlib.invalidate_caches()
    for mod_name in list(sys.modules.keys()):
        if any(mod_name == p or mod_name.startswith(p + ".") for p in _STALE_ML_MODULE_PREFIXES):
            sys.modules.pop(mod_name, None)
    _activate_pytorch_only_shield()


def _build_torch_constraints_file(requested_pkgs):
    req_names = set()
    for p in (requested_pkgs or []):
        base = re.split(r"[<>=!~;\[\s@]", str(p).strip(), maxsplit=1)[0].lower().replace("_", "-")
        if base:
            req_names.add(base)
    lines = []
    for pkg_name in ("torch", "torchaudio", "torchvision"):
        if pkg_name in req_names:
            continue
        try:
            ver = importlib.metadata.version(pkg_name)
            if ver:
                lines.append(f"{pkg_name}=={ver}")
        except Exception:
            pass
    if not lines:
        return None
    try:
        fd, path = tempfile.mkstemp(prefix="subcolab_constraints_", suffix=".txt")
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            fh.write("\n".join(lines) + "\n")
        return path
    except OSError:
        return None


def _run_pip_install_cmd(pkgs, label: str, extra_args=None, constraint_path=None):
    uv_bin = shutil.which("uv")
    extra = list(extra_args or [])
    if constraint_path:
        extra.extend(["-c", constraint_path])
    installed = False
    tail = ""
    if uv_bin:
        rc, tail = _run_with_progress(
            [uv_bin, "pip", "install", "--system", "-q", *extra, *pkgs],
            label,
        )
        installed = (rc == 0)
    if not installed:
        rc, tail = _run_with_progress(
            [sys.executable, "-m", "pip", "install", "-q", *extra, *pkgs],
            f"{label} (pip)",
        )
        installed = (rc == 0)
    return installed, tail


def _install_python_packages(pkgs, label: str, extra_args=None) -> None:
    if not pkgs:
        return
    extra = list(extra_args or [])
    skip_constraints = ("--no-deps" in extra)
    constraint_path = None if skip_constraints else _build_torch_constraints_file(pkgs)
    try:
        installed, tail = _run_pip_install_cmd(pkgs, label, extra_args=extra, constraint_path=constraint_path)
        if not installed and constraint_path:
            status(f"{label}: Retrying install without torch constraints...")
            installed, tail = _run_pip_install_cmd(pkgs, label, extra_args=extra, constraint_path=None)
        if not installed:
            raise RuntimeError(f"Package installation failed for {pkgs}:\n{tail}")
    finally:
        if constraint_path and os.path.isfile(constraint_path):
            try:
                os.remove(constraint_path)
            except OSError:
                pass
        _purge_python_import_caches()


def _self_heal_ml_call(fn, label: str, max_attempts: int = 4):
    """Runs an ML model load/call with automatic self-healing for common Colab errors:
    - Protobuf / TensorFlow VersionError (blocks TF & upgrades protobuf if non-TF code needs it)
    - Stale packaging._TrimmedRelease in Colab kernel
    - Missing pip packages (ModuleNotFoundError)
    - Stale transformers / tokenizers / huggingface_hub / accelerate API mismatches
    - Transient CUDA OOM (evicts warm models & clears VRAM cache)
    """
    _activate_pytorch_only_shield()
    repaired_actions = set()
    for attempt in range(max_attempts):
        try:
            return fn()
        except Exception as err:
            if attempt >= max_attempts - 1:
                raise
            err_type = type(err).__name__
            err_msg = str(err or "")
            low_msg = err_msg.lower()

            # 1. Protobuf / TensorFlow gencode-runtime VersionError
            is_protobuf_tf_err = (
                "versionerror" in err_type.lower()
                or "protobuf" in low_msg
                or "gencode" in low_msg
                or ("tensorflow" in low_msg and ("version" in low_msg or "import" in low_msg or "proto" in low_msg))
            )
            if is_protobuf_tf_err:
                if "tf_shield_purge" not in repaired_actions:
                    repaired_actions.add("tf_shield_purge")
                    status(f"{label}: Detected TensorFlow/Protobuf version mismatch — enforcing PyTorch-only shield & retrying...")
                    _purge_python_import_caches()
                    continue
                if "protobuf_upgrade" not in repaired_actions:
                    repaired_actions.add("protobuf_upgrade")
                    m_gen = re.search(r"gencode\s+(\d+\.\d+(?:\.\d+)?)", low_msg)
                    pb_spec = f"protobuf>={m_gen.group(1)}" if m_gen else "protobuf>=5.29.6"
                    status(f"{label}: Repairing Protobuf runtime ({pb_spec}) & retrying...")
                    _install_python_packages([pb_spec], f"{label}: Upgrading {pb_spec}", extra_args=["--upgrade"])
                    _purge_python_import_caches()
                    continue

            # 2. Stale packaging._TrimmedRelease
            is_packaging_err = (
                "_trimmedrelease" in low_msg
                or "packaging.version" in low_msg
                or (isinstance(err, ModuleNotFoundError) and (getattr(err, "name", "") or "").startswith("packaging"))
            )
            if is_packaging_err and "packaging" not in repaired_actions:
                repaired_actions.add("packaging")
                status(f"{label}: Repairing stale 'packaging' in Colab kernel (packaging>=24.1) & retrying...")
                _install_python_packages(
                    ["packaging>=24.1"],
                    f"{label}: Repairing packaging>=24.1",
                    extra_args=["--force-reinstall", "--no-deps"],
                )
                _purge_python_import_caches()
                continue

            # 3. Missing Python module (ModuleNotFoundError)
            missing_mod = None
            if isinstance(err, ModuleNotFoundError) and getattr(err, "name", None):
                missing_mod = str(err.name).split(".", 1)[0].strip()
            else:
                m_mod = re.search(r"no module named ['\"]([A-Za-z0-9_.-]+)['\"]", low_msg)
                if m_mod:
                    missing_mod = m_mod.group(1).split(".", 1)[0].strip()
            if missing_mod and missing_mod not in _BLOCKED_NON_TORCH_PREFIXES:
                action_key = f"mod:{missing_mod}"
                if action_key not in repaired_actions:
                    repaired_actions.add(action_key)
                    pkg = _ML_PACKAGE_MAP.get(missing_mod, missing_mod.replace("_", "-"))
                    status(f"{label}: Missing module '{missing_mod}', installing {pkg} & retrying...")
                    _install_python_packages([pkg], f"{label}: Installing {pkg}")
                    _purge_python_import_caches()
                    continue

            # 4. Stale transformers / huggingface_hub / tokenizers / accelerate mismatch
            is_hf_version_err = (
                isinstance(err, (ImportError, AttributeError, KeyError, ValueError))
                and any(
                    kw in low_msg
                    for kw in (
                        "transformers",
                        "huggingface_hub",
                        "tokenizers",
                        "accelerate",
                        "does not recognize this architecture",
                        "unrecognized model",
                        "cannot import name",
                        "requires the latest version",
                        "sentencepiece",
                    )
                )
            )
            if is_hf_version_err and "hf_upgrade" not in repaired_actions:
                repaired_actions.add("hf_upgrade")
                upgrade_pkgs = ["transformers", "huggingface_hub", "tokenizers", "accelerate"]
                if "sentencepiece" in low_msg:
                    upgrade_pkgs.append("sentencepiece")
                status(f"{label}: Upgrading HuggingFace stack ({err_type}) & retrying...")
                _install_python_packages(upgrade_pkgs, f"{label}: Upgrading transformers stack", extra_args=["--upgrade"])
                _purge_python_import_caches()
                continue

            # 5. CUDA OOM recovery
            if "out of memory" in low_msg and "cuda_oom" not in repaired_actions:
                repaired_actions.add("cuda_oom")
                status(f"{label}: Freeing GPU VRAM after CUDA OOM & retrying...")
                try:
                    _evict_cached_models_for_vram(min_free_gb=12.0)
                except Exception:
                    pass
                gc.collect()
                try:
                    import torch
                    if torch.cuda.is_available():
                        torch.cuda.empty_cache()
                except Exception:
                    pass
                continue

            raise


def ensure_packages() -> None:
    _activate_pytorch_only_shield()
    asr_recipe, trans_recipe = _load_model_recipes()
    asr_adapter = asr_recipe.get("adapterType", "FASTER_WHISPER")
    trans_adapter = trans_recipe.get("adapterType", "BUILT_IN_TRANSLATE")

    if asr_adapter in ("FASTER_WHISPER", "WHISPER_JAV"):
        _wait_for_prefetch_if_running(wait_for="packages", max_wait_sec=45.0)
    need_ytdlp = COLAB_CHUNK_STREAM or ((not SKIP_COLAB_YT) and (not STREAMING_QUEUE) and (not os.environ.get("SUBCOLAB_LOCAL_AUDIO", "").strip()))
    status("Step 1/4: Checking Colab Python packages...")

    try:
        import packaging.version as _pv
        if not hasattr(_pv, "_TrimmedRelease"):
            raise ImportError("_TrimmedRelease missing from packaging.version")
    except Exception:
        status("Step 1/4: Upgrading packaging>=24.1 for Python 3.13 / transformers compatibility...")
        _install_python_packages(
            ["packaging>=24.1"],
            "Step 1/4: Upgrading packaging>=24.1",
            extra_args=["--force-reinstall", "--no-deps"],
        )

    _ensure_ffmpeg()
    if need_ytdlp:
        _ensure_ytdlp(upgrade=False)

    # 1. Core ASR runtime packages
    if asr_adapter in ("FASTER_WHISPER", "WHISPER_JAV"):
        has_whisper_stack = False
        has_hf_transfer = False
        try:
            import faster_whisper  # noqa: F401
            import av  # noqa: F401
            av_major = int(str(getattr(av, "__version__", "99")).split(".", 1)[0])
            has_whisper_stack = (av_major < 18)
        except Exception:
            has_whisper_stack = False
        try:
            import hf_transfer  # noqa: F401
            has_hf_transfer = True
        except Exception:
            has_hf_transfer = False

        if not (os.path.isfile(DEPS_MARKER) and has_whisper_stack) and not (has_whisper_stack and shutil.which("ffmpeg")):
            has_cublas, has_cudnn = _has_preinstalled_cuda_libs()
            status("Step 1/4: Installing faster-whisper & CUDA 12 libraries in Colab...")
            pkgs = ["faster-whisper", "av<18", "ctranslate2", "hf_transfer"]
            if not has_cublas:
                pkgs.append("nvidia-cublas-cu12")
            if not has_cudnn:
                pkgs.append("nvidia-cudnn-cu12==9.*")
            _install_python_packages(pkgs, "Step 1/4: Installing faster-whisper & CUDA 12 libraries")
            try:
                open(DEPS_MARKER, "w").close()
            except OSError:
                pass
        elif not has_hf_transfer:
            _install_python_packages(["hf_transfer"], "Step 1/4: Installing hf_transfer")

    elif asr_adapter == "HAAS_ASR":
        has_haas = False
        has_nemo = False
        try:
            import haas_asr  # noqa: F401
            has_haas = True
        except Exception:
            has_haas = False
        try:
            import nemo.collections.asr  # noqa: F401
            has_nemo = True
        except Exception:
            has_nemo = False
        if not (has_haas and has_nemo):
            haas_pkgs = list(asr_recipe.get("pipPackages") or ["haas-asr @ git+https://github.com/third-intelligence/Haas-ASR.git"])
            if not has_nemo and not any("nemo" in p.lower() or "haas" in p.lower() for p in haas_pkgs):
                haas_pkgs.append("nemo_toolkit[asr]")
            status("Step 1/4: Installing Haas-ja ASR & NeMo runtime in Colab...")
            _install_python_packages(haas_pkgs, "Step 1/4: Installing Haas-ASR runtime")
        try:
            import hf_transfer  # noqa: F401
        except Exception:
            try:
                _install_python_packages(["hf_transfer"], "Step 1/4: Installing hf_transfer")
            except Exception:
                pass

    elif asr_adapter == "QWEN3_ASR":
        need_pkgs = []
        for mod, pkg in (
            ("qwen_asr", "qwen-asr"),
            ("transformers", "transformers"),
            ("accelerate", "accelerate"),
            ("hf_transfer", "hf_transfer"),
        ):
            try:
                __import__(mod)
            except Exception:
                need_pkgs.append(pkg)
        for p in (asr_recipe.get("pipPackages") or []):
            if p and "vllm" not in p.lower() and p not in need_pkgs:
                base_mod = p.split("==")[0].split(">=")[0].strip().replace("-", "_")
                try:
                    __import__(base_mod)
                except Exception:
                    need_pkgs.append(p)
        if need_pkgs:
            _install_python_packages(need_pkgs, "Step 1/4: Installing Qwen3-ASR packages")

    elif asr_adapter == "HF_ASR_PIPELINE":
        need_pkgs = []
        for mod, pkg in (("transformers", "transformers"), ("accelerate", "accelerate"), ("hf_transfer", "hf_transfer")):
            try:
                __import__(mod)
            except Exception:
                need_pkgs.append(pkg)
        for p in (asr_recipe.get("pipPackages") or []):
            if p and p not in need_pkgs:
                base_mod = p.split("==")[0].split(">=")[0].strip().replace("-", "_")
                try:
                    __import__(base_mod)
                except Exception:
                    need_pkgs.append(p)
        if need_pkgs:
            _install_python_packages(need_pkgs, "Step 1/4: Installing HuggingFace ASR packages")

    # 2. Additional Translator packages (always include hf_transfer for blazing parallel weight downloads)
    trans_missing = []
    if trans_adapter in ("CAT_TRANSLATE", "HY_MT3", "HF_CAUSAL_MT"):
        for mod, pkg in (("transformers", "transformers"), ("accelerate", "accelerate"), ("sentencepiece", "sentencepiece"), ("hf_transfer", "hf_transfer")):
            try:
                __import__(mod)
            except Exception:
                trans_missing.append(pkg)
    elif trans_adapter == "HF_SEQ2SEQ_MT":
        for mod, pkg in (("transformers", "transformers"), ("sentencepiece", "sentencepiece"), ("sacremoses", "sacremoses"), ("hf_transfer", "hf_transfer")):
            try:
                __import__(mod)
            except Exception:
                trans_missing.append(pkg)
    elif trans_adapter == "LLAMA_CPP_GGUF":
        has_llama = False
        try:
            import llama_cpp  # noqa: F401
            has_llama = True
        except Exception:
            has_llama = False
        if not has_llama:
            status("Step 1/4: Installing llama-cpp-python (CUDA) for GGUF translator...")
            installed_llama = False
            for idx_url in (
                "https://abetlen.github.io/llama-cpp-python/whl/cu124",
                "https://abetlen.github.io/llama-cpp-python/whl/cu121",
            ):
                try:
                    _install_python_packages(
                        ["llama-cpp-python", "huggingface_hub"],
                        "Step 1/4: Installing llama-cpp-python CUDA wheel",
                        extra_args=["--extra-index-url", idx_url],
                    )
                    installed_llama = True
                    break
                except Exception:
                    pass
            if not installed_llama:
                _install_python_packages(["llama-cpp-python", "huggingface_hub"], "Step 1/4: Installing llama-cpp-python")

    for p in (trans_recipe.get("pipPackages") or []):
        if p and "llama-cpp-python" not in p and p not in trans_missing:
            # Avoid duplicate reinstalls for transformers/sentencepiece if already present
            base_mod = p.split("==")[0].split(">=")[0].strip().replace("-", "_")
            try:
                __import__(base_mod)
            except Exception:
                trans_missing.append(p)
    if trans_missing:
        _install_python_packages(trans_missing, f"Step 1/4: Installing {trans_adapter} packages")

    # 3. Offline Romaji / Korean Romanizer packages when transliteration is requested
    if EMIT_TRANSLIT and (not ALLOW_GTX_FALLBACK or normalize_language(SOURCE_LANG) in ("ko", "ja")):
        for mod, pkg in (("pykakasi", "pykakasi"), ("korean_romanizer", "korean-romanizer")):
            try:
                __import__(mod)
            except Exception:
                try:
                    _install_python_packages([pkg], f"Step 1/4: Installing {pkg}")
                except Exception:
                    pass

    _purge_python_import_caches()
    status("Step 1/4: Colab packages ready.")


def preload_cuda_libs() -> None:
    lib_dirs = []
    loaded = {"cublas": False, "cudnn": False}

    for search_dir in _find_cuda_library_dirs():
        for cublas_file in glob.glob(os.path.join(search_dir, "libcublas.so.12*")):
            lib_dirs.append(os.path.dirname(cublas_file))
            if not loaded["cublas"] and cublas_file.endswith("libcublas.so.12"):
                try:
                    ctypes.CDLL(cublas_file, mode=ctypes.RTLD_GLOBAL)
                    loaded["cublas"] = True
                except OSError:
                    pass

        for cudnn_file in glob.glob(os.path.join(search_dir, "libcudnn.so.9*")):
            lib_dirs.append(os.path.dirname(cudnn_file))
            if not loaded["cudnn"] and cudnn_file.endswith("libcudnn.so.9"):
                try:
                    ctypes.CDLL(cudnn_file, mode=ctypes.RTLD_GLOBAL)
                    loaded["cudnn"] = True
                except OSError:
                    pass

    if lib_dirs:
        unique_dirs = list(dict.fromkeys(lib_dirs))
        prev = os.environ.get("LD_LIBRARY_PATH", "")
        os.environ["LD_LIBRARY_PATH"] = ":".join(unique_dirs) + (f":{prev}" if prev else "")

    status(f"Step 2/4: CUDA libs preloaded (cuBLAS={loaded['cublas']}, cuDNN9={loaded['cudnn']})")


_TITLE_EMITTED = False


def _translate_to_english(text: str) -> str:
    raw = (text or "").strip()
    if not raw or not any(ord(ch) > 127 for ch in raw):
        return raw
    if not ALLOW_GTX_FALLBACK:
        return raw
    import urllib.parse
    import urllib.request

    try:
        q = urllib.parse.quote(raw[:220])
        url = f"https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=en&dt=t&q={q}"
        req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(req, timeout=5) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        translated = "".join(
            seg[0] for seg in (data[0] or []) if isinstance(seg, list) and seg and seg[0]
        ).strip()
        return translated or raw
    except Exception:
        return raw


def _romanize_single(text: str, source_lang: str = "auto") -> str:
    raw = (text or "").strip()
    if not raw or not any(ord(ch) > 127 for ch in raw):
        return raw
    if not ALLOW_GTX_FALLBACK:
        return raw
    import urllib.parse
    import urllib.request

    sl = (source_lang or "auto").strip() or "auto"
    try:
        q = urllib.parse.quote(raw[:400])
        url = f"https://translate.googleapis.com/translate_a/single?client=gtx&sl={sl}&tl=en&dt=rm&q={q}"
        req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(req, timeout=6) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        parts = []
        for seg in (data[0] or []):
            if not isinstance(seg, list):
                continue
            cand = None
            if len(seg) > 3 and isinstance(seg[3], str) and seg[3].strip():
                cand = seg[3].strip()
            elif len(seg) > 2 and isinstance(seg[2], str) and seg[2].strip():
                cand = seg[2].strip()
            if cand:
                parts.append(cand)
        joined = " ".join(parts).strip()
        return joined or raw
    except Exception:
        return raw


def _romanize_cues_local_offline(texts, source_lang: str = "auto"):
    low_lang = (source_lang or "").strip().lower()
    has_ko = low_lang in ("ko", "kr", "korean") or any(
        any(
            "\uac00" <= ch <= "\ud7a3" or "\u1100" <= ch <= "\u11ff" or "\u3130" <= ch <= "\u318f"
            for ch in t
        )
        for t in texts
    )
    if has_ko:
        try:
            from korean_romanizer.romanizer import Romanizer
            out = []
            for line in texts:
                if not line or not any(ord(c) > 127 for c in line):
                    out.append(line)
                    continue
                rom = re.sub(r"\s+", " ", Romanizer(line).romanize() or "").strip()
                out.append(rom or line)
            return out
        except Exception:
            pass

    has_ja = low_lang in ("ja", "jp", "japanese") or any(
        any("\u3040" <= ch <= "\u30ff" or "\u4e00" <= ch <= "\u9fff" for ch in t)
        for t in texts
    )
    if not has_ja:
        return None
    try:
        import pykakasi
        kks = pykakasi.kakasi()
        out = []
        for line in texts:
            if not line or not any(ord(c) > 127 for c in line):
                out.append(line)
                continue
            items = kks.convert(line)
            rom = " ".join(
                (it.get("hepburn") or it.get("orig") or "").strip()
                for it in items
            )
            rom = re.sub(r"\s+", " ", rom).strip()
            out.append(rom or line)
        return out
    except Exception:
        return None


def _romanize_cues(cue_tuples, source_lang: str = "auto"):
    """Returns list of transliterated strings aligned 1:1 with cue_tuples=(start, end, text)."""
    if not cue_tuples:
        return []
    texts = [re.sub(r"\s+", " ", (t or "").strip()) for _, _, t in cue_tuples]
    offline = _romanize_cues_local_offline(texts, source_lang=source_lang)
    if offline is not None and len(offline) == len(texts):
        return offline
    if not ALLOW_GTX_FALLBACK:
        return texts
    joined = "\n".join(texts)
    if len(joined) <= 900 and any(ord(ch) > 127 for ch in joined):
        batched = _romanize_single(joined, source_lang=source_lang)
        split_lines = [ln.strip() for ln in batched.splitlines() if ln.strip()]
        if len(split_lines) == len(texts):
            return split_lines
    return [_romanize_single(t, source_lang=source_lang) for t in texts]


def _safe_english_slug(title: str, fallback: str = "SUBCOLAB_Translated_Video") -> str:
    import unicodedata

    raw = re.sub(r"\s*-\s*(YouTube|Dailymotion)\s*$", "", (title or "").strip(), flags=re.IGNORECASE)
    ascii_only = unicodedata.normalize("NFKD", raw).encode("ascii", "ignore").decode("ascii")
    cleaned = re.sub(r"[^A-Za-z0-9]+", "_", ascii_only).strip("_")
    cleaned = re.sub(r"_+", "_", cleaned)
    if len(cleaned) > 72:
        cut = cleaned[:72].rsplit("_", 1)[0]
        cleaned = cut or cleaned[:72]
    if sum(ch.isalpha() for ch in cleaned) >= 3:
        return cleaned
    return fallback


def _maybe_emit_english_title(raw_text: str, from_cue: bool = False) -> None:
    global _TITLE_EMITTED
    if _TITLE_EMITTED:
        return
    translated = raw_text if from_cue else _translate_to_english(raw_text)
    slug = _safe_english_slug(translated, fallback="")
    if not slug:
        return
    if from_cue and len(slug.split("_")) < 2 and len(slug) < 8:
        return
    _TITLE_EMITTED = True
    emit_line(f"@@SUBCOLAB_TITLE@@ {slug}")
    status(f"English title: {slug}")


def _normalize_youtube_url(url: str) -> str:
    m = re.search(r"youtube\.com/(?:shorts|live)/([A-Za-z0-9_-]{6,})", url)
    if m:
        return f"https://www.youtube.com/watch?v={m.group(1)}"
    return url


def download_audio(url: str, dest_dir: str):
    import urllib.parse

    _ensure_ytdlp(upgrade=False)
    status("Step 3/4: Downloading audio stream on Colab datacenter fiber...")
    marker = os.path.join(dest_dir, "_ytdlp_path.txt")
    parsed = urllib.parse.urlparse(url)
    host = parsed.netloc.lower()
    is_youtube = ("youtube.com" in host or "youtu.be" in host)

    if is_youtube and SKIP_COLAB_YT:
        return None, "bot_blocked"

    if is_youtube:
        url = _normalize_youtube_url(url)
        attempts = [(c, False) for c in dict.fromkeys([PLAYER_CLIENT, "default", "mweb", "android_vr"])]
    else:
        attempts = [("default", False), ("default", True)]

    last_err = ""
    upgraded_once = False

    for idx, (client, use_desktop_headers) in enumerate(attempts):
        if abort_requested():
            return None, "aborted"

        if not is_youtube and idx > 0 and not upgraded_once:
            upgraded_once = True
            run_upgrade_err = None
            try:
                _ensure_ytdlp(upgrade=True)
            except Exception as ue:
                run_upgrade_err = ue
            if run_upgrade_err is not None:
                status(f"yt-dlp upgrade skipped: {run_upgrade_err}")

        for old_raw in glob.glob(os.path.join(dest_dir, "raw_audio.*")):
            try:
                os.remove(old_raw)
            except OSError:
                pass
        if os.path.exists(marker):
            os.remove(marker)

        cmd = [
            "yt-dlp",
            "--no-playlist",
            "--no-warnings",
            "--force-overwrites",
            "--geo-bypass",
            "--newline",
            "--progress-delta", "4",
            "--concurrent-fragments", "8",
            "--socket-timeout", "20",
            "--retries", "2",
            "--fragment-retries", "2",
            "--no-part",
            "-f", "ba/b/best/worst",
            "-o", os.path.join(dest_dir, "raw_audio.%(ext)s"),
            "--no-simulate",
            "--print", "before_dl:SUBCOLAB_META_TITLE:%(title).150s",
            "--print-to-file", "after_move:filepath", marker,
        ]
        if is_youtube and client != "default":
            cmd.extend(["--extractor-args", f"youtube:player_client={client}"])
        if use_desktop_headers and parsed.scheme and parsed.netloc:
            cmd.extend(["--user-agent", DESKTOP_UA, "--referer", f"{parsed.scheme}://{parsed.netloc}/"])
        if os.path.isfile(COOKIES_PATH):
            cmd.extend(["--cookies", COOKIES_PATH])
        cmd.append(url)

        proc = subprocess.Popen(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            bufsize=1,
        )
        deadline = time.time() + 180
        tail_lines = []
        assert proc.stdout is not None
        for raw_line in proc.stdout:
            if abort_requested():
                proc.kill()
                return None, "aborted"
            line = raw_line.strip()
            if not line:
                continue
            tail_lines.append(line)
            if len(tail_lines) > 25:
                tail_lines.pop(0)
            if line.startswith("SUBCOLAB_META_TITLE:") and not _TITLE_EMITTED:
                raw_title = line.split("SUBCOLAB_META_TITLE:", 1)[1]
                _maybe_emit_english_title(raw_title, from_cue=False)
            elif "[download]" in line:
                status(f"yt-dlp: {line}")
            if time.time() > deadline:
                proc.kill()
                tail_lines.append("yt-dlp timed out")
                break

        rc = proc.wait()
        if abort_requested():
            return None, "aborted"
        if rc == 0 and os.path.exists(marker):
            path = open(marker, encoding="utf-8").read().strip().splitlines()[-1]
            os.remove(marker)
            if os.path.isfile(path):
                return path, None
        last_err = "\n".join(tail_lines[-12:])
        if is_youtube:
            status(f"yt-dlp client '{client}' failed, trying fallback...")
        elif idx == 0:
            status("Retrying non-YouTube audio fetch with upgraded yt-dlp & desktop headers...")

    if is_youtube:
        return None, "bot_blocked"

    raise RuntimeError(f"yt-dlp failed across all clients:\n{last_err}")


def _download_video_with_ytdlp(url: str, output_mp4: str, max_height: int = 720, emit_title: bool = False) -> str:
    import urllib.parse

    _ensure_ffmpeg()
    _ensure_ytdlp(upgrade=False)

    parsed = urllib.parse.urlparse(url)
    h = max(360, min(1080, int(max_height or 720)))
    formats = [
        f"bv*[height<={h}][vcodec!^=av01]+ba/bv*[height<={h}]+ba/b[height<={h}]/b",
        f"b[height<={h}]/b/best/worst",
    ]
    last_err = ""
    for attempt_idx, use_desktop in enumerate((False, True)):
        if abort_requested():
            raise RuntimeError("Job aborted by user.")
        if attempt_idx > 0:
            try:
                _ensure_ytdlp(upgrade=True)
            except Exception:
                pass
        for fmt in formats:
            if os.path.isfile(output_mp4):
                try:
                    os.remove(output_mp4)
                except OSError:
                    pass
            status(f"Colab relay: downloading <={h}p MP4...")
            cmd = [
                "yt-dlp",
                "--no-playlist",
                "--no-warnings",
                "--force-overwrites",
                "--no-part",
                "--geo-bypass",
                "--newline",
                "--progress-delta", "4",
                "--concurrent-fragments", "8",
                "--socket-timeout", "20",
                "--retries", "2",
                "--fragment-retries", "2",
                "-f", fmt,
                "--merge-output-format", "mp4",
                "-o", output_mp4,
            ]
            if emit_title:
                cmd.extend(["--no-simulate", "--print", "before_dl:SUBCOLAB_META_TITLE:%(title).150s"])
            if use_desktop and parsed.scheme and parsed.netloc:
                cmd.extend(["--user-agent", DESKTOP_UA, "--referer", f"{parsed.scheme}://{parsed.netloc}/"])
            if os.path.isfile(COOKIES_PATH):
                cmd.extend(["--cookies", COOKIES_PATH])
            cmd.append(url)

            proc = subprocess.Popen(
                cmd,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                bufsize=1,
            )
            tail_lines = []
            t_start = time.time()
            assert proc.stdout is not None
            for raw_line in proc.stdout:
                if abort_requested():
                    proc.kill()
                    raise RuntimeError("Job aborted by user.")
                line = raw_line.strip()
                if not line:
                    continue
                if line.startswith("SUBCOLAB_META_TITLE:"):
                    if emit_title and not _TITLE_EMITTED:
                        raw_title = line.split("SUBCOLAB_META_TITLE:", 1)[1]
                        _maybe_emit_english_title(raw_title, from_cue=False)
                    continue
                tail_lines.append(line)
                if len(tail_lines) > 20:
                    tail_lines.pop(0)
                if time.time() - t_start >= 12.0 and "[download]" in line:
                    status(f"Colab relay MP4: {line}")

            rc = proc.wait()
            if rc == 0 and os.path.isfile(output_mp4) and os.path.getsize(output_mp4) > 0:
                return output_mp4
            last_err = "\n".join(tail_lines)

    raise RuntimeError(f"Colab MP4 relay failed:\n{last_err}")


def download_mp4_export(url: str, output_mp4: str, max_height: int = 720) -> str:
    _download_video_with_ytdlp(url, output_mp4, max_height=max_height, emit_title=False)
    emit_line(f"@@SUBCOLAB_MP4_READY@@ {output_mp4}")
    status("Colab relay MP4 ready for transfer.")
    return output_mp4


def _probe_codecs_mpegts_ok(video_path: str) -> bool:
    try:
        res = subprocess.run(
            [
                "ffprobe", "-v", "error",
                "-show_entries", "stream=codec_type,codec_name",
                "-of", "csv=p=0",
                video_path,
            ],
            capture_output=True,
            text=True,
            timeout=15,
        )
        if res.returncode != 0:
            return False
        vcodec = ""
        acodec = ""
        for line in res.stdout.splitlines():
            parts = [p.strip().lower() for p in line.split(",")]
            if len(parts) >= 2:
                if parts[0] == "video" and not vcodec:
                    vcodec = parts[1]
                elif parts[0] == "audio" and not acodec:
                    acodec = parts[1]
        v_ok = vcodec.startswith(("avc", "h264", "hevc", "hev1", "mp4v"))
        a_ok = (not acodec) or acodec == "none" or acodec.startswith(("mp4a", "aac", "mp3"))
        return v_ok and a_ok
    except Exception:
        return False


def _segment_video_for_remote_chunks(video_path: str, out_dir: str, chunk_sec: int):
    shutil.rmtree(out_dir, ignore_errors=True)
    os.makedirs(out_dir, exist_ok=True)
    prefer_ts = _probe_codecs_mpegts_ok(video_path)
    attempts = [("mpegts", "ts", True), ("matroska", "mkv", False)] if prefer_ts else [("matroska", "mkv", False)]

    last_err = ""
    for seg_fmt, ext, use_ts in attempts:
        for old_f in glob.glob(os.path.join(out_dir, "*")):
            try:
                os.remove(old_f)
            except OSError:
                pass
        csv_path = os.path.join(out_dir, "segments.csv")
        pattern = os.path.join(out_dir, f"chunk_%03d.{ext}")
        cmd = [
            "ffmpeg", "-nostdin", "-y",
            "-hide_banner", "-loglevel", "warning",
            "-i", video_path,
            "-map", "0:v:0", "-map", "0:a:0?",
            "-c", "copy",
            "-f", "segment",
            "-segment_time", str(chunk_sec),
            "-segment_format", seg_fmt,
            "-reset_timestamps", "1",
            "-segment_list_type", "csv",
            "-segment_list", csv_path,
            pattern,
        ]
        res = subprocess.run(cmd, capture_output=True, text=True)
        if res.returncode == 0 and os.path.isfile(csv_path):
            parsed_chunks = []
            idx = 0
            for raw in open(csv_path, encoding="utf-8"):
                parts = raw.strip().split(",")
                if len(parts) < 3:
                    continue
                fname = ",".join(parts[:-2]).strip()
                try:
                    c_start = float(parts[-2].strip())
                    c_end = float(parts[-1].strip())
                except ValueError:
                    continue
                c_path = os.path.join(out_dir, fname)
                if os.path.isfile(c_path) and os.path.getsize(c_path) > 0 and c_end > c_start:
                    parsed_chunks.append((idx, c_start, c_end, c_path))
                    idx += 1
            if parsed_chunks:
                total_dur = parsed_chunks[-1][2]
                return use_ts, parsed_chunks, total_dur
        last_err = res.stderr[-500:] if res.stderr else f"rc={res.returncode}"

    raise RuntimeError(f"Failed to segment Colab video into chunks: {last_err}")


def _extract_wav_with_pyav(raw_path: str, wav_path: str) -> None:
    import wave
    import av
    import numpy as np

    if os.path.isfile(wav_path):
        try:
            os.remove(wav_path)
        except OSError:
            pass

    resampler = av.AudioResampler(format="s16", layout="mono", rate=16000)
    resampler_key = None
    samples_written = 0
    base_t = None

    with av.open(raw_path) as container:
        audio_stream = next((s for s in container.streams if s.type == "audio"), None)
        if audio_stream is None:
            raise RuntimeError("No audio stream found in downloaded media.")
        tb = audio_stream.time_base

        with wave.open(wav_path, "wb") as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(16000)

            for packet in container.demux(audio_stream):
                if abort_requested():
                    raise RuntimeError("Job aborted by user.")
                try:
                    frames = packet.decode()
                except Exception:
                    continue

                for frame in frames:
                    try:
                        ch = getattr(frame.layout, "nb_channels", 0) or len(getattr(frame.layout, "channels", ()))
                        if ch <= 0 or ch > 8:
                            continue

                        if frame.pts is not None and tb is not None:
                            t_sec = float(frame.pts * tb)
                            if base_t is None:
                                base_t = 0.0 if t_sec < 10.0 else t_sec
                            expected_sample = max(0, int(round((t_sec - base_t) * 16000)))
                            gap = expected_sample - samples_written
                            if 640 <= gap <= 480000:
                                wf.writeframes(b"\x00\x00" * gap)
                                samples_written += gap

                        cur_key = (ch, getattr(frame.layout, "name", ""), frame.sample_rate, frame.format.name)
                        if resampler_key != cur_key:
                            resampler = av.AudioResampler(format="s16", layout="mono", rate=16000)
                            resampler_key = cur_key

                        out_frames = resampler.resample(frame)
                        if not out_frames:
                            continue
                        if not isinstance(out_frames, (list, tuple)):
                            out_frames = [out_frames]
                        for of in out_frames:
                            arr = of.to_ndarray()
                            pcm = np.asarray(arr, dtype=np.int16).reshape(-1).astype("<i2", copy=False).tobytes()
                            if pcm:
                                wf.writeframes(pcm)
                                samples_written += len(pcm) // 2
                    except Exception:
                        continue

            try:
                flushed = resampler.resample(None)
                if flushed:
                    if not isinstance(flushed, (list, tuple)):
                        flushed = [flushed]
                    for of in flushed:
                        arr = of.to_ndarray()
                        pcm = np.asarray(arr, dtype=np.int16).reshape(-1).astype("<i2", copy=False).tobytes()
                        if pcm:
                            wf.writeframes(pcm)
                            samples_written += len(pcm) // 2
            except Exception:
                pass

    if samples_written < 1600:
        raise RuntimeError(f"PyAV fallback decoded insufficient audio ({samples_written} samples).")


def extract_clean_wav(raw_path: str, wav_path: str, quiet: bool = False) -> None:
    if not quiet:
        status("Converting & syncing audio to 16 kHz mono WAV...")
    t_ff = time.time()
    filter_parts = ["aresample=async=1:first_pts=0"]
    if VOCAL_BOOST and CLEAN_AUDIO:
        filter_parts.extend([
            "highpass=f=120",
            "lowpass=f=7500",
            "afftdn=nf=-25",
            "dynaudnorm=f=150:g=15",
        ])
    elif VOCAL_BOOST:
        filter_parts.extend([
            "highpass=f=120",
            "lowpass=f=7500",
            "afftdn=nf=-22",
            "dynaudnorm=f=150:g=15",
        ])
    elif CLEAN_AUDIO:
        filter_parts.extend([
            "highpass=f=60",
            "afftdn=nf=-25",
            "loudnorm=I=-16:TP=-1.5:LRA=11",
        ])
    else:
        filter_parts.append("highpass=f=60")

    filters = ",".join(filter_parts)
    cmd = [
        "ffmpeg", "-nostdin", "-y",
        "-err_detect", "ignore_err",
        "-threads", "0", "-i", raw_path,
        "-vn", "-sn", "-dn",
        "-af", filters,
        "-ac", "1", "-ar", "16000",
        "-c:a", "pcm_s16le",
        wav_path,
    ]
    res = subprocess.run(cmd, text=True, capture_output=True)
    if res.returncode != 0 or not os.path.isfile(wav_path) or os.path.getsize(wav_path) < 3200:
        ff_err = res.stderr[-900:] if res.stderr else "unknown ffmpeg error"
        if not quiet:
            status("FFmpeg hit corrupt audio stream — recovering via PyAV frame filter...")
        if os.path.isfile(wav_path):
            try:
                os.remove(wav_path)
            except OSError:
                pass
        try:
            _extract_wav_with_pyav(raw_path, wav_path)
        except Exception as pyav_err:
            raise RuntimeError(f"ffmpeg extraction failed:\n{ff_err}\nPyAV recovery also failed: {pyav_err}") from pyav_err
    if not quiet:
        status(f"Audio ready in {time.time() - t_ff:.1f}s")


def ts(seconds: float, sep: str = ",") -> str:
    ms = max(0, int(round(seconds * 1000)))
    h, ms = divmod(ms, 3_600_000)
    m, ms = divmod(ms, 60_000)
    s, ms = divmod(ms, 1000)
    return f"{h:02d}:{m:02d}:{s:02d}{sep}{ms:03d}"


def wrap_subtitle(text: str) -> str:
    lines = textwrap.wrap(text, width=MAX_LINE_WIDTH) or [text]
    if len(lines) > MAX_LINE_COUNT:
        head = lines[: MAX_LINE_COUNT - 1]
        head.append(" ".join(lines[MAX_LINE_COUNT - 1 :]))
        lines = head
    return "\n".join(lines)


_HALLUCINATION_EXACT = {
    "thank you",
    "thanks",
    "thank you very much",
    "thank you so much",
    "thanks for watching",
    "thank you for watching",
    "please subscribe",
    "subscribe",
    "like and subscribe",
    "please like and subscribe",
    "see you next time",
    "bye",
    "bye bye",
    "amara.org",
    "hmm",
    "uh",
    "um",
    "mm-hmm",
}

_BRACKET_SFX_RE = re.compile(
    r"[\[(]\s*(?:music|applause|laughter|cheering|silence|inaudible|blank_audio|sighs?|groans?|coughs?|noise|background noise|foreign)\s*[\])]",
    re.IGNORECASE,
)
_HALLUCINATION_CREDITS_RE = re.compile(
    r"(?:subtitles?|captioned|captioning|transcribed|translated)\s+by\b|amara\.org|www\.\S+\.(?:com|org|net)",
    re.IGNORECASE,
)


def clean_text(raw_text: str, require_ascii: bool = True) -> str:
    text = re.sub(r"\s+", " ", raw_text or "").strip()
    if not text:
        return ""
    text = re.sub(r"[♪♫]+", "", text).strip()
    text = _BRACKET_SFX_RE.sub("", text).strip()
    text = re.sub(r"\s+", " ", text).strip()
    if not text:
        return ""
    if require_ascii and not re.search(r"[A-Za-z0-9]", text):
        return ""
    norm = re.sub(r"[.!?,:;\"'~-]+$", "", text.lower()).strip()
    if norm in _HALLUCINATION_EXACT:
        return ""
    if _HALLUCINATION_CREDITS_RE.search(text):
        return ""
    words = [re.sub(r"[^\w']", "", w) for w in norm.split()]
    words = [w for w in words if w]
    if len(words) >= 6 and len(set(words)) <= 2:
        return ""
    return text


def emit_srt_block(index: int, start: float, end: float, text: str, is_original: bool = False, is_translit: bool = False) -> None:
    wrapped = wrap_subtitle(text)
    start_ms = max(0, int(round(start * 1000)))
    if is_translit:
        begin_tag = "@@SUBCOLAB_TRANSLIT_SRT_BEGIN@@"
        end_tag = "@@SUBCOLAB_TRANSLIT_SRT_END@@"
    elif is_original:
        begin_tag = "@@SUBCOLAB_ORIG_SRT_BEGIN@@"
        end_tag = "@@SUBCOLAB_ORIG_SRT_END@@"
    else:
        begin_tag = "@@SUBCOLAB_SRT_BEGIN@@"
        end_tag = "@@SUBCOLAB_SRT_END@@"
    with _PRINT_LOCK:
        print(f"{begin_tag} {start_ms}", flush=True)
        print(f"{index}", flush=True)
        print(f"{ts(start)} --> {ts(end)}", flush=True)
        print(wrapped, flush=True)
        print(end_tag, flush=True)


def detect_device():
    try:
        import torch
        if torch.cuda.is_available():
            gpu_name = torch.cuda.get_device_name(0)
            status(f"GPU ready: {gpu_name}")
            return "cuda", "float16"
    except Exception:
        pass
    status("WARNING: No CUDA GPU detected; falling back to CPU int8 (slow).")
    return "cpu", "int8"


def _load_wav_float32(wav_path: str):
    import wave
    import numpy as np

    with wave.open(wav_path, "rb") as wf:
        frames = wf.readframes(wf.getnframes())
    return np.frombuffer(frames, dtype=np.int16).astype(np.float32) / 32768.0


def _build_audio_chunks(audio_arr, sr: int = 16000, target_sec: float = 45.0, first_chunk_sec: float = 20.0):
    total_sec = len(audio_arr) / float(sr)
    if total_sec <= 35.0:
        return [(0.0, total_sec)]

    chunks = []
    prev = 0.0
    win_samples = max(1, int(0.25 * sr))
    step_samples = max(1, int(0.05 * sr))

    while total_sec - prev > 32.0:
        step_target = first_chunk_sec if prev == 0.0 and first_chunk_sec > 0.0 else target_sec
        if total_sec - prev <= step_target + 10.0:
            break
        nominal = prev + step_target
        lo_t = max(prev + 12.0, nominal - 6.0)
        hi_t = min(total_sec - 12.0, nominal + 6.0)
        best_t = nominal
        best_energy = float("inf")

        s_lo = int(lo_t * sr)
        s_hi = int(hi_t * sr)
        for pos in range(s_lo, max(s_lo + 1, s_hi - win_samples), step_samples):
            frame = audio_arr[pos : pos + win_samples]
            energy = float((frame * frame).mean())
            if energy < best_energy:
                best_energy = energy
                best_t = (pos + win_samples // 2) / float(sr)

        chunks.append((prev, best_t))
        prev = best_t

    chunks.append((prev, total_sec))
    return chunks


def _has_cached_model_weights(model_id: str) -> bool:
    for d in glob.glob(os.path.join(MODEL_CACHE, f"*{model_id}*")):
        if os.path.isdir(d) and glob.glob(os.path.join(d, "**", "model.bin"), recursive=True):
            return True
    return False


def _load_faster_whisper_model(device: str, compute_type: str, model_name: str = None):
    target_model = (model_name or MODEL_ID).strip() or MODEL_ID
    return _self_heal_ml_call(
        lambda: _load_faster_whisper_model_inner(device, compute_type, target_model),
        f"faster-whisper {target_model}",
    )


def _load_faster_whisper_model_inner(device: str, compute_type: str, target_model: str = None):
    import importlib.util
    from faster_whisper import WhisperModel

    model_id = (target_model or MODEL_ID).strip() or MODEL_ID
    prefetch_stalled = _wait_for_prefetch_if_running(wait_for="model", max_wait_sec=165.0)

    model_store = globals().setdefault("_SUBCOLAB_MODEL_CACHE", {})
    cache_key = (model_id, device, compute_type)
    if cache_key in model_store:
        status(f"Step 4/4: Reusing warm {model_id} model already in VRAM (0.0s)")
        return model_store[cache_key]

    # Offload cached PyTorch models to CPU first; evict only if VRAM remains insufficient
    _evict_cached_models_for_vram(min_free_gb=3.5, keep_keys=(cache_key,))

    use_local_only = _has_cached_model_weights(model_id)
    has_hf_transfer = (not prefetch_stalled) and (importlib.util.find_spec("hf_transfer") is not None)
    if has_hf_transfer:
        os.environ["HF_HUB_ENABLE_HF_TRANSFER"] = "1"
    else:
        os.environ["HF_HUB_ENABLE_HF_TRANSFER"] = "0"

    t_load = time.time()
    stop_progress = threading.Event()

    def _model_progress_loop():
        while not stop_progress.wait(12.0):
            elapsed = time.time() - t_load
            status(
                f"Step 4/4: Downloading/loading faster-whisper {model_id} weights ({elapsed:.0f}s elapsed)..."
            )

    threading.Thread(target=_model_progress_loop, daemon=True).start()
    try:
        try:
            status(
                f"Step 4/4: Loading faster-whisper {model_id} ({device}, {compute_type})"
                + (" from local Colab cache..." if use_local_only else (" with hf_transfer..." if has_hf_transfer else "..."))
            )
            model = WhisperModel(
                model_id,
                device=device,
                compute_type=compute_type,
                download_root=MODEL_CACHE,
                local_files_only=use_local_only,
            )
        except Exception:
            speed_note = " (hf_transfer turbo)" if has_hf_transfer else ""
            status(f"Step 4/4: Downloading faster-whisper {model_id} weights (~3 GB) to Colab T4{speed_note}...")
            try:
                model = WhisperModel(
                    model_id,
                    device=device,
                    compute_type=compute_type,
                    download_root=MODEL_CACHE,
                    local_files_only=False,
                )
            except Exception:
                if os.environ.get("HF_HUB_ENABLE_HF_TRANSFER") == "1":
                    os.environ["HF_HUB_ENABLE_HF_TRANSFER"] = "0"
                    model = WhisperModel(
                        model_id,
                        device=device,
                        compute_type=compute_type,
                        download_root=MODEL_CACHE,
                        local_files_only=False,
                    )
                else:
                    raise
    finally:
        stop_progress.set()

    model_store[cache_key] = model
    status(f"Step 4/4: Model {model_id} loaded on {device} in {time.time() - t_load:.1f}s")
    return model


def _build_transcribe_runner(model, valid_codes, device: str = None, compute_type: str = None):
    import numpy as np

    lang_arg = normalize_language(SOURCE_LANG, valid_codes=valid_codes)
    state = {
        "lang_arg": lang_arg,
        "detected_lang": lang_arg,
        "reported_meta": False,
        "en_cue_idx": 0,
        "orig_cue_idx": 0,
        "translit_cue_idx": 0,
        "vad_disabled": False,
        "translate_fallback_model": None,
    }
    user_prompt = INITIAL_PROMPT or None
    is_turbo_asr = "turbo" in (MODEL_ID or "").lower()

    def _call_transcribe(target_model, sub_arr, kwargs):
        try:
            return target_model.transcribe(sub_arr, **kwargs)
        except TypeError:
            kwargs.pop("repetition_penalty", None)
            if isinstance(kwargs.get("vad_parameters"), dict):
                kwargs["vad_parameters"].pop("min_speech_duration_ms", None)
            return target_model.transcribe(sub_arr, **kwargs)

    def _resolve_model_for_pass(task_name: str, pass_lang):
        if task_name == "translate" and is_turbo_asr and pass_lang != "en":
            if state["translate_fallback_model"] is None and device and compute_type:
                status("Faster-Whisper large-v3-turbo: routing English translation pass through Whisper large-v3...")
                state["translate_fallback_model"] = _load_faster_whisper_model(device, compute_type, model_name="large-v3")
            if state["translate_fallback_model"] is not None:
                return state["translate_fallback_model"]
        return model

    def run_chunk_pass(sub_arr, task_name: str, pass_lang, use_vad: bool, c_start: float, c_end: float, total_sec_hint: float = 0.0):
        chunk_rms = float(np.sqrt(np.mean(sub_arr * sub_arr))) if len(sub_arr) > 0 else 0.0
        if len(sub_arr) < 800 or chunk_rms < 0.0018:
            return []

        effective_vad = bool(use_vad and not state["vad_disabled"])
        patience = 1.4 if BEAM_SIZE >= 7 else 1.0
        kwargs = dict(
            language=pass_lang,
            task=task_name,
            beam_size=BEAM_SIZE,
            best_of=BEAM_SIZE,
            patience=patience,
            temperature=[0.0, 0.2, 0.4],
            compression_ratio_threshold=2.4,
            log_prob_threshold=-1.2 if effective_vad else -1.45,
            no_speech_threshold=0.72 if effective_vad else 0.85,
            condition_on_previous_text=False,
            repetition_penalty=1.05,
            word_timestamps=False,
            vad_filter=effective_vad,
            initial_prompt=user_prompt,
        )
        if effective_vad:
            kwargs["vad_parameters"] = dict(
                threshold=0.35,
                min_silence_duration_ms=500,
                min_speech_duration_ms=250,
                max_speech_duration_s=8.0,
                speech_pad_ms=250,
            )

        active_model = _resolve_model_for_pass(task_name, pass_lang)
        try:
            seg_iter, info = _call_transcribe(active_model, sub_arr, kwargs)
        except Exception as vad_exc:
            if effective_vad:
                state["vad_disabled"] = True
                status(f"Silero VAD fallback ({vad_exc.__class__.__name__}) — using built-in silence guard.")
                kwargs["vad_filter"] = False
                kwargs.pop("vad_parameters", None)
                kwargs["log_prob_threshold"] = -1.45
                kwargs["no_speech_threshold"] = 0.85
                seg_iter, info = _call_transcribe(active_model, sub_arr, kwargs)
            else:
                raise

        if not state["detected_lang"] and getattr(info, "language", None):
            state["detected_lang"] = str(info.language)
        if not state["reported_meta"]:
            state["reported_meta"] = True
            emit_line(f"@@SUBCOLAB_ORIG_LANG@@ {state['detected_lang'] or 'auto'}")
            dur_note = f" | Duration: {total_sec_hint / 60:.1f} min" if total_sec_hint > 0 else ""
            status(
                f"Detected language: {info.language} ({info.language_probability:.0%}){dur_note}"
            )

        cues = []
        last_norm = ""
        repeat_streak = 0

        for seg in seg_iter:
            if abort_requested():
                break

            raw_seg_text = getattr(seg, "text", "")
            text = clean_text(raw_seg_text, require_ascii=(task_name == "translate"))
            if not text:
                continue

            norm = text.lower()
            if norm == last_norm:
                repeat_streak += 1
            else:
                last_norm = norm
                repeat_streak = 1

            if repeat_streak >= 3:
                continue

            abs_start = c_start + float(seg.start)
            abs_end = min(c_end, c_start + float(seg.end))
            if abs_end - abs_start > 9.0:
                abs_end = min(c_end, abs_start + 8.5)
            if abs_end <= abs_start:
                abs_end = min(c_end, abs_start + 0.6)

            cues.append((abs_start, abs_end, text))

        return cues

    return state, run_chunk_pass


def _translate_array_chunks(audio_arr, base_offset_sec: float, model, valid_codes, state, run_chunk_pass, total_sec_hint: float = 0.0, chunk_label_prefix: str = "", min_emit_sec: float = 0.0):
    import numpy as np
    sr = 16000
    sub_chunks = _build_audio_chunks(audio_arr, sr=sr, target_sec=45.0)
    n_sub = len(sub_chunks)

    for cursor, (rel_start, rel_end) in enumerate(sub_chunks):
        if abort_requested():
            break
        s0 = max(0, int(round(rel_start * sr)))
        s1 = min(len(audio_arr), int(round(rel_end * sr)))
        sub_arr = audio_arr[s0:s1]
        c_start = base_offset_sec + rel_start
        c_end = base_offset_sec + rel_end
        if min_emit_sec > 0.0 and c_end <= min_emit_sec + 0.25:
            emit_line(f"@@SUBCOLAB_CHUNK_END@@ {c_start:.2f} {c_end:.2f}")
            continue

        if chunk_label_prefix:
            label = chunk_label_prefix if n_sub == 1 else f"{chunk_label_prefix} ({cursor + 1}/{n_sub})"
        else:
            label = f"chunk {cursor + 1}/{n_sub}"
        status(f"Translating -> English {label} ({ts(c_start, '.')} -> {ts(c_end, '.')})...")

        chunk_cues = run_chunk_pass(
            sub_arr,
            task_name="translate",
            pass_lang=state["lang_arg"] or state["detected_lang"],
            use_vad=True,
            c_start=c_start,
            c_end=c_end,
            total_sec_hint=total_sec_hint,
        )

        if not abort_requested():
            chunk_rms = float(np.sqrt(np.mean(sub_arr * sub_arr))) if len(sub_arr) > 0 else 0.0
            if (c_end - c_start) >= 10.0 and chunk_rms > 0.004 and len(chunk_cues) < 2:
                retry_cues = run_chunk_pass(
                    sub_arr,
                    task_name="translate",
                    pass_lang=state["lang_arg"] or state["detected_lang"],
                    use_vad=False,
                    c_start=c_start,
                    c_end=c_end,
                    total_sec_hint=total_sec_hint,
                )
                if len(retry_cues) > len(chunk_cues):
                    chunk_cues = retry_cues

        if abort_requested():
            break

        for abs_start, abs_end, text in chunk_cues:
            if min_emit_sec > 0.0:
                mid = (abs_start + abs_end) * 0.5
                if mid < min_emit_sec or abs_end <= min_emit_sec + 0.25:
                    continue
                if abs_start < min_emit_sec:
                    abs_start = min_emit_sec
            state["en_cue_idx"] += 1
            _maybe_emit_english_title(text, from_cue=True)
            emit_srt_block(state["en_cue_idx"], abs_start, abs_end, text, is_original=False)
            if EMIT_ORIGINAL and (state["detected_lang"] == "en"):
                state["orig_cue_idx"] += 1
                emit_srt_block(state["orig_cue_idx"], abs_start, abs_end, text, is_original=True)
                if EMIT_TRANSLIT:
                    state["translit_cue_idx"] += 1
                    emit_srt_block(state["translit_cue_idx"], abs_start, abs_end, text, is_translit=True)

        emit_line(f"@@SUBCOLAB_CHUNK_END@@ {c_start:.2f} {c_end:.2f}")


def stream_faster_whisper(wav_path: str, device: str, compute_type: str) -> int:
    for tok_var in ("HF_TOKEN", "HUGGING_FACE_HUB_TOKEN", "HUGGINGFACE_HUB_TOKEN"):
        os.environ.pop(tok_var, None)
    os.environ["HF_HUB_DISABLE_IMPLICIT_TOKEN"] = "1"
    os.environ["HF_HUB_VERBOSITY"] = "error"

    import logging
    import numpy as np
    logging.getLogger("huggingface_hub").setLevel(logging.ERROR)

    try:
        from faster_whisper.tokenizer import _LANGUAGE_CODES as fw_codes
        valid_codes = set(fw_codes)
    except Exception:
        valid_codes = None

    model = _load_faster_whisper_model(device, compute_type)
    audio_arr = _load_wav_float32(wav_path)
    sr = 16000
    total_sec = len(audio_arr) / float(sr)
    chunks = _build_audio_chunks(audio_arr, sr=sr, target_sec=45.0)
    n_chunks = len(chunks)

    state, run_chunk_pass = _build_transcribe_runner(model, valid_codes, device=device, compute_type=compute_type)
    lang_label = state["lang_arg"] or "auto"
    status(
        f"Translating speech -> English (lang={lang_label}, beam={BEAM_SIZE}, {n_chunks} chunk(s))..."
    )

    _translate_array_chunks(
        audio_arr=audio_arr,
        base_offset_sec=0.0,
        model=model,
        valid_codes=valid_codes,
        state=state,
        run_chunk_pass=run_chunk_pass,
        total_sec_hint=total_sec,
        min_emit_sec=RESUME_SEC,
    )

    # Pass 2: Original Language Transcript (+ optional English Transliteration)
    if (EMIT_ORIGINAL or EMIT_TRANSLIT) and not abort_requested() and state["detected_lang"] != "en":
        orig_lang_arg = state["lang_arg"] or state["detected_lang"]
        emit_line(f"@@SUBCOLAB_ORIG_LANG@@ {orig_lang_arg or 'orig'}")
        status(f"Transcribing original subtitles ({orig_lang_arg or 'auto'})...")
        for cursor, (c_start, c_end) in enumerate(chunks):
            if abort_requested():
                break
            if RESUME_SEC > 0.0 and c_end <= RESUME_SEC + 0.25:
                continue
            s0 = max(0, int(round(c_start * sr)))
            s1 = min(len(audio_arr), int(round(c_end * sr)))
            sub_arr = audio_arr[s0:s1]

            status(f"Original language ({orig_lang_arg or 'auto'}) chunk {cursor + 1}/{n_chunks}...")
            orig_cues = run_chunk_pass(
                sub_arr, task_name="transcribe", pass_lang=orig_lang_arg, use_vad=True, c_start=c_start, c_end=c_end
            )
            if not abort_requested():
                chunk_rms = float(np.sqrt(np.mean(sub_arr * sub_arr))) if len(sub_arr) > 0 else 0.0
                if (c_end - c_start) >= 10.0 and chunk_rms > 0.004 and len(orig_cues) < 2:
                    retry_orig = run_chunk_pass(
                        sub_arr, task_name="transcribe", pass_lang=orig_lang_arg, use_vad=False, c_start=c_start, c_end=c_end
                    )
                    if len(retry_orig) > len(orig_cues):
                        orig_cues = retry_orig

            filtered_cues = []
            for abs_start, abs_end, text in orig_cues:
                if RESUME_SEC > 0.0 and ((abs_start + abs_end) * 0.5 < RESUME_SEC or abs_end <= RESUME_SEC + 0.25):
                    continue
                emitted_start = max(RESUME_SEC, abs_start) if RESUME_SEC > 0.0 else abs_start
                filtered_cues.append((emitted_start, abs_end, text))
                if EMIT_ORIGINAL:
                    state["orig_cue_idx"] += 1
                    emit_srt_block(state["orig_cue_idx"], emitted_start, abs_end, text, is_original=True)
            if EMIT_TRANSLIT and filtered_cues and not abort_requested():
                rom_texts = _romanize_cues(filtered_cues, source_lang=orig_lang_arg or "auto")
                for (emitted_start, abs_end, _), rom_txt in zip(filtered_cues, rom_texts):
                    state["translit_cue_idx"] += 1
                    emit_srt_block(state["translit_cue_idx"], emitted_start, abs_end, rom_txt, is_translit=True)

    if not abort_requested():
        emit_line("@@SUBCOLAB_ALL_DONE@@")
    return state["en_cue_idx"]


def run_colab_chunk_stream(device: str, compute_type: str, wav_path: str) -> int:
    for tok_var in ("HF_TOKEN", "HUGGING_FACE_HUB_TOKEN", "HUGGINGFACE_HUB_TOKEN"):
        os.environ.pop(tok_var, None)
    os.environ["HF_HUB_DISABLE_IMPLICIT_TOKEN"] = "1"
    os.environ["HF_HUB_VERBOSITY"] = "error"

    import logging
    import numpy as np
    logging.getLogger("huggingface_hub").setLevel(logging.ERROR)

    try:
        from faster_whisper.tokenizer import _LANGUAGE_CODES as fw_codes
        valid_codes = set(fw_codes)
    except Exception:
        valid_codes = None

    raw_video_path = os.path.join(WORKDIR, "colab_stream_video.mp4")
    prep_done = threading.Event()
    prep_error = []

    def _media_prep_worker():
        try:
            _download_video_with_ytdlp(VIDEO_URL, raw_video_path, max_height=MAX_HEIGHT, emit_title=True)
            if abort_requested():
                return
            status("Colab relay: splitting video into quick-start chunks...")
            use_ts, parsed_chunks, total_dur = _segment_video_for_remote_chunks(
                raw_video_path, COLAB_CHUNKS_DIR, CHUNK_SEC
            )
            ts_flag = 1 if use_ts else 0
            for idx, c_start, c_end, c_path in parsed_chunks:
                emit_line(f"@@SUBCOLAB_REMOTE_CHUNK@@ {idx}|{c_start:.3f}|{c_end:.3f}|{ts_flag}|{c_path}")
            emit_line(f"@@SUBCOLAB_REMOTE_CHUNKS_DONE@@ {len(parsed_chunks)}|{total_dur:.3f}")
            status(f"Colab relay: {len(parsed_chunks)} video chunks ready for background transfer.")
            if abort_requested():
                return
            extract_clean_wav(raw_video_path, wav_path, quiet=True)
        except Exception as exc:
            prep_error.append(exc)
        finally:
            if os.path.isfile(raw_video_path):
                try:
                    os.remove(raw_video_path)
                except OSError:
                    pass
            prep_done.set()

    prep_thread = threading.Thread(target=_media_prep_worker, daemon=True)
    prep_thread.start()

    # Load Whisper on T4 GPU while Colab downloads, chunks, and extracts WAV concurrently!
    model = _load_faster_whisper_model(device, compute_type)
    while not prep_done.wait(0.5):
        if abort_requested():
            raise RuntimeError("Job aborted by user.")
    if prep_error:
        raise prep_error[0]

    audio_arr = _load_wav_float32(wav_path)
    sr = 16000
    total_sec = len(audio_arr) / float(sr)
    chunks = _build_audio_chunks(audio_arr, sr=sr, target_sec=45.0, first_chunk_sec=float(CHUNK_SEC))
    n_chunks = len(chunks)

    state, run_chunk_pass = _build_transcribe_runner(model, valid_codes, device=device, compute_type=compute_type)
    lang_label = state["lang_arg"] or "auto"
    status(
        f"Translating speech -> English (lang={lang_label}, beam={BEAM_SIZE}, {n_chunks} chunk(s))..."
    )

    _translate_array_chunks(
        audio_arr=audio_arr,
        base_offset_sec=0.0,
        model=model,
        valid_codes=valid_codes,
        state=state,
        run_chunk_pass=run_chunk_pass,
        total_sec_hint=total_sec,
        min_emit_sec=RESUME_SEC,
    )

    if EMIT_ORIGINAL and not abort_requested() and state["detected_lang"] != "en":
        orig_lang_arg = state["lang_arg"] or state["detected_lang"]
        emit_line(f"@@SUBCOLAB_ORIG_LANG@@ {orig_lang_arg or 'orig'}")
        status(f"Transcribing original subtitles ({orig_lang_arg or 'auto'})...")
        for cursor, (c_start, c_end) in enumerate(chunks):
            if abort_requested():
                break
            if RESUME_SEC > 0.0 and c_end <= RESUME_SEC + 0.25:
                continue
            s0 = max(0, int(round(c_start * sr)))
            s1 = min(len(audio_arr), int(round(c_end * sr)))
            sub_arr = audio_arr[s0:s1]

            status(f"Original language ({orig_lang_arg or 'auto'}) chunk {cursor + 1}/{n_chunks}...")
            orig_cues = run_chunk_pass(
                sub_arr, task_name="transcribe", pass_lang=orig_lang_arg, use_vad=True, c_start=c_start, c_end=c_end
            )
            if not abort_requested():
                chunk_rms = float(np.sqrt(np.mean(sub_arr * sub_arr))) if len(sub_arr) > 0 else 0.0
                if (c_end - c_start) >= 10.0 and chunk_rms > 0.004 and len(orig_cues) < 2:
                    retry_orig = run_chunk_pass(
                        sub_arr, task_name="transcribe", pass_lang=orig_lang_arg, use_vad=False, c_start=c_start, c_end=c_end
                    )
                    if len(retry_orig) > len(orig_cues):
                        orig_cues = retry_orig

            for abs_start, abs_end, text in orig_cues:
                if RESUME_SEC > 0.0 and ((abs_start + abs_end) * 0.5 < RESUME_SEC or abs_end <= RESUME_SEC + 0.25):
                    continue
                state["orig_cue_idx"] += 1
                emit_srt_block(state["orig_cue_idx"], max(RESUME_SEC, abs_start) if RESUME_SEC > 0.0 else abs_start, abs_end, text, is_original=True)

    if not abort_requested():
        emit_line("@@SUBCOLAB_ALL_DONE@@")
    return state["en_cue_idx"]


def stream_queue_faster_whisper(device: str, compute_type: str) -> int:
    import json
    import logging
    import numpy as np

    for tok_var in ("HF_TOKEN", "HUGGING_FACE_HUB_TOKEN", "HUGGINGFACE_HUB_TOKEN"):
        os.environ.pop(tok_var, None)
    os.environ["HF_HUB_DISABLE_IMPLICIT_TOKEN"] = "1"
    os.environ["HF_HUB_VERBOSITY"] = "error"
    logging.getLogger("huggingface_hub").setLevel(logging.ERROR)

    try:
        from faster_whisper.tokenizer import _LANGUAGE_CODES as fw_codes
        valid_codes = set(fw_codes)
    except Exception:
        valid_codes = None

    os.makedirs(QUEUE_DIR, exist_ok=True)
    model = _load_faster_whisper_model(device, compute_type)
    print("@@SUBCOLAB_WORKER_READY@@", flush=True)
    status("Whisper ready on T4 GPU — waiting for audio chunk...")

    state, run_chunk_pass = _build_transcribe_runner(model, valid_codes, device=device, compute_type=compute_type)
    processed_ready = set()
    saved_orig_chunks = []

    while not abort_requested():
        ready_files = sorted(glob.glob(os.path.join(QUEUE_DIR, "chunk_*.ready")))
        pending = [rf for rf in ready_files if rf not in processed_ready]

        if pending:
            for rf in pending:
                if abort_requested():
                    break
                processed_ready.add(rf)
                stem = os.path.basename(rf).rsplit(".", 1)[0]
                meta = None
                try:
                    raw_ready = open(rf, encoding="utf-8").read().strip()
                    if raw_ready.startswith("{"):
                        meta = json.loads(raw_ready)
                except Exception:
                    meta = None
                if meta is None:
                    meta_path = os.path.join(QUEUE_DIR, f"{stem}.meta")
                    if not os.path.isfile(meta_path):
                        continue
                    with open(meta_path, encoding="utf-8") as mf:
                        meta = json.load(mf)
                audio_rel = meta.get("audio", "")
                audio_path = audio_rel if os.path.isabs(audio_rel) else os.path.join(QUEUE_DIR, audio_rel)
                offset_sec = float(meta.get("offset_sec", 0.0))
                min_emit_sec = max(RESUME_SEC, float(meta.get("min_emit_sec", 0.0)))
                chunk_idx = int(meta.get("index", 0))
                if not os.path.isfile(audio_path):
                    continue

                wav_path = os.path.join(QUEUE_DIR, f"{stem}.wav")
                extract_clean_wav(audio_path, wav_path, quiet=True)
                try:
                    os.remove(audio_path)
                except OSError:
                    pass

                audio_arr = _load_wav_float32(wav_path)
                sr = 16000
                dur_sec = len(audio_arr) / float(sr)
                _translate_array_chunks(
                    audio_arr=audio_arr,
                    base_offset_sec=offset_sec,
                    model=model,
                    valid_codes=valid_codes,
                    state=state,
                    run_chunk_pass=run_chunk_pass,
                    total_sec_hint=TOTAL_DUR_HINT,
                    chunk_label_prefix=f"chunk {chunk_idx + 1}",
                    min_emit_sec=min_emit_sec,
                )
                if EMIT_ORIGINAL:
                    saved_orig_chunks.append((wav_path, offset_sec, offset_sec + dur_sec))
                else:
                    try:
                        os.remove(wav_path)
                    except OSError:
                        pass
            continue

        eof_path = os.path.join(QUEUE_DIR, "EOF")
        if os.path.isfile(eof_path):
            break
        time.sleep(0.2)

    # Pass 2: Original Language Transcript if requested
    if EMIT_ORIGINAL and not abort_requested() and state["detected_lang"] != "en" and saved_orig_chunks:
        orig_lang_arg = state["lang_arg"] or state["detected_lang"]
        print(f"@@SUBCOLAB_ORIG_LANG@@ {orig_lang_arg or 'orig'}", flush=True)
        status(f"Transcribing original subtitles ({orig_lang_arg or 'auto'})...")
        for idx, (wav_path, c_start, c_end) in enumerate(saved_orig_chunks):
            if abort_requested():
                break
            audio_arr = _load_wav_float32(wav_path)
            orig_cues = run_chunk_pass(
                audio_arr, task_name="transcribe", pass_lang=orig_lang_arg, use_vad=True, c_start=c_start, c_end=c_end
            )
            if not abort_requested():
                chunk_rms = float(np.sqrt(np.mean(audio_arr * audio_arr))) if len(audio_arr) > 0 else 0.0
                if (c_end - c_start) >= 10.0 and chunk_rms > 0.004 and len(orig_cues) < 2:
                    retry_orig = run_chunk_pass(
                        audio_arr, task_name="transcribe", pass_lang=orig_lang_arg, use_vad=False, c_start=c_start, c_end=c_end
                    )
                    if len(retry_orig) > len(orig_cues):
                        orig_cues = retry_orig
            for abs_start, abs_end, text in orig_cues:
                state["orig_cue_idx"] += 1
                emit_srt_block(state["orig_cue_idx"], abs_start, abs_end, text, is_original=True)
            try:
                os.remove(wav_path)
            except OSError:
                pass

    if not abort_requested():
        emit_line("@@SUBCOLAB_ALL_DONE@@")
    return state["en_cue_idx"]


def _move_cached_entry_to_device(entry, target_device: str) -> bool:
    """Moves cached PyTorch model / tuple (tok, model) / Qwen3ASRModel / HF pipeline cleanly."""
    moved = False
    try:
        if isinstance(entry, tuple) and len(entry) >= 2:
            mdl = entry[1]
            if hasattr(mdl, "to"):
                mdl.to(target_device)
                moved = True
        elif hasattr(entry, "model") and hasattr(entry.model, "to"):
            entry.model.to(target_device)
            if hasattr(entry, "device") and not isinstance(entry.device, (int, str)):
                try:
                    import torch
                    entry.device = torch.device(target_device)
                except Exception:
                    pass
            moved = True
        elif hasattr(entry, "to"):
            entry.to(target_device)
            moved = True
    except Exception:
        return False
    return moved


def _evict_cached_models_for_vram(min_free_gb: float = 10.5, keep_keys=()) -> None:
    model_store = globals().setdefault("_SUBCOLAB_MODEL_CACHE", {})
    keep_set = set(keep_keys or ())
    try:
        import torch
        if not torch.cuda.is_available():
            return

        # Step 1: Move non-active PyTorch models to CPU RAM cleanly instead of destroying cache
        offloaded_any = False
        for k, entry in list(model_store.items()):
            if k in keep_set:
                continue
            if _move_cached_entry_to_device(entry, "cpu"):
                offloaded_any = True
        if offloaded_any:
            gc.collect()
            torch.cuda.empty_cache()

        free_bytes, _total_bytes = torch.cuda.mem_get_info(0)
        free_gb = free_bytes / float(1024 ** 3)
        if free_gb >= min_free_gb:
            return

        # Step 2: Drop oldest non-kept entries (including CTranslate2 or CPU-cached weights) if still short
        status(f"Free T4 VRAM {free_gb:.1f} GB < {min_free_gb:.1f} GB — unloading inactive cached models...")
        for k in list(model_store.keys()):
            if k in keep_set:
                continue
            model_store.pop(k, None)
            gc.collect()
            torch.cuda.empty_cache()
            free_bytes, _ = torch.cuda.mem_get_info(0)
            if (free_bytes / float(1024 ** 3)) >= min_free_gb:
                break
    except Exception:
        for k in list(model_store.keys()):
            if k not in keep_set:
                model_store.pop(k, None)
        gc.collect()


def _detect_speech_segments(audio_arr, sr: int = 16000, min_seg_sec: float = 0.45, max_seg_sec: float = 12.0):
    import numpy as np

    total_sec = len(audio_arr) / float(sr)
    if total_sec <= 1.2:
        return [(0.0, total_sec)]

    frame_len = max(1, int(0.025 * sr))
    hop_len = max(1, int(0.010 * sr))
    n_frames = 1 + max(0, (len(audio_arr) - frame_len) // hop_len)
    if n_frames <= 4:
        return [(0.0, total_sec)]

    rms = np.empty(n_frames, dtype=np.float32)
    for idx in range(n_frames):
        s = idx * hop_len
        seg = audio_arr[s : s + frame_len]
        rms[idx] = float(np.sqrt(np.mean(seg * seg)))

    noise_floor = float(np.percentile(rms, 20))
    peak_rms = float(np.percentile(rms, 95))
    threshold = max(0.0045, noise_floor * 2.4, peak_rms * 0.08)
    speech = rms >= threshold

    # Morphological closing: bridge short silences <= 350ms (35 frames)
    bridge_frames = 35
    closed = speech.copy()
    i = 0
    while i < n_frames:
        if not closed[i]:
            j = i
            while j < n_frames and not closed[j]:
                j += 1
            if i > 0 and j < n_frames and (j - i) <= bridge_frames:
                closed[i:j] = True
            i = j
        else:
            i += 1

    raw_segs = []
    i = 0
    pad_sec = 0.16
    while i < n_frames:
        if closed[i]:
            j = i
            while j < n_frames and closed[j]:
                j += 1
            s_t = max(0.0, (i * hop_len) / float(sr) - pad_sec)
            e_t = min(total_sec, (j * hop_len + frame_len) / float(sr) + pad_sec)
            if (e_t - s_t) >= min_seg_sec:
                if raw_segs and s_t <= raw_segs[-1][1] + 0.05:
                    raw_segs[-1] = (raw_segs[-1][0], max(raw_segs[-1][1], e_t))
                else:
                    raw_segs.append((s_t, e_t))
            i = j
        else:
            i += 1

    if not raw_segs:
        # Fallback uniform chunking when audio is quiet
        out = []
        cur = 0.0
        while cur < total_sec - 0.3:
            nxt = min(total_sec, cur + max_seg_sec)
            out.append((cur, nxt))
            cur = nxt
        return out or [(0.0, total_sec)]

    # Split any overly long speech segment at lowest energy valley around max_seg_sec
    final_segs = []
    for s_t, e_t in raw_segs:
        cur = s_t
        while (e_t - cur) > max_seg_sec:
            nom = cur + max_seg_sec * 0.85
            lo_t = max(cur + 2.5, nom - 2.5)
            hi_t = min(e_t - 1.5, nom + 1.5)
            f_lo = max(0, min(n_frames - 1, int((lo_t * sr) / hop_len)))
            f_hi = max(f_lo + 1, min(n_frames, int((hi_t * sr) / hop_len)))
            best_f = f_lo + int(np.argmin(rms[f_lo:f_hi]))
            cut_t = min(e_t - 0.5, max(cur + 1.5, (best_f * hop_len) / float(sr)))
            final_segs.append((cur, cut_t))
            cur = cut_t
        if (e_t - cur) >= 0.35:
            final_segs.append((cur, e_t))
    return final_segs


def _transcribe_with_faster_whisper_orig(audio_arr, device: str, compute_type: str):
    import numpy as np
    for tok_var in ("HF_TOKEN", "HUGGING_FACE_HUB_TOKEN", "HUGGINGFACE_HUB_TOKEN"):
        os.environ.pop(tok_var, None)
    os.environ["HF_HUB_DISABLE_IMPLICIT_TOKEN"] = "1"
    os.environ["HF_HUB_VERBOSITY"] = "error"

    try:
        from faster_whisper.tokenizer import _LANGUAGE_CODES as fw_codes
        valid_codes = set(fw_codes)
    except Exception:
        valid_codes = None

    model = _load_faster_whisper_model(device, compute_type)
    sr = 16000
    total_sec = len(audio_arr) / float(sr)
    chunks = _build_audio_chunks(audio_arr, sr=sr, target_sec=45.0)
    state, run_chunk_pass = _build_transcribe_runner(model, valid_codes)

    orig_cues = []
    for cursor, (c_start, c_end) in enumerate(chunks):
        if abort_requested():
            break
        if RESUME_SEC > 0.0 and c_end <= RESUME_SEC + 0.25:
            continue
        s0 = max(0, int(round(c_start * sr)))
        s1 = min(len(audio_arr), int(round(c_end * sr)))
        sub_arr = audio_arr[s0:s1]
        status(f"Transcribing speech chunk {cursor + 1}/{len(chunks)}...")
        pass_cues = run_chunk_pass(
            sub_arr,
            task_name="transcribe",
            pass_lang=state["lang_arg"] or state["detected_lang"],
            use_vad=True,
            c_start=c_start,
            c_end=c_end,
            total_sec_hint=total_sec,
        )
        if not abort_requested():
            chunk_rms = float(np.sqrt(np.mean(sub_arr * sub_arr))) if len(sub_arr) > 0 else 0.0
            if (c_end - c_start) >= 10.0 and chunk_rms > 0.004 and len(pass_cues) < 2:
                retry_cues = run_chunk_pass(
                    sub_arr,
                    task_name="transcribe",
                    pass_lang=state["lang_arg"] or state["detected_lang"],
                    use_vad=False,
                    c_start=c_start,
                    c_end=c_end,
                    total_sec_hint=total_sec,
                )
                if len(retry_cues) > len(pass_cues):
                    pass_cues = retry_cues
        for abs_s, abs_e, txt in pass_cues:
            if RESUME_SEC > 0.0 and abs_e <= RESUME_SEC + 0.25:
                continue
            orig_cues.append((max(RESUME_SEC, abs_s) if RESUME_SEC > 0.0 else abs_s, abs_e, txt))

    detected_lang = state["detected_lang"] or state["lang_arg"] or "auto"
    return detected_lang, orig_cues


def _call_with_dtype_compat(loader_fn, *args, dtype=None, **kwargs):
    """Calls a HuggingFace/transformers loader handling v4 `torch_dtype=` vs v5 `dtype=`,
    missing `trust_remote_code=True`, and T4 float16/bfloat16 fallback cleanly."""
    base_kwargs = dict(kwargs)
    attempts = []
    if dtype is not None:
        attempts.append({**base_kwargs, "torch_dtype": dtype})
        attempts.append({**base_kwargs, "dtype": dtype})
    else:
        attempts.append(dict(base_kwargs))

    last_err = None
    for kw in attempts:
        try:
            return loader_fn(*args, **kw)
        except TypeError as te:
            te_low = str(te).lower()
            if "torch_dtype" in te_low or "unexpected keyword argument 'dtype'" in te_low:
                last_err = te
                continue
            raise
        except Exception as err:
            err_low = str(err).lower()
            if "trust_remote_code" in err_low and not kw.get("trust_remote_code"):
                kw_trust = {**kw, "trust_remote_code": True}
                return loader_fn(*args, **kw_trust)
            if dtype is not None and ("bfloat16" in err_low or "half" in err_low or "fp16" in err_low):
                try:
                    import torch
                    kw_f32 = {**kw}
                    if "torch_dtype" in kw_f32:
                        kw_f32["torch_dtype"] = torch.float32
                    if "dtype" in kw_f32:
                        kw_f32["dtype"] = torch.float32
                    return loader_fn(*args, **kw_f32)
                except Exception:
                    pass
            last_err = err
            raise
    if last_err is not None:
        return loader_fn(*args, **base_kwargs)
    return loader_fn(*args, **base_kwargs)


def _restore_nemo_archive_with_concrete_cls(repo_id: str, nemo_asr):
    """Downloads the .nemo checkpoint from HuggingFace and restores it via a concrete
    NeMo ASR subclass (EncDecRNNTBPEModel / EncDecHybridRNNTCTCBPEModel / EncDecCTCModelBPE),
    bypassing abstract ASRModel instantiation errors in NeMo 2.x."""
    from huggingface_hub import hf_hub_download, list_repo_files
    from omegaconf import OmegaConf

    files = list_repo_files(repo_id)
    nemo_files = [f for f in files if f.lower().endswith(".nemo")]
    if not nemo_files:
        raise RuntimeError(f"No .nemo checkpoint found in HuggingFace repo '{repo_id}'.")

    chosen = nemo_files[0]
    status(f"Step 4/4: Downloading NeMo archive ({os.path.basename(chosen)}) for concrete restore...")
    nemo_path = hf_hub_download(repo_id=repo_id, filename=chosen, cache_dir=MODEL_CACHE)

    cfg = None
    try:
        with tarfile.open(nemo_path, "r:*") as tf:
            for member in tf.getmembers():
                if member.name.endswith("model_config.yaml"):
                    extracted = tf.extractfile(member)
                    if extracted is not None:
                        cfg = OmegaConf.load(extracted)
                    break
    except Exception:
        cfg = None

    # Pick concrete NeMo subclass order based on model_config.yaml architecture
    cls_candidates = []
    has_aux_ctc = bool(cfg is not None and ("aux_ctc" in cfg))
    has_joint = bool(cfg is not None and ("joint" in cfg or "rnnt" in str(cfg.get("target", "")).lower() or "tdt" in str(cfg.get("decoding", "")).lower()))
    if has_aux_ctc:
        ordered_names = ("EncDecHybridRNNTCTCBPEModel", "EncDecRNNTBPEModel", "EncDecCTCModelBPE")
    elif has_joint:
        ordered_names = ("EncDecRNNTBPEModel", "EncDecHybridRNNTCTCBPEModel", "EncDecCTCModelBPE")
    else:
        ordered_names = ("EncDecRNNTBPEModel", "EncDecHybridRNNTCTCBPEModel", "EncDecCTCModelBPE", "EncDecCTCModel")

    for cname in ordered_names:
        c = getattr(nemo_asr.models, cname, None)
        if c is not None:
            cls_candidates.append((cname, c))

    errors = []
    for cname, concrete_cls in cls_candidates:
        try:
            restore_kwargs = {"restore_path": nemo_path, "map_location": "cpu"}
            if cfg is not None:
                patched_cfg = OmegaConf.create(OmegaConf.to_container(cfg, resolve=False))
                target_str = str(patched_cfg.get("target", "") or "")
                if not target_str or target_str.endswith(".ASRModel") or target_str == "ASRModel":
                    patched_cfg["target"] = f"{concrete_cls.__module__}.{concrete_cls.__name__}"
                restore_kwargs["override_config_path"] = patched_cfg
            return concrete_cls.restore_from(**restore_kwargs)
        except Exception as restore_err:
            errors.append(f"{cname}.restore_from: {restore_err}")
            # Also try without override_config_path in case NeMo expects raw archive config
            try:
                return concrete_cls.restore_from(restore_path=nemo_path, map_location="cpu")
            except Exception as raw_err:
                errors.append(f"{cname}.restore_from(raw): {raw_err}")

    raise RuntimeError("Concrete NeMo archive restore failed: " + " | ".join(errors[-4:]))


def _transcribe_with_haas_asr(audio_arr, device: str, asr_recipe: dict):
    import wave
    import numpy as np
    import torch

    repo_id = (asr_recipe.get("repoId") or "third-intelligence/Haas-ja-v1.0").strip()
    status(f"Step 4/4: Loading Haas / NeMo ASR ({repo_id}) in float32...")
    _evict_cached_models_for_vram(min_free_gb=3.5)

    model_store = globals().setdefault("_SUBCOLAB_MODEL_CACHE", {})
    cache_key = ("HAAS_ASR", repo_id, device)
    asr_model = model_store.get(cache_key)
    if asr_model is None:
        _evict_cached_models_for_vram(min_free_gb=3.5, keep_keys=(cache_key,))

        def _load_haas():
            # CRITICAL: Import haas_asr FIRST so Haas registers its custom KDA decoder/modules in NeMo/Hydra
            haas_mod = None
            try:
                import haas_asr as _haas_mod
                haas_mod = _haas_mod
            except ModuleNotFoundError:
                if "haas" in repo_id.lower():
                    raise
            except Exception:
                pass

            import nemo.collections.asr as nemo_asr

            load_errors = []

            # Strategy 1: Official haas_asr helper if available
            if haas_mod is not None:
                for fn_name in ("load_model", "from_pretrained"):
                    fn = getattr(haas_mod, fn_name, None)
                    if callable(fn):
                        try:
                            return fn(repo_id)
                        except ModuleNotFoundError:
                            raise
                        except Exception as e:
                            load_errors.append(f"haas_asr.{fn_name}: {e}")
                haas_cls = getattr(haas_mod, "HaasASR", None)
                if haas_cls is not None and hasattr(haas_cls, "from_pretrained"):
                    try:
                        return haas_cls.from_pretrained(repo_id)
                    except ModuleNotFoundError:
                        raise
                    except Exception as e:
                        load_errors.append(f"HaasASR.from_pretrained: {e}")

            # Strategy 2: Standard NeMo ASRModel.from_pretrained (works once haas_asr is imported first)
            try:
                return nemo_asr.models.ASRModel.from_pretrained(repo_id)
            except ModuleNotFoundError:
                raise
            except Exception as e:
                load_errors.append(f"ASRModel.from_pretrained: {e}")

            # Strategy 3: Concrete NeMo subclasses (bypasses abstract ASRModel instantiation TypeError)
            for cname in ("EncDecRNNTBPEModel", "EncDecHybridRNNTCTCBPEModel", "EncDecCTCModelBPE"):
                concrete_cls = getattr(nemo_asr.models, cname, None)
                if concrete_cls is None:
                    continue
                try:
                    return concrete_cls.from_pretrained(repo_id)
                except ModuleNotFoundError:
                    raise
                except Exception as e:
                    load_errors.append(f"{cname}.from_pretrained: {e}")

            # Strategy 4: Direct .nemo archive restore with patched concrete target class
            try:
                return _restore_nemo_archive_with_concrete_cls(repo_id, nemo_asr)
            except ModuleNotFoundError:
                raise
            except Exception as e:
                load_errors.append(f"restore_nemo_archive: {e}")

            raise RuntimeError(
                f"Failed loading Haas/NeMo ASR ({repo_id}) across all strategies: "
                + " ; ".join(load_errors[-4:])
            )

        loaded = _self_heal_ml_call(_load_haas, f"Haas-ASR ({repo_id})")

        # CRITICAL: Haas-ja-v1.0 requires strict float32 (~2.5 GB VRAM)
        if hasattr(loaded, "float"):
            loaded = loaded.float()
        if device == "cuda" and hasattr(loaded, "to"):
            loaded = loaded.to("cuda")
        if hasattr(loaded, "eval"):
            loaded.eval()
        model_store[cache_key] = loaded
        asr_model = loaded
        status(f"Step 4/4: Haas-ja-v1.0 loaded ({device}, float32).")
    else:
        if device == "cuda" and hasattr(asr_model, "to"):
            _evict_cached_models_for_vram(min_free_gb=3.5, keep_keys=(cache_key,))
            asr_model.to("cuda")
        status(f"Step 4/4: Reusing warm Haas-ja-v1.0 from cache.")

    emit_line("@@SUBCOLAB_ORIG_LANG@@ ja")
    sr = 16000
    segments = _detect_speech_segments(audio_arr, sr=sr, min_seg_sec=0.45, max_seg_sec=14.0)
    seg_dir = os.path.join(WORKDIR, "haas_segs")
    os.makedirs(seg_dir, exist_ok=True)
    orig_cues = []

    def _normalize_transcribe_item(res_item) -> str:
        if isinstance(res_item, str):
            return res_item.strip()
        if hasattr(res_item, "text"):
            return str(res_item.text or "").strip()
        if isinstance(res_item, (list, tuple)) and res_item:
            return _normalize_transcribe_item(res_item[0])
        return str(res_item or "").strip()

    try:
        batch_size = 8
        total_segs = len(segments)
        for b_start in range(0, total_segs, batch_size):
            if abort_requested():
                break
            batch = segments[b_start : b_start + batch_size]
            wav_paths = []
            kept_spans = []
            for idx_in_b, (s_sec, e_sec) in enumerate(batch):
                if RESUME_SEC > 0.0 and e_sec <= RESUME_SEC + 0.25:
                    continue
                s0 = max(0, int(round(s_sec * sr)))
                s1 = min(len(audio_arr), int(round(e_sec * sr)))
                seg_pcm = (np.clip(audio_arr[s0:s1], -1.0, 1.0) * 32767.0).astype("<i2")
                if len(seg_pcm) < 3200:
                    continue
                wpath = os.path.join(seg_dir, f"seg_{b_start + idx_in_b:04d}.wav")
                with wave.open(wpath, "wb") as wf:
                    wf.setnchannels(1)
                    wf.setsampwidth(2)
                    wf.setframerate(sr)
                    wf.writeframes(seg_pcm.tobytes())
                wav_paths.append(wpath)
                kept_spans.append((max(RESUME_SEC, s_sec) if RESUME_SEC > 0.0 else s_sec, e_sec))

            if not wav_paths:
                continue

            status(f"Haas-ja ASR transcribing segments {b_start + 1}–{min(b_start + len(batch), total_segs)}/{total_segs}...")
            with torch.no_grad():
                try:
                    raw_out = asr_model.transcribe(wav_paths)
                except TypeError:
                    raw_out = asr_model.transcribe(paths2audio_files=wav_paths)
            if isinstance(raw_out, tuple) and raw_out:
                raw_out = raw_out[0]

            for (s_sec, e_sec), item in zip(kept_spans, raw_out):
                txt = clean_text(_normalize_transcribe_item(item), require_ascii=False)
                if txt:
                    orig_cues.append((s_sec, e_sec, txt))

            for wp in wav_paths:
                try:
                    os.remove(wp)
                except OSError:
                    pass
    finally:
        shutil.rmtree(seg_dir, ignore_errors=True)
        _move_cached_entry_to_device(asr_model, "cpu")
        gc.collect()
        if torch.cuda.is_available():
            torch.cuda.empty_cache()

    return "ja", orig_cues


def _split_text_to_proportional_cues(s_sec: float, e_sec: float, text: str):
    """Splits long ASR text at sentence/clause punctuation proportionally across [s_sec, e_sec]."""
    cleaned = clean_text(text, require_ascii=False)
    if not cleaned:
        return []
    dur = max(0.35, e_sec - s_sec)
    if dur <= 4.8 and len(cleaned) <= 52:
        return [(s_sec, e_sec, cleaned)]

    raw_parts = [p.strip() for p in re.split(r"(?<=[.!?。？！,…])\s+", cleaned) if p.strip()]
    if len(raw_parts) <= 1 and len(cleaned) > 64:
        # Word-level split into ~32-44 char subtitle lines
        words = cleaned.split()
        raw_parts = []
        buf = []
        cur_len = 0
        for w in words:
            if cur_len + len(w) + (1 if buf else 0) > 42 and buf:
                raw_parts.append(" ".join(buf))
                buf = [w]
                cur_len = len(w)
            else:
                buf.append(w)
                cur_len += len(w) + (1 if len(buf) > 1 else 0)
        if buf:
            raw_parts.append(" ".join(buf))

    if len(raw_parts) <= 1:
        return [(s_sec, e_sec, cleaned)]

    total_chars = max(1, sum(len(p) for p in raw_parts))
    out = []
    cur_t = s_sec
    for idx, part in enumerate(raw_parts):
        frac = len(part) / float(total_chars)
        nxt_t = e_sec if idx == len(raw_parts) - 1 else min(e_sec, cur_t + max(0.45, dur * frac))
        if nxt_t - cur_t < 0.35 and idx == len(raw_parts) - 1 and out:
            prev_s, _, prev_txt = out[-1]
            out[-1] = (prev_s, e_sec, f"{prev_txt} {part}".strip())
        else:
            out.append((cur_t, nxt_t, part))
            cur_t = nxt_t
    return out


def _qwen3_language_hint_name(code: str, recipe: dict) -> str:
    low_code = (code or "").strip().lower()
    repo_low = (recipe.get("repoId") or "").lower()
    if low_code in ("ko", "kr", "korean") or "_ko" in repo_low or "-ko" in repo_low:
        return "Korean"
    mapping = {
        "ja": "Japanese",
        "zh": "Chinese",
        "en": "English",
        "es": "Spanish",
        "fr": "French",
        "de": "German",
        "yue": "Cantonese",
    }
    return mapping.get(low_code)


def _transcribe_with_qwen3_asr(audio_arr, device: str, asr_recipe: dict):
    import wave
    import numpy as np
    import torch

    repo_id = (asr_recipe.get("repoId") or "TeamUNIVA/qwen3_asr_1.7b_ko").strip()
    dtype = torch.float16 if (device == "cuda" and (asr_recipe.get("torchDtype") or "float16").lower() != "float32") else torch.float32
    model_store = globals().setdefault("_SUBCOLAB_MODEL_CACHE", {})
    cache_key = ("QWEN3_ASR", repo_id)

    status(f"Step 4/4: Loading Qwen3-ASR ({repo_id})...")
    qwen_model = model_store.get(cache_key)
    if qwen_model is None:
        _evict_cached_models_for_vram(min_free_gb=4.5, keep_keys=(cache_key,))

        def _load_qwen3():
            from qwen_asr import Qwen3ASRModel
            dev_map = "cuda:0" if device == "cuda" else "cpu"
            try:
                return Qwen3ASRModel.from_pretrained(
                    repo_id,
                    dtype=dtype,
                    device_map=dev_map,
                )
            except TypeError as te:
                if "dtype" in str(te).lower():
                    return Qwen3ASRModel.from_pretrained(
                        repo_id,
                        torch_dtype=dtype,
                        device_map=dev_map,
                    )
                raise

        qwen_model = _self_heal_ml_call(_load_qwen3, f"Qwen3-ASR ({repo_id})")
        model_store[cache_key] = qwen_model
        status(f"Step 4/4: Qwen3-ASR {repo_id} loaded ({device}).")
    else:
        _evict_cached_models_for_vram(min_free_gb=4.2, keep_keys=(cache_key,))
        if device == "cuda":
            _move_cached_entry_to_device(qwen_model, "cuda")
        status(f"Step 4/4: Reusing warm Qwen3-ASR ({repo_id}) from cache.")

    lang_code = normalize_language(SOURCE_LANG, valid_codes=None)
    lang_name = _qwen3_language_hint_name(lang_code or "", asr_recipe)
    align_lang_name = lang_name or "Korean"
    emit_lang = lang_code or ("ko" if ("ko" in repo_id.lower()) else "auto")
    emit_line(f"@@SUBCOLAB_ORIG_LANG@@ {emit_lang}")

    # Optional Qwen3 ForcedAligner for sharper noisy-TV cue boundaries when VRAM >= 2.2 GB
    aligner = None
    aligner_key = ("QWEN3_ALIGNER", "Qwen/Qwen3-ForcedAligner-0.6B")
    if device == "cuda":
        cached_aligner = model_store.get(aligner_key)
        try:
            free_b, _ = torch.cuda.mem_get_info(0)
            free_gb = free_b / float(1024 ** 3)
            if cached_aligner is not None and free_gb >= 1.8:
                _move_cached_entry_to_device(cached_aligner, "cuda")
                aligner = cached_aligner
            elif cached_aligner is None and free_gb >= 2.5:
                from qwen_asr import Qwen3ForcedAligner
                status("Step 4/4: Loading Qwen3-ForcedAligner-0.6B for word timestamps...")
                aligner = Qwen3ForcedAligner.from_pretrained(
                    "Qwen/Qwen3-ForcedAligner-0.6B",
                    dtype=dtype,
                    device_map="cuda:0",
                )
                model_store[aligner_key] = aligner
        except Exception:
            aligner = None

    sr = 16000
    segments = _detect_speech_segments(audio_arr, sr=sr, min_seg_sec=0.45, max_seg_sec=28.0)
    seg_dir = os.path.join(WORKDIR, "qwen3_segs")
    os.makedirs(seg_dir, exist_ok=True)
    orig_cues = []
    hangul_hits = 0

    try:
        total_segs = len(segments)
        for idx, (s_sec, e_sec) in enumerate(segments):
            if abort_requested():
                break
            if RESUME_SEC > 0.0 and e_sec <= RESUME_SEC + 0.25:
                continue
            s0 = max(0, int(round(s_sec * sr)))
            s1 = min(len(audio_arr), int(round(e_sec * sr)))
            seg_pcm = (np.clip(audio_arr[s0:s1], -1.0, 1.0) * 32767.0).astype("<i2")
            if len(seg_pcm) < 3200:
                continue
            wpath = os.path.join(seg_dir, f"qseg_{idx:04d}.wav")
            with wave.open(wpath, "wb") as wf:
                wf.setnchannels(1)
                wf.setsampwidth(2)
                wf.setframerate(sr)
                wf.writeframes(seg_pcm.tobytes())

            try:
                status(f"Qwen3-ASR transcribing segment {idx + 1}/{total_segs}...")
                with torch.no_grad():
                    results = qwen_model.transcribe(audio=wpath, language=lang_name)
                if not results:
                    continue
                first = results[0] if isinstance(results, (list, tuple)) else results
                raw_txt = getattr(first, "text", None) or (first.get("text") if isinstance(first, dict) else str(first))
                txt = clean_text(raw_txt or "", require_ascii=False)
                if not txt:
                    continue
                if any("\uac00" <= c <= "\ud7a3" for c in txt):
                    hangul_hits += 1

                used_aligner = False
                if aligner is not None and (e_sec - s_sec) > 4.5:
                    try:
                        with torch.no_grad():
                            aligned = aligner.align(audio=wpath, text=txt, language=align_lang_name)
                        tokens = aligned[0] if (isinstance(aligned, (list, tuple)) and aligned) else aligned
                        if tokens and hasattr(tokens[0], "start_time"):
                            # Group words into readable <= 4.5s / <= 42 char subtitle lines
                            cur_s = None
                            cur_e = None
                            buf = []
                            for tok_item in tokens:
                                w_txt = str(getattr(tok_item, "text", "") or "").strip()
                                if not w_txt:
                                    continue
                                w_s = s_sec + float(getattr(tok_item, "start_time", 0.0) or 0.0)
                                w_e = s_sec + float(getattr(tok_item, "end_time", w_s) or w_s)
                                if cur_s is None:
                                    cur_s = w_s
                                buf.append(w_txt)
                                cur_e = max(w_e, cur_s + 0.35)
                                joined = " ".join(buf)
                                if (cur_e - cur_s >= 4.2 or len(joined) >= 40 or w_txt.endswith((".", "?", "!", "。", "？", "！"))):
                                    adj_s = max(RESUME_SEC, cur_s) if RESUME_SEC > 0.0 else cur_s
                                    if cur_e > adj_s + 0.15:
                                        orig_cues.append((adj_s, min(e_sec, cur_e), joined))
                                    cur_s = None
                                    cur_e = None
                                    buf = []
                            if buf and cur_s is not None:
                                adj_s = max(RESUME_SEC, cur_s) if RESUME_SEC > 0.0 else cur_s
                                orig_cues.append((adj_s, min(e_sec, max(cur_e or e_sec, adj_s + 0.35)), " ".join(buf)))
                            used_aligner = True
                    except Exception:
                        used_aligner = False

                if not used_aligner:
                    eff_s = max(RESUME_SEC, s_sec) if RESUME_SEC > 0.0 else s_sec
                    orig_cues.extend(_split_text_to_proportional_cues(eff_s, e_sec, txt))
            finally:
                try:
                    os.remove(wpath)
                except OSError:
                    pass
    finally:
        shutil.rmtree(seg_dir, ignore_errors=True)
        # Keep Qwen3-ASR / aligner warm in CPU RAM so translator gets full T4 VRAM immediately
        _move_cached_entry_to_device(qwen_model, "cpu")
        if aligner is not None:
            _move_cached_entry_to_device(aligner, "cpu")
        gc.collect()
        if torch.cuda.is_available():
            torch.cuda.empty_cache()

    final_lang = "ko" if (hangul_hits > 0 or emit_lang == "ko") else emit_lang
    return final_lang, orig_cues


_WHISPERJAV_PHANTOM_RE = re.compile(
    r"^(?:ご視聴ありがとうございました|チャンネル登録(?:よろしく)?お願いします|字幕(?:作成|提供)|お疲れ様でした|ありがとうございました|ではまた(?:次回)?|最後まで(?:ご覧いただき)?ありがとうございました|おやすみなさい)[。！!？?♪\s]*$"
)
_WHISPERJAV_KANA_LOOP_RE = re.compile(r"([ぁ-んァ-ンーっッあいうえおんア-ン])\1{5,}")
_WHISPERJAV_PHRASE_LOOP_RE = re.compile(r"(.{2,8}?)\1{4,}")


def _clean_whisperjav_ja_text(raw_text: str) -> str:
    txt = clean_text(raw_text or "", require_ascii=False)
    if not txt:
        return ""
    if _WHISPERJAV_PHANTOM_RE.match(txt):
        return ""
    # Collapse excessive non-verbal vocalization / stutter loops typical in noisy JAV audio
    txt = _WHISPERJAV_KANA_LOOP_RE.sub(lambda m: m.group(1) * 3, txt)
    txt = _WHISPERJAV_PHRASE_LOOP_RE.sub(lambda m: m.group(1) * 2, txt)
    txt = re.sub(r"\s+", " ", txt).strip()
    # Drop pure punctuation or meaningless 1-char groan artifacts
    stripped_core = re.sub(r"[。、.,!?！？…♪♡♥〜~\-\s]+", "", txt)
    if len(stripped_core) <= 1 and stripped_core in ("", "あ", "あっ", "ん", "んっ", "は", "ふ", "う", "い", "お"):
        return ""
    return txt


def _prefetch_hf_repo_fast(repo_id: str, label: str = "HuggingFace model") -> str:
    """Pre-downloads PyTorch/safetensors model weights in parallel with Rust hf_transfer/Xet
    (ignoring unused multi-GB Flax/TensorFlow/Rust checkpoints) so 3B-7B models download in seconds."""
    if not repo_id or "/" not in repo_id or os.path.isdir(repo_id):
        return repo_id
    os.environ["HF_HUB_ENABLE_HF_TRANSFER"] = "1"
    os.environ["HF_HUB_ENABLE_HF_XET"] = "1"
    try:
        from huggingface_hub import snapshot_download
        status(f"Fast-downloading {label} ({repo_id}) via parallel HF transfer...")
        t0 = time.time()
        local_dir = snapshot_download(
            repo_id=repo_id,
            max_workers=8,
            ignore_patterns=["*.msgpack", "*.h5", "*.ot", "flax_model*", "tf_model*", "rust_model*"],
        )
        elapsed = time.time() - t0
        status(f"{label} weights ready in {elapsed:.1f}s.")
        return local_dir
    except Exception as err:
        status(f"Parallel HF pre-fetch skipped for {repo_id} ({type(err).__name__}); using standard loader...")
        return repo_id


def _transcribe_with_whisperjav(
    audio_arr,
    device: str,
    compute_type: str,
    asr_recipe: dict,
    task_name: str = "transcribe",
    on_chunk_cues=None,
):
    """Runs WhisperJAV's Balanced JAV-optimized anti-hallucination pipeline natively on
    faster-whisper (CTranslate2 CUDA) with zero TensorFlow/Protobuf dependency conflicts.
    Supports BOTH native English speech translation (task_name='translate') and Japanese ASR ('transcribe')."""
    import numpy as np

    repo_low = str(asr_recipe.get("repoId") or "").lower()
    # WhisperJAV balanced mode defaults to large-v2 (strongest anti-hallucination for noisy JAV/Japanese audio)
    fw_model_name = "large-v3" if "large-v3" in repo_low else "large-v2"
    mode_verb = "translating" if task_name == "translate" else "transcribing"
    status(f"Step 4/4: Loading WhisperJAV Balanced Engine ({fw_model_name}, {device}/{compute_type}, task={task_name})...")
    _evict_cached_models_for_vram(min_free_gb=3.5)

    def _load_fw():
        from faster_whisper import WhisperModel
        os.makedirs(MODEL_CACHE, exist_ok=True)
        return WhisperModel(
            fw_model_name,
            device=device,
            compute_type=compute_type,
            download_root=MODEL_CACHE,
        )

    model_store = globals().setdefault("_SUBCOLAB_MODEL_CACHE", {})
    cache_key = ("WHISPER_JAV", fw_model_name, device, compute_type)
    model = model_store.get(cache_key)
    if model is None:
        _evict_cached_models_for_vram(min_free_gb=3.5, keep_keys=(cache_key,))
        model = _self_heal_ml_call(_load_fw, f"WhisperJAV ({fw_model_name})")
        model_store[cache_key] = model
        status(f"Step 4/4: WhisperJAV Balanced ({fw_model_name}) ready.")
    else:
        status(f"Step 4/4: Reusing warm WhisperJAV ({fw_model_name}) from cache.")

    lang_hint = normalize_language(SOURCE_LANG, valid_codes=None) or "ja"
    emit_line(f"@@SUBCOLAB_ORIG_LANG@@ {lang_hint}")

    sr = 16000
    total_sec = len(audio_arr) / float(sr) if len(audio_arr) > 0 else 0.0
    chunk_span_sec = 90.0
    orig_cues = []
    beam = max(3, min(8, BEAM_SIZE))

    cur_start = max(0.0, RESUME_SEC)
    while cur_start < total_sec:
        if abort_requested():
            break
        cur_end = min(total_sec, cur_start + chunk_span_sec)
        s0 = int(round(cur_start * sr))
        s1 = int(round(cur_end * sr))
        sub_arr = audio_arr[s0:s1]
        if len(sub_arr) < 1600:
            break

        pct = int(min(99, round((cur_start / max(1.0, total_sec)) * 100.0)))
        status(f"WhisperJAV {mode_verb} {int(cur_start)}s–{int(cur_end)}s / {int(total_sec)}s ({pct}%)...")

        def _decode_chunk(use_vad: bool):
            kwargs = {
                "task": task_name,
                "language": lang_hint,
                "beam_size": beam,
                "best_of": min(5, beam),
                "temperature": (0.0, 0.2, 0.4),
                "condition_on_previous_text": False,
                "repetition_penalty": 1.15,
                "no_repeat_ngram_size": 3,
                "compression_ratio_threshold": 2.2,
                "log_prob_threshold": -0.85,
                "no_speech_threshold": 0.65,
                "hallucination_silence_threshold": 1.2,
                "vad_filter": use_vad,
                "vad_parameters": {
                    "min_silence_duration_ms": 350,
                    "speech_pad_ms": 220,
                    "min_speech_duration_ms": 200,
                    "max_speech_duration_s": 14.0,
                },
            }
            if INITIAL_PROMPT:
                kwargs["initial_prompt"] = INITIAL_PROMPT
            try:
                segs, _ = model.transcribe(sub_arr, **kwargs)
            except TypeError:
                kwargs.pop("hallucination_silence_threshold", None)
                kwargs.pop("repetition_penalty", None)
                kwargs.pop("no_repeat_ngram_size", None)
                segs, _ = model.transcribe(sub_arr, **kwargs)
            cues_local = []
            for seg in segs:
                if abort_requested():
                    break
                abs_s = cur_start + float(seg.start)
                abs_e = max(abs_s + 0.35, cur_start + float(seg.end))
                cleaned = (
                    clean_text(seg.text, require_ascii=False)
                    if task_name == "translate"
                    else _clean_whisperjav_ja_text(seg.text)
                )
                if not cleaned:
                    continue
                if RESUME_SEC > 0.0 and abs_e <= RESUME_SEC + 0.25:
                    continue
                cues_local.append((max(RESUME_SEC, abs_s) if RESUME_SEC > 0.0 else abs_s, abs_e, cleaned))
            return cues_local

        chunk_cues = _decode_chunk(use_vad=True)
        # Rescue pass if aggressive VAD filtered out quiet whispered speech in an active chunk
        if not abort_requested():
            chunk_rms = float(np.sqrt(np.mean(sub_arr * sub_arr))) if len(sub_arr) > 0 else 0.0
            if (cur_end - cur_start) >= 12.0 and chunk_rms > 0.005 and len(chunk_cues) < 2:
                retry_cues = _decode_chunk(use_vad=False)
                if len(retry_cues) > len(chunk_cues):
                    chunk_cues = retry_cues
        orig_cues.extend(chunk_cues)
        if on_chunk_cues and chunk_cues and not abort_requested():
            on_chunk_cues(chunk_cues)
        cur_start = cur_end

    return lang_hint, orig_cues


def _transcribe_with_hf_pipeline(
    audio_arr,
    device: str,
    asr_recipe: dict,
    compute_type: str = "float16",
    task_name: str = "transcribe",
):
    import torch

    repo_id = _normalize_repo_id(asr_recipe.get("repoId") or "")
    repo_low = repo_id.lower()

    # Auto-route misclassified or newly added custom models cleanly before hitting transformers.pipeline
    if "whisperjav" in repo_low or "whisper-jav" in repo_low:
        status(f"Auto-routing {repo_id} to WhisperJAV Balanced Engine...")
        return _transcribe_with_whisperjav(audio_arr, device, compute_type, asr_recipe, task_name=task_name)
    if "qwen3_asr" in repo_low or "qwen3-asr" in repo_low or "qwen3asr" in repo_low:
        status(f"Auto-routing {repo_id} to Qwen3-ASR Engine...")
        return _transcribe_with_qwen3_asr(audio_arr, device, asr_recipe)

    # Probe HuggingFace repo file layout (best-effort) so custom NeMo (.nemo) or CTranslate2 (model.bin)
    # models added by users in Settings automatically use the right engine instead of crashing!
    try:
        from huggingface_hub import list_repo_files
        repo_files = [f.lower() for f in list_repo_files(repo_id)]
        if any(f.endswith(".nemo") for f in repo_files):
            status(f"Detected NeMo .nemo checkpoint in {repo_id} — routing to concrete NeMo ASR loader...")
            return _transcribe_with_haas_asr(audio_arr, device, asr_recipe)
        if any(f == "model.bin" or f.endswith("/model.bin") for f in repo_files) and any("vocabulary" in f for f in repo_files):
            status(f"Detected CTranslate2 Faster-Whisper repo ({repo_id}) — routing to faster-whisper (task={task_name})...")
            from faster_whisper import WhisperModel
            fw = WhisperModel(repo_id, device=device, compute_type=compute_type, download_root=MODEL_CACHE)
            lang_hint = normalize_language(SOURCE_LANG, valid_codes=None)
            segs, info = fw.transcribe(audio_arr, task=task_name, language=lang_hint, vad_filter=True)
            det_lang = getattr(info, "language", None) or lang_hint or "auto"
            emit_line(f"@@SUBCOLAB_ORIG_LANG@@ {det_lang}")
            out = []
            for seg in segs:
                txt = clean_text(seg.text, require_ascii=False)
                if txt:
                    out.append((float(seg.start), max(float(seg.start) + 0.35, float(seg.end)), txt))
            return det_lang, out
    except Exception:
        pass

    dtype_str = (asr_recipe.get("torchDtype") or "float16").lower()
    dtype = torch.float32 if (device != "cuda" or dtype_str == "float32") else torch.float16
    status(f"Step 4/4: Loading HuggingFace ASR pipeline ({repo_id}, {dtype_str})...")

    model_store = globals().setdefault("_SUBCOLAB_MODEL_CACHE", {})
    cache_key = ("HF_ASR", repo_id, str(dtype), device)
    pipe = model_store.get(cache_key)
    if pipe is None:
        _evict_cached_models_for_vram(min_free_gb=4.0, keep_keys=(cache_key,))

        def _load_hf_asr_pipe():
            from transformers import pipeline
            local_repo = _prefetch_hf_repo_fast(repo_id, f"HF ASR ({repo_id.split('/')[-1]})")
            return _call_with_dtype_compat(
                pipeline,
                "automatic-speech-recognition",
                model=local_repo,
                dtype=dtype,
                device=0 if device == "cuda" else -1,
            )

        pipe = _self_heal_ml_call(_load_hf_asr_pipe, f"HuggingFace ASR ({repo_id})")
        model_store[cache_key] = pipe
    else:
        _evict_cached_models_for_vram(min_free_gb=3.8, keep_keys=(cache_key,))
        if device == "cuda":
            _move_cached_entry_to_device(pipe, "cuda")
        status(f"Step 4/4: Reusing warm HF ASR pipeline ({repo_id}) from cache.")

    lang_hint = normalize_language(SOURCE_LANG, valid_codes=None)
    default_lang = "ja" if asr_recipe.get("isJapaneseOnly") else ("ko" if ("-ko" in repo_low or "_ko" in repo_low or "korean" in repo_low) else "auto")
    emit_line(f"@@SUBCOLAB_ORIG_LANG@@ {lang_hint or default_lang}")
    sr = 16000
    segments = _detect_speech_segments(audio_arr, sr=sr, min_seg_sec=0.45, max_seg_sec=20.0)
    orig_cues = []
    use_gen_kwargs = bool((lang_hint and lang_hint != "auto") or task_name == "translate")
    try:
        for idx, (s_sec, e_sec) in enumerate(segments):
            if abort_requested():
                break
            if RESUME_SEC > 0.0 and e_sec <= RESUME_SEC + 0.25:
                continue
            status(f"HF ASR {'translating' if task_name == 'translate' else 'transcribing'} segment {idx + 1}/{len(segments)}...")
            s0 = max(0, int(round(s_sec * sr)))
            s1 = min(len(audio_arr), int(round(e_sec * sr)))
            sample = {"raw": audio_arr[s0:s1], "sampling_rate": sr}
            if use_gen_kwargs:
                gen_kw = {"task": task_name}
                if lang_hint and lang_hint != "auto":
                    gen_kw["language"] = lang_hint
                try:
                    res = pipe(sample, generate_kwargs=gen_kw)
                except Exception:
                    use_gen_kwargs = False
                    res = pipe(sample)
            else:
                res = pipe(sample)
            txt = clean_text((res.get("text") if isinstance(res, dict) else str(res)), require_ascii=False)
            if txt:
                orig_cues.append((max(RESUME_SEC, s_sec) if RESUME_SEC > 0.0 else s_sec, e_sec, txt))
    finally:
        _move_cached_entry_to_device(pipe, "cpu")
        gc.collect()
        if torch.cuda.is_available():
            torch.cuda.empty_cache()
    return lang_hint or default_lang, orig_cues


def _nllb_flores_code(iso_code: str, fallback_code: str = "jpn_Jpan") -> str:
    table = {
        "ja": "jpn_Jpan", "jp": "jpn_Jpan",
        "ko": "kor_Hang",
        "zh": "zho_Hans", "yue": "yue_Hant",
        "es": "spa_Latn", "fr": "fra_Latn", "de": "deu_Latn",
        "it": "ita_Latn", "pt": "por_Latn", "ru": "rus_Cyrl",
        "ar": "arb_Arab", "hi": "hin_Deva", "bn": "ben_Beng",
        "ur": "urd_Arab", "vi": "vie_Latn", "th": "tha_Thai",
        "id": "ind_Latn", "ms": "zsm_Latn", "tr": "tur_Latn",
        "uk": "ukr_Cyrl", "pl": "pol_Latn", "nl": "nld_Latn",
        "tl": "tgl_Latn", "en": "eng_Latn",
    }
    low = (iso_code or "").strip().lower()
    if "_" in (iso_code or ""):
        return iso_code
    return table.get(low, fallback_code)


def _friendly_source_lang_name(code: str) -> str:
    low = (code or "").strip().lower()
    names = {
        "ko": "Korean", "kr": "Korean", "kor_hang": "Korean",
        "ja": "Japanese", "jp": "Japanese", "jpn_jpan": "Japanese",
        "zh": "Chinese", "yue": "Cantonese",
        "es": "Spanish", "fr": "French", "de": "German",
    }
    return names.get(low, "source language" if low in ("", "auto") else low.upper())


def _clean_single_translated_line(decoded: str, fallback: str) -> str:
    lines = [ln.strip() for ln in (decoded or "").splitlines() if ln.strip()]
    if not lines:
        return fallback
    first = lines[0]
    for prefix in ("English:", "Translation:", "Translated:", "EN:", "Output:"):
        if first.lower().startswith(prefix.lower()):
            first = first[len(prefix):].strip()
    return first or fallback


def _translate_cues_with_recipe(
    orig_cues,
    detected_lang: str,
    device: str,
    trans_recipe: dict,
    on_batch_ready=None,
):
    trans_adapter = trans_recipe.get("adapterType", "BUILT_IN_TRANSLATE")
    repo_id = (trans_recipe.get("repoId") or "").strip()

    if trans_adapter == "GEMINI_TEXT_TRANSLATE":
        status("Local ASR complete — queuing Gemini text translation on device...")
        return []

    texts = [c[2] for c in orig_cues]
    if not texts:
        return []

    if trans_adapter in ("CAT_TRANSLATE", "HY_MT3", "HF_CAUSAL_MT"):
        import torch

        is_cat = (trans_adapter == "CAT_TRANSLATE")
        is_hymt = (trans_adapter == "HY_MT3")
        model_store = globals().setdefault("_SUBCOLAB_MODEL_CACHE", {})
        cache_key = (trans_adapter, repo_id)
        needed_gb = 7.2 if (is_cat or "3.3b" in repo_id.lower() or "3b" in repo_id.lower()) else 4.5
        dtype_str = (trans_recipe.get("torchDtype") or "float16").lower()
        dtype = torch.float32 if (device != "cuda" or dtype_str == "float32") else torch.float16

        cached_pair = model_store.get(cache_key)
        if cached_pair is not None:
            _evict_cached_models_for_vram(min_free_gb=needed_gb, keep_keys=(cache_key,))
            tok, model = cached_pair
            if device == "cuda" and hasattr(model, "to"):
                model.to("cuda")
            status(f"Reusing warm Causal Translator ({repo_id}) from cache.")
        else:
            _evict_cached_models_for_vram(min_free_gb=needed_gb, keep_keys=(cache_key,))
            status(f"Loading Causal Translator ({repo_id})...")

            def _load_causal_mt():
                from transformers import AutoModelForCausalLM, AutoTokenizer
                local_repo = _prefetch_hf_repo_fast(repo_id, repo_id.split("/")[-1])
                loaded_tok = AutoTokenizer.from_pretrained(local_repo, trust_remote_code=True)
                if loaded_tok.pad_token is None and loaded_tok.eos_token is not None:
                    loaded_tok.pad_token = loaded_tok.eos_token
                loaded_tok.padding_side = "left"
                loaded_model = _call_with_dtype_compat(
                    AutoModelForCausalLM.from_pretrained,
                    local_repo,
                    dtype=dtype,
                    device_map="auto" if device == "cuda" else None,
                    trust_remote_code=True,
                )
                if device != "cuda":
                    loaded_model = loaded_model.to("cpu")
                loaded_model.eval()
                return loaded_tok, loaded_model

            tok, model = _self_heal_ml_call(_load_causal_mt, f"Causal Translator ({repo_id})")
            model_store[cache_key] = (tok, model)

        # Ensure left padding for true GPU-batched CausalLM generation
        if getattr(tok, "pad_token", None) is None and getattr(tok, "eos_token", None) is not None:
            tok.pad_token = tok.eos_token
        tok.padding_side = "left"

        tmpl = (trans_recipe.get("promptTemplate") or "").strip()
        if is_cat or not tmpl:
            if is_hymt:
                tmpl = (
                    "Translate the following {source_lang} subtitle line into natural spoken English. "
                    "Preserve slang, interjections, and conversational tone without commentary.\n\n"
                    "{context_block}Line:\n{source_text}"
                )
            else:
                tmpl = "Translate the following Japanese text into English.\n\n{source_text}"

        src_lang_label = _friendly_source_lang_name(detected_lang)
        short_model = repo_id.split("/")[-1]
        target_dev = next(model.parameters()).device

        def _build_prompt(source_line: str, context_lines=()) -> str:
            ctx_block = ""
            if context_lines:
                ctx_joined = " / ".join(ln.replace("\n", " ").strip() for ln in context_lines if ln.strip())
                if ctx_joined:
                    ctx_block = f"Previous context (for reference only, do not translate): {ctx_joined}\n"
            prompt = (
                tmpl.replace("{source_lang}", src_lang_label)
                .replace("{context_block}", ctx_block)
                .replace("{source_text}", source_line)
            )
            if is_hymt and hasattr(tok, "apply_chat_template") and getattr(tok, "chat_template", None):
                try:
                    prompt = tok.apply_chat_template(
                        [{"role": "user", "content": prompt}],
                        tokenize=False,
                        add_generation_prompt=True,
                    )
                except Exception:
                    pass
            return prompt

        def _generate_batch(prompts_list, raw_sources):
            if not prompts_list:
                return []
            max_src_chars = max((len(s) for s in raw_sources), default=24)
            dyn_max_tokens = min(96, max(24, int(max_src_chars * 2.5) + 16))
            inputs = tok(
                prompts_list,
                return_tensors="pt",
                padding=True,
                truncation=True,
                max_length=512,
            )
            inputs = {k: v.to(target_dev) for k, v in inputs.items()}
            padded_in_len = inputs["input_ids"].shape[1]
            with torch.inference_mode():
                out_ids = model.generate(
                    **inputs,
                    max_new_tokens=dyn_max_tokens,
                    do_sample=False,
                    num_beams=1,
                    use_cache=True,
                    pad_token_id=tok.pad_token_id if tok.pad_token_id is not None else tok.eos_token_id,
                )
            gen_slice = out_ids[:, padded_in_len:]
            decoded_list = tok.batch_decode(gen_slice, skip_special_tokens=True)
            return [
                _clean_single_translated_line(dec, src)
                for dec, src in zip(decoded_list, raw_sources)
            ]

        out_en = []
        memo_cache = {}
        cur_batch_sz = (12 if is_hymt else 16) if device == "cuda" else 4
        t_trans_start = time.time()
        try:
            idx = 0
            total_lines = len(texts)
            while idx < total_lines:
                if abort_requested():
                    break
                end_idx = min(total_lines, idx + cur_batch_sz)
                chunk_raw = [t.replace("\n", " ").strip() for t in texts[idx:end_idx]]

                # Resolve cached duplicates in 0ms; only send uncached lines to GPU
                chunk_out = [None] * len(chunk_raw)
                to_run_positions = []
                to_run_prompts = []
                to_run_sources = []
                seen_in_batch = {}

                for rel_i, src_clean in enumerate(chunk_raw):
                    abs_i = idx + rel_i
                    if not src_clean:
                        chunk_out[rel_i] = ""
                        continue
                    cache_key_txt = None if is_hymt else src_clean
                    if cache_key_txt is not None and cache_key_txt in memo_cache:
                        chunk_out[rel_i] = memo_cache[cache_key_txt]
                    elif cache_key_txt is not None and cache_key_txt in seen_in_batch:
                        seen_in_batch[cache_key_txt].append(rel_i)
                    else:
                        if cache_key_txt is not None:
                            seen_in_batch[cache_key_txt] = [rel_i]
                        prev_ctx = texts[max(0, abs_i - 2) : abs_i] if is_hymt else ()
                        to_run_positions.append((rel_i, cache_key_txt))
                        to_run_prompts.append(_build_prompt(src_clean, context_lines=prev_ctx))
                        to_run_sources.append(src_clean)

                if to_run_prompts:
                    elapsed_s = max(0.1, time.time() - t_trans_start)
                    lps = idx / elapsed_s if idx > 0 else 0.0
                    rate_note = f" ({lps:.1f} lines/s)" if lps >= 0.2 else ""
                    status(
                        f"Translating lines {idx + 1}–{end_idx}/{total_lines} via {short_model} "
                        f"[batch={len(to_run_prompts)}]{rate_note}..."
                    )
                    try:
                        batch_results = _generate_batch(to_run_prompts, to_run_sources)
                    except RuntimeError as oom_err:
                        if "out of memory" in str(oom_err).lower() and cur_batch_sz > 2:
                            cur_batch_sz = max(2, cur_batch_sz // 2)
                            status(f"{short_model}: Lowering GPU batch size to {cur_batch_sz} after VRAM peak...")
                            if torch.cuda.is_available():
                                torch.cuda.empty_cache()
                            continue
                        raise

                    for (rel_i, cache_key_txt), tr_txt in zip(to_run_positions, batch_results):
                        if cache_key_txt is not None:
                            memo_cache[cache_key_txt] = tr_txt
                            for dup_pos in seen_in_batch.get(cache_key_txt, (rel_i,)):
                                chunk_out[dup_pos] = tr_txt
                        else:
                            chunk_out[rel_i] = tr_txt

                finalized_chunk = [
                    (tr if tr is not None else src)
                    for tr, src in zip(chunk_out, chunk_raw)
                ]
                out_en.extend(finalized_chunk)
                if on_batch_ready and not abort_requested():
                    on_batch_ready(idx, finalized_chunk)
                idx = end_idx
        finally:
            # Keep model warm in CPU RAM across batch jobs rather than discarding weights
            _move_cached_entry_to_device(model, "cpu")
            gc.collect()
            if torch.cuda.is_available():
                torch.cuda.empty_cache()
        return out_en

    if trans_adapter == "LLAMA_CPP_GGUF":
        _evict_cached_models_for_vram(min_free_gb=10.5)
        glob_pat = (trans_recipe.get("ggufFilename") or "*Q4_K_M*.gguf").strip()
        status(f"Resolving GGUF weights ({glob_pat}) in {repo_id}...")

        def _fetch_gguf_and_import():
            os.environ["HF_HUB_ENABLE_HF_TRANSFER"] = "1"
            from huggingface_hub import hf_hub_download, list_repo_files
            from llama_cpp import Llama as LlamaCls
            files = list_repo_files(repo_id)
            gguf_candidates = [f for f in files if f.lower().endswith(".gguf")]
            matched = [f for f in gguf_candidates if fnmatch.fnmatch(os.path.basename(f), glob_pat)]
            chosen_file = matched[0] if matched else (gguf_candidates[0] if gguf_candidates else None)
            if not chosen_file:
                raise RuntimeError(f"No .gguf file found in {repo_id}")
            status(f"Fast-downloading GGUF {os.path.basename(chosen_file)}...")
            dl_path = hf_hub_download(repo_id=repo_id, filename=chosen_file, cache_dir=MODEL_CACHE)
            return LlamaCls, chosen_file, dl_path

        Llama, chosen, gguf_path = _self_heal_ml_call(_fetch_gguf_and_import, f"GGUF Translator ({repo_id})")

        llm = None
        for n_gpu in (-1, 32, 24, 16, 0):
            try:
                status(f"Loading {os.path.basename(chosen)} (n_gpu_layers={n_gpu})...")
                llm = Llama(model_path=gguf_path, n_gpu_layers=n_gpu, n_ctx=2048, n_batch=512, verbose=False)
                break
            except Exception:
                llm = None
                gc.collect()
        if llm is None:
            raise RuntimeError(f"Unable to allocate VRAM/RAM for {chosen}")

        tmpl = (trans_recipe.get("promptTemplate") or "").strip()
        if not tmpl:
            tmpl = "Translate the following Japanese text to natural English cleanly without commentary.\n\nJapanese: {source_text}\nEnglish:"
        src_lang_label = _friendly_source_lang_name(detected_lang)

        out_en = []
        memo_cache = {}
        stream_buf = []
        stream_start = 0
        for i, src_text in enumerate(texts):
            if abort_requested():
                break
            src_clean = src_text.replace("\n", " ").strip()
            if src_clean in memo_cache:
                translated_line = memo_cache[src_clean]
            else:
                if i % 5 == 0:
                    status(f"GGUF translating line {i + 1}/{len(texts)}...")
                prompt = tmpl.replace("{source_lang}", src_lang_label).replace("{source_text}", src_clean)
                dyn_tok = min(96, max(28, int(len(src_clean) * 2.5) + 16))
                res = llm(
                    prompt,
                    max_tokens=dyn_tok,
                    temperature=0.0,
                    stop=["\nJapanese:", "\nSource:", "\n\n", "</s>"],
                )
                txt = (res.get("choices", [{}])[0].get("text") or "").strip()
                translated_line = _clean_single_translated_line(txt, src_clean)
                memo_cache[src_clean] = translated_line
            out_en.append(translated_line)
            stream_buf.append(translated_line)
            if on_batch_ready and len(stream_buf) >= 8:
                on_batch_ready(stream_start, stream_buf)
                stream_start = i + 1
                stream_buf = []

        if on_batch_ready and stream_buf and not abort_requested():
            on_batch_ready(stream_start, stream_buf)

        del llm
        gc.collect()
        return out_en

    if trans_adapter == "HF_SEQ2SEQ_MT":
        import torch

        model_store = globals().setdefault("_SUBCOLAB_MODEL_CACHE", {})
        is_nllb = "nllb" in repo_id.lower()
        src_flores = _nllb_flores_code(detected_lang, trans_recipe.get("sourceLangCodeDefault") or "jpn_Jpan")
        tgt_flores = trans_recipe.get("targetLangCodeDefault") or "eng_Latn"
        cache_key = ("HF_SEQ2SEQ_MT", repo_id, src_flores if is_nllb else "")
        dtype = torch.float16 if device == "cuda" else torch.float32

        cached_pair = model_store.get(cache_key)
        if cached_pair is not None:
            _evict_cached_models_for_vram(min_free_gb=2.5, keep_keys=(cache_key,))
            tok, model = cached_pair
            if device == "cuda" and hasattr(model, "to"):
                model.to("cuda")
            status(f"Reusing warm Seq2Seq Translator ({repo_id}) from cache.")
        else:
            _evict_cached_models_for_vram(min_free_gb=2.8, keep_keys=(cache_key,))
            status(f"Loading Seq2Seq Translator ({repo_id})...")

            def _load_seq2seq_mt():
                from transformers import AutoModelForSeq2SeqLM, AutoTokenizer
                local_repo = _prefetch_hf_repo_fast(repo_id, repo_id.split("/")[-1])
                if is_nllb:
                    loaded_tok = AutoTokenizer.from_pretrained(local_repo, src_lang=src_flores)
                else:
                    loaded_tok = AutoTokenizer.from_pretrained(local_repo)
                loaded_model = _call_with_dtype_compat(
                    AutoModelForSeq2SeqLM.from_pretrained,
                    local_repo,
                    dtype=dtype,
                )
                if device == "cuda":
                    loaded_model = loaded_model.to("cuda")
                loaded_model.eval()
                return loaded_tok, loaded_model

            tok, model = _self_heal_ml_call(_load_seq2seq_mt, f"Seq2Seq Translator ({repo_id})")
            model_store[cache_key] = (tok, model)

        out_en = []
        memo_cache = {}
        try:
            batch_sz = 32 if device == "cuda" else 12
            forced_bos = tok.convert_tokens_to_ids(tgt_flores) if is_nllb else None
            seq_beams = 2 if BEAM_SIZE >= 7 else 1
            for i in range(0, len(texts), batch_sz):
                if abort_requested():
                    break
                raw_batch = [t.replace("\n", " ").strip() for t in texts[i : i + batch_sz]]
                chunk_out = [None] * len(raw_batch)
                uncached_idx = []
                uncached_texts = []
                for rel_j, s_txt in enumerate(raw_batch):
                    if s_txt in memo_cache:
                        chunk_out[rel_j] = memo_cache[s_txt]
                    else:
                        uncached_idx.append(rel_j)
                        uncached_texts.append(s_txt)

                if uncached_texts:
                    status(f"Seq2Seq translating {i + 1}–{i + len(raw_batch)}/{len(texts)}...")
                    encoded = tok(uncached_texts, return_tensors="pt", padding=True, truncation=True, max_length=256)
                    if device == "cuda":
                        encoded = {k: v.to("cuda") for k, v in encoded.items()}
                    max_chars = max((len(s) for s in uncached_texts), default=24)
                    gen_kwargs = {
                        "max_new_tokens": min(128, max(32, int(max_chars * 2.5) + 16)),
                        "num_beams": seq_beams,
                    }
                    if forced_bos is not None and forced_bos >= 0:
                        gen_kwargs["forced_bos_token_id"] = forced_bos
                    with torch.inference_mode():
                        generated = model.generate(**encoded, **gen_kwargs)
                    decoded = tok.batch_decode(generated, skip_special_tokens=True)
                    for rel_j, dec, orig in zip(uncached_idx, decoded, uncached_texts):
                        tr_clean = dec.strip() or orig
                        memo_cache[orig] = tr_clean
                        chunk_out[rel_j] = tr_clean

                finalized = [tr if tr is not None else orig for tr, orig in zip(chunk_out, raw_batch)]
                out_en.extend(finalized)
                if on_batch_ready and not abort_requested():
                    on_batch_ready(i, finalized)
        finally:
            _move_cached_entry_to_device(model, "cpu")
            gc.collect()
            if torch.cuda.is_available():
                torch.cuda.empty_cache()
        return out_en

    raise RuntimeError(f"Unsupported translator adapter: {trans_adapter}")


def run_modular_asr_and_translate(wav_path: str, device: str, compute_type: str, asr_recipe: dict, trans_recipe: dict) -> int:
    audio_arr = _load_wav_float32(wav_path)
    asr_adapter = asr_recipe.get("adapterType", "FASTER_WHISPER")
    trans_adapter = trans_recipe.get("adapterType", "BUILT_IN_TRANSLATE")

    # Fast single-pass native English translation for WhisperJAV & multilingual Whisper HF models!
    if asr_adapter == "WHISPER_JAV" and trans_adapter == "BUILT_IN_TRANSLATE":
        en_count = 0

        def _stream_en_chunk(chunk_cues):
            nonlocal en_count
            for s_sec, e_sec, en_txt in chunk_cues:
                cleaned_en = clean_text(en_txt, require_ascii=False)
                if not cleaned_en:
                    continue
                en_count += 1
                _maybe_emit_english_title(cleaned_en, from_cue=True)
                emit_srt_block(en_count, s_sec, e_sec, cleaned_en, is_original=False)

        detected_lang, _ = _transcribe_with_whisperjav(
            audio_arr,
            device,
            compute_type,
            asr_recipe,
            task_name="translate",
            on_chunk_cues=_stream_en_chunk,
        )
        if abort_requested():
            return en_count

        if EMIT_ORIGINAL or EMIT_TRANSLIT:
            status("WhisperJAV: Running warm-model original Japanese caption pass...")
            _, orig_cues = _transcribe_with_whisperjav(
                audio_arr,
                device,
                compute_type,
                asr_recipe,
                task_name="transcribe",
            )
            if not abort_requested() and orig_cues:
                if EMIT_ORIGINAL:
                    for o_idx, (s_sec, e_sec, txt) in enumerate(orig_cues, start=1):
                        emit_srt_block(o_idx, s_sec, e_sec, txt, is_original=True)
                if EMIT_TRANSLIT:
                    rom_texts = _romanize_cues(orig_cues, source_lang=detected_lang or "ja")
                    for t_idx, ((s_sec, e_sec, _), rom_txt) in enumerate(zip(orig_cues, rom_texts), start=1):
                        emit_srt_block(t_idx, s_sec, e_sec, rom_txt, is_translit=True)

        if not abort_requested():
            emit_line("@@SUBCOLAB_ALL_DONE@@")
        return en_count

    if asr_adapter == "HF_ASR_PIPELINE" and trans_adapter == "BUILT_IN_TRANSLATE" and not asr_recipe.get("asrOnlyRequiresTranslator"):
        detected_lang, en_cues = _transcribe_with_hf_pipeline(
            audio_arr,
            device,
            asr_recipe,
            compute_type=compute_type,
            task_name="translate",
        )
        if abort_requested():
            return 0
        emit_line(f"@@SUBCOLAB_ORIG_LANG@@ {detected_lang or 'auto'}")
        en_count = 0
        for s_sec, e_sec, en_txt in en_cues:
            cleaned_en = clean_text(en_txt, require_ascii=False)
            if not cleaned_en:
                continue
            en_count += 1
            _maybe_emit_english_title(cleaned_en, from_cue=True)
            emit_srt_block(en_count, s_sec, e_sec, cleaned_en, is_original=False)
        if not abort_requested():
            emit_line("@@SUBCOLAB_ALL_DONE@@")
        return en_count

    if asr_adapter == "WHISPER_JAV":
        detected_lang, orig_cues = _transcribe_with_whisperjav(audio_arr, device, compute_type, asr_recipe, task_name="transcribe")
    elif asr_adapter == "HAAS_ASR":
        detected_lang, orig_cues = _transcribe_with_haas_asr(audio_arr, device, asr_recipe)
    elif asr_adapter == "QWEN3_ASR":
        detected_lang, orig_cues = _transcribe_with_qwen3_asr(audio_arr, device, asr_recipe)
    elif asr_adapter == "HF_ASR_PIPELINE":
        detected_lang, orig_cues = _transcribe_with_hf_pipeline(audio_arr, device, asr_recipe, compute_type=compute_type)
    else:
        detected_lang, orig_cues = _transcribe_with_faster_whisper_orig(audio_arr, device, compute_type)

    if abort_requested():
        return 0

    emit_line(f"@@SUBCOLAB_ORIG_LANG@@ {detected_lang or 'auto'}")

    # Emit original cues (always for GEMINI_TEXT_TRANSLATE or EMIT_ORIGINAL)
    if orig_cues and (EMIT_ORIGINAL or trans_adapter == "GEMINI_TEXT_TRANSLATE" or EMIT_TRANSLIT):
        for o_idx, (s_sec, e_sec, txt) in enumerate(orig_cues, start=1):
            if EMIT_ORIGINAL or trans_adapter == "GEMINI_TEXT_TRANSLATE":
                emit_srt_block(o_idx, s_sec, e_sec, txt, is_original=True)
        if EMIT_TRANSLIT:
            rom_texts = _romanize_cues(orig_cues, source_lang=detected_lang or "auto")
            for t_idx, ((s_sec, e_sec, _), rom_txt) in enumerate(zip(orig_cues, rom_texts), start=1):
                emit_srt_block(t_idx, s_sec, e_sec, rom_txt, is_translit=True)

    en_count = 0
    if trans_adapter == "GEMINI_TEXT_TRANSLATE":
        _translate_cues_with_recipe(orig_cues, detected_lang, device, trans_recipe)
    else:
        streamed_any = False

        def _emit_translated_batch(start_idx: int, batch_en_texts):
            nonlocal en_count, streamed_any
            streamed_any = True
            for offset, en_txt in enumerate(batch_en_texts):
                cue_pos = start_idx + offset
                if cue_pos >= len(orig_cues):
                    break
                s_sec, e_sec, _ = orig_cues[cue_pos]
                cleaned_en = clean_text(en_txt, require_ascii=False)
                if not cleaned_en:
                    continue
                en_count += 1
                _maybe_emit_english_title(cleaned_en, from_cue=True)
                emit_srt_block(en_count, s_sec, e_sec, cleaned_en, is_original=False)

        en_texts = _translate_cues_with_recipe(
            orig_cues,
            detected_lang,
            device,
            trans_recipe,
            on_batch_ready=_emit_translated_batch,
        )
        if not streamed_any:
            for (s_sec, e_sec, _), en_txt in zip(orig_cues, en_texts):
                cleaned_en = clean_text(en_txt, require_ascii=False)
                if not cleaned_en:
                    continue
                en_count += 1
                _maybe_emit_english_title(cleaned_en, from_cue=True)
                emit_srt_block(en_count, s_sec, e_sec, cleaned_en, is_original=False)

    if not abort_requested():
        emit_line("@@SUBCOLAB_ALL_DONE@@")
    return en_count


def main() -> None:
    local_audio = os.environ.get("SUBCOLAB_LOCAL_AUDIO", "").strip()
    if DOWNLOAD_MP4_ONLY:
        if not VIDEO_URL:
            raise RuntimeError("SUBCOLAB_VIDEO_URL is required for MP4 relay export.")
    elif not VIDEO_URL and not local_audio and not STREAMING_QUEUE:
        raise RuntimeError("Neither SUBCOLAB_VIDEO_URL nor SUBCOLAB_LOCAL_AUDIO is set.")

    signal.signal(signal.SIGTERM, _handle_exit_signal)
    signal.signal(signal.SIGINT, _handle_exit_signal)

    cleanup_stale_processes()
    cleanup_temp_files(
        keep_abort=False,
        keep_audio_path=local_audio,
        keep_queue_dir=QUEUE_DIR if STREAMING_QUEUE else "",
        keep_chunks_dir=COLAB_CHUNKS_DIR if COLAB_CHUNK_STREAM else "",
        keep_export=False,
    )

    preset_title = os.environ.get("SUBCOLAB_VIDEO_TITLE", "").strip()
    if preset_title and not DOWNLOAD_MP4_ONLY:
        _maybe_emit_english_title(preset_title, from_cue=False)

    os.makedirs(WORKDIR, exist_ok=True)
    if STREAMING_QUEUE:
        os.makedirs(QUEUE_DIR, exist_ok=True)
    if COLAB_CHUNK_STREAM:
        os.makedirs(COLAB_CHUNKS_DIR, exist_ok=True)
    raw_audio = None
    wav_audio = os.path.join(WORKDIR, "audio_16k.wav")
    keep_export_file = False
    t0 = time.time()
    hb_stop = threading.Event()

    def _heartbeat_loop():
        while not hb_stop.wait(15.0):
            emit_line("@@SUBCOLAB_HEARTBEAT@@")

    threading.Thread(target=_heartbeat_loop, daemon=True).start()

    try:
        if DOWNLOAD_MP4_ONLY:
            download_mp4_export(VIDEO_URL, EXPORT_MP4_PATH, MAX_HEIGHT)
            keep_export_file = True
            return

        ensure_packages()
        preload_cuda_libs()
        device, compute_type = detect_device()
        asr_recipe, trans_recipe = _load_model_recipes()
        use_fast_whisper_stream = (
            asr_recipe.get("adapterType", "FASTER_WHISPER") == "FASTER_WHISPER"
            and trans_recipe.get("adapterType", "BUILT_IN_TRANSLATE") == "BUILT_IN_TRANSLATE"
        )

        if COLAB_CHUNK_STREAM and use_fast_whisper_stream:
            total_cues = run_colab_chunk_stream(device, compute_type, wav_audio)
            elapsed = time.time() - t0
            orig_note = " + original subtitles" if EMIT_ORIGINAL else ""
            status(f"Completed {total_cues} English cues{orig_note} in {elapsed:.1f}s.")
            return

        if STREAMING_QUEUE and use_fast_whisper_stream:
            total_cues = stream_queue_faster_whisper(device, compute_type)
            elapsed = time.time() - t0
            orig_note = " + original subtitles" if EMIT_ORIGINAL else ""
            status(f"Completed {total_cues} English cues{orig_note} in {elapsed:.1f}s.")
            return

        if local_audio and os.path.isfile(local_audio):
            status("Using audio relayed/extracted from device...")
            raw_audio = local_audio
        else:
            raw_audio, dl_err = download_audio(VIDEO_URL, WORKDIR)
            if dl_err == "aborted":
                status("Job aborted before transcription.")
                return
            if dl_err == "bot_blocked":
                emit_line("@@SUBCOLAB_BOT_BLOCKED@@")
                status("Colab YouTube download skipped/blocked. Using phone audio...")
                return

        if abort_requested():
            return

        extract_clean_wav(raw_audio, wav_audio)

        if raw_audio and os.path.isfile(raw_audio):
            os.remove(raw_audio)
            raw_audio = None

        if abort_requested():
            return

        if use_fast_whisper_stream:
            total_cues = stream_faster_whisper(wav_audio, device, compute_type)
        else:
            total_cues = run_modular_asr_and_translate(wav_audio, device, compute_type, asr_recipe, trans_recipe)
        elapsed = time.time() - t0
        orig_note = " + original subtitles" if EMIT_ORIGINAL else ""
        status(f"Completed {total_cues} English cues{orig_note} in {elapsed:.1f}s.")
    except Exception as exc:
        tb_str = traceback.format_exc()
        for tb_line in tb_str.splitlines():
            if tb_line.strip():
                status(f"TRACE: {tb_line}")
        status(f"ERROR: {exc}")
        raise
    finally:
        hb_stop.set()
        for p in (raw_audio, wav_audio):
            if p and os.path.isfile(p):
                try:
                    os.remove(p)
                except OSError:
                    pass
        cleanup_temp_files(
            keep_abort=False,
            keep_chunks_dir=COLAB_CHUNKS_DIR if COLAB_CHUNK_STREAM else "",
            keep_export=keep_export_file,
        )


if __name__ == "__main__":
    main()
