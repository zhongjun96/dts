#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DTS_HOME"

"$DTS_HOME/scripts/build.sh"
docker compose up -d --build

echo "Web:   http://127.0.0.1:18080"
echo "Flink: http://127.0.0.1:8081"
