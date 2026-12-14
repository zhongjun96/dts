# DTS

单机版数据同步服务（MVP）：MySQL / SQL Server → Doris / StarRocks，MySQL → MySQL，基于 Flink CDC。

当前版本目标是把「Web 配置 → 生成 pipeline → 提交 Flink CDC → 查看运行状态」这条链路跑通，并在 Docker 内用 MySQL/MariaDB + Doris 做验证。

## 文档

- [架构说明](docs/ARCHITECTURE.md)
- [原理说明](docs/PRINCIPLES.md)
- [启动部署](docs/STARTUP.md)
- [API](docs/API.md)
- [从 binlog 估算 TPS](docs/BINLOG_TPS.md)
- [验证报告](docs/VERIFICATION.md)

## 已实现

- 数据源管理
  - MySQL / SQL Server / Doris / StarRocks
  - 连接测试、库表字段元数据浏览
  - 密码 AES-GCM 加密存储
- 同步任务
  - 源端 MySQL / SQL Server，目标端 Doris / StarRocks；源端 MySQL 时还可以选 MySQL 目标
  - 启动方式：全量+增量、最新位点、指定 binlog file/pos、GTID、时间戳
  - 表映射：源库/源表 → 目标库/目标表
  - 批量映射：勾选表、统一目标库、表名前缀/后缀，也可以逐表改目标库
  - 运行中新建表自动同步：整库 pattern + catch-all route + `scan.binlog.newly-added-table.enabled`
  - 行级过滤：例如 `tenant_id = 1001`；没有该字段的表自动跳过过滤
  - DDL 策略：自动建表、加列、减列、改类型、改列名；删表默认关闭
  - Rename 列后保持目标列数据对齐
  - 并行度、checkpoint 间隔、schema.change.behavior
  - Pipeline YAML 预览、启动、停止、运行记录、DDL 事件
- 运行模式
  - `mock`：不提交 Flink，适合先验证 Web 配置
  - `flink-cdc`：调用 `scripts/run-pipeline.sh`，提交到本机 Flink standalone

## 目录

```text
DTS/
  backend/          Spring Boot 控制面 + H2 元数据库
  frontend/         Vue 3 + Vite Web
  docker/           MySQL/MariaDB + Doris 测试环境
  engine/           Flink / Flink CDC 运行目录（下载后生成）
  scripts/          启停脚本
  data/             元数据库、pipeline YAML、checkpoint
  logs/             运行日志
```

## Docker Compose 部署

当前服务已经可以一条命令启动，镜像内包含 Spring Boot 控制面、Flink 1.20.3 和 Flink CDC 3.7：

```bash
cd /data/dts

# 推荐：构建前端/后端并启动
scripts/build-and-up.sh

# 或者手动：
# scripts/build.sh
# docker compose up -d --build
```

访问：

- Web：`http://127.0.0.1:18080`
- Flink UI：`http://127.0.0.1:8081`

停止：

```bash
docker compose down
```

说明：

- 使用 host 网络，直接占用 18080/8081。
- `./data` 和 `./logs` 挂载到容器，元数据库、pipeline YAML、checkpoint、日志都会保留。
- 容器内存限制 8GB，包含 Flink JobManager/TaskManager 和控制面。
- 测试用的 MySQL/Doris 不包含在这个 compose 里，它们是单独的 `docker/docker-compose.test.yml` / `docker-compose.mysql8.yml`。
- 生产环境如果 Flink 是独立集群，可以只部署控制面，把 `DTS_RUNNER_MODE` 改为 `mock`，或调整 `DTS_FLINK_REST_URL` 和 `DTS_RUNNER_COMMAND`。

## 快速启动

### 1. 构建

镜像用多阶段构建，前端和后端都在镜像里编译：

```bash
cd /data/dts
docker build -f docker/Dockerfile.app -t dts:0.1.0 .
```

本地开发时仍可手动构建（`backend/src/main/resources/static` 不入库，需要先构建前端再打 jar）：

```bash
cd /data/dts/frontend
npm install
npm run build

cd /data/dts/backend
mvn -DskipTests package
```

### 2. 启动控制面

```bash
cd /data/dts
java -jar backend/target/dts.jar
```

打开 http://127.0.0.1:18080

默认 `DTS_RUNNER_MODE=mock`，任务点「启动」只会改变状态，不会真的提交 Flink。验证 Web 配置用这个模式即可。

### 3. 启动测试环境

```bash
cd /data/dts/docker
docker compose -f docker-compose.test.yml up -d
```

如果 Docker Hub 的 MySQL 镜像拉取失败，可以用 MariaDB 作为本地验证源（仅测试用）：

```bash
MYSQL_IMAGE=mariadb:10.11 \
MYSQL_INIT_FILE=init-mariadb.sql \
  docker compose -f docker-compose.test.yml up -d
```

端口：

- MySQL/MariaDB 源：`127.0.0.1:13306`，库 `demo`
- MySQL/MariaDB 目标：`127.0.0.1:13307`，库 `ods`
- Doris FE MySQL：`127.0.0.1:9030`
- Doris FE HTTP：`127.0.0.1:8030`
- Doris BE HTTP：`127.0.0.1:8040`

测试账号：

- 源库：`dts / dts123456`
- 目标库：`root / dts123456`
- Doris：`root / 空密码`

初始化脚本会创建：

- `customers` 1 万行
- `orders` 5 万行
- `order_items` 10 万行
- `products` 5 千行
- `ddl_test` 3 行
- `t_001` ~ `t_100` 100 张小表

### 3.1 MySQL 8 测试环境

```bash
docker pull mysql:8.0

cd /data/dts/docker
docker compose -f docker-compose.mysql8.yml up -d
```

端口：源 `13316`，目标 `13317`，库都是 `demo` / `ods`。

### 4. 启动 Flink CDC（真实同步）

需要 Flink 1.20.3 和 Flink CDC 3.7.0：

```bash
cd /data/dts/engine
# Flink
tar -xzf flink-1.20.3-bin-scala_2.12.tgz
# Flink CDC
tar -xzf flink-cdc-3.7.0-1.20-bin.tar.gz

# 关键：Flink 集群 lib 只放 flink-cdc-dist + MySQL JDBC 驱动
cp flink-cdc-3.7.0-1.20/lib/flink-cdc-dist-3.7.0-1.20.jar flink-1.20.3/lib/
cp ~/.m2/repository/com/mysql/mysql-connector-j/*/mysql-connector-j-*.jar flink-1.20.3/lib/
cp ~/.m2/repository/com/microsoft/sqlserver/mssql-jdbc/12.8.1.jre11/mssql-jdbc-12.8.1.jre11.jar flink-1.20.3/lib/

# pipeline connector 放在 CDC CLI 的 lib，由 CLI 打进任务
cp cdc-connectors/*.jar flink-cdc-3.7.0-1.20/lib/

# Flink 1.20 需要 parent-first，否则 CDC 公共类在 JobMaster 里找不到
cat >> flink-1.20.3/conf/config.yaml <<'YAML'
classloader.resolve-order: parent-first
classloader.parent-first-patterns.additional: org.apache.flink.cdc
restart-strategy.type: fixed-delay
restart-strategy.fixed-delay.attempts: 3
restart-strategy.fixed-delay.delay: 5 s
YAML

export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
flink-1.20.3/bin/start-cluster.sh
```

然后以真实模式启动控制面：

```bash
cd /data/dts
DTS_RUNNER_MODE=flink-cdc java -jar backend/target/dts.jar
```

或者：

```bash
DTS_RUNNER_MODE=flink-cdc scripts/start-dts.sh
```

Flink Web UI：http://127.0.0.1:8081

## 使用流程

1. 新建数据源：一个 MySQL 源，一个 Doris/StarRocks 目标。
2. 新建任务：选择源/目标、启动方式、DDL 策略。
3. 点「批量映射」：
   - 选择源库
   - 勾选要同步的表
   - 填默认目标库、表名前缀/后缀
   - 每张表可以单独改目标库
   - 点「添加 N 张表」
4. 保存任务，进入详情页查看 Pipeline YAML。
5. 点「启动」。
6. 在详情页查看运行记录、DDL 事件和错误信息。

## 全量与位点逻辑

- `INITIAL`：Flink CDC 先做一致性快照，然后从快照对应的 binlog 位点自动追增量，再持续监听。不需要手工选 POS。
- `SPECIFIC_OFFSET`：只从指定 binlog file/pos 读增量，不补历史数据；目标库必须已经有该 POS 之前的基线数据。
- 如果只要“全量到某个 POS 就停”，用 `scan.startup.mode=snapshot` 做一次性快照，或者用 `mysqldump --single-transaction --master-data=2` 在 POS 做全量备份，恢复后再从 POS 启动 CDC。
- **全量快照期间建议冻结 DDL**。快照按启动时的 schema 读，中途加列/删列/改类型容易列不匹配；首版不做快照中 DDL 的自动兼容。

## 新表自动同步

任务里打开「新表自动同步」后：

- source `tables` 使用 `db.\.*` 匹配整个库；
- 开启 `scan.binlog.newly-added-table.enabled`；
- route 增加 catch-all：`db.\.*` → `目标库.<前缀><表名><后缀>`；
- `pipeline.route-mode: FIRST_MATCH`，已有表优先走精确映射，新表走 catch-all；
- 新表建表、加字段、改列名由 Doris sink 的 schema evolution 自动处理。

注意：

- 这个模式会捕获源库中的所有表，包括原本没有配置映射的表；如果只想同步部分表，需要后续加 `tables.exclude` 配置。
- 新表默认**不套用已有表映射里的租户过滤条件**，会同步整表；如果新表也必须按租户隔离，需要再增加“新表默认过滤”策略，并对没有该字段的新表自动跳过。
- `scan.binlog.newly-added-table.enabled` 只处理运行中新建表的 binlog；如果要把一个已存在、有历史数据的表加入同步，需要从 savepoint 恢复并启用 `scan.newly-added-table.enabled`。

## 断点续传

- Flink checkpoint 已开启（默认 5 秒），任务失败会从最近 checkpoint 恢复。
- 控制面目前没有 Web 端的 savepoint 停止/恢复入口，也没有做故障注入后的数据一致性专项测试。
- 生产前建议补：kill TaskManager 或 cancel job → 从 savepoint 恢复 → 校验源目行数和主键不丢不重。

## 重要说明

- **MySQL → MySQL 目标端**：Flink CDC 的 pipeline connector 只有 MySQL source，没有 MySQL sink，所以 MySQL 目标走 Flink SQL（`mysql-cdc` source + `jdbc` sink），由 `MysqlSqlBuilder` 生成 SQL 作业。限制：
  - 只支持 MySQL → MySQL，SQL Server 源仍需要 Doris / StarRocks 目标；
  - 不同步 DDL（加列/改列/删列/删表/新表发现），目标表按启动时的源表结构创建，勾选「重建目标表」会先 DROP；
  - 不支持追加表流程；
  - 主键取源表主键，没有主键时用表映射里的业务主键，都没有则只做插入（更新/删除不生效）。
- **SQL Server 源**：需要 SQL Server Agent + CDC 开启；数据库只支持单个固定库，表名使用 `schema.table`（如 `dbo.orders`）。SQL Server 源默认 `schema-change.enabled=false`，不读取 DDL；启动方式只支持 `INITIAL` / `LATEST_OFFSET` / `TIMESTAMP`，不支持 binlog file/pos。运行中新表自动发现暂不支持。
- **DDL 自动执行**：依赖 Flink CDC 的 `schema.change.behavior` 和 Doris/StarRocks connector 的 DDL 能力。删除表默认关闭；`drop.column` 建议在生产环境加审批或两阶段 rename。
- **过滤条件**：`transform.filter` 在链路内过滤，不会下推到全量快照 SQL；大表按租户同步时，快照仍会全表扫描。Flink CDC 3.7 对 `tenant_id = 1001` 这类数字等值条件存在求值问题，控制面会自动改写成 `tenant_id >= 1001 AND tenant_id <= 1001`。批量过滤时，源表没有该字段（例如租户表没有 `tenant_id`）会自动跳过过滤，不会让任务失败。
- **单机部署**：控制面 + Flink standalone 单机，checkpoint 建议备份到独立磁盘/NAS/S3；单机没有 HA。
- **安全**：当前 Web 没有登录鉴权，默认只监听本机/内网使用；生产前需要加认证、HTTPS、权限和审计。

## 后续

- MySQL 目标的 DDL 同步与追加表（当前 SQL 模式不支持）
- DDL 审批队列、删列两阶段保护
- Flink 任务指标（延迟、吞吐、checkpoint）接入 Prometheus
- 任务 savepoint 恢复、版本化配置
- 多租户任务模板和批量创建
