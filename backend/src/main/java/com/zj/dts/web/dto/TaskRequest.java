package com.zj.dts.web.dto;

import com.zj.dts.domain.SchemaChangeBehavior;
import com.zj.dts.domain.StartupMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record TaskRequest(
        @NotBlank String name,
        @NotNull Long sourceId,
        @NotNull Long targetId,
        @NotNull StartupMode startupMode,
        String binlogFile,
        Long binlogPos,
        String gtidSet,
        Long startTimestampMs,
        @Min(1) @Max(64) int parallelism,
        @Min(1000) @Max(300000) int checkpointIntervalMs,
        @NotNull SchemaChangeBehavior schemaChangeBehavior,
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
        @NotEmpty @Valid List<TableMappingRequest> tableMappings
) {
}
