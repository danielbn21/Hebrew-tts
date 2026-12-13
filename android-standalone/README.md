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

1. Open **Hebrew TTS (on device)** and press **Download missing models** (about 400 MB, one time).
   Sources: Hugging Face - `thewh1teagle/phonikud-onnx`, `thewh1teagle/phonikud-tts-checkpoints`,
   `rhasspy/piper-voices` (Joe) and `dicta-il/dictabert-large-char-menaked` (tokenizer only).
2. Press **Show nikud + phonemes** to check the pipeline, then **Speak with this engine**.
3. Android Settings > Text-to-speech > preferred engine > **Hebrew TTS (on device)**.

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

## Licences - please read before sharing the APK

* eSpeak NG is **GPL-3.0** and is compiled into this app, so a distributed APK must be offered under
  GPL-3.0 with source (`app/src/main/cpp/espeak-ng/COPYING`). Private use is fine.
* The phonikud-tts voices are published for **non-commercial** use; check their model cards.
* Code ported from `phonikud` / `num2words` (LGPL-2.1) keeps their licences.
