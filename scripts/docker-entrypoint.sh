#!/usr/bin/env bash
set -e

export JAVA_HOME="${JAVA_HOME:-/opt/java/openjdk}"
export FLINK_HOME=/app/engine/flink-1.20.3
export CDC_HOME=/app/engine/flink-cdc-3.6.0-1.20

"$FLINK_HOME/bin/start-cluster.sh"

exec java -jar /app/dts.jar
