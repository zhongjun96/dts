#!/usr/bin/env python3
"""Estimate row-change TPS from mysqlbinlog -vv output.

Usage:
  mysqlbinlog --base64-output=decode-rows -vv mysql-bin.000123 > /tmp/binlog.txt
  python3 scripts/binlog_tps.py /tmp/binlog.txt
  mysqlbinlog ... | python3 scripts/binlog_tps.py -

The input must be ROW format binlog decoded with -vv. Each row event has a
"### INSERT INTO", "### UPDATE" or "### DELETE FROM" block.
"""
import collections
import re
import sys
from datetime import datetime

TS_RE = re.compile(r"^#(\d{6})\s+(\d{1,2}:\d{2}:\d{2})")
TABLE_RE = re.compile(r"^### (?:INSERT INTO|UPDATE|DELETE FROM)\s+`?([^`.]+)`?\.`?([^`]+)`?")


def parse_time(text):
    return datetime.strptime(text, "%y%m%d %H:%M:%S")


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(1)

    path = sys.argv[1]
    stream = sys.stdin if path == "-" else open(path, "r", encoding="utf-8", errors="replace")

    inserts = updates = deletes = 0
    transactions = 0
    by_table = collections.Counter()
    by_minute = collections.Counter()
    first_ts = last_ts = None

    for line in stream:
        match = TS_RE.match(line)
        if match:
            ts = parse_time(f"{match.group(1)} {match.group(2)}")
            first_ts = first_ts or ts
            last_ts = ts
            continue

        if line.startswith("### INSERT INTO"):
            inserts += 1
        elif line.startswith("### UPDATE"):
            updates += 1
        elif line.startswith("### DELETE FROM"):
            deletes += 1
        elif line.startswith("Xid =") or line.startswith("# Xid ="):
            transactions += 1
        else:
            continue

        table = TABLE_RE.match(line)
        if table:
            by_table[f"{table.group(1)}.{table.group(2)}"] += 1
        if last_ts:
            by_minute[last_ts.strftime("%y%m%d %H:%M")] += 1

    if path != "-":
        stream.close()

    total = inserts + updates + deletes
    duration = (last_ts - first_ts).total_seconds() if first_ts and last_ts else 0
    avg_tps = total / duration if duration > 0 else 0
    peak_minute = max(by_minute.values()) if by_minute else 0
    peak_tps = peak_minute / 60 if peak_minute else 0

    print(f"insert rows : {inserts}")
    print(f"update rows : {updates}")
    print(f"delete rows : {deletes}")
    print(f"total rows  : {total}")
    print(f"transactions: {transactions}")
    print(f"window      : {first_ts} -> {last_ts} ({duration:.0f}s)")
    print(f"avg row TPS : {avg_tps:.2f}")
    print(f"peak minute : {peak_minute} rows -> {peak_tps:.2f} rows/s")
    if by_table:
        print("top tables:")
        for table, count in by_table.most_common(10):
            print(f"  {table}: {count}")


if __name__ == "__main__":
    main()
