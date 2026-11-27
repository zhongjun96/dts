#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
FLINK_HOME="${FLINK_HOME:-$DTS_HOME/engine/flink-1.20.3}"
CDC_HOME="${CDC_HOME:-$DTS_HOME/engine/flink-cdc-3.6.0-1.20}"

TASK_ID="${1:?task id required}"
YAML="${2:?pipeline yaml required}"

if [[ ! -f "$YAML" ]]; then
  echo "pipeline yaml not found: $YAML" >&2
  exit 1
fi
if [[ ! -x "$FLINK_HOME/bin/flink" ]]; then
  echo "FLINK_HOME not ready: $FLINK_HOME" >&2
  exit 1
fi
if [[ ! -x "$CDC_HOME/bin/flink-cdc.sh" ]]; then
  echo "Flink CDC home not ready: $CDC_HOME" >&2
  exit 1
fi

echo "[$(date '+%F %T')] starting task $TASK_ID"
echo "[$(date '+%F %T')] yaml: $YAML"
echo "[$(date '+%F %T')] flink: $FLINK_HOME"
echo "[$(date '+%F %T')] cdc: $CDC_HOME"

exec "$CDC_HOME/bin/flink-cdc.sh" --flink-home "$FLINK_HOME" "$YAML"
