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
pause you choose. **Voice** > **Speed check** shows, for the last request, how long speech took to
start, how much work each stage needed, and whether there was any audible silence between chunks.
If it reports silence, the phone makes speech slower than it plays (the "x real time" figure is
above 1) and no scheduling can hide that.

### How speech is produced (start-up time and gaps)

```
request -> chunks (first one small, then growing: ~70, 120, 200, 300 characters)
  stage 1 (thread)  text -> phonemes      Phonikud / eSpeak     \  run side by side,
  stage 2 (thread)  phonemes -> audio     Piper voice           /  on different chunks
  -> queue of finished audio, up to ~45 s ahead of playback
  -> service thread hands it to Android as Android asks for more
```

Android's playback queue blocks `audioAvailable()` while more than ~500 ms of audio is waiting to
play. Synthesizing on that same thread therefore starts the next chunk only when the current one is
nearly over, and every chunk boundary becomes a pause. The pipeline (`tts/SpeechPipeline.kt`) makes the
audio on its own threads so the next chunks are already waiting.

Also for a fast start: the models are loaded (in parallel, plus one tiny dummy request each) as soon as
a reading app binds the engine, not on the first sentence; the optimized Phonikud graph is cached in
the app's cache folder (about 300 MB, rebuilt automatically if the model or ONNX Runtime changes) so
later loads skip graph optimization; models stay loaded for 5 minutes after the last request.

`tools/jvmtest/run_pipeline_test.sh` tests the chunk planner and the pipeline, including a simulation
of Android's playback queue that compares the old behaviour with the pipeline.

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

* **Memory:** the Phonikud model is large. The models are loaded when a reading app first connects to
  the engine (or on the first request) and released after 5 minutes idle (`IDLE_RELEASE_MS` in
  `LocalTtsService`). The very first load after installing, or after a model/ORT update, is the slowest
  because the optimized copy is being created; later loads are faster.
* **English stress marks:** the server's `phonemizer` call removes stress; this app does the same by
  default (checkbox in settings to keep it).
* `Expander` mirrors upstream behaviour, including quirks (e.g. "1,000" with a comma is left unspoken).
* `core/PhonikudData.kt` is generated: `python tools/gen_phonikud_data.py`.

## Licences - please read before sharing the APK

* eSpeak NG is **GPL-3.0** and is compiled into this app, so a distributed APK must be offered under
  GPL-3.0 with source (`app/src/main/cpp/espeak-ng/COPYING`). Private use is fine.
* The phonikud-tts voices are published for **non-commercial** use; check their model cards.
* Code ported from `phonikud` / `num2words` (LGPL-2.1) keeps their licences.
