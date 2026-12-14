#!/usr/bin/env python3
"""Patch Flink CDC SQL Server connector: check SQL Server Agent by executable path.

Flink CDC 3.7.0 validates the Agent with:

    SELECT TOP(1) status_desc FROM sys.dm_server_services
    WHERE servicename LIKE 'SQL Server Agent (%'

On localized SQL Server (e.g. Chinese Windows) the service name is
"SQL Server 代理 (MSSQLSERVER)", so the LIKE matches no row and the connector
wrongly reports "SQL Server Agent is not running".

This replaces the filter with `filename LIKE '%SQLAGENT%'`, which is
locale-independent. The replacement keeps the exact byte length so the class
constant pool is unchanged.

Usage:
    scripts/patch-cdc-sqlserver-agent-check.py [jar ...]

With no arguments it patches both known copies under engine/. Backup files are
kept as <jar>.orig.
"""

import os
import shutil
import sys
import zipfile

CLASS = "org/apache/flink/cdc/connectors/sqlserver/utils/SqlServerSchemaUtils.class"
OLD = b"SELECT TOP(1) status_desc FROM sys.dm_server_services WHERE servicename LIKE 'SQL Server Agent (%'"
NEW_BASE = b"SELECT TOP(1) status_desc FROM sys.dm_server_services WHERE filename LIKE '%SQLAGENT%'"

DEFAULT_JARS = [
    "engine/flink-cdc-3.7.0-1.20/lib/flink-cdc-pipeline-connector-sqlserver-3.7.0-1.20.jar",
    "engine/cdc37-connectors/flink-cdc-pipeline-connector-sqlserver-3.7.0-1.20.jar",
]


def patch(jar: str) -> None:
    if not os.path.exists(jar):
        print(f"skip (missing): {jar}")
        return
    with zipfile.ZipFile(jar) as z:
        data = z.read(CLASS)
    if NEW_BASE in data and OLD not in data:
        print(f"already patched: {jar}")
        return
    if len(NEW_BASE) > len(OLD):
        raise SystemExit(f"replacement longer than original in {jar}")
    new = NEW_BASE + b" " * (len(OLD) - len(NEW_BASE))
    if not os.path.exists(jar + ".orig"):
        shutil.copy2(jar, jar + ".orig")
    tmp = jar + ".new"
    count = 0
    with zipfile.ZipFile(jar) as zin, zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            body = zin.read(item.filename)
            if item.filename == CLASS:
                count = body.count(OLD)
                body = body.replace(OLD, new)
            zout.writestr(item, body)
    if count != 1:
        os.remove(tmp)
        raise SystemExit(f"expected 1 occurrence in {jar}, found {count}")
    os.replace(tmp, jar)
    print(f"patched: {jar}")


if __name__ == "__main__":
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    targets = sys.argv[1:] or [os.path.join(root, p) for p in DEFAULT_JARS]
    for jar in targets:
        patch(jar)
