package com.zj.dts.web.dto;

public record TableInfo(
        String name,
        Long rows,
        String engine,
        String comment,
        String uguidColumn,
        String idColumn
) {
}
