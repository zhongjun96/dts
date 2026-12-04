package com.zhongjun.dts.web.dto;

public record ColumnInfo(
        String name,
        String dataType,
        String columnType,
        boolean nullable,
        boolean primaryKey,
        String defaultValue,
        int ordinal
) {
}
