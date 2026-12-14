package com.zj.dts.web.dto;

public record TaskProgressResponse(
        Long taskId,
        String taskStatus,
        String flinkState,
        String phase,
        long snapshotRecords,
        Long snapshotTotal,
        Double snapshotPercent,
        long insertRecords,
        long updateRecords,
        long deleteRecords,
        Long lagMs,
        String message
) {
}
