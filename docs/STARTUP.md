# 启动与部署

## 1. 环境要求

- Linux（当前验证环境：Ubuntu / ser5）
- Docker 24+，Docker Compose v2
- 内存建议 8GB 以上
- 端口：`18080`（Web/API）、`8081`（Flink UI）
- 如果要跑真实同步，还需要源 MySQL 和目标 Doris/StarRocks

## 2. 一键 Docker Compose

```bash
cd /data/dts

# 首次构建：前端 + 后端 + 镜像
scripts/build-and-up.sh
```

或者手动：

```bash
scripts/build.sh
docker compose up -d --build
```

访问：

```text
Web:   http://127.0.0.1:18080
Flink: http://127.0.0.1:8081
```

停止：

```bash
docker compose down
```

说明：

- 镜像内包含 Spring Boot、Flink 1.20.3、Flink CDC 3.7。
- 使用 host 网络，直接监听 18080/8081。
- `data/` 和 `logs/` 挂载到容器，H2 元数据库、pipeline YAML、checkpoint、日志保留。
- 容器内存限制 8GB。
- 首次构建要求 `engine/` 存在；没有的话先执行：

```bash
scripts/setup-engine.sh
```

## 3. 配置项

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `DTS_RUNNER_MODE` | `mock` | `mock` 或 `flink-cdc` |
| `DTS_RUNNER_COMMAND` | `scripts/run-pipeline.sh` | 提交 pipeline 的命令 |
| `DTS_FLINK_REST_URL` | `http://127.0.0.1:8081` | Flink REST |
| `DTS_DATA_DIR` | `/data/dts/data` | 元数据库、pipeline、密钥 |
| `DTS_LOG_DIR` | `/data/dts/logs` | 日志 |
| `DTS_PIPELINE_DIR` | `/data/dts/data/pipelines` | YAML 输出 |
| `DTS_SECRET_FILE` | `/data/dts/data/secret.key` | 密码加密密钥 |

`docker-compose.yml` 已经按真实模式配置 `DTS_RUNNER_MODE=flink-cdc`。

## 4. 本地开发启动

### 后端

```bash
cd /data/dts/backend
mvn spring-boot:run
# 或
mvn -DskipTests package
java -jar target/dts.jar
```

默认端口 `18080`，默认 `DTS_RUNNER_MODE=mock`。

### 前端

```bash
cd /data/dts/frontend
npm install
npm run dev
```

开发地址 `http://127.0.0.1:15173`，Vite 代理 `/api` 到 `18080`。

### 前端构建到后端

```bash
cd /data/dts/frontend
npm run build
```

产物输出到 `backend/src/main/resources/static`，再打包后端。该目录已加入 `.gitignore`，构建产物不入库；镜像构建时由 `docker/Dockerfile.app` 的前端阶段生成并打进 jar。

## 5. 测试环境

### MySQL 8

```bash
docker pull mysql:8.0
cd /data/dts/docker
docker compose -f docker-compose.mysql8.yml up -d
```

端口：

- 源：`13316`
- 目标：`13317`

### MariaDB（MySQL 8 镜像不可用时）

```bash
cd /data/dts/docker
MYSQL_IMAGE=mariadb:10.11 \
MYSQL_INIT_FILE=init-mariadb.sql \
docker compose -f docker-compose.test.yml up -d mysql-source mysql-target
```

端口：

- 源：`13306`
- 目标：`13307`

### SQL Server

```bash
# 镜像约 1.61GB
docker pull mcr.microsoft.com/mssql/server:2022-latest

cd /data/dts/docker
MSSQL_SA_PASSWORD='your-password' \
  docker compose -f docker-compose.mssql.yml up -d

# 初始化 demo_mssql、业务表并开启 CDC
MSSQL_SA_PASSWORD='your-password' ../scripts/mssql-init.sh
```

要求：

- `MSSQL_AGENT_ENABLED=true`
- 数据库和表执行 `sp_cdc_enable_db` / `sp_cdc_enable_table`
- 连接参数 `encrypt=false;trustServerCertificate=true`
- 同步账号需有 `VIEW SERVER STATE`（master 库），Flink CDC 启动时要查 `sys.dm_server_services` 校验 Agent 状态；否则报 `拒绝了对对象 'server' 的 VIEW SERVER STATE 权限`
- 源库还需 `VIEW DATABASE STATE`；若 CDC 是在 `@role_name=<角色>` 下开启的，只有该角色成员（或 db_owner）能读变更表；`@role_name=NULL` 时只要有变更表 SELECT 权限即可读
- 中文版 Windows 上 SQL Server Agent 的服务名是「SQL Server 代理 (实例)」，Flink CDC 3.7.0 默认按英文 `SQL Server Agent (` 匹配会误报 `SQL Server Agent is not running`。镜像里的 connector 已用 `scripts/patch-cdc-sqlserver-agent-check.py` 改为按 `filename LIKE '%SQLAGENT%'` 判断；若重新执行 `setup-engine.sh` 覆盖了 connector，需重跑该脚本再构建镜像。
- 源表没有主键时，在批量映射里选「业务主键 uGUID / id」：任务 YAML 会生成 `transform.primary-keys` 和 `scan.incremental.snapshot.chunk.key-column`。同一任务只能使用一种业务主键列（uGUID 和 id 不能混选），否则快照切分会失败。

### Doris

```bash
docker run -d --name dts-doris --network host --privileged \
  --ulimit nofile=655350:655350 \
  -e TZ=Asia/Shanghai \
  --entrypoint bash \
  swr.cn-north-4.myhuaweicloud.com/ddn-k8s/docker.io/apache/doris:4.0.3-all-slim \
  -lc 'bash /usr/local/bin/entry_point.sh; tail -f /dev/null'
```

Doris BE 启动要求：

```bash
sysctl -w vm.max_map_count=2000000
swapoff -a
```

并确认容器内 `be.conf`：

```properties
storage_root_path = /opt/apache-doris/be/storage
```

Doris 端口：

- MySQL 协议：`9030`
- FE HTTP：`8030`
- BE HTTP：`8040`

## 6. 外部 Flink 模式

如果 Flink 已经独立部署：

```bash
export DTS_RUNNER_MODE=flink-cdc
export DTS_FLINK_REST_URL=http://flink-host:8081
export DTS_RUNNER_COMMAND=/data/dts/scripts/run-pipeline.sh
java -jar backend/target/dts.jar
```

Flink 集群需要：

- `flink-cdc-dist-3.7.0-1.20.jar` 在 `$FLINK_HOME/lib`
- MySQL JDBC 驱动在 `$FLINK_HOME/lib`
- pipeline connectors 在 Flink CDC CLI 的 `lib`
- `classloader.resolve-order: parent-first`
- `classloader.parent-first-patterns.additional: org.apache.flink.cdc`

详细步骤见 [README 的 Flink 部分](../README.md#4-启动-flink-cdc真实同步)。

## 7. 停止与清理

```bash
# 停止控制面 + 内置 Flink
docker compose down

# 停止测试 MySQL 8
docker compose -f docker/docker-compose.mysql8.yml down

# 停止测试 MariaDB
docker compose -f docker/docker-compose.test.yml down

# 停止 Doris
docker rm -f dts-doris
```

只停止容器、不删除数据目录，`data/` 和 `logs/` 会保留。

## 8. 常见问题

### 页面打不开

```bash
docker compose ps
docker logs dts
curl http://127.0.0.1:18080/api/health
```

### 任务启动失败：No matched tables found

MySQL pipeline source 的整库 pattern 是：

```yaml
tables: db.\.*
```

不是 `db\..*`。新表自动同步模式使用前者。

### Flink 报 ClassNotFoundException: EventDeserializer

`flink-cdc-dist` 要放在 Flink 集群 `lib`，pipeline connector 放在 CDC CLI `lib`，并且 Flink 配置：

```yaml
classloader.resolve-order: parent-first
classloader.parent-first-patterns.additional: org.apache.flink.cdc
```

### Doris BE 起不来

检查：

- `vm.max_map_count >= 2000000`
- swap 已关闭
- `ulimit -n >= 655350`
- `storage_root_path` 已配置
- BE 端口 9050/9060/8040 未被占用

### 镜像拉取慢

可以使用：

```bash
docker pull mysql:8.0
docker pull eclipse-temurin:17-jre-jammy
```

镜像拉取可使用本机或公司配置的 Docker 镜像加速。

### 想重置控制面数据

先停止服务，备份后删除：

```bash
docker compose down
mv data/dts.mv.db data/dts.mv.db.bak
docker compose up -d
```

不要删除 `data/secret.key`，否则已保存的数据源密码无法解密。
