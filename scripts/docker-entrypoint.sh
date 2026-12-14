#!/usr/bin/env bash
set -e

export JAVA_HOME="${JAVA_HOME:-/opt/java/openjdk}"
export FLINK_HOME=/app/engine/flink-1.20.3
export CDC_HOME=/app/engine/flink-cdc-3.7.0-1.20

# 容器使用端口映射时，Flink REST/Web 需监听 0.0.0.0，否则宿主机无法访问 8081
sed -i 's/^  bind-address: localhost$/  bind-address: 0.0.0.0/' "$FLINK_HOME/conf/config.yaml"

# 表很多时 SchemaCoordinator 的 RPC 会排队，默认 10s 容易超时，放宽到 300s
if ! grep -q '^pekko:' "$FLINK_HOME/conf/config.yaml"; then
  cat >> "$FLINK_HOME/conf/config.yaml" <<'YAML'
pekko:
  ask:
    timeout: 300 s
YAML
fi

"$FLINK_HOME/bin/start-cluster.sh"

exec java -jar /app/dts.jar
