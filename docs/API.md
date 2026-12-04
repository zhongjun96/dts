# API 说明

Base URL：`http://127.0.0.1:18080/api`

## 健康检查

```http
GET /health
```

## 数据源

```http
GET    /datasources
GET    /datasources/{id}
POST   /datasources
PUT    /datasources/{id}
DELETE /datasources/{id}
POST   /datasources/test
POST   /datasources/{id}/test
GET    /datasources/{id}/databases
GET    /datasources/{id}/tables?database=demo
GET    /datasources/{id}/columns?database=demo&table=orders
```

创建数据源示例：

```json
{
  "name": "mysql8-source",
  "type": "MYSQL",
  "host": "127.0.0.1",
  "port": 13316,
  "databaseName": "demo",
  "username": "dts",
  "password": "******"
}
```

`type` 可选：`MYSQL`、`SQLSERVER`、`DORIS`、`STARROCKS`。

Doris/StarRocks 需要额外填 `httpPort`（默认 8030）。

## 同步任务

```http
GET    /tasks
GET    /tasks/{id}
POST   /tasks
PUT    /tasks/{id}
DELETE /tasks/{id}
POST   /tasks/{id}/start
POST   /tasks/{id}/stop
GET    /tasks/{id}/yaml
GET    /tasks/{id}/runs
GET    /tasks/{id}/ddl-events
```

创建任务示例：

```json
{
  "name": "mysql8-to-doris",
  "sourceId": 4,
  "targetId": 2,
  "startupMode": "INITIAL",
  "parallelism": 2,
  "checkpointIntervalMs": 5000,
  "schemaChangeBehavior": "TRY_EVOLVE",
  "autoCreateTable": true,
  "autoAddColumn": true,
  "autoDropColumn": true,
  "autoAlterColumnType": true,
  "autoRenameColumn": true,
  "allowDropTable": false,
  "autoNewTables": true,
  "newTableTargetDatabase": "ods",
  "newTablePrefix": "ods_",
  "newTableSuffix": "",
  "tableMappings": [
    {
      "sourceDatabase": "demo",
      "sourceTable": "orders",
      "targetDatabase": "ods",
      "targetTable": "orders",
      "filterCondition": "tenant_id = 1001",
      "enabled": true
    }
  ]
}
```

`startupMode`：

- `INITIAL`
- `LATEST_OFFSET`
- `SPECIFIC_OFFSET`（MySQL 专用，需要 `binlogFile` + `binlogPos` 或 `gtidSet`）
- `TIMESTAMP`（需要 `startTimestampMs`）

SQL Server 源支持 `INITIAL`、`LATEST_OFFSET`、`TIMESTAMP`，不支持 `SPECIFIC_OFFSET`。

`schemaChangeBehavior`：

- `TRY_EVOLVE`（推荐）
- `EVOLVE`
- `LENIENT`
- `IGNORE`

## 总览

```http
GET /dashboard/summary
```

返回数据源数量、任务数量、状态统计、最近运行记录。

## 返回约定

错误：

```json
{
  "error": "错误信息"
}
```

任务状态：

```text
DRAFT / STARTING / RUNNING / STOPPING / STOPPED / FAILED
```

## 说明

- `GET /tasks/{id}/yaml` 返回的 YAML 中密码会脱敏为 `******`。
- 实际提交给 Flink 的 YAML 在 `data/pipelines/task-{id}.yaml`，权限 600。
- 数据源密码使用 AES-GCM 加密，密钥在 `data/secret.key`。
