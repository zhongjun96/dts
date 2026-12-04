package com.zhongjun.dts.web.dto;

import com.zhongjun.dts.domain.DbType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record DataSourceRequest(
        @NotBlank String name,
        @NotNull DbType type,
        @NotBlank String host,
        @Min(1) @Max(65535) int port,
        Integer httpPort,
        String databaseName,
        String username,
        String password,
        String jdbcParams
) {
}
