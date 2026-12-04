#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PASSWORD="${MSSQL_SA_PASSWORD:?set MSSQL_SA_PASSWORD}"

docker cp "$DTS_HOME/docker/mssql/init.sql" dts-mssql:/tmp/mssql-init.sql
docker exec dts-mssql /opt/mssql-tools18/bin/sqlcmd \
  -S localhost -U sa -P "$PASSWORD" -C -i /tmp/mssql-init.sql
