# Hebrew TTS Server (Docker)

A [Wyoming](https://github.com/rhasspy/wyoming) text-to-speech server for **Hebrew and English**, packaged as a Docker container. It is the backend for the [Android client](../android-client/README.md), the [Windows client](../windows-client/README.md) and Home Assistant.

For each request it:

1. splits mixed text into Hebrew and English segments,
2. adds diacritics to the Hebrew parts (Phonikud) and phonemizes them,
3. synthesizes each segment with the matching Piper voice at that language's speed,
4. joins the audio and streams it back.

## Quick start

Requirements: a Linux machine with Docker and Docker Compose, and internet access on the first start.

```bash
cd Hebrew-tts-docker
docker compose up -d --build
docker compose logs -f hebrew-tts
```

On the first start the container downloads the models into the `hebrew-tts-data` volume. This takes a few minutes. Later starts skip anything already downloaded. When you see `Listening on port 10200`, the server is ready.

| Item | Value |
|---|---|
| Port | `10200` (Wyoming, plain TCP) |
| Data volume | `/data` (models and voices; survives rebuilds) |
| Default voices | Hebrew `shaul`, English `joe` (US) |

## Configuration

All settings are environment variables in the `environment:` block of `docker-compose.yml`.

### Speed (per language)

| Variable | Default | Meaning |
|---|---|---|
| `HE_LENGTH_SCALE` | `1.0` | Hebrew speed. **Lower = faster.** |
| `EN_LENGTH_SCALE` | `1.0` | English speed. **Lower = faster.** |

This is Piper's `length_scale`: `0.8` is roughly 25% faster, `1.25` roughly 20% slower.

```yaml
environment:
  HE_LENGTH_SCALE: "0.9"
  EN_LENGTH_SCALE: "0.8"
```

### English voice

Set `EN_VOICE_URL` to the `.onnx` link of any Piper voice. The matching `.onnx.json` is fetched automatically and the voice is selected for you.

```yaml
environment:
  EN_VOICE_URL: "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/lessac/medium/en_US-lessac-medium.onnx"
```

- Listen to voices at [rhasspy.github.io/piper-samples](https://rhasspy.github.io/piper-samples/) and get the download links from [huggingface.co/rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices/tree/main/en/en_US).
- Prefer **`en_US`, single-speaker** voices. English is phonemized with US English rules, so other accents sound off, and multi-speaker voices always use speaker 0.
- Old voices stay in the volume and are still loaded. To remove one: `docker compose exec hebrew-tts rm /data/voices/en/joe.onnx*`

### All variables

| Variable | Default | Purpose |
|---|---|---|
| `HE_LENGTH_SCALE` / `EN_LENGTH_SCALE` | `1.0` | Speed per language (lower = faster) |
| `EN_VOICE_URL` | Piper `en_US-joe-medium` | English voice model URL |
| `EN_VOICE_CONFIG_URL` | `EN_VOICE_URL` + `.json` | English voice config URL |
| `EN_VOICE` / `HE_VOICE` | set automatically / `he/shaul` | Which loaded voice to use by default (key such as `en/joe`) |
| `OUTPUT_RATE` | `22050` | Sample rate (Hz) of the audio sent to clients. Segments from voices with other rates are resampled to this |
| `HE_VOICE_URL`, `HE_VOICE_CONFIG_URL` | Shaul checkpoint | Hebrew voice files (always stored locally as `shaul.onnx`) |
| `PHONIKUD_MODEL_URL` | `phonikud-1.0.int8.onnx` | Diacritization model |
| `FORCE_MODEL_REFRESH` | `0` | Set to `1` to re-download all models on next start |

Build arguments (`docker-compose.yml` → `build.args`): `PHONIKUD_TTS_REF` pins the upstream phonikud-tts branch, tag or commit (default `main`).

### Applying changes

The server script and entrypoint are baked into the image, so after editing any file in this folder, **rebuild**:

```bash
docker compose up -d --build
```

Changing only the `environment:` values still needs `docker compose up -d` (it recreates the container), but if you changed the scripts as well, add `--build`.

## Adding more voices manually

Drop a voice's `.onnx` and `.onnx.json` into `/data/voices/he/` or `/data/voices/en/` inside the volume and restart. Every voice found is loaded and advertised to clients as `<lang>/<name>`. Clients that send a voice name (for example the Windows client) can pick between them.

## How settings are chosen

For each request, the server uses what the **client sends** if anything, otherwise the **environment defaults**.

| Client | Sends voice/speed? | Result |
|---|---|---|
| Android (via Home Assistant) | No, Home Assistant only forwards text and a voice name | Server defaults from the environment |
| Windows client | Yes, its own Settings window | Client settings override the server defaults |

## Updating

```bash
./update.sh
```

Rebuilds with the newest upstream phonikud-tts and dependencies and restarts the container. Models in the volume are kept.

## Use it from Home Assistant

1. **Settings → Devices & Services → Add Integration → Wyoming Protocol**
2. Enter the server's IP and port `10200`.
3. A TTS entity appears (for example `tts.phonikud_tts`).

```yaml
action: tts.speak
target:
  entity_id: tts.phonikud_tts
data:
  message: "שלום! Hello!"
  media_player_entity_id: media_player.your_speaker
```

## Troubleshooting

**A setting seems to have no effect**

1. Make sure you rebuilt (`docker compose up -d --build`).
2. Check the effective values. The server logs them at startup and on every request:
   ```bash
   docker compose logs hebrew-tts | grep -E "Server defaults|he_speed"
   ```
3. **Home Assistant caches audio** per message. Run the `tts.clear_cache` action in Developer Tools → Actions, or test with new text.

**Hebrew or English plays at the wrong pitch or speed.** Update to the current script, which resamples voices to a common rate. Older versions assumed every voice was 22050 Hz.

**Nothing downloads.** The container needs access to `huggingface.co` on first start. Check `docker compose logs hebrew-tts` for the failing URL.

## Files

| File | Purpose |
|---|---|
| `Dockerfile` | Builds the image; clones upstream phonikud-tts at build time |
| `docker-compose.yml` | Ports, volume and environment settings |
| `entrypoint.sh` | Downloads missing models into `/data`, then starts the server |
| `hebrew_wyoming_tts.py` | The Wyoming server (language splitting, voices, speeds) |
| `update.sh` | Rebuild with the latest upstream and restart |

## Credits

Built on [phonikud-tts](https://github.com/thewh1teagle/phonikud-tts), [Phonikud](https://github.com/thewh1teagle/phonikud), [piper-onnx](https://github.com/thewh1teagle/piper-onnx), [Piper](https://github.com/rhasspy/piper) and [Wyoming](https://github.com/rhasspy/wyoming). Full list in the [main README](../README.md#credits).

Hebrew voice models from phonikud-tts are **non-commercial**. See the [license](https://github.com/thewh1teagle/phonikud-tts/blob/main/LICENSE).
