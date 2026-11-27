#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
FLINK_HOME="${FLINK_HOME:-$DTS_HOME/engine/flink-1.20.3}"

if [[ -x "$FLINK_HOME/bin/stop-cluster.sh" ]]; then
  "$FLINK_HOME/bin/stop-cluster.sh"
fi
