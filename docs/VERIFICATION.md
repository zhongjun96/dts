# Yisen DTS 验证报告

日期：2026-12-04  
环境：ser5，16C / 28GB，Docker 29.10  
控制面：Spring Boot 3.5.16 + H2，`http://127.0.0.1:18080`  
Flink：1.20.3 standalone，`http://127.0.0.1:8081`  
Flink CDC：MySQL/Doris 验证用 3.6.0-1.20；SQL Server 验证用 3.7.0-1.20  
源库：MariaDB 10.11（`127.0.0.1:13306`）、MySQL 8.0.42（`127.0.0.1:13316`）、SQL Server 2022（`127.0.0.1:1433`）  
目标库：Apache Doris 4.0.3（all-in-one slim），`127.0.0.1:9030` / `8030`

## 一、结论

核心链路已验证通过：

- Web 配置数据源、任务、表映射、批量映射、过滤条件、DDL 策略
- 生成 Flink CDC pipeline YAML
- Flink CDC 全量快照 + 自动转增量
- Doris 自动建表
- 行级过滤（租户 ID）
- INSERT / UPDATE / DELETE
- 表名前缀 / 后缀
- 指定 binlog POS 启动，不补历史数据
- DDL 自动加列 / 改类型 / 改列名 / 减列
- 任务状态、失败信息回写 Web

未覆盖：

- MySQL → MySQL 目标端（当前版本未接入）
- **断点续传/故障恢复的数据一致性**：Flink checkpoint 已开启并产生 checkpoint，但没有做 kill TaskManager / savepoint 恢复的专项数据校验
- DDL 在**全量快照过程中**发生的情况（只验证了增量阶段 DDL）
- 删表（按需求默认关闭）
- 浏览器自动化点击（通过 API 和构建产物验证）

## 二、验证结果

| # | 验证项 | 结果 | 证据 |
|---|---|---|---|
| 1 | 后端构建/启动 | 通过 | `backend/target/dts.jar`，`/api/health` 返回 UP |
| 2 | Web 页面 | 通过 | `/`、`/tasks` 返回 200 |
| 3 | 数据源连接 | 通过 | MariaDB 10.11 连接测试成功 |
| 4 | 元数据浏览 | 通过 | `demo` 库 105 张表，字段/PK 读取正常 |
| 5 | 任务创建/编辑 | 通过 | 4 张表映射，逐表目标库 |
| 6 | 批量映射 | 通过 | 勾选表 + 默认目标库 + 前后缀，逐表可改目标库 |
| 7 | Pipeline YAML | 通过 | initial / specific-offset / timestamp 均生成正确 |
| 8 | 全量快照 | 通过 | `ods_verify.orders` 16666 行，等于源端 tenant 1001 行数 |
| 9 | 自动转增量 | 通过 | 快照后继续同步增量，无手工切换 |
| 10 | 租户过滤 | 通过 | 目标 `orders` 只有 tenant_id=1001，16666 行 |
| 11 | 增量 INSERT | 通过 | 新订单 9000101 出现在 Doris |
| 12 | 增量 UPDATE | 通过 | amount 123.45 → 999.99 |
| 13 | 增量 DELETE | 通过 | 删除后目标行消失 |
| 14 | 非目标租户过滤 | 通过 | 插入 tenant 1002 后目标行数不变 |
| 15 | 自动建表 | 通过 | `orders/customers/ddl_test/pre_t_001` 自动创建 |
| 16 | Doris 表模型 | 通过 | `UNIQUE KEY(id)` + `enable_unique_key_merge_on_write=true` |
| 17 | 表名前缀 | 通过 | `demo.t_001` → `ods_verify.pre_t_001`，3 行 |
| 18 | 表名后缀 | 通过 | `demo.t_002` → `ods_suffix.t_002_snapshot`，3 行 |
| 19 | 指定 POS | 通过 | 从 `mysql-bin.000003:6104` 启动，目标只有 POS 后的 2 行，无历史数据 |
| 20 | DDL 加列 | 通过 | 源 `extra2` 加到 Doris |
| 21 | DDL 改类型 | 通过 | `decimal(16,2)` → `decimalv3(18,2)` |
| 22 | DDL 改列名 | 通过 | `name2` → `name3` |
| 23 | DDL 减列 | 通过 | `extra2` 从 Doris 删除 |
| 24 | 失败状态回写 | 通过 | Doris 未启动时任务变为 FAILED，错误写入 Web |
| 25 | 增量延迟（MariaDB） | 通过 | INSERT 约 8.9 秒可见；DELETE 约 10 秒可见 |
| 26 | MySQL 8 全量+过滤 | 通过 | `ods_mysql8.orders` 16666 行，只有 tenant 1001 |
| 27 | MySQL 8 增删改 | 通过 | INSERT/UPDATE/DELETE 均同步 |
| 28 | MySQL 8 租户过滤 | 通过 | tenant 1002 插入后目标行数不变 |
| 29 | MySQL 8 DDL | 通过 | 加列/改类型/改列名/减列全部同步 |
| 30 | MySQL 8 指定 POS | 通过 | `mysql-bin.000003:3724` 启动，目标只有 POS 后 2 行 |
| 31 | 批量前缀 `A-` | 通过 | `demo.test` → `ods_prefix.A-test`，3 行；增量后 4 行 |
| 32 | 批量后缀 `-B` | 通过 | `demo.test2` → `ods_prefix.test2-B`，3 行 |
| 33 | 同时前后缀 | 通过 | `demo.test3` → `ods_prefix.A-test3-B`，3 行 |
| 34 | 无过滤字段表自动跳过 | 通过 | `demo.tenant_info` 无 `tenant_id`，过滤自动跳过，4 行全部同步，无报错 |
| 35 | 跳过状态展示 | 通过 | 任务详情显示「已跳过（无字段）」 |
| 36 | 运行中新建表自动同步 | 通过 | `auto_demo.D` 自动创建为 `ods_auto2.new_D`，2 行同步 |
| 37 | 新表新增字段 | 通过 | `D.extra` 自动加列，插入值 `x3` 正确 |
| 38 | 已有表新增字段 | 通过 | `A.extra_a` 自动加列，更新值 `ea1` 正确 |
| 39 | Rename 列数据对齐 | 通过 | `D.name` → `name_new`，d1/d2/d3/d4 值仍正确 |
| 40 | SQL Server 全量快照 | 通过 | `dbo.orders` 5000 行，目标 tenant 1001 1666 行 |
| 41 | SQL Server 增量 INSERT/UPDATE/DELETE | 通过 | 9000001 插入、改 999.99、删除均同步 |
| 42 | SQL Server 租户过滤 | 通过 | tenant 1002 插入不进目标 |
| 43 | SQL Server 元数据 | 通过 | 库/表/字段读取正常，过滤 cdc/sys 系统表 |
| 44 | SQL Server DDL | 不启用 | `schema-change.enabled=false`，按历史库处理 |
| 45 | Flink CDC 3.7 兼容 MySQL 8 | 通过 | 升级 3.7 后重跑 task 10，`ods_mysql8.orders` 仍为 16666 行，只有 tenant 1001 |

## 三、关键数据

### 全量快照

```text
源 demo.orders  tenant_id=1001 : 16666
Doris ods_verify.orders        : 16666
Doris 租户分布                 : 1001 -> 16666
源 demo.customers              : 10000
Doris ods_verify.customers     : 10000
源 demo.ddl_test               : 3
Doris ods_verify.ddl_test      : 3
源 demo.t_001 tenant_id=1001   : 3
Doris ods_verify.pre_t_001     : 3
```

### 指定 POS

MariaDB：

```text
启动位点：mysql-bin.000003 : 6104
启动后插入：9000201(tenant 1001)、9000202(tenant 1002)
Doris ods_pos.t_001：2 行
```

MySQL 8：

```text
启动位点：mysql-bin.000003 : 3724
启动后插入：9100201(tenant 1001)、9100202(tenant 1002)
Doris ods_mysql8_pos.t_001：2 行
```

两个目标表都没有 POS 之前的历史数据，说明 `specific-offset` 行为正确。

### MySQL 8.0.42

```text
源 demo.orders tenant_id=1001 : 16666
Doris ods_mysql8.orders       : 16666
租户分布                      : 1001 -> 16666
源 demo.customers             : 10000
Doris ods_mysql8.customers    : 10000
源 demo.ddl_test              : 3
Doris ods_mysql8.ddl_test     : 3
源 demo.t_001 tenant_id=1001  : 3（含 POS 测试新增行）
Doris ods_mysql8.pre_t_001    : 3
```

MySQL 8 增量延迟：

```text
INSERT 可见：约 2.25 秒
UPDATE 可见：约 10.04 秒
DELETE 可见：约 9.56 秒
```

MySQL 8 DDL：

```text
ADD COLUMN extra8 VARCHAR(32)   -> Doris 出现
MODIFY amount DECIMAL(18,2)     -> Doris decimalv3(18,2)
CHANGE name -> name8            -> Doris 列名变为 name8
DROP COLUMN extra8              -> Doris 删除
```

### 断点续传现状

- Flink checkpoint 间隔 5 秒，任务运行时会持续产生 checkpoint。
- 任务失败时 Flink 会按 `fixed-delay` 重启，并从最近 checkpoint 恢复。
- 控制面目前没有「savepoint 停止 / 从 savepoint 恢复」的 Web 入口，也没有做故障注入后的数据一致性专项测试。
- 生产前建议补：运行中 kill TaskManager / cancel job → 从 savepoint 恢复 → 对比源目行数和主键，确认不丢不重。

### 批量前后缀

Web 批量映射规则：

```text
目标表名 = 前缀 + 源表名 + 后缀
```

实际验证（MySQL 8 源）：

```text
demo.test  + 前缀 A-           -> ods_prefix.A-test      3 行；增量后 4 行
demo.test2 + 后缀 -B           -> ods_prefix.test2-B     3 行
demo.test3 + 前缀 A- + 后缀 -B -> ods_prefix.A-test3-B   3 行
```

Doris 表名带 `-` 也能自动创建和正常写入。

### 运行中新建表 / 新字段 / Rename

源库 `auto_demo` 初始只有 A/B/C 三张表，任务运行后新建 `D`：

```text
auto_demo.D  ->  ods_auto2.new_D  自动创建，2 行
```

新表加字段：

```text
D.extra -> Doris new_D.extra
INSERT (3,'d3','x3') -> new_D 中 d3 / x3 正确
```

已有表加字段：

```text
A.extra_a -> Doris A.extra_a
UPDATE id=1 -> a1 / ea1 正确
```

Rename 列：

```text
D.name -> D.name_new
Doris new_D.name_new：d1/d2/d3/d4 全部保留，没有错列
```

### SQL Server 源

环境：

```text
SQL Server 2022
数据库：demo_mssql
Flink CDC 3.7.0-1.20
Doris 4.0.3
```

结果：

```text
源 dbo.orders                  : 5000 行
目标 ods_mssql.orders          : 1666 行（tenant_id=1001）
源 dbo.customers               : 1000 行
目标 ods_mssql.customers       : 1000 行
源 dbo.ddl_test                : 3 行
目标 ods_mssql.ddl_test        : 3 行
```

增量：

```text
INSERT id=9000001 tenant=1001 -> 目标可见
UPDATE amount=999.99           -> 目标可见
DELETE id=9000001              -> 目标删除
INSERT tenant=1002             -> 被过滤
```

SQL Server 前置条件：

- SQL Server Agent 运行
- `sp_cdc_enable_db`
- `sp_cdc_enable_table`
- 连接加 `encrypt=false;trustServerCertificate=true`

SQL Server 首版不读取 DDL：`schema-change.enabled=false`。元数据浏览过滤 `cdc`、`sys`、`INFORMATION_SCHEMA`。

### 无过滤字段的表

批量映射时，如果某些表没有过滤字段，例如租户表没有 `tenant_id`：

```text
demo.test       有 tenant_id -> 应用过滤 tenant_id = 1001 -> 3 行
demo.tenant_info 无 tenant_id -> 自动跳过过滤         -> 4 行，全部同步
```

任务保存后，`tenant_info` 的 `filterSkipped=true`、`filterCondition=null`；任务启动和增量同步都不会报错。任务详情里显示「已跳过（无字段）」。

### DDL

```text
ADD COLUMN extra2 VARCHAR(32)      -> Doris 出现 extra2
MODIFY amount DECIMAL(18,2)        -> Doris decimalv3(18, 2)
CHANGE name2 -> name3              -> Doris 列名变为 name3
DROP COLUMN extra2                 -> Doris extra2 消失
```

## 四、关键发现

### 1. Flink CDC 3.6 的 `transform.filter` 等值过滤有问题

实际验证：

- `filter: id > 0`：正常，目标 4 行
- `filter: tenant_id > 0`：正常，目标 4 行
- `filter: tenant_id = 1001`：目标 0 行
- `filter: tenant_id IN (1001)`：目标 0 行
- `filter: tenant_id >= 1001 AND tenant_id <= 1001`：正常，目标 2 行

结论：**等值条件在该版本/该链路下被错误求值**，范围条件正常。  
控制面已经在 `PipelineYamlBuilder.normalizeFilter()` 里把简单的 `column = 数字` 自动改写成：

```sql
column >= 数字 AND column <= 数字
```

这样 Web 上仍然可以填 `tenant_id = 1001`，生成的 YAML 会使用范围条件。

### 2. `transform.source-table` 不能用转义点

`demo\.t_001` 在 `transform` 中可能匹配不到表，导致过滤规则完全不生效；改成 `demo.t_001` 后正常。控制面现在 route 使用转义形式，transform 使用字面 `db.table`。

### 3. Doris 自动建表使用 Unique Key + MoW

```sql
UNIQUE KEY(`id`)
DISTRIBUTED BY HASH(`id`) BUCKETS AUTO
"enable_unique_key_merge_on_write" = "true"
```

这保证 UPDATE/DELETE 是覆盖/删除语义，而不是追加重复行。

### 4. 延迟

- INSERT 可见延迟约 **8.9 秒**
- DELETE 可见延迟约 **10 秒**

主要来自 Flink checkpoint（5 秒）和 Doris sink 攒批。要更低可以调小 checkpoint 和 sink buffer，但会增加 Doris 版本数。

## 五、环境限制

- MySQL → MySQL 目标端未实现。
- MySQL 8 通过 `dpull mysql:8.0` 拉取（渡渡鸟快照 771.51MB，本地镜像 1.06GB），已用 MySQL 8.0.42 完成全量、增量、过滤、DDL、POS 验证。
- Doris 镜像拉取很慢：`apache/doris:2.1.9-all` 6.77GB；本次使用 `4.0.3-all-slim` 2.04GB，通过渡渡鸟 SWR 慢速拉取完成。
- Doris all-in-one 需要：
  - `vm.max_map_count=2000000`
  - 关闭 swap
  - `ulimit -n 655350`
  - `storage_root_path=/opt/apache-doris/be/storage`
- 网络排查：`enp1s0` 只有 10Mb/s，已加 Wi-Fi 优先默认路由；但远端镜像层下载约 1.1MB/s，瓶颈在镜像源。
- `hub.duan.live` 当前网络 TLS 握手被重置，未使用。
- `ks-cli docker pull` 走 KSpeeder 时 Doris 层请求超时，回退直连，未加速成功。

## 六、复现

```bash
# Doris
docker run -d --name dts-doris --network host --privileged \
  --ulimit nofile=655350:655350 \
  --entrypoint bash \
  swr.cn-north-4.myhuaweicloud.com/ddn-k8s/docker.io/apache/doris:4.0.3-all-slim \
  -lc 'bash /usr/local/bin/entry_point.sh; tail -f /dev/null'

# MySQL 8 测试环境
cd /data/yisen/DTS/docker
docker compose -f docker-compose.mysql8.yml up -d

# 控制面（真实 Flink CDC）
cd /data/yisen/DTS
DTS_RUNNER_MODE=flink-cdc java -jar backend/target/dts.jar
```

任务 7 是最终验证任务：`final-verify-orders-filter`，目标库 `ods_verify`，订单过滤 `tenant_id = 1001`。
