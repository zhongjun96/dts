# 当前状态

验证结果见 [VERIFICATION.md](VERIFICATION.md)。

## Docker Compose

```bash
cd /data/yisen/DTS
docker compose up -d --build
# Web: http://127.0.0.1:18080
# Flink: http://127.0.0.1:8081
docker compose down
```

镜像内包含 Spring Boot + Flink 1.20.3 + Flink CDC 3.7；`data/` 和 `logs/` 挂载保留。

- 控制面：`http://127.0.0.1:18080`
- Flink：`http://127.0.0.1:8081`
- Doris 4.0.3：`127.0.0.1:9030` / `8030`
- MariaDB 源：`127.0.0.1:13306`，库 `demo`
- MariaDB 目标：`127.0.0.1:13307`，库 `ods`
- MySQL 8.0.42 源：`127.0.0.1:13316`，库 `demo`
- MySQL 8.0.42 目标：`127.0.0.1:13317`，库 `ods`
- SQL Server 2022 源：`127.0.0.1:1433`，库 `demo_mssql`

已验证：MariaDB、MySQL 8.0.42、SQL Server 2022 的全量快照、自动转增量、租户过滤、增删改、自动建表、表名前缀/后缀、指定 POS、DDL 加列/改类型/改列名/减列。

未覆盖：MySQL→MySQL 目标端、SQL Server DDL、快照期间 DDL、删表。
