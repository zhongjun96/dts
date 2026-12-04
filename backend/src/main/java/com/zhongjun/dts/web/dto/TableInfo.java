package com.zhongjun.dts.web.dto;

public record TableInfo(
        String name,
        Long rows,
        String engine,
        String comment
) {
}
