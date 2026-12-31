# Hebrew TTS - fully on-device (Android)

A standalone Android text-to-speech engine for Hebrew and English. It does the whole job of the
Docker server on the phone, so there is no server and no network use after the first model download.

```
text -> split into Hebrew / English segments
Hebrew : Phonikud ONNX (adds nikud) -> rule-based phonemizer (Kotlin port) -> Piper "Shaul" voice
English: eSpeak NG (native, via JNI)                                        -> Piper "Joe" voice
      -> resample to 22.05 kHz -> Android plays it (system TTS engine)
```

## Build

Push the folder to GitHub next to your other project. The workflow
`.github/workflows/build-standalone-apk.yml` builds `app-debug.apk` (artifact `hebrew-tts-local-apk`).

Locally you need JDK 17, Android SDK, **NDK 26.1.10909125** and **CMake 3.22.1** (the eSpeak NG
phonemizer is compiled from source), then `gradle assembleDebug`.

## First run

The app (Material 3, Jetpack Compose) has three tabs: **Speak**, **Voice** and **Setup**. It opens on
Setup until all models are downloaded; the Speak and Voice tabs show a banner, and the Setup tab a
red dot, while anything is missing.

1. **Setup** > **Download all** (about 420 MB, one time).
   Sources: Hugging Face - `thewh1teagle/phonikud-onnx`, `thewh1teagle/phonikud-tts-checkpoints`,
   `rhasspy/piper-voices` (Joe) and `dicta-il/dictabert-large-char-menaked` (tokenizer only).
2. **Speak** > **Show phonemes** to check the pipeline, then **Speak**.
3. **Setup** > **Open Android TTS settings** > preferred engine > **Hebrew TTS (on device)**.

### Pauses

**Voice** > **Pauses** sets the silence after a sentence (. ! ?), after a comma (, ; :) and between
paragraphs, for both languages. The voices add their own silence at the start and end of every piece
of audio, so the app cuts speech at punctuation, trims that silence away and inserts exactly the
pause you choose. **Voice** > **Speed check** shows whether the phone makes speech faster than it
plays; if not (more than 1x real time), gaps between sentences are caused by slow synthesis, not by pauses.

### Changing a voice

**Setup** > **Change** next to the English or Hebrew voice opens a sheet with three ways to pick one:

* **Browse** - English: a live, searchable list from `rhasspy/piper-voices`. Hebrew: the `.onnx`
  voices found in a Hugging Face repository (default `thewh1teagle/phonikud-tts-checkpoints`).
* **URL** - a link to a Piper `.onnx` (the config defaults to the same link + `.json`).
* **File** - pick the `.onnx` and its `.onnx.json` from the phone; they are copied into the app.

Picking a voice that is not on the phone downloads it right away; previous voices stay on disk.
A Hebrew voice must be trained on Phonikud phonemes, otherwise it will sound garbled.

## What was verified, and what was not

Verified on a desktop JVM (`tools/jvmtest/run_tests.sh`): the Kotlin Hebrew phonemizer
(normalization, number/date/time expansion, dictionary, letter rules, stress) produces output
identical to the Python `phonikud` package on 2,515 generated inputs. The English eSpeak path
matches the server's `phonemizer` output on the sentences tried (see notes below).

**Not verified (no Android SDK / models available where this was written):** the APK build itself,
ONNX Runtime inference on a device, the Phonikud tokenizer port (`nlp/CharTokenizer.kt`), and speed /
memory on real phones. If the Hebrew nikud looks wrong in "Show nikud + phonemes", compare with the
server's output for the same sentence - the tokenizer is the first suspect.

## Notes

* **Memory:** the Phonikud model is large. It is loaded on first Hebrew request and released after
  2 minutes idle. Expect a few seconds of delay on the first Hebrew sentence.
* **English stress marks:** the server's `phonemizer` call removes stress; this app does the same by
  default (checkbox in settings to keep it).
* `Expander` mirrors upstream behaviour, including quirks (e.g. "1,000" with a comma is left unspoken).
* `core/PhonikudData.kt` is generated: `python tools/gen_phonikud_data.py`.

## LFM3 (experimental engine)

**Voice** > **Engine** switches Hebrew and/or English from Piper to LFM3-Audio-2B, then **Setup** downloads
about 1.35 GB. It runs on the CPU through llama.cpp (fetched by CMake at build time, so the build needs
internet). It needs an arm64 phone with dot-product instructions (or x86_64) and well over 2 GB of free RAM.
The comma pause does not apply to LFM3, which makes its own pauses inside a sentence.

## Licences - please read before sharing the APK

* LFM3-Audio is under the LFM Open License v1.0; read it before sharing (it limits commercial use).
* eSpeak NG is **GPL-3.0** and is compiled into this app, so a distributed APK must be offered under
  GPL-3.0 with source (`app/src/main/cpp/espeak-ng/COPYING`). Private use is fine.
* The phonikud-tts voices are published for **non-commercial** use; check their model cards.
* Code ported from `phonikud` / `num2words` (LGPL-2.1) keeps their licences.
