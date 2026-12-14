package com.zj.dts.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import com.zj.dts.common.ApiException;
import com.zj.dts.domain.DataSourceEntity;
import com.zj.dts.domain.DbType;
import com.zj.dts.domain.SchemaChangeBehavior;
import com.zj.dts.domain.StartupMode;
import com.zj.dts.domain.SyncTaskEntity;
import com.zj.dts.domain.TableMappingEntity;
import com.zj.dts.web.dto.ColumnInfo;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class PipelineYamlBuilder {

    private final ObjectMapper yaml = new ObjectMapper(new YAMLFactory()
            .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
            .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES)
            .enable(YAMLGenerator.Feature.LITERAL_BLOCK_STYLE));

    private final DataSourceService dataSourceService;

    public PipelineYamlBuilder(DataSourceService dataSourceService) {
        this.dataSourceService = dataSourceService;
    }

    public String build(SyncTaskEntity task, DataSourceEntity source, DataSourceEntity target) {
        if (target.getType() == DbType.MYSQL) {
            throw new ApiException("MySQL 目标端首版暂未接入 Flink CDC pipeline；请先选择 Doris 或 StarRocks 目标，MySQL→MySQL 将在下一阶段接入。");
        }
        List<TableMappingEntity> tables = task.getTableMappings().stream()
                .filter(TableMappingEntity::isEnabled)
                .toList();
        if (tables.isEmpty()) {
            throw new ApiException("至少需要一张启用的表映射");
        }

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("source", source(task, source, tables));
        root.put("sink", sink(task, target));
        root.put("pipeline", pipeline(task));

        List<Map<String, Object>> route = new ArrayList<>();
        Map<String, Map<String, Object>> transformByTable = new LinkedHashMap<>();
        for (TableMappingEntity table : tables) {
            String sourceTable = table.getSourceDatabase() + "." + table.getSourceTable();
            String targetTable = table.getTargetDatabase() + "." + table.getTargetTable();
            Map<String, Object> rule = new LinkedHashMap<>();
            rule.put("source-table", exact(sourceTable));
            rule.put("sink-table", targetTable);
            route.add(rule);

            boolean hasFilter = table.getFilterCondition() != null && !table.getFilterCondition().isBlank()
                    && filterColumnExists(source, table, table.getFilterCondition());
            String keyColumns = table.getKeyColumns() == null ? "" : table.getKeyColumns().trim();
            if (hasFilter || !keyColumns.isEmpty()) {
                Map<String, Object> transformRule = transformByTable.computeIfAbsent(sourceTable, k -> {
                    Map<String, Object> created = new LinkedHashMap<>();
                    // Transform selector uses the literal db.table form; escaping the dot
                    // can make the rule miss the table entirely in Flink CDC 3.6.
                    created.put("source-table", sourceTable);
                    created.put("projection", "*");
                    return created;
                });
                if (hasFilter) {
                    transformRule.put("filter", normalizeFilter(table.getFilterCondition().trim()));
                }
                if (!keyColumns.isEmpty()) {
                    // 源表没有物理主键时，用 transform 声明业务主键；Doris 自动建表会据此建 Unique Key。
                    transformRule.put("primary-keys", keyColumns);
                }
            }
        }
        if (task.isAutoNewTables() && source.getType() != DbType.SQLSERVER) {
            String targetDb = StringUtilFallback(task.getNewTableTargetDatabase(), tables.get(0).getTargetDatabase());
            String prefix = task.getNewTablePrefix() == null ? "" : task.getNewTablePrefix();
            String suffix = task.getNewTableSuffix() == null ? "" : task.getNewTableSuffix();
            for (String sourceDb : tables.stream().map(TableMappingEntity::getSourceDatabase).distinct().toList()) {
                Map<String, Object> catchAll = new LinkedHashMap<>();
                catchAll.put("source-table", sourceDb + ".\\..*");
                catchAll.put("sink-table", targetDb + "." + prefix + "<>" + suffix);
                catchAll.put("replace-symbol", "<>");
                route.add(catchAll);
            }
        }
        root.put("route", route);
        if (!transformByTable.isEmpty()) {
            root.put("transform", new ArrayList<>(transformByTable.values()));
        }

        try {
            return yaml.writeValueAsString(root);
        } catch (Exception e) {
            throw new ApiException("生成 pipeline YAML 失败: " + e.getMessage());
        }
    }

    private Map<String, Object> source(SyncTaskEntity task, DataSourceEntity source, List<TableMappingEntity> tables) {
        Map<String, Object> sourceMap = new LinkedHashMap<>();
        boolean sqlServer = source.getType() == DbType.SQLSERVER;
        sourceMap.put("type", sqlServer ? "sqlserver" : "mysql");
        sourceMap.put("hostname", source.getHost());
        sourceMap.put("port", source.getPort());
        sourceMap.put("username", source.getUsername());
        sourceMap.put("password", dataSourceService.password(source));
        sourceMap.put("tables", sourceTablePatterns(task, tables));
        if (!sqlServer) {
            sourceMap.put("server-id", serverId(task));
            sourceMap.put("scan.incremental.snapshot.chunk.size", 8192);
        } else {
            sourceMap.put("schema-change.enabled", false);
            sourceMap.put("jdbc.properties.encrypt", "false");
            sourceMap.put("jdbc.properties.trustServerCertificate", "true");
            // 表多、无主键表以 uGUID 切分时，默认 8096 行一个 chunk 会产生大量边界查询；
            // 放大 chunk、提高 fetch size，显著降低切分开销。
            sourceMap.put("scan.incremental.snapshot.chunk.size", 1_000_000);
            sourceMap.put("scan.snapshot.fetch.size", 8192);
            // 无主键表需要统一的快照切分列；只有所有启用表都配置了同一个业务主键列时才写。
            // 列名大小写在不同表里可能不同（uGUID / uGuid），按忽略大小写比较。
            List<String> keyColumns = tables.stream()
                    .map(table -> table.getKeyColumns() == null ? "" : table.getKeyColumns().trim())
                    .toList();
            boolean allHaveKey = !keyColumns.isEmpty() && keyColumns.stream().noneMatch(String::isEmpty);
            boolean sameKey = keyColumns.stream().map(String::toLowerCase).distinct().count() == 1;
            if (allHaveKey && sameKey) {
                sourceMap.put("scan.incremental.snapshot.chunk.key-column", keyColumns.get(0));
            }
        }
        sourceMap.put("connection.pool.size", 8);
        if (task.isAutoNewTables() && !sqlServer) {
            sourceMap.put("scan.binlog.newly-added-table.enabled", true);
        }

        // 追加表流程使用一次性位点：优先于任务本身的启动模式，启动成功后由 TaskService 清空。
        if (task.getResumeTimestampMs() != null) {
            sourceMap.put("scan.startup.mode", "timestamp");
            sourceMap.put("scan.startup.timestamp-millis", task.getResumeTimestampMs());
        } else {
            sourceMap.put("scan.startup.mode", startupMode(task));
            switch (task.getStartupMode()) {
                case SPECIFIC_OFFSET -> {
                    if (task.getGtidSet() != null && !task.getGtidSet().isBlank()) {
                        sourceMap.put("scan.startup.specific-offset.gtid-set", task.getGtidSet().trim());
                    } else {
                        if (task.getBinlogFile() == null || task.getBinlogFile().isBlank() || task.getBinlogPos() == null) {
                            throw new ApiException("指定 POS 启动需要填写 binlog file 和 pos，或 GTID set");
                        }
                        sourceMap.put("scan.startup.specific-offset.file", task.getBinlogFile().trim());
                        sourceMap.put("scan.startup.specific-offset.pos", task.getBinlogPos());
                    }
                }
                case TIMESTAMP -> {
                    if (task.getStartTimestampMs() == null) {
                        throw new ApiException("按时间戳启动需要填写 startTimestampMs");
                    }
                    sourceMap.put("scan.startup.timestamp-millis", task.getStartTimestampMs());
                }
                default -> {
                }
            }
        }
        return sourceMap;
    }

    private Map<String, Object> sink(SyncTaskEntity task, DataSourceEntity target) {
        Map<String, Object> sink = new LinkedHashMap<>();
        sink.put("type", target.getType() == DbType.DORIS ? "doris" : "starrocks");
        sink.put("fenodes", dataSourceService.httpEndpoint(target));
        sink.put("username", target.getUsername());
        sink.put("password", dataSourceService.password(target));
        sink.put("table.create.properties.replication_num", "1");

        List<String> include = new ArrayList<>();
        if (task.isAutoCreateTable()) include.add("create.table");
        if (task.isAutoAddColumn()) include.add("add.column");
        if (task.isAutoDropColumn()) include.add("drop.column");
        if (task.isAutoAlterColumnType()) include.add("alter.column.type");
        if (task.isAutoRenameColumn()) include.add("rename.column");
        if (task.isAllowDropTable()) {
            include.add("drop.table");
            include.add("truncate.table");
        }
        if (!include.isEmpty()) {
            sink.put("include.schema.changes", include);
        }

        List<String> exclude = new ArrayList<>();
        if (!task.isAllowDropTable()) {
            exclude.add("drop.table");
            exclude.add("truncate.table");
        }
        if (!task.isAutoDropColumn()) exclude.add("drop.column");
        if (!task.isAutoAlterColumnType()) exclude.add("alter.column.type");
        if (!task.isAutoRenameColumn()) exclude.add("rename.column");
        if (!exclude.isEmpty()) {
            sink.put("exclude.schema.changes", exclude);
        }
        return sink;
    }

    private Map<String, Object> pipeline(SyncTaskEntity task) {
        Map<String, Object> pipeline = new LinkedHashMap<>();
        pipeline.put("name", "dts-task-" + (task.getId() == null ? "preview" : task.getId()));
        pipeline.put("parallelism", Math.max(1, task.getParallelism()));
        pipeline.put("schema.change.behavior", behavior(task.getSchemaChangeBehavior()));
        if (task.isAutoNewTables()) {
            pipeline.put("route-mode", "FIRST_MATCH");
        }
        return pipeline;
    }

    private String sourceTablePatterns(SyncTaskEntity task, List<TableMappingEntity> tables) {
        if (task.isAutoNewTables()) {
            return tables.stream()
                    .map(t -> t.getSourceDatabase() + ".\\..*")
                    .distinct()
                    .reduce((a, b) -> a + "," + b)
                    .orElse("");
        }
        return tables.stream()
                .map(t -> t.getSourceDatabase() + "." + t.getSourceTable())
                .distinct()
                .reduce((a, b) -> a + "," + b)
                .orElse("");
    }

    private String StringUtilFallback(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String behavior(SchemaChangeBehavior behavior) {
        return switch (behavior) {
            case EVOLVE -> "evolve";
            case TRY_EVOLVE -> "try_evolve";
            case LENIENT -> "lenient";
            case IGNORE -> "ignore";
        };
    }

    private String startupMode(SyncTaskEntity task) {
        return switch (task.getStartupMode()) {
            case INITIAL -> "initial";
            case LATEST_OFFSET -> "latest-offset";
            case SPECIFIC_OFFSET -> "specific-offset";
            case TIMESTAMP -> "timestamp";
            case SNAPSHOT -> "snapshot";
        };
    }

    private String serverId(SyncTaskEntity task) {
        long id = task.getId() == null ? 1 : Math.max(1, task.getId());
        int base = 5400 + (int) ((id % 400) * 10);
        return base + "-" + (base + 4);
    }

    private String exact(String table) {
        return table.replace(".", "\\.");
    }

    private boolean filterColumnExists(DataSourceEntity source, TableMappingEntity table, String filter) {
        String column = firstFilterColumn(filter);
        if (column == null) return true;
        try {
            List<ColumnInfo> columns = dataSourceService.listColumns(
                    source.getId(), table.getSourceDatabase(), table.getSourceTable());
            return columns.stream().anyMatch(c -> c.name().equalsIgnoreCase(column));
        } catch (Exception e) {
            // Do not silently drop a filter if metadata is temporarily unavailable.
            return true;
        }
    }

    private String firstFilterColumn(String filter) {
        Matcher matcher = Pattern.compile(
                "^\\s*`?([A-Za-z_][A-Za-z0-9_]*)`?\\s*(=|>=|<=|>|<|IN\\b|LIKE\\b|IS\\b)",
                Pattern.CASE_INSENSITIVE).matcher(filter);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * Flink CDC 3.6 transform equality on numeric columns currently evaluates
     * false (e.g. tenant_id = 1001). Range predicates work, so normalize the
     * common "column = number" form to an equivalent range.
     */
    private String normalizeFilter(String filter) {
        Matcher matcher = Pattern.compile("^([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(-?[0-9]+)$").matcher(filter);
        if (matcher.matches()) {
            String column = matcher.group(1);
            String value = matcher.group(2);
            return column + " >= " + value + " AND " + column + " <= " + value;
        }
        return filter;
    }
}
