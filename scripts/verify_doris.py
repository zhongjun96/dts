#!/usr/bin/env python3
import json
import os
import subprocess
import time
import urllib.request

API = "http://127.0.0.1:18080/api"
MYSQL_CONTAINER = "dts-mysql-source"
MYSQL_PASSWORD = os.environ["MYSQL_ROOT_PASSWORD"]
DORIS_HOST = os.getenv("DORIS_HOST", "127.0.0.1")
DORIS_PORT = os.getenv("DORIS_PORT", "9030")


def run(cmd):
    return subprocess.run(cmd, shell=True, text=True, capture_output=True)


def source_sql(sql):
    cmd = (f"docker exec {MYSQL_CONTAINER} mariadb -uroot -p{MYSQL_PASSWORD} demo -N -B -e "
           f"{json.dumps(sql)}")
    r = run(cmd)
    if r.returncode != 0:
        raise RuntimeError(r.stderr.strip() or r.stdout.strip())
    return r.stdout.strip()


def doris_sql(sql):
    cmd = (f"docker exec {MYSQL_CONTAINER} mariadb -h {DORIS_HOST} -P {DORIS_PORT} -uroot -N -B -e "
           f"{json.dumps(sql)}")
    r = run(cmd)
    if r.returncode != 0:
        raise RuntimeError(r.stderr.strip() or r.stdout.strip())
    return r.stdout.strip()


def api(path, method="GET", body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(API + path, data=data, method=method,
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.load(resp)


def wait_until(fn, timeout=180, interval=3, label=""):
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        try:
            value = fn()
            if value:
                return value
        except Exception as e:
            last = e
        time.sleep(interval)
    raise TimeoutError(f"timeout waiting {label}: {last}")


def main():
    print("== Doris connectivity")
    print("frontends:", doris_sql("SHOW FRONTENDS"))
    print("backends:", doris_sql("SHOW BACKENDS"))
    doris_sql("CREATE DATABASE IF NOT EXISTS ods")

    print("== source baseline")
    src_count = int(source_sql("SELECT COUNT(*) FROM orders WHERE tenant_id = 1001"))
    print("source tenant 1001 orders:", src_count)

    print("== start task 1")
    task = api("/tasks/1")
    if task["status"] == "RUNNING":
        api("/tasks/1/stop", "POST")
        time.sleep(2)
    started = api("/tasks/1/start", "POST")
    print("task status:", started["status"], "job:", started.get("flinkJobId"))

    wait_until(lambda: doris_sql("SELECT COUNT(*) FROM ods.orders") != "0",
               timeout=300, label="ods.orders snapshot")
    print("ods.orders rows:", doris_sql("SELECT COUNT(*) FROM ods.orders"))
    print("ods.orders tenants:", doris_sql("SELECT DISTINCT tenant_id FROM ods.orders"))
    print("ods.customers rows:", doris_sql("SELECT COUNT(*) FROM ods.customers"))
    print("ods.ddl_test rows:", doris_sql("SELECT COUNT(*) FROM ods.ddl_test"))
    print("ods.pre_t_001 rows:", doris_sql("SELECT COUNT(*) FROM ods.pre_t_001"))

    print("== insert / update / delete")
    source_sql("INSERT INTO orders (id,tenant_id,customer_id,order_no,amount,status,remark,created_at,updated_at) "
               "VALUES (9000001,1001,1,'TEST-9000001',123.45,1,JSON_OBJECT('test',1),NOW(3),NOW(3))")
    t0 = time.time()
    wait_until(lambda: doris_sql("SELECT COUNT(*) FROM ods.orders WHERE id=9000001") == "1",
               timeout=60, label="insert visible")
    print("insert latency seconds:", round(time.time() - t0, 2))

    source_sql("UPDATE orders SET amount=999.99, updated_at=NOW(3) WHERE id=9000001")
    wait_until(lambda: doris_sql("SELECT amount FROM ods.orders WHERE id=9000001") in ("999.99", "999.990"),
               timeout=60, label="update visible")
    print("update amount:", doris_sql("SELECT amount FROM ods.orders WHERE id=9000001"))

    source_sql("DELETE FROM orders WHERE id=9000001")
    wait_until(lambda: doris_sql("SELECT COUNT(*) FROM ods.orders WHERE id=9000001") == "0",
               timeout=60, label="delete visible")
    print("delete visible")

    source_sql("INSERT INTO orders (id,tenant_id,customer_id,order_no,amount,status,remark,created_at,updated_at) "
               "VALUES (9000002,1002,1,'TEST-9000002',1.00,1,NULL,NOW(3),NOW(3))")
    time.sleep(8)
    print("tenant 1002 leaked rows:", doris_sql("SELECT COUNT(*) FROM ods.orders WHERE id=9000002"))

    print("== DDL add column")
    source_sql("ALTER TABLE ddl_test ADD COLUMN extra VARCHAR(32) NULL")
    wait_until(lambda: "extra" in doris_sql("DESC ods.ddl_test"), timeout=90, label="add column")
    print("add column ok")

    print("== DDL modify type")
    source_sql("ALTER TABLE ddl_test MODIFY COLUMN amount DECIMAL(16,2)")
    time.sleep(8)
    print("target amount type:", doris_sql("SELECT COLUMN_TYPE FROM information_schema.COLUMNS "
                                           "WHERE TABLE_SCHEMA='ods' AND TABLE_NAME='ddl_test' AND COLUMN_NAME='amount'"))

    print("== DDL rename column")
    source_sql("ALTER TABLE ddl_test CHANGE COLUMN name name2 VARCHAR(64)")
    time.sleep(8)
    print("target columns:", doris_sql("SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION) "
                                       "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='ods' AND TABLE_NAME='ddl_test'"))

    print("== DDL drop column")
    source_sql("ALTER TABLE ddl_test DROP COLUMN extra")
    time.sleep(8)
    print("extra still exists:", "extra" in doris_sql("DESC ods.ddl_test"))

    print("== done")


if __name__ == "__main__":
    main()
