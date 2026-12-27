"""On-device Hebrew/English synthesis and model management."""
import asyncio, functools, io, wave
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
KOKORO_URL = "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.1"
KOKORO_MODEL = MODELS / "kokoro" / "kokoro-v1.0.onnx"
KOKORO_VOICES = MODELS / "kokoro" / "voices-v1.0.bin"
DEFAULTS = dict(he_voice="shaul", en_voice="en_US-joe-medium", en_engine="piper", kokoro_voice="af_heart", windows_voice="", he_speed=1.0, en_speed=1.0,
                rate=1.0, pitch=1.0, pause_sentence=0.25, pause_comma=0.10,
                pause_paragraph=0.50, hotkey="ctrl+alt+h", ocr_hotkey="ctrl+alt+o")
CONFIG = BASE / "config.json"
try:
    cfg = {**DEFAULTS, **json.loads(CONFIG.read_text("utf-8"))}
except (OSError, ValueError):
    cfg = dict(DEFAULTS)
_loaded = {}

version = 0

def save():
    global version
    version += 1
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
    if cfg["en_engine"] == "kokoro":
        download_kokoro(status)
    status("Preparing Hebrew tokenizer...")
    phonikud()
    status("All default models are ready.")

def kokoro_ready():
    return KOKORO_MODEL.exists() and KOKORO_VOICES.exists()

def download_kokoro(status=print):
    for path, note in ((KOKORO_VOICES, "voices, about 28 MB"), (KOKORO_MODEL, "model, about 326 MB")):
        if not path.exists():
            status(f"Downloading Kokoro {note}...")
            download(f"{KOKORO_URL}/{path.name}", path)

def kokoro_voices():
    """English voices only: a = American, b = British; f/m = female/male."""
    if not KOKORO_VOICES.exists():
        return []
    with np.load(KOKORO_VOICES) as data:
        return sorted(v for v in data.files if re.match(r"[ab][fm]_", v))

def kokoro():
    if "kokoro" not in _loaded:
        from kokoro_onnx import Kokoro
        _loaded["kokoro"] = Kokoro(str(KOKORO_MODEL), str(KOKORO_VOICES))
    return _loaded["kokoro"]

def speak_kokoro(text, length_scale):
    name = cfg["kokoro_voice"]
    speed = min(2.0, max(0.5, 1 / length_scale))      # Kokoro rejects anything outside this
    return kokoro().create(text, voice=name, speed=speed, lang="en-gb" if name.startswith("b") else "en-us")

def windows_voices():
    """English voices built into Windows, as {label: voice}. Narrator's "Natural" voices are not offered to apps."""
    try:
        from winrt.windows.media.speechsynthesis import SpeechSynthesizer
        return {f"{v.display_name} ({v.language})": v for v in SpeechSynthesizer.all_voices
                if v.language.lower().startswith("en")}
    except Exception as e:
        print("Windows voices unavailable:", e)
        return {}

async def _windows_wav(text, voice, rate):
    from winrt.windows.media.speechsynthesis import SpeechSynthesizer
    from winrt.windows.storage.streams import DataReader
    synth = SpeechSynthesizer()
    synth.voice = voice
    synth.options.speaking_rate = rate
    stream = await synth.synthesize_text_to_stream_async(text)
    reader = DataReader(stream.get_input_stream_at(0))
    data = bytearray(stream.size)
    await reader.load_async(len(data))
    reader.read_bytes(data)
    return bytes(data)

def speak_windows(text, length_scale):
    voices = windows_voices()
    if not voices:
        raise RuntimeError("No English Windows voice found. Add one in Windows Settings > Time & language > Speech.")
    voice = voices.get(cfg["windows_voice"]) or next(iter(voices.values()))
    rate = min(6.0, max(0.5, 1 / length_scale))       # the range Windows accepts
    with wave.open(io.BytesIO(asyncio.run(_windows_wav(text, voice, rate)))) as w:
        x = np.frombuffer(w.readframes(w.getnframes()), np.int16).astype(np.float32) / 32768
        return x.reshape(-1, w.getnchannels()).mean(axis=1), w.getframerate()

def phonikud():
    if "nikud" not in _loaded:
        from phonikud_onnx import Phonikud
        _loaded["nikud"] = Phonikud(str(PHONIKUD))
    return _loaded["nikud"]

def voice(lang):
    name = cfg[f"{lang}_voice"]
    if (lang, name) not in _loaded:
        import piper_onnx
        # piper-onnx opens the voice's UTF-8 JSON with the Windows code page ("charmap" error)
        piper_onnx.open = functools.partial(open, encoding="utf-8")
        path = MODELS / lang / f"{name}.onnx"
        _loaded[lang, name] = piper_onnx.Piper(str(path), f"{path}.json")
    return _loaded[lang, name]

def join_thousands(text):
    """2,000 -> 2000 and 1,250,000 -> 1250000. Lists such as "1,2,3" or "100, 200" stay as they are."""
    return re.sub(r"(?<![\d.,])\d{1,3}(?:,\d{3})+(?!,?\d)", lambda m: m[0].replace(",", ""), text)

def chunks(text):
    """Cut at punctuation and line breaks into [(text, pause_setting)]."""
    out = []
    for para in re.split(r"\n\s*\n", text.strip()):
        para = join_thousands(" ".join(para.split()))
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
    text = join_thousands(text)
    # "ב-2026": the hyphen only joins a Hebrew prefix to a number, but it was read as "minus"
    text = re.sub(r"(?<=[\u0591-\u05f4])[-\u2010\u2011\u2013\u05be](?=\d)", "", text)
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
        elif cfg["en_engine"] == "kokoro":
            x, sr = speak_kokoro(seg, scale)
        elif cfg["en_engine"] == "windows":
            x, sr = speak_windows(seg, scale)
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
