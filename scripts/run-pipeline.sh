#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
FLINK_HOME="${FLINK_HOME:-$DTS_HOME/engine/flink-1.20.3}"
CDC_HOME="${CDC_HOME:-$DTS_HOME/engine/flink-cdc-3.7.0-1.20}"

TASK_ID="${1:?task id required}"
SCRIPT_FILE="${2:?script file required}"
MODE="${3:-pipeline}"

if [[ ! -f "$SCRIPT_FILE" ]]; then
  echo "script not found: $SCRIPT_FILE" >&2
  exit 1
fi
if [[ ! -x "$FLINK_HOME/bin/flink" ]]; then
  echo "FLINK_HOME not ready: $FLINK_HOME" >&2
  exit 1
fi

echo "[$(date '+%F %T')] starting task $TASK_ID (mode=$MODE)"
echo "[$(date '+%F %T')] file: $SCRIPT_FILE"
echo "[$(date '+%F %T')] flink: $FLINK_HOME"

if [[ "$MODE" == "sql" ]]; then
  # MySQL 目标没有 pipeline sink，用 Flink SQL（mysql-cdc source + jdbc sink）提交。
  if [[ ! -x "$FLINK_HOME/bin/sql-client.sh" ]]; then
    echo "sql-client not found in $FLINK_HOME" >&2
    exit 1
  fi
  SQL_LIB="${DTS_SQL_LIB_DIR:-$DTS_HOME/engine/sql-lib}"
  JARS=()
  if [[ -d "$SQL_LIB" ]]; then
    for jar in "$SQL_LIB"/*.jar; do
      [[ -f "$jar" ]] && JARS+=("-j" "$jar")
    done
  fi
  if [[ ${#JARS[@]} -eq 0 ]]; then
    echo "no connectors found in $SQL_LIB (mysql-cdc / flink-connector-jdbc / mysql driver)" >&2
    exit 1
  fi
  echo "[$(date '+%F %T')] sql lib: $SQL_LIB"
  REST_URL="${DTS_FLINK_REST_URL:-http://127.0.0.1:8081}"
  REST_HOST="${REST_URL#*://}"; REST_HOST="${REST_HOST%%:*}"
  REST_PORT="${REST_URL##*:}"
  exec "$FLINK_HOME/bin/sql-client.sh" \
    -Dexecution.target=remote \
    -Drest.address="$REST_HOST" \
    -Drest.port="$REST_PORT" \
    "${JARS[@]}" -f "$SCRIPT_FILE"
fi

if [[ ! -x "$CDC_HOME/bin/flink-cdc.sh" ]]; then
  echo "Flink CDC home not ready: $CDC_HOME" >&2
  exit 1
fi

exec "$CDC_HOME/bin/flink-cdc.sh" --flink-home "$FLINK_HOME" "$SCRIPT_FILE"
