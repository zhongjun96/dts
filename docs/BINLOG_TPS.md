# 从 binlog 估算 TPS

可以，但要先区分三种 TPS：

| 指标 | 含义 |
|---|---|
| Row-change TPS | 每秒 insert/update/delete 的行数，CDC 最关心 |
| Transaction TPS | 每秒提交的事务数，业务最关心 |
| Statement TPS | 每秒 SQL 语句数，STATEMENT/MIXED binlog 才有意义 |

## 1. 前提

- `binlog_format=ROW`
- 建议 `binlog_row_image=FULL`
- 用 `mysqlbinlog -vv` 解码成可读文本

```sql
SHOW VARIABLES LIKE 'binlog_format';
SHOW VARIABLES LIKE 'binlog_row_image';
SHOW BINARY LOGS;
```

## 2. 解码 binlog

```bash
mysqlbinlog --base64-output=decode-rows -vv \
  --start-datetime='2026-11-27 00:00:00' \
  --stop-datetime='2026-11-28 00:00:00' \
  /var/lib/mysql/mysql-bin.000123 > /tmp/binlog.txt
```

如果 binlog 压缩过，加 `--decompress`。

## 3. 直接数行事件

```bash
grep -c '^### INSERT INTO' /tmp/binlog.txt
grep -c '^### UPDATE' /tmp/binlog.txt
grep -c '^### DELETE FROM' /tmp/binlog.txt
```

总行变更：

```text
rows = insert + update + delete
```

## 4. 用脚本算平均/峰值

仓库自带：

```bash
python3 scripts/binlog_tps.py /tmp/binlog.txt
```

输出：

```text
insert rows : ...
update rows : ...
delete rows : ...
total rows  : ...
transactions: ...
window      : 2026-11-27 00:00:00 -> 2026-11-28 00:00:00 (86400s)
avg row TPS : ...
peak minute : ... rows -> ... rows/s
top tables:
  db.table: ...
```

计算公式：

```text
avg row TPS = total rows / (last event time - first event time)
peak TPS    ≈ max(rows in one minute) / 60
```

## 5. 直接看服务器上的 binlog 事件

```sql
SHOW BINLOG EVENTS IN 'mysql-bin.000123';
```

`Event_type` 里的 `Write_rows` / `Update_rows` / `Delete_rows` 是行事件，但一个事件可能包含多行，所以精确行数还是用 `mysqlbinlog -vv`。

## 6. 用 binlog 文件大小粗估

如果只拿到 binlog 文件大小，没有事件明细：

```text
平均 TPS ≈ binlog_bytes_per_second / 平均每行事件字节数
```

需要先采样一段 `mysqlbinlog -vv` 算平均每行事件字节数，否则误差很大。

## 7. 注意事项

- binlog 里包含所有库表，统计时要按表过滤。
- 一个大事务可能包含很多行，`transactions` 少不代表 row TPS 低。
- `UPDATE` 在 `binlog_row_image=FULL` 下会同时有 before/after 镜像，但 `### UPDATE` 块仍然按行计数。
- DDL 是 `Query` 事件，不计入 row TPS。
- 如果 binlog 是 `STATEMENT` 格式，只能数 SQL 语句，不能准确数行。
- 如果 binlog 被压缩或加密，先解密/解压。
- 业务 TPS 还要看一个业务事务改了几行；row TPS 通常大于业务 TPS。

## 8. 对你的场景

之前按 10MB/天 GZ 全量包增速估算，日均 insert 只有个位数 TPS；但**更新频率**用备份大小看不出来，必须看 binlog。  
把一天的 binlog 解码后跑 `scripts/binlog_tps.py`，就能得到真实的 insert/update/delete 行数和峰值 TPS。
