#!/usr/bin/env bash
set -euo pipefail

DTS_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

echo "== build frontend"
cd "$DTS_HOME/frontend"
npm ci
npm run build

echo "== build backend"
cd "$DTS_HOME/backend"
mvn clean package -DskipTests

echo "done: $DTS_HOME/backend/target/dts.jar"
