"""On-device Hebrew/English synthesis and model management."""
import json, os, re, shutil, sys, urllib.parse, urllib.request
from pathlib import Path

BASE = Path(sys.executable if getattr(sys, "frozen", False) else __file__).resolve().parent
MODELS = BASE / "models"
os.environ["HF_HOME"] = str(MODELS / "hf")      # keeps the Phonikud tokenizer inside the app folder
import numpy as np

HF = "https://huggingface.co"
RATE = 22050
HE_REPO = "thewh1teagle/phonikud-tts-checkpoints"
EN_REPO = "rhasspy/piper-voices"
PHONIKUD = MODELS / "phonikud-1.0.int8.onnx"
DEFAULTS = dict(he_voice="shaul", en_voice="en_US-joe-medium", he_speed=1.0, en_speed=1.0,
                rate=1.0, pitch=1.0, pause_sentence=0.25, pause_comma=0.10,
                pause_paragraph=0.50, hotkey="ctrl+alt+h", ocr_hotkey="ctrl+alt+o")
CONFIG = BASE / "config.json"
try:
    cfg = {**DEFAULTS, **json.loads(CONFIG.read_text("utf-8"))}
except (OSError, ValueError):
    cfg = dict(DEFAULTS)
_loaded = {}

def save():
    CONFIG.write_text(json.dumps(cfg, indent=2), "utf-8")

def download(url, dest):
    dest.parent.mkdir(parents=True, exist_ok=True)
    part = Path(str(dest) + ".part")
    urllib.request.urlretrieve(url, part)
    part.replace(dest)

def add_voice(lang, model, config):
    """model/config are URLs or local file paths. Returns the voice name."""
    name = Path(urllib.parse.unquote(model.split("?")[0])).stem
    for src, dest in ((config, MODELS / lang / f"{name}.onnx.json"), (model, MODELS / lang / f"{name}.onnx")):
        if src.startswith("http"):
            download(src, dest)
        else:
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(src, dest)
    _loaded.pop((lang, name), None)
    return name

def installed(lang):
    return sorted(p.stem for p in (MODELS / lang).glob("*.onnx") if Path(f"{p}.json").exists())

def delete_voice(lang, name):
    _loaded.pop((lang, name), None)
    for suffix in (".onnx", ".onnx.json"):
        (MODELS / lang / (name + suffix)).unlink(missing_ok=True)

def catalog(lang):
    """[(label, model_url, config_url)] from Hugging Face."""
    get = lambda u: json.load(urllib.request.urlopen(u, timeout=30))
    if lang == "en":
        out = []
        for key, v in get(f"{HF}/{EN_REPO}/resolve/main/voices.json").items():
            path = next((f for f in v["files"] if f.endswith(".onnx")), None)
            if v["language"]["family"] == "en" and path:
                url = f"{HF}/{EN_REPO}/resolve/main/{path}"
                out.append((f"{key}  ({v['files'][path]['size_bytes'] >> 20} MB)", url, url + ".json"))
        return sorted(out)
    files = {e["path"] for e in get(f"{HF}/api/models/{HE_REPO}/tree/main?recursive=true") if e["type"] == "file"}
    out = []
    for p in sorted(f for f in files if f.endswith(".onnx")):
        d = p.rpartition("/")[0]
        d = d + "/" if d else ""
        conf = next((c for c in (p + ".json", d + "model.config.json", d + "config.json") if c in files), None)
        if conf:
            url = lambda x: f"{HF}/{HE_REPO}/resolve/main/{urllib.parse.quote(x)}"
            out.append((p, url(p), url(conf)))
    return out

def download_defaults(status=print):
    if not PHONIKUD.exists():
        status("Downloading Phonikud (about 300 MB)...")
        download(f"{HF}/thewh1teagle/phonikud-onnx/resolve/main/{PHONIKUD.name}", PHONIKUD)
    if "shaul" not in installed("he"):
        status("Downloading Hebrew voice...")
        add_voice("he", f"{HF}/{HE_REPO}/resolve/main/shaul.onnx", f"{HF}/{HE_REPO}/resolve/main/model.config.json")
    if DEFAULTS["en_voice"] not in installed("en"):
        status("Downloading English voice...")
        url = f"{HF}/{EN_REPO}/resolve/main/en/en_US/joe/medium/en_US-joe-medium.onnx"
        add_voice("en", url, url + ".json")
    for lang in ("heb", "eng"):
        data = MODELS / "tessdata" / f"{lang}.traineddata"
        if not data.exists():
            status(f"Downloading OCR data ({lang})...")
            download(f"https://github.com/tesseract-ocr/tessdata_best/raw/main/{lang}.traineddata", data)
    status("Preparing Hebrew tokenizer...")
    phonikud()
    status("All default models are ready.")

def phonikud():
    if "nikud" not in _loaded:
        from phonikud_onnx import Phonikud
        _loaded["nikud"] = Phonikud(str(PHONIKUD))
    return _loaded["nikud"]

def voice(lang):
    name = cfg[f"{lang}_voice"]
    if (lang, name) not in _loaded:
        from piper_onnx import Piper
        path = MODELS / lang / f"{name}.onnx"
        _loaded[lang, name] = Piper(str(path), f"{path}.json")
    return _loaded[lang, name]

def chunks(text):
    """Cut at punctuation and line breaks into [(text, pause_setting)]."""
    out = []
    for para in re.split(r"\n\s*\n", text.strip()):
        para = " ".join(para.split())
        for part in re.split(r"(?<!\bMr\.)(?<!\bDr\.)(?<!\bMrs\.)(?<=[.!?…,;:])\s+", para):
            if part:
                out.append((part, "pause_comma" if part[-1] in ",;:" else "pause_sentence"))
        if out:
            out[-1] = (out[-1][0], "pause_paragraph")
    return out

def segments(text):
    """[(segment, lang)]: digits and punctuation stay with the surrounding language."""
    parts = re.split(r"([\u0590-\u05ff]+|[A-Za-z]+)", text)
    out, lang, buf = [], None, ""
    for p in parts:
        new = "he" if re.match(r"[\u0590-\u05ff]", p) else "en" if re.match(r"[A-Za-z]", p) else None
        if new and lang and new != lang:
            out.append((buf.strip(), lang))
            buf = ""
        lang = new or lang
        buf += p
    if buf.strip():
        out.append((buf.strip(), lang or "en"))
    return out

def phonemes(text):
    from phonikud import phonemize
    return phonemize(phonikud().add_diacritics(text))

def synthesize(chunk):
    text, pause = chunk
    audio = []
    for seg, lang in segments(text):
        if not any(c.isalnum() for c in seg):
            continue
        pitch = cfg["pitch"]
        # Stretch by the pitch factor, then resample: pitch changes, duration doesn't.
        scale = pitch / (cfg[f"{lang}_speed"] * cfg["rate"])
        if lang == "he":
            x, sr = voice(lang).create(phonemes(seg), is_phonemes=True, length_scale=scale)
        else:
            x, sr = voice(lang).create(seg, length_scale=scale)
        x = np.asarray(x, np.float32).ravel()
        loud = np.flatnonzero(np.abs(x) > 0.01)        # trim the voice's own silence
        if not loud.size:
            continue
        x = x[max(0, loud[0] - sr // 50): loud[-1] + sr // 12]
        n = int(len(x) * RATE / (sr * pitch))
        audio.append(np.interp(np.linspace(0, len(x) - 1, n), np.arange(len(x)), x).astype(np.float32))
    audio.append(np.zeros(int(cfg[pause] * RATE), np.float32))
    return np.concatenate(audio)
