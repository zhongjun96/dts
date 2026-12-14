# 架构说明

## 1. 总体架构

```text
┌─────────────────────────────────────────────────────────────┐
│                        Browser / Web                        │
│  Vue 3 SPA：数据源、任务、批量映射、过滤、DDL、运行状态      │
└──────────────────────────┬──────────────────────────────────┘
                           │ HTTP /api
┌──────────────────────────▼──────────────────────────────────┐
│                    Spring Boot 控制面                       │
│  DataSourceService   TaskService   PipelineYamlBuilder      │
│  ProcessRunner       TaskMonitor   CryptoService            │
│  元数据库：H2 file（可替换 MySQL/PostgreSQL）                │
└───────────────┬──────────────────────────────┬──────────────┘
                │ 生成 pipeline YAML            │ 提交 / 停止 / 查询
                ▼                              ▼
┌──────────────────────────────┐   ┌─────────────────────────┐
│      Flink CDC CLI           │   │   Flink 1.20.3 集群      │
│  flink-cdc.sh + connector    │──▶│  JobManager / TaskManager│
└──────────────────────────────┘   └────────────┬────────────┘
                                                │
                     ┌──────────────────────────┼──────────────────────────┐
                     ▼                          ▼                          ▼
             MySQL / SQL Server CDC Source            Transform / Route           Doris / StarRocks Sink
             （binlog + snapshot）       （过滤、改名、字段投影）      （Stream Load / Unique Key）
```

## 2. 组件职责

### Web（frontend/）

- Vue 3 + Vite，构建后输出到 `backend/src/main/resources/static`，由 Spring Boot 直接托管。
- 页面：
  - 总览：任务状态、最近运行。
  - 数据源：MySQL / Doris / StarRocks，连接测试，库表字段浏览。
  - 任务：源/目标、启动方式、DDL 策略、新表自动同步、表映射、批量映射。
  - 任务详情：配置、Pipeline YAML、运行记录、DDL 事件。

### 控制面（backend/）

| 模块 | 作用 |
|---|---|
| `DataSourceService` | 数据源 CRUD、连接测试、库表字段元数据、JDBC URL |
| `CryptoService` | 数据源密码 AES-GCM 加密，密钥保存在 `data/secret.key` |
| `TaskService` | 任务 CRUD、表映射、过滤安全、启动/停止 |
| `PipelineYamlBuilder` | 生成 Flink CDC pipeline YAML：source / sink / route / transform / schema evolution |
| `MysqlSqlBuilder` | MySQL → MySQL 目标：生成 Flink SQL 作业（mysql-cdc source + jdbc sink），并按源表结构创建目标表 |
| `ProcessRunner` | 调用 `scripts/run-pipeline.sh`，提交 Flink CDC CLI 或 Flink SQL Client |
| `MockRunner` | 不提交 Flink，只改状态，用于 Web 配置验证 |
| `TaskMonitor` | 轮询 Flink REST，把 FAILED/CANCELED/FINISHED 写回任务 |
| `TaskRunRepository` / `DdlEventRepository` | 运行记录、DDL 事件 |

### 同步引擎（engine/）

- Flink 1.20.3 standalone。
- Flink CDC 3.7.0-1.20。
- Pipeline connectors：
  - `flink-cdc-pipeline-connector-mysql`
  - `flink-cdc-pipeline-connector-doris`
  - `flink-cdc-pipeline-connector-starrocks`

### 目标端类型

| 目标 | 执行方式 | 说明 |
|---|---|---|
| Doris / StarRocks | Flink CDC pipeline YAML | 支持 route / transform / DDL 同步 / 追加表 |
| MySQL | Flink SQL（mysql-cdc + jdbc sink） | 只支持 MySQL → MySQL；不同步 DDL；不支持追加表 |

Flink CDC 的 pipeline connector 只有 MySQL source，没有 MySQL sink，所以 MySQL 目标不能复用 pipeline YAML：

- 作业脚本由 `MysqlSqlBuilder` 生成，`ProcessRunner` 以 `sql` 模式调用 `engine/flink-1.20.3/bin/sql-client.sh -f task-<id>.sql`；
- SQL 模式连接器放在 `engine/sql-lib/`（`flink-sql-connector-mysql-cdc`、`flink-connector-jdbc`、MySQL driver），由 `scripts/setup-engine.sh` 下载，构建镜像时复制；运行脚本通过 `-j` 加到客户端 classpath，作业脚本里用 `pipeline.jars` 分发给集群；
- CDC 官方目前只发布到 `flink-sql-connector-mysql-cdc:3.6.0-1.20`，SQL 模式会与 pipeline 运行时的 3.7.0-1.20 混用；SQL 作业按用户 jar 加载连接器，首次部署时需验证这一点（如出现类冲突，把两边 CDC 版本对齐即可）；
- 目标表在启动时按源表字段结构创建（`autoCreateTable`），勾选「重建目标表」会先 DROP；
- 主键取源表主键，没有主键时取表映射里填的业务主键；都没有时 sink 只能插入，更新/删除不会生效；
- MySQL 目标不做 DDL 同步（加列/改列/删列/删表/新表发现），这些选项在界面上禁用。

### 元数据与文件

```text
data/
  dts.mv.db              H2 元数据库
  secret.key             数据源密码加密密钥
  pipelines/task-*.yaml  生成后的 pipeline 配置
  docker/                测试环境数据卷
logs/
  backend.out            控制面日志
  dts.log                应用日志
  task-*.log             Flink CDC CLI / 任务日志
```

## 3. 任务生命周期

```text
DRAFT
  │ 启动
  ▼
STARTING
  │ 生成 YAML、调用 run-pipeline.sh、提交 Flink
  ▼
RUNNING ── TaskMonitor 轮询 ──▶ FAILED / STOPPED
  │ 停止
  ▼
STOPPED
```

启动流程：

1. 校验源/目标数据源、表映射、启动模式。
2. `PipelineYamlBuilder` 生成 YAML：
   - source：MySQL 连接、表 pattern、server-id、启动位点。
   - sink：Doris/StarRocks、schema change 策略。
   - route：源表 → 目标库表。
   - transform：过滤条件。
   - pipeline：并行度、`schema.change.behavior`、`route-mode`。
3. 写入 `data/pipelines/task-<id>.yaml`（权限 600）。
4. `ProcessRunner` 调用 `scripts/run-pipeline.sh`。
5. Flink CDC CLI 提交 job，解析 Job ID。
6. `TaskMonitor` 轮询 Flink REST，更新状态和错误。

## 4. 部署形态

### 形态 A：单机 Compose（当前默认）

```text
docker compose up -d --build
```

一个 `dts` 容器内包含：

- Spring Boot 控制面
- Flink JobManager / TaskManager
- Flink CDC CLI
- 18080 / 8081

适合单机、内部系统、PoC。

### 形态 B：控制面与 Flink 分离

- 控制面只负责 Web/API/YAML/提交。
- Flink 独立集群，`DTS_FLINK_REST_URL` 指向 Flink REST。
- `scripts/run-pipeline.sh` 在能访问 Flink 的机器上执行。
- 适合多任务、需要独立扩缩容的场景。

### 形态 C：仅控制面（mock）

```text
DTS_RUNNER_MODE=mock
```

只验证 Web 配置和 YAML，不提交 Flink。

## 5. 关键设计

- **控制面不直接写目标库**：写入由 Flink CDC sink 完成，控制面只做配置和生命周期。
- **一个任务一个 Flink job**：任务之间通过 Flink slot 隔离。
- **密码加密**：数据源密码不落明文；API 返回的 YAML 也会脱敏。
- **过滤安全**：批量过滤遇到没有字段的表自动跳过过滤，不让任务失败。
- **新表自动同步**：source 使用整库 pattern + `scan.binlog.newly-added-table.enabled`，route 使用 catch-all。
- **Doris 目标模型**：自动建表为 Unique Key + Merge-on-Write，保证 UPDATE/DELETE 语义。
- **失败可观测**：TaskMonitor 把 Flink 异常写回任务 `lastError`，Web 可见。

## 6. 相关文档

- [原理说明](PRINCIPLES.md)
- [启动部署](STARTUP.md)
- [API](API.md)
- [验证报告](VERIFICATION.md)
