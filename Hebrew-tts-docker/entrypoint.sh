#!/usr/bin/env bash
# Downloads models/voices into /data on first run (skips what already exists),
# links them to where hebrew_wyoming_tts.py expects them, then starts the server.
set -euo pipefail

APP=/root/phonikud-tts
DATA=/data
HF=https://huggingface.co

PHONIKUD_URL="${PHONIKUD_MODEL_URL:-$HF/thewh1teagle/phonikud-onnx/resolve/main/phonikud-1.0.int8.onnx}"
HE_ONNX_URL="${HE_VOICE_URL:-$HF/thewh1teagle/phonikud-tts-checkpoints/resolve/main/shaul.onnx}"
HE_CONF_URL="${HE_VOICE_CONFIG_URL:-$HF/thewh1teagle/phonikud-tts-checkpoints/resolve/main/model.config.json}"
EN_ONNX_URL="${EN_VOICE_URL:-$HF/rhasspy/piper-voices/resolve/main/en/en_US/joe/medium/en_US-joe-medium.onnx}"
EN_CONF_URL="${EN_VOICE_CONFIG_URL:-$HF/rhasspy/piper-voices/resolve/main/en/en_US/joe/medium/en_US-joe-medium.onnx.json}"

mkdir -p "$DATA/voices/he" "$DATA/voices/en"

fetch() {  # fetch <url> <dest>  (only if missing, or FORCE_MODEL_REFRESH=1)
  if [[ ! -s "$2" || "${FORCE_MODEL_REFRESH:-0}" == "1" ]]; then
    echo "Downloading $(basename "$2")..."
    curl -fL --retry 3 -o "$2.part" "$1" && mv "$2.part" "$2"
  fi
}

fetch "$PHONIKUD_URL" "$DATA/phonikud-1.0.int8.onnx"
fetch "$HE_ONNX_URL"  "$DATA/voices/he/shaul.onnx"
fetch "$HE_CONF_URL"  "$DATA/voices/he/shaul.onnx.json"
fetch "$EN_ONNX_URL"  "$DATA/voices/en/joe.onnx"
fetch "$EN_CONF_URL"  "$DATA/voices/en/joe.onnx.json"

ln -sfn "$DATA/phonikud-1.0.int8.onnx" "$APP/phonikud-1.0.int8.onnx"
rm -rf "$APP/voices" && ln -sfn "$DATA/voices" "$APP/voices"

echo "Upstream phonikud-tts commit: $(cat "$APP/.upstream-commit")"
cd "$APP"
exec uv run python hebrew_wyoming_tts.py
