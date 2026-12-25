# Hebrew TTS

A self-hosted **Hebrew + English text-to-speech** system that runs entirely on your own hardware. Mixed Hebrew/English text is read naturally: the server detects the language of each segment, adds Hebrew diacritics (nikud), and speaks every part with the right voice at the right speed.

It comes in several parts. The standalone apps work on their own; the clients use the server:

| Part | What it is | Docs |
|---|---|---|
| 🐳 **Server** | A Docker container running a [Wyoming](https://github.com/rhasspy/wyoming) TTS server on port `10200` | [Hebrew-tts-docker/](Hebrew-tts-docker/README.md) |
| 📱 **Android client** | A real Android system TTS engine (works with Select to Speak, TalkBack, Chrome "read aloud") that talks to the server through Home Assistant | [android-client/](android-client/README.md) |
| 📱 **Android Standalone** | A native Android system TTS engine (works with Select to Speak, TalkBack, Chrome "read aloud") | [android-standalone/](android-standalone/README.md) |
| 🖥️ **Windows Standalone** | A system-tray app that runs entirely on the PC, with no server: reads selected text and text in images (OCR) by hotkey | [windows-standalone/](windows-standalone/README.md) |
| 🖥️ **Windows client** | A system-tray app: select text, press a hotkey, hear it read aloud | [windows-client/](windows-client/README.md) |

## Features

- Hebrew and English in the same sentence, with the language detected automatically per segment
- **Separate speed settings for Hebrew and English**, plus a configurable English voice
- Fully local: no cloud services, no API keys
- Add more voices by dropping model files into a folder, with no code changes
- Works with [Home Assistant](https://www.home-assistant.io/) out of the box via the Wyoming integration
- Built on well-known open-source TTS components (see [Credits](#credits))

## How it fits together

```
 Android phone                         Windows PC
 ┌──────────────────┐                  ┌──────────────────┐
 │ Select to Speak, │                  │ hebrew_reader.py │
 │ TalkBack, Chrome │                  │ (tray app,       │
 │        ▼         │                  │  global hotkeys) │
 │ Android client   │                  └────────┬─────────┘
 │ (TTS engine app) │                           │
 └────────┬─────────┘                           │ Wyoming
          │ HTTPS/HTTP                          │ (TCP :10200)
          ▼                                     │
 ┌──────────────────┐   Wyoming (TCP :10200)    │
 │  Home Assistant  │──────────────┐            │
 └──────────────────┘              ▼            ▼
                         ┌────────────────────────────────┐
                         │  Docker: Wyoming TTS server    │
                         │  ├─ Phonikud  → Hebrew nikud   │
                         │  ├─ Piper     → Hebrew voice   │
                         │  └─ Piper     → English voice  │
                         └────────────────────────────────┘
```

The Android client goes through Home Assistant; the Windows client connects to the server directly. Home Assistant can also use the server for anything else, such as `tts.speak` in automations.

## Quick start

**Windows without a server:** follow [windows-standalone/README.md](windows-standalone/README.md). The steps below are for the server and its clients.

1. **Run the server** (any Linux machine with Docker):
   ```bash
   cd Hebrew-tts-docker
   docker compose up -d --build
   ```
   The first start downloads the models (a few hundred MB) into a Docker volume. See the [server README](Hebrew-tts-docker/README.md) for configuration, including per-language speed and the English voice.
2. **Pick a client:**
   - Android → [android-client/README.md](android-client/README.md)
   - Windows → [windows-client/README.md](windows-client/README.md)
   - Home Assistant only → add the **Wyoming Protocol** integration and point it at `<server-ip>:10200`

## Repository layout

```
Hebrew-tts-docker/   Dockerfile, docker-compose.yml, entrypoint, Wyoming server script
android-client/      Android TTS engine app (built by GitHub Actions)
windows-client/      Windows tray app
.github/workflows/   CI that builds the Android APK
```

## Credits

This project is glue around the work of others. All the hard parts are theirs.

### Voices and models

| Source | Used for | Licence |
|---|---|---|
| [Noa voice, by thewh1teagle](https://huggingface.co/thewh1teagle/piper-he-noa) | Second Hebrew voice (`he_IL-noa-medium`), Windows standalone | CC BY 4.0 |
| [Shaul voice (phonikud-tts-checkpoints), by thewh1teagle](https://huggingface.co/thewh1teagle/phonikud-tts-checkpoints) | Default Hebrew voice | Non-commercial, see below |
| [Joe voice (piper-voices)](https://huggingface.co/rhasspy/piper-voices) | Default English voice | Dataset CC0; fine-tuned from the Lessac voice |
| [Other Piper voices](https://rhasspy.github.io/piper-samples/) | Optional English voices | Varies: check each model card |
| [phonikud-onnx](https://huggingface.co/thewh1teagle/phonikud-onnx) | Hebrew diacritization model | See model page |
| [DictaBERT, by Dicta](https://huggingface.co/dicta-il/dictabert-large-char-menaked) | Tokenizer; diacritization work that Phonikud builds on | See model page |
| [ReNikud](https://github.com/renikud/renikud) | Hebrew phonemes for the Noa voice | CC BY 4.0 |
| [Tesseract tessdata_best](https://github.com/tesseract-ocr/tessdata_best) | Hebrew and English OCR data | Apache-2.0 |

The Noa model card also credits these for its training:

- [Chatterbox](https://github.com/resemble-ai/chatterbox) by Resemble AI generated her Hebrew training speech from Knesset sentences, which were filtered with Whisper.
- [LJSpeech](https://keithito.com/LJ-Speech-Dataset/) (public domain) provides the model's English speaker, and training started from the Piper `en_US-ljspeech-medium` voice.
- [piper-tts-finetune](https://github.com/thewh1teagle/piper-tts-finetune) is the training code.

### Speech engines and language processing

| Source | Used for | Licence |
|---|---|---|
| [phonikud-tts](https://github.com/thewh1teagle/phonikud-tts) | Hebrew TTS engine the server is built on | See project |
| [Phonikud](https://github.com/thewh1teagle/phonikud) | Hebrew phonemization; ported to Kotlin for Android | CC BY 4.0 |
| [num2words](https://github.com/savoirfairelinux/num2words) | Number expansion ported to Android | LGPL-2.1 |
| [Piper](https://github.com/rhasspy/piper) | Voice architecture and format | See project |
| [Piper (current repository)](https://github.com/OHF-Voice/piper1-gpl) | Continuation of Piper | GPL-3.0 |
| [piper-onnx](https://github.com/thewh1teagle/piper-onnx) | Voice inference | MIT |
| [eSpeak NG](https://github.com/espeak-ng/espeak-ng) | English phonemization | GPL-3.0 |
| [espeakng-loader](https://github.com/thewh1teagle/espeakng-loader) | Bundled eSpeak NG on Windows | MIT |
| [phonemizer-fork](https://pypi.org/project/phonemizer-fork/) | Python interface to eSpeak NG | GPL |
| [ONNX Runtime](https://onnxruntime.ai) | Runs the models | MIT |
| [Tesseract OCR](https://github.com/tesseract-ocr/tesseract) | Reads text in images | Apache-2.0 |
| [UB Mannheim Tesseract build](https://github.com/UB-Mannheim/tesseract) | Windows installer for Tesseract | See project |

### Libraries, platforms and tools

| Source | Used for | Licence |
|---|---|---|
| [Wyoming](https://github.com/rhasspy/wyoming) | Protocol between server, clients and Home Assistant | MIT |
| [Home Assistant](https://www.home-assistant.io/) | Bridges the Android client to the server | See project |
| [Hugging Face Hub and tokenizers](https://github.com/huggingface/huggingface_hub) | Model hosting, downloads and tokenizing | Hub library: Apache-2.0 |
| [NumPy](https://numpy.org) | Audio processing | See project |
| [python-sounddevice](https://github.com/spatialaudio/python-sounddevice) | Audio playback | See project |
| [python-soundfile](https://github.com/bastibe/python-soundfile) | Audio files (Windows client) | BSD-3-Clause |
| [keyboard](https://github.com/boppreh/keyboard) | Global hotkeys | MIT |
| [pyperclip](https://github.com/asweigart/pyperclip) | Clipboard access | BSD |
| [pystray](https://github.com/moses-palmer/pystray) | Tray icon | LGPL-3.0 |
| [Pillow](https://python-pillow.org) | Images and screen capture | See project |
| [pytesseract](https://github.com/madmaze/pytesseract) | Python interface to Tesseract | Apache-2.0 |
| [PyInstaller](https://pyinstaller.org) | Builds the Windows executables | GPL-2.0+ with a distribution exception |
| [Jetpack Compose and AndroidX](https://developer.android.com/jetpack) | Android user interface | See project |
| [uv](https://github.com/astral-sh/uv) | Python packaging in the container | See project |

Live demo of the Hebrew engine: [huggingface.co/spaces/thewh1teagle/phonikud-tts](https://huggingface.co/spaces/thewh1teagle/phonikud-tts)

## License

The original code in this repository is MIT licensed. Bundled and ported third-party code keeps its own licence, including eSpeak NG (GPL-3.0) in the Android standalone app. Builds that include GPL components must be distributed under terms compatible with the GPL.

Models and voices have their **own licences**. The [phonikud-tts licence](https://github.com/thewh1teagle/phonikud-tts/blob/main/LICENSE) is CC BY-NC 4.0 with an added restriction to academic research and educational use. Contact its creators for any other use.
