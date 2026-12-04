# 原理说明

## 1. 全量 + 增量：Flink CDC 增量快照

Flink CDC 的 MySQL Source 使用 **增量快照（Incremental Snapshot）**：

1. 对每张表按主键切成 chunk。
2. 多并行度读取快照 chunk。
3. 快照期间持续读取 binlog。
4. 快照完成后从低位点追到高位点，再持续消费 binlog。

特点：

- 快照阶段不锁表（不需要 `FLUSH TABLES WITH READ LOCK`）。
- 支持 checkpoint，失败后从最近 checkpoint 恢复。
- 全量和增量自动衔接，不需要手工切任务。

本项目的 `INITIAL` 模式就是这套逻辑。

## 2. 启动模式

| 模式 | 行为 | 目标库要求 |
|---|---|---|
| `INITIAL` | 全量快照 + 自动追增量 + 持续同步 | 可空库，自动建表 |
| `LATEST_OFFSET` | 只从当前最新位点开始增量 | 目标库已有基线数据 |
| `SPECIFIC_OFFSET` | 从指定 binlog file/pos 或 GTID 开始增量 | 目标库已有该位点前的基线 |
| `TIMESTAMP` | 从指定时间点开始增量 | 目标库已有基线 |

注意：

- `SPECIFIC_OFFSET` 不会补历史数据，只读该位点之后的变更。
- 如果要“全量到某个 POS 就停”，应该用 `scan.startup.mode=snapshot` 做一次性快照，或者用 `mysqldump --single-transaction --master-data=2` 在 POS 做全量备份。
- 正常 DTS 场景用 `INITIAL`，让 Flink CDC 自己保证快照和增量的衔接。

## 3. Checkpoint 与断点续传

- Flink checkpoint 保存 source 位点、schema 状态、sink 事务状态。
- 任务失败后按 `fixed-delay` 重启，从最近 checkpoint 恢复。
- Doris sink 支持两阶段提交（2PC），配合 checkpoint 做 Exactly-Once。
- 当前控制面还没有 Web 端 savepoint 停止/恢复入口，也没有做故障注入后的数据一致性专项测试。
- 生产建议：checkpoint 存到独立磁盘/NAS/S3；定期做 savepoint；故障恢复后校验源目行数和主键。

## 4. Schema Evolution（DDL）

Flink CDC 的 `schema.change.behavior`：

| 值 | 行为 |
|---|---|
| `evolve` | 所有 DDL 必须成功，否则任务失败 |
| `try_evolve` | 尽量执行，目标不支持时容忍并继续（推荐） |
| `lenient` | 把不支持的 DDL 转成兼容操作，尽量不丢数据 |
| `ignore` | 忽略所有 DDL，只同步数据 |

本项目控制面还可以按事件类型控制：

- `create.table`
- `add.column`
- `drop.column`
- `alter.column.type`
- `rename.column`
- `drop.table` / `truncate.table`（默认关闭）

已验证：

- 加列、改类型、改列名、减列都能同步到 Doris。
- Rename 后目标列数据保持正确，不会错列。
- Doris 自动建表使用 Unique Key + Merge-on-Write，UPDATE/DELETE 是覆盖/删除语义。

限制：

- **全量快照期间建议冻结 DDL**。快照按启动时 schema 读，中途 DDL 容易列不匹配。
- 删表默认关闭；删列在生产建议加审批或两阶段 rename。

## 5. 行级过滤

控制面把每个表映射的 `filterCondition` 写进 Flink CDC `transform.filter`：

```yaml
transform:
  - source-table: demo.orders
    projection: "*"
    filter: tenant_id >= 1001 AND tenant_id <= 1001
```

已知问题：

- Flink CDC 3.6 对 `tenant_id = 1001` 这类数字等值条件存在求值问题，控制面会自动改写成范围条件。
- `transform.source-table` 在 Flink CDC 3.6 中使用字面 `db.table`，不要转义点。
- 过滤是链路内过滤，**不会下推到全量快照 SQL**；大表按租户同步时快照仍会全表扫描。
- 批量过滤遇到没有该字段的表（例如租户表没有 `tenant_id`）会自动跳过过滤，同步整表，不报错。

## 6. 表映射与批量前后缀

- 单表映射：源库/源表 → 目标库/目标表。
- 批量映射：勾选表 + 默认目标库 + 前缀 + 后缀。
- 目标表名规则：

```text
目标表名 = 前缀 + 源表名 + 后缀
```

示例：

```text
test  + A-        -> A-test
test2 + -B        -> test2-B
test3 + A- + -B   -> A-test3-B
```

Doris 表名带 `-` 也可以自动创建和写入。

## 7. 新表自动同步

任务开启「新表自动同步」后：

- source `tables` 使用整库 pattern：`db.\.*`
- 开启 `scan.binlog.newly-added-table.enabled`
- route 增加 catch-all：`db.\.*` → `目标库.<前缀><表名><后缀>`
- `pipeline.route-mode: FIRST_MATCH`：已有表走精确映射，新表走 catch-all

两种新表模式：

| 选项 | 场景 | 行为 |
|---|---|---|
| `scan.binlog.newly-added-table.enabled` | 运行中新建表 | 只读 binlog，不补历史快照 |
| `scan.newly-added-table.enabled` | 从 savepoint 恢复后加入已有表 | 对新表做全量快照 + 增量 |

限制：

- 新表模式会捕获整个源库，包括未配置映射的表；需要 `tables.exclude` 时后续补充。
- 新表默认不套用已有表映射的租户过滤，会同步整表；如果需要租户隔离，需要增加“新表默认过滤”策略，并对没有字段的新表自动跳过。
- 已存在、有历史数据的表要加入同步，必须从 savepoint 恢复并启用 `scan.newly-added-table.enabled`。

## 8. Doris 写入模型

Doris sink 自动建表为：

```sql
UNIQUE KEY(id)
DISTRIBUTED BY HASH(id) BUCKETS AUTO
PROPERTIES ("enable_unique_key_merge_on_write" = "true")
```

- Unique Key + MoW 支持按主键覆盖。
- DELETE 通过 delete sign 下发。
- 建议用 `sequence` 列（binlog 时间戳/`update_time`）处理乱序。
- 小批量高频写入会产生较多版本，需要监控 compaction。

## 9. 延迟

实测 MySQL 8 → Doris：

- INSERT 可见约 2.25 秒
- UPDATE 可见约 10 秒
- DELETE 可见约 10 秒

延迟主要来自：

- Flink checkpoint 间隔（默认 5 秒）
- Doris sink 攒批
- Doris Stream Load / compaction

要更低可以调小 checkpoint 和 sink buffer，但会增加 Doris 版本数。

## 10. 失败与可观测

- `TaskMonitor` 每 15 秒轮询 Flink REST。
- 任务 FAILED/CANCELED 时把 root exception 写入 `lastError`，Web 详情页可见。
- 任务日志：`logs/task-<id>.log`。
- Flink UI：`http://127.0.0.1:8081`。


## 11. SQL Server 源

SQL Server 使用 Flink CDC SQL Server pipeline connector，原理与 MySQL 不同：

- 前置条件：SQL Server Agent 运行；数据库和表已开启 CDC。
- 源配置使用 `type: sqlserver`。
- `tables` 格式是 `database.schema.table`，数据库只支持单个固定库。
- 表名在 Web 里显示为 `schema.table`，例如 `dbo.orders`。
- 当前默认 `schema-change.enabled=false`，不读取 DDL；适合历史库、后续无结构变更的场景。
- 启动方式支持 `INITIAL`、`LATEST_OFFSET`、`TIMESTAMP`，不支持 binlog file/pos。
- 运行中新表自动发现暂不支持；已有表可以正常全量+增量。
- SQL Server JDBC 需要 `encrypt=false` / `trustServerCertificate=true`，控制面会自动写入 pipeline。

SQL Server 的 CDC 表空间在 `cdc` schema 下，元数据浏览会过滤 `cdc`、`sys`、`INFORMATION_SCHEMA`，只显示业务表。
