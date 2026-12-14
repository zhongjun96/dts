#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENGINE="$DTS_HOME/engine"
mkdir -p "$ENGINE"
cd "$ENGINE"

FLINK_VERSION="1.20.3"
CDC_VERSION="3.7.0-1.20"
# SQL 模式的连接器（MySQL 目标）；CDC SQL connector 目前最新是 3.6.0-1.20
CDC_SQL_VERSION="3.6.0-1.20"
JDBC_VERSION="3.3.0-1.20"
MAVEN="https://repo.maven.apache.org/maven2/org/apache/flink"
ALIYUN="https://mirrors.aliyun.com/apache/flink"

if [[ ! -d "flink-$FLINK_VERSION" ]]; then
  echo "downloading Flink $FLINK_VERSION ..."
  curl -L --retry 3 -o "flink-$FLINK_VERSION-bin-scala_2.12.tgz" \
    "$ALIYUN/flink-$FLINK_VERSION/flink-$FLINK_VERSION-bin-scala_2.12.tgz"
  tar -xzf "flink-$FLINK_VERSION-bin-scala_2.12.tgz"
fi

if [[ ! -d "flink-cdc-$CDC_VERSION" ]]; then
  echo "downloading Flink CDC $CDC_VERSION ..."
  curl -L --retry 3 -o "flink-cdc-$CDC_VERSION-bin.tar.gz" \
    "$ALIYUN/flink-cdc-3.7.0/flink-cdc-$CDC_VERSION-bin.tar.gz"
  tar -xzf "flink-cdc-$CDC_VERSION-bin.tar.gz"
fi

mkdir -p cdc-connectors
for artifact in \
  flink-cdc-pipeline-connector-mysql \
  flink-cdc-pipeline-connector-doris \
  flink-cdc-pipeline-connector-starrocks \
  flink-cdc-pipeline-connector-sqlserver; do
  jar="$artifact-$CDC_VERSION.jar"
  if [[ ! -s "cdc-connectors/$jar" ]]; then
    echo "downloading $artifact ..."
    curl -L --retry 3 -o "cdc-connectors/$jar" \
      "$MAVEN/$artifact/$CDC_VERSION/$jar"
  fi
done

echo "installing Flink CDC runtime ..."
cp "flink-cdc-$CDC_VERSION/lib/flink-cdc-dist-$CDC_VERSION.jar" "flink-$FLINK_VERSION/lib/"

echo "installing pipeline connectors into CDC CLI lib ..."
cp cdc-connectors/*.jar "flink-cdc-$CDC_VERSION/lib/"

if [[ ! -s "flink-$FLINK_VERSION/lib/mssql-jdbc-12.8.1.jre11.jar" ]]; then
  curl -L --retry 3 -o "flink-$FLINK_VERSION/lib/mssql-jdbc-12.8.1.jre11.jar" \
    "https://repo.maven.apache.org/maven2/com/microsoft/sqlserver/mssql-jdbc/12.8.1.jre11/mssql-jdbc-12.8.1.jre11.jar"
fi

if [[ ! -s "flink-$FLINK_VERSION/lib/mysql-connector-j-9.7.0.jar" ]]; then
  curl -L --retry 3 -o "flink-$FLINK_VERSION/lib/mysql-connector-j-9.7.0.jar" \
    "https://repo.maven.apache.org/maven2/com/mysql/mysql-connector-j/9.7.0/mysql-connector-j-9.7.0.jar"
fi

echo "installing SQL-mode connectors (MySQL target) ..."
SQL_LIB="$ENGINE/sql-lib"
mkdir -p "$SQL_LIB"
if [[ ! -s "$SQL_LIB/flink-sql-connector-mysql-cdc-$CDC_SQL_VERSION.jar" ]]; then
  curl -L --retry 3 -o "$SQL_LIB/flink-sql-connector-mysql-cdc-$CDC_SQL_VERSION.jar" \
    "$MAVEN/flink-sql-connector-mysql-cdc/$CDC_SQL_VERSION/flink-sql-connector-mysql-cdc-$CDC_SQL_VERSION.jar"
fi
if [[ ! -s "$SQL_LIB/flink-connector-jdbc-$JDBC_VERSION.jar" ]]; then
  curl -L --retry 3 -o "$SQL_LIB/flink-connector-jdbc-$JDBC_VERSION.jar" \
    "$MAVEN/flink-connector-jdbc/$JDBC_VERSION/flink-connector-jdbc-$JDBC_VERSION.jar"
fi
cp -f "flink-$FLINK_VERSION/lib/mysql-connector-j-9.7.0.jar" "$SQL_LIB/" 2>/dev/null || true

CONF="flink-$FLINK_VERSION/conf/config.yaml"
if ! grep -q "org.apache.flink.cdc" "$CONF"; then
  cat >> "$CONF" <<'YAML'

# ---- DTS local test overrides ----
jobmanager.memory.process.size: 1600m
taskmanager.memory.process.size: 4096m
taskmanager.numberOfTaskSlots: 4
parallelism.default: 4
execution.checkpointing.interval: 10 s
execution.checkpointing.timeout: 10 min
state.backend.type: hashmap
classloader.resolve-order: parent-first
classloader.parent-first-patterns.additional: org.apache.flink.cdc
restart-strategy.type: fixed-delay
restart-strategy.fixed-delay.attempts: 3
restart-strategy.fixed-delay.delay: 5 s
YAML
fi

echo "done. start with:"
echo "  JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 $ENGINE/flink-$FLINK_VERSION/bin/start-cluster.sh"
