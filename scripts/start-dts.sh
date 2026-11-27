#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
mkdir -p "$DTS_HOME/data" "$DTS_HOME/logs"

if [[ ! -f "$DTS_HOME/backend/target/dts.jar" ]]; then
  echo "backend jar not found, run: cd backend && mvn -DskipTests package" >&2
  exit 1
fi

if ! curl -sf http://127.0.0.1:8081/overview >/dev/null 2>&1; then
  "$DTS_HOME/scripts/start-flink.sh"
  sleep 5
fi

export DTS_RUNNER_MODE="${DTS_RUNNER_MODE:-flink-cdc}"
export DTS_RUNNER_COMMAND="$DTS_HOME/scripts/run-pipeline.sh"
cd "$DTS_HOME"
nohup java -jar backend/target/dts.jar > logs/backend.out 2>&1 &
echo $! > data/backend.pid
echo "DTS backend started: http://127.0.0.1:18080 (pid $(cat data/backend.pid))"
