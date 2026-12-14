# syntax=docker/dockerfile:1

# 前端构建（产物输出到 backend/src/main/resources/static）
FROM node:20-alpine AS web
WORKDIR /src
COPY frontend/package.json frontend/package-lock.json frontend/
RUN cd frontend && npm ci --no-audit --no-fund
COPY frontend/ frontend/
RUN cd frontend && npm run build

# 后端构建（把前端产物并入 jar）
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src/backend
COPY backend/pom.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests dependency:go-offline
COPY backend/ ./
COPY --from=web /src/backend/src/main/resources/static src/main/resources/static
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

# 运行镜像
FROM eclipse-temurin:17-jre-jammy

ENV TZ=Asia/Shanghai \
    JAVA_HOME=/opt/java/openjdk

WORKDIR /app

COPY --from=build /src/backend/target/dts.jar /app/dts.jar
COPY scripts /app/scripts
COPY engine/flink-1.20.3 /app/engine/flink-1.20.3
COPY engine/flink-cdc-3.7.0-1.20 /app/engine/flink-cdc-3.7.0-1.20
COPY engine/sql-lib /app/engine/sql-lib

RUN chmod +x /app/scripts/*.sh \
    && mkdir -p /data/dts/data /data/dts/logs

EXPOSE 18080 8081

ENTRYPOINT ["/app/scripts/docker-entrypoint.sh"]
