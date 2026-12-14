package com.zj.dts.web.dto;

public record AppendStatusResponse(
        Long taskId,
        String status,
        Long tempTaskId,
        Long pauseAtMs,
        String message
) {
}
