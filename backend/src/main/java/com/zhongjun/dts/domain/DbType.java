package com.zhongjun.dts.domain;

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
}
