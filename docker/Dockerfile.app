FROM eclipse-temurin:17-jre-jammy

ENV TZ=Asia/Shanghai \
    JAVA_HOME=/opt/java/openjdk

WORKDIR /app

COPY backend/target/dts.jar /app/dts.jar
COPY scripts /app/scripts
COPY engine/flink-1.20.3 /app/engine/flink-1.20.3
COPY engine/flink-cdc-3.7.0-1.20 /app/engine/flink-cdc-3.7.0-1.20
COPY engine/sql-lib /app/engine/sql-lib

RUN chmod +x /app/scripts/*.sh \
    && mkdir -p /data/dts/data /data/dts/logs

EXPOSE 18080 8081

ENTRYPOINT ["/app/scripts/docker-entrypoint.sh"]
