package com.yisen.dts.domain;

public enum DbType {
    MYSQL,
    DORIS,
    STARROCKS;

    public boolean isMysqlProtocol() {
        return this == MYSQL || this == DORIS || this == STARROCKS;
    }

    public boolean isOlap() {
        return this == DORIS || this == STARROCKS;
    }
}
