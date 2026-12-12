#!/usr/bin/env bash
# Rebuild with the latest upstream code and restart.
set -euo pipefail
cd "$(dirname "$0")"
CACHEBUST="$(date +%s)" docker compose build --pull --build-arg CACHEBUST="$(date +%s)"
docker compose up -d
docker compose logs --tail 20 hebrew-tts
