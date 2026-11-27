#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

if [[ -f "$DTS_HOME/data/backend.pid" ]]; then
  PID="$(cat "$DTS_HOME/data/backend.pid")"
  if kill -0 "$PID" 2>/dev/null; then
    kill "$PID"
    echo "stopped backend pid $PID"
  fi
  rm -f "$DTS_HOME/data/backend.pid"
fi

"$DTS_HOME/scripts/stop-flink.sh" || true
