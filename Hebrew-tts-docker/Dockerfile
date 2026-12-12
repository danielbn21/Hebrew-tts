# Hebrew/English Wyoming TTS server
# Upstream code is cloned at BUILD time, so a rebuild always pulls the latest.
FROM python:3.12-slim-bookworm

# System libs: git for cloning, libsndfile/portaudio for soundfile/sounddevice
# (imported by phonikud-tts), espeak-ng for English phonemization (piper).
RUN apt-get update && apt-get install -y --no-install-recommends \
        git ca-certificates curl espeak-ng libsndfile1 libportaudio2 \
    && rm -rf /var/lib/apt/lists/*

COPY --from=ghcr.io/astral-sh/uv:latest /uv /uvx /usr/local/bin/

# Pass a new value (e.g. a timestamp) to force re-cloning past Docker's layer cache.
ARG CACHEBUST=0
# Branch/tag/commit of the upstream repo. "main" = always latest.
ARG PHONIKUD_TTS_REF=main
ARG PHONIKUD_TTS_REPO=https://github.com/thewh1teagle/phonikud-tts

# Paths match the hard-coded ones in hebrew_wyoming_tts.py, so the script is unmodified.
WORKDIR /root/phonikud-tts
RUN echo "cachebust=${CACHEBUST}" \
    && git clone ${PHONIKUD_TTS_REPO} /tmp/src \
    && git -C /tmp/src checkout ${PHONIKUD_TTS_REF} \
    && cp -a /tmp/src/. /root/phonikud-tts/ \
    && git -C /tmp/src rev-parse HEAD > /root/phonikud-tts/.upstream-commit \
    && rm -rf /tmp/src

# Upstream workaround: as of commit 3f32531 they removed the style-onnx dependency
# but left `from style_onnx import StyleTTS2` in __init__.py, which crashes on import.
# This strips that line only if it's present, so it's harmless once upstream fixes it.
RUN sed -i '/style_onnx/d' src/phonikud_tts/__init__.py

# Resolve dependencies. Re-resolving (not --frozen) lets the unpinned deps
# (phonikud, phonikud-onnx, piper-onnx) float to their newest releases.
# Set UV_FROZEN=1 at build time if you ever want the upstream lockfile instead.
RUN uv sync --upgrade \
    && uv add wyoming numpy

COPY hebrew_wyoming_tts.py /root/phonikud-tts/hebrew_wyoming_tts.py
COPY entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh

# Record what got built, visible via `docker inspect`
RUN echo "upstream phonikud-tts commit: $(cat .upstream-commit)"
LABEL org.opencontainers.image.title="hebrew-tts-server"

# Models + voices live in a volume so they survive rebuilds
VOLUME ["/data"]
EXPOSE 10200
ENTRYPOINT ["/entrypoint.sh"]
