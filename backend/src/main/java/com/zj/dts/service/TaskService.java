package com.zj.dts.service;

import com.zj.dts.common.ApiException;
import com.zj.dts.config.DtsProperties;
import com.zj.dts.domain.*;
import com.zj.dts.repository.DataSourceRepository;
import com.zj.dts.repository.SyncTaskRepository;
import com.zj.dts.repository.TaskRunRepository;
import com.zj.dts.runner.PipelineRunner;
import com.zj.dts.web.dto.ColumnInfo;
import com.zj.dts.web.dto.TableMappingRequest;
import com.zj.dts.web.dto.TableMappingResponse;
import com.zj.dts.web.dto.TaskRequest;
import com.zj.dts.web.dto.TaskResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

@Service
public class TaskService {

    private final SyncTaskRepository taskRepository;
    private final DataSourceRepository dataSourceRepository;
    private final TaskRunRepository runRepository;
    private final DataSourceService dataSourceService;
    private final PipelineYamlBuilder yamlBuilder;
    private final MysqlSqlBuilder mysqlSqlBuilder;
    private final PipelineRunner runner;
    private final DtsProperties properties;

    public TaskService(SyncTaskRepository taskRepository,
                       DataSourceRepository dataSourceRepository,
                       TaskRunRepository runRepository,
                       DataSourceService dataSourceService,
                       PipelineYamlBuilder yamlBuilder,
                       MysqlSqlBuilder mysqlSqlBuilder,
                       PipelineRunner runner,
                       DtsProperties properties) {
        this.taskRepository = taskRepository;
        this.dataSourceRepository = dataSourceRepository;
        this.runRepository = runRepository;
        this.dataSourceService = dataSourceService;
        this.yamlBuilder = yamlBuilder;
        this.mysqlSqlBuilder = mysqlSqlBuilder;
        this.runner = runner;
        this.properties = properties;
    }

    public List<TaskResponse> list() {
        return taskRepository.findAllByOrderByIdDesc().stream().map(this::toResponse).toList();
    }

    public TaskResponse get(Long id) {
        return toResponse(find(id));
    }

    public SyncTaskEntity find(Long id) {
        return taskRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "同步任务不存在: " + id));
    }

    @Transactional
    public TaskResponse create(TaskRequest request) {
        SyncTaskEntity task = new SyncTaskEntity();
        apply(task, request);
        return toResponse(taskRepository.save(task));
    }

    @Transactional
    public TaskResponse update(Long id, TaskRequest request) {
        SyncTaskEntity task = find(id);
        if (task.getStatus() == TaskStatus.RUNNING || task.getStatus() == TaskStatus.STARTING) {
            throw new ApiException("任务运行中，请先停止再修改");
        }
        apply(task, request);
        return toResponse(taskRepository.save(task));
    }

    @Transactional
    public void delete(Long id) {
        SyncTaskEntity task = find(id);
        if (task.getStatus() == TaskStatus.RUNNING || task.getStatus() == TaskStatus.STARTING) {
            throw new ApiException("任务运行中，请先停止再删除");
        }
        taskRepository.delete(task);
    }

    private void apply(SyncTaskEntity task, TaskRequest request) {
        DataSourceEntity source = dataSourceRepository.findById(request.sourceId())
                .orElseThrow(() -> new ApiException("源数据源不存在: " + request.sourceId()));
        DataSourceEntity target = dataSourceRepository.findById(request.targetId())
                .orElseThrow(() -> new ApiException("目标数据源不存在: " + request.targetId()));
        if (!source.getType().isSource()) {
            throw new ApiException("源端只支持 MySQL / SQL Server");
        }
        if (source.getType() == DbType.SQLSERVER && request.startupMode() == StartupMode.SPECIFIC_OFFSET) {
            throw new ApiException("SQL Server 不支持按 binlog file/pos 启动，请使用全量+增量、最新位点或时间戳");
        }
        if (source.getType() == DbType.SQLSERVER && request.autoNewTables()) {
            throw new ApiException("SQL Server 首版暂不支持运行中新表自动发现；已有表可以正常同步");
        }
        if (source.getType() == DbType.SQLSERVER) {
            long dbCount = request.tableMappings().stream()
                    .map(TableMappingRequest::sourceDatabase).distinct().count();
            if (dbCount > 1) {
                throw new ApiException("SQL Server 源只支持单个固定数据库，请把所有表放在同一个库下");
            }
        }
        if (request.sourceId().equals(request.targetId())) {
            throw new ApiException("源和目标不能是同一个数据源");
        }
        if (!target.getType().isTarget()) {
            throw new ApiException("目标端只支持 Doris / StarRocks / MySQL");
        }
        if (target.getType().isJdbcTarget()) {
            if (source.getType() != DbType.MYSQL) {
                throw new ApiException("MySQL 目标当前只支持 MySQL → MySQL（SQL Server 源请用 Doris / StarRocks 目标）");
            }
            if (request.autoNewTables()) {
                throw new ApiException("MySQL 目标不支持运行中新表自动发现，请关闭后重试");
            }
        }

        task.setName(request.name().trim());
        task.setSourceId(request.sourceId());
        task.setTargetId(request.targetId());
        task.setStartupMode(request.startupMode());
        task.setBinlogFile(blankToNull(request.binlogFile()));
        task.setBinlogPos(request.binlogPos());
        task.setGtidSet(blankToNull(request.gtidSet()));
        task.setStartTimestampMs(request.startTimestampMs());
        task.setParallelism(request.parallelism());
        task.setCheckpointIntervalMs(request.checkpointIntervalMs());
        task.setSchemaChangeBehavior(request.schemaChangeBehavior());
        task.setAutoCreateTable(request.autoCreateTable());
        task.setRebuildTargetTable(request.rebuildTargetTable());
        task.setAutoAddColumn(request.autoAddColumn());
        task.setAutoDropColumn(request.autoDropColumn());
        task.setAutoAlterColumnType(request.autoAlterColumnType());
        task.setAutoRenameColumn(request.autoRenameColumn());
        task.setAllowDropTable(request.allowDropTable());
        task.setAutoNewTables(request.autoNewTables());
        task.setNewTableTargetDatabase(blankToNull(request.newTableTargetDatabase()));
        task.setNewTablePrefix(blankToNull(request.newTablePrefix()));
        task.setNewTableSuffix(blankToNull(request.newTableSuffix()));
        if (target.getType().isJdbcTarget()) {
            // MySQL 目标走 SQL 作业，不做 DDL 同步（加列/改列/删列/删表）
            task.setAutoAddColumn(false);
            task.setAutoDropColumn(false);
            task.setAutoAlterColumnType(false);
            task.setAutoRenameColumn(false);
            task.setAllowDropTable(false);
        }

        task.getTableMappings().clear();
        for (TableMappingRequest mapping : request.tableMappings()) {
            TableMappingEntity entity = new TableMappingEntity();
            entity.setSourceDatabase(mapping.sourceDatabase().trim());
            entity.setSourceTable(mapping.sourceTable().trim());
            entity.setTargetDatabase(mapping.targetDatabase().trim());
            entity.setTargetTable(mapping.targetTable().trim());
            entity.setFilterCondition(blankToNull(mapping.filterCondition()));
            entity.setKeyColumns(blankToNull(mapping.keyColumns()));
            entity.setEnabled(mapping.enabled() == null || mapping.enabled());
            task.getTableMappings().add(entity);
        }
        applyFilterSafety(source, task);
    }

    /**
     * A batch filter such as tenant_id = 1001 is often applied to every selected
     * table, but some tables (tenant dictionary, global config, ...) do not have
     * that column. Drop the filter for those tables instead of failing the job.
     */
    private void applyFilterSafety(DataSourceEntity source, SyncTaskEntity task) {
        for (TableMappingEntity mapping : task.getTableMappings()) {
            String filter = mapping.getFilterCondition();
            if (filter == null || filter.isBlank()) {
                mapping.setFilterSkipped(false);
                continue;
            }
            String column = firstFilterColumn(filter);
            if (column == null) continue;
            try {
                List<ColumnInfo> columns = dataSourceService.listColumns(
                        source.getId(), mapping.getSourceDatabase(), mapping.getSourceTable());
                boolean exists = columns.stream().anyMatch(c -> c.name().equalsIgnoreCase(column));
                if (!exists) {
                    mapping.setFilterSkipped(true);
                    mapping.setFilterCondition(null);
                }
            } catch (Exception ignored) {
                // Metadata failure should not block saving the task; the pipeline builder
                // performs the same check again before submitting.
            }
        }
    }

    private String firstFilterColumn(String filter) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                "^\\s*`?([A-Za-z_][A-Za-z0-9_]*)`?\\s*(=|>=|<=|>|<|IN\\b|LIKE\\b|IS\\b)",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(filter);
        return matcher.find() ? matcher.group(1) : null;
    }

    @Transactional(noRollbackFor = ApiException.class)
    public TaskResponse start(Long id) {
        SyncTaskEntity task = find(id);
        if (task.getStatus() == TaskStatus.RUNNING || task.getStatus() == TaskStatus.STARTING) {
            throw new ApiException("任务已经在运行");
        }
        DataSourceEntity source = dataSourceService.find(task.getSourceId());
        DataSourceEntity target = dataSourceService.find(task.getTargetId());
        try {
            // MySQL 目标没有 pipeline sink（Flink CDC 只提供 MySQL source），改走 Flink SQL 作业。
            boolean sqlMode = target.getType().isJdbcTarget();
            String artifact = sqlMode
                    ? mysqlSqlBuilder.build(task, source, target)
                    : yamlBuilder.build(task, source, target);
            Path dir = Path.of(properties.getPipelineDir());
            Files.createDirectories(dir);
            Path file = dir.resolve("task-" + task.getId() + (sqlMode ? ".sql" : ".yaml"));
            Files.writeString(file, artifact);
            trySetOwnerOnly(file);

            List<String> createdDatabases = ensureTargetDatabases(task, target);
            if (task.isRebuildTargetTable() && !task.isAutoCreateTable()) {
                throw new ApiException("重建目标表需要同时开启自动建表");
            }
            int rebuiltTables = task.isRebuildTargetTable() ? dropTargetTables(task, target) : 0;
            if (sqlMode && task.isAutoCreateTable()) {
                mysqlSqlBuilder.createTargetTables(task, source, target);
            }
            task.setPipelineYaml(artifact);
            PipelineRunner.RunnerHandle handle = runner.start(task, file.toString(), artifact);
            task.setStatus(TaskStatus.RUNNING);
            task.setFlinkJobId(handle.jobId());
            task.setLastError(null);
            task.setStartedAt(Instant.now());
            task.setStoppedAt(null);
            // 一次性恢复位点只对本次启动有效
            task.setResumeTimestampMs(null);
            taskRepository.save(task);

            closeRuns(task.getId(), RunStatus.STOPPED, "被新的运行替换");
            TaskRunEntity run = new TaskRunEntity();
            run.setTaskId(task.getId());
            run.setStatus(RunStatus.RUNNING);
            run.setFlinkJobId(handle.jobId());
            String created = createdDatabases.isEmpty() ? "" : "已创建目标库 " + String.join(", ", createdDatabases) + "; ";
            String rebuilt = rebuiltTables > 0 ? "已删除目标表 " + rebuiltTables + " 张; " : "";
            String mode = sqlMode ? "MySQL 目标使用 Flink SQL（mysql-cdc → jdbc）; " : "";
            run.setMessage(created + rebuilt + mode + handle.message());
            run.setStartedAt(Instant.now());
            runRepository.save(run);
            return toResponse(task);
        } catch (ApiException e) {
            markFailed(task, e.getMessage());
            throw e;
        } catch (Exception e) {
            markFailed(task, e.getMessage());
            throw new ApiException("启动任务失败: " + e.getMessage());
        }
    }

    /** 启动前删除映射中的目标表，交给 sink 按当前 schema 重建。 */
    private int dropTargetTables(SyncTaskEntity task, DataSourceEntity target) {
        if (!target.getType().isTarget()) {
            return 0;
        }
        List<TableMappingEntity> tables = task.getTableMappings().stream()
                .filter(TableMappingEntity::isEnabled)
                .toList();
        int count = 0;
        try (Connection connection = dataSourceService.openConnection(target, null);
             Statement statement = connection.createStatement()) {
            for (TableMappingEntity table : tables) {
                String database = table.getTargetDatabase();
                String tableName = table.getTargetTable();
                if (database == null || database.isBlank() || tableName == null || tableName.isBlank()) {
                    continue;
                }
                String sql = "DROP TABLE IF EXISTS `" + database.replace("`", "``") + "`.`"
                        + tableName.replace("`", "``") + "`";
                statement.execute(sql);
                count++;
            }
        } catch (Exception e) {
            throw new ApiException("删除目标表失败: " + e.getMessage());
        }
        return count;
    }

    /** 目标库不存在时自动创建（Doris/StarRocks/MySQL，账号需有建库权限）。 */
    private List<String> ensureTargetDatabases(SyncTaskEntity task, DataSourceEntity target) {
        if (!target.getType().isTarget()) {
            return List.of();
        }
        List<String> databases = task.getTableMappings().stream()
                .filter(TableMappingEntity::isEnabled)
                .map(TableMappingEntity::getTargetDatabase)
                .filter(db -> db != null && !db.isBlank())
                .distinct()
                .toList();
        if (databases.isEmpty()) {
            return List.of();
        }
        List<String> created = new ArrayList<>();
        try (Connection connection = dataSourceService.openConnection(target, null)) {
            for (String database : databases) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "SELECT 1 FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = ?")) {
                    ps.setString(1, database);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            continue;
                        }
                    }
                }
                String escaped = database.replace("`", "``");
                try (Statement statement = connection.createStatement()) {
                    statement.execute("CREATE DATABASE IF NOT EXISTS `" + escaped + "`");
                }
                created.add(database);
            }
        } catch (Exception e) {
            throw new ApiException("创建目标库失败: " + e.getMessage());
        }
        return created;
    }

    private void markFailed(SyncTaskEntity task, String message) {
        task.setStatus(TaskStatus.FAILED);
        task.setLastError(message);
        taskRepository.save(task);
        closeRuns(task.getId(), RunStatus.FAILED, message);
    }

    /** 关闭某任务所有未结束的运行记录，避免运行记录长期停在 RUNNING。 */
    private void closeRuns(Long taskId, RunStatus status, String message) {
        List<TaskRunEntity> active = runRepository.findByTaskIdAndStatusIn(
                taskId, List.of(RunStatus.STARTING, RunStatus.RUNNING));
        for (TaskRunEntity run : active) {
            run.setStatus(status);
            run.setStoppedAt(Instant.now());
            if (message != null) {
                run.setMessage(message);
            }
            runRepository.save(run);
        }
    }

    @Transactional
    public TaskResponse stop(Long id) {
        SyncTaskEntity task = find(id);
        runner.stop(task);
        task.setStatus(TaskStatus.STOPPED);
        task.setStoppedAt(Instant.now());
        taskRepository.save(task);
        closeRuns(id, RunStatus.STOPPED, "任务已停止");
        return toResponse(task);
    }

    public String previewYaml(Long id) {
        SyncTaskEntity task = find(id);
        return mask(yamlBuilder.build(task, dataSourceService.find(task.getSourceId()), dataSourceService.find(task.getTargetId())));
    }

    public TaskResponse toResponse(SyncTaskEntity task) {
        String sourceName = dataSourceRepository.findById(task.getSourceId()).map(DataSourceEntity::getName).orElse("-");
        String targetName = dataSourceRepository.findById(task.getTargetId()).map(DataSourceEntity::getName).orElse("-");
        List<TableMappingResponse> mappings = task.getTableMappings().stream()
                .map(t -> new TableMappingResponse(t.getId(), t.getSourceDatabase(), t.getSourceTable(),
                        t.getTargetDatabase(), t.getTargetTable(), t.getFilterCondition(), t.getKeyColumns(),
                        t.isEnabled(), t.isFilterSkipped()))
                .toList();
        return new TaskResponse(
                task.getId(), task.getName(), task.getSourceId(), sourceName, task.getTargetId(), targetName,
                task.getStartupMode(), task.getBinlogFile(), task.getBinlogPos(), task.getGtidSet(),
                task.getStartTimestampMs(), task.getParallelism(), task.getCheckpointIntervalMs(),
                task.getSchemaChangeBehavior(), task.isAutoCreateTable(), task.isAutoAddColumn(),
                task.isAutoDropColumn(), task.isAutoAlterColumnType(), task.isAutoRenameColumn(),
                task.isAllowDropTable(), task.isAutoNewTables(), task.getNewTableTargetDatabase(),
                task.getNewTablePrefix(), task.getNewTableSuffix(), task.isRebuildTargetTable(),
                task.getStatus(), task.getFlinkJobId(), task.getLastError(),
                mask(task.getPipelineYaml()), task.getCreatedAt(), task.getUpdatedAt(),
                task.getStartedAt(), task.getStoppedAt(), mappings);
    }

    private String mask(String yaml) {
        if (yaml == null) return null;
        return yaml.replaceAll("(?m)^(\\s*password:\\s*).*$", "$1\"******\"");
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void trySetOwnerOnly(Path file) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(file, perms);
        } catch (Exception ignored) {
        }
    }
}
