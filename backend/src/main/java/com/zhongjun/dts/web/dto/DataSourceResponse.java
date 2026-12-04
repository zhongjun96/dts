package com.zhongjun.dts.web.dto;

import com.zhongjun.dts.domain.DbType;

import java.time.Instant;

public record DataSourceResponse(
        Long id,
        String name,
        DbType type,
        String host,
        int port,
        Integer httpPort,
        String databaseName,
        String username,
        String jdbcParams,
        boolean hasPassword,
        Instant createdAt,
        Instant updatedAt
) {
}
