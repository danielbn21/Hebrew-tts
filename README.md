# Hebrew TTS

A self-hosted **Hebrew + English text-to-speech** system that runs entirely on your own hardware. Mixed Hebrew/English text is read naturally: the server detects the language of each segment, adds Hebrew diacritics (nikud), and speaks every part with the right voice at the right speed.

It is made of three parts that work together:

| Part | What it is | Docs |
|---|---|---|
| 🐳 **Server** | A Docker container running a [Wyoming](https://github.com/rhasspy/wyoming) TTS server on port `10200` | [Hebrew-tts-docker/](Hebrew-tts-docker/README.md) |
| 📱 **Android client** | A real Android system TTS engine (works with Select to Speak, TalkBack, Chrome "read aloud") that talks to the server through Home Assistant | [android-client/](android-client/README.md) |
| 📱 **Android Standalone** | A Natave Android system TTS engine (works with Select to Speak, TalkBack, Chrome "read aloud") | [android-standalone/](android-standalone/README.md) |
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

| Project | Used for | Link |
|---|---|---|
| **phonikud-tts** | The Hebrew TTS engine and voice checkpoints that this server is built on | [github.com/thewh1teagle/phonikud-tts](https://github.com/thewh1teagle/phonikud-tts) |
| **Phonikud** | Hebrew diacritization (nikud) and phonemization | [github.com/thewh1teagle/phonikud](https://github.com/thewh1teagle/phonikud) |
| **phonikud-onnx** (model) | The ONNX diacritization model | [huggingface.co/thewh1teagle/phonikud-onnx](https://huggingface.co/thewh1teagle/phonikud-onnx) |
| **Hebrew voice checkpoints** | The Hebrew voices (e.g. "shaul") | [huggingface.co/thewh1teagle/phonikud-tts-checkpoints](https://huggingface.co/thewh1teagle/phonikud-tts-checkpoints) |
| **piper-onnx** | Lightweight Piper inference used for both languages | [github.com/thewh1teagle/piper-onnx](https://github.com/thewh1teagle/piper-onnx) |
| **Piper** | The neural TTS architecture and format behind the voices | [github.com/rhasspy/piper](https://github.com/rhasspy/piper) |
| **Piper voices** | English voices | [huggingface.co/rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices) · [samples](https://rhasspy.github.io/piper-samples/) |
| **Wyoming protocol** | The protocol between the server, clients and Home Assistant | [github.com/rhasspy/wyoming](https://github.com/rhasspy/wyoming) |
| **Home Assistant** | Bridges the Android client to the server | [home-assistant.io](https://www.home-assistant.io/) |
| **eSpeak NG** | English phonemization | [github.com/espeak-ng/espeak-ng](https://github.com/espeak-ng/espeak-ng) |
| **uv** | Python packaging and running inside the container | [github.com/astral-sh/uv](https://github.com/astral-sh/uv) |

Live demo of the Hebrew engine: [huggingface.co/spaces/thewh1teagle/phonikud-tts](https://huggingface.co/spaces/thewh1teagle/phonikud-tts)

## License

The code in this repository is MIT licensed.

The voice models and upstream projects have their **own licenses**. In particular, the phonikud-tts voice models are **non-commercial**. Check the [phonikud-tts license](https://github.com/thewh1teagle/phonikud-tts/blob/main/LICENSE) and each Piper voice's model card before using any of this commercially.
