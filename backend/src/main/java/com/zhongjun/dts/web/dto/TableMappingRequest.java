package com.zhongjun.dts.web.dto;

import jakarta.validation.constraints.NotBlank;

public record TableMappingRequest(
        @NotBlank String sourceDatabase,
        @NotBlank String sourceTable,
        @NotBlank String targetDatabase,
        @NotBlank String targetTable,
        String filterCondition,
        String keyColumns,
        Boolean enabled
) {
}
