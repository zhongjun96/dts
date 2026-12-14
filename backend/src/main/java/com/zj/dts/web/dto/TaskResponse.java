package com.zj.dts.web.dto;

import com.zj.dts.domain.SchemaChangeBehavior;
import com.zj.dts.domain.StartupMode;
import com.zj.dts.domain.TaskStatus;

import java.time.Instant;
import java.util.List;

public record TaskResponse(
        Long id,
        String name,
        Long sourceId,
        String sourceName,
        Long targetId,
        String targetName,
        StartupMode startupMode,
        String binlogFile,
        Long binlogPos,
        String gtidSet,
        Long startTimestampMs,
        int parallelism,
        int checkpointIntervalMs,
        SchemaChangeBehavior schemaChangeBehavior,
        boolean autoCreateTable,
        boolean autoAddColumn,
        boolean autoDropColumn,
        boolean autoAlterColumnType,
        boolean autoRenameColumn,
        boolean allowDropTable,
        boolean autoNewTables,
        String newTableTargetDatabase,
        String newTablePrefix,
        String newTableSuffix,
        boolean rebuildTargetTable,
        TaskStatus status,
        String flinkJobId,
        String lastError,
        String pipelineYaml,
        Instant createdAt,
        Instant updatedAt,
        Instant startedAt,
        Instant stoppedAt,
        List<TableMappingResponse> tableMappings
) {
}
