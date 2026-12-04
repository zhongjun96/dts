package com.zhongjun.dts.web.dto;

public record TableMappingResponse(
        Long id,
        String sourceDatabase,
        String sourceTable,
        String targetDatabase,
        String targetTable,
        String filterCondition,
        String keyColumns,
        boolean enabled,
        boolean filterSkipped
) {
}
