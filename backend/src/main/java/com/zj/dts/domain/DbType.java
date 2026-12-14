package com.zj.dts.domain;

public enum DbType {
    MYSQL,
    SQLSERVER,
    DORIS,
    STARROCKS;

    public boolean isMysqlProtocol() {
        return this == MYSQL || this == DORIS || this == STARROCKS;
    }

    public boolean isSqlServer() {
        return this == SQLSERVER;
    }

    public boolean isSource() {
        return this == MYSQL || this == SQLSERVER;
    }

    public boolean isOlap() {
        return this == DORIS || this == STARROCKS;
    }

    /**
     * MySQL 目标走 Flink SQL（mysql-cdc source + jdbc sink），
     * 因为 Flink CDC 的 pipeline connector 只有 MySQL source，没有 MySQL sink。
     */
    public boolean isJdbcTarget() {
        return this == MYSQL;
    }

    public boolean isTarget() {
        return isOlap() || isJdbcTarget();
    }
}
