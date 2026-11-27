#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
FLINK_HOME="${FLINK_HOME:-$DTS_HOME/engine/flink-1.20.3}"

if [[ ! -x "$FLINK_HOME/bin/start-cluster.sh" ]]; then
  echo "FLINK_HOME not ready: $FLINK_HOME" >&2
  exit 1
fi

"$FLINK_HOME/bin/start-cluster.sh"
echo "Flink Web UI: http://127.0.0.1:8081"
