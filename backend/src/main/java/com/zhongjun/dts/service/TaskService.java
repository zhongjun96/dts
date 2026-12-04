package com.zhongjun.dts.service;

import com.zhongjun.dts.common.ApiException;
import com.zhongjun.dts.config.DtsProperties;
import com.zhongjun.dts.domain.*;
import com.zhongjun.dts.repository.DataSourceRepository;
import com.zhongjun.dts.repository.SyncTaskRepository;
import com.zhongjun.dts.repository.TaskRunRepository;
import com.zhongjun.dts.runner.PipelineRunner;
import com.zhongjun.dts.web.dto.ColumnInfo;
import com.zhongjun.dts.web.dto.TableMappingRequest;
import com.zhongjun.dts.web.dto.TableMappingResponse;
import com.zhongjun.dts.web.dto.TaskRequest;
import com.zhongjun.dts.web.dto.TaskResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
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
    private final PipelineRunner runner;
    private final DtsProperties properties;

    public TaskService(SyncTaskRepository taskRepository,
                       DataSourceRepository dataSourceRepository,
                       TaskRunRepository runRepository,
                       DataSourceService dataSourceService,
                       PipelineYamlBuilder yamlBuilder,
                       PipelineRunner runner,
                       DtsProperties properties) {
        this.taskRepository = taskRepository;
        this.dataSourceRepository = dataSourceRepository;
        this.runRepository = runRepository;
        this.dataSourceService = dataSourceService;
        this.yamlBuilder = yamlBuilder;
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
        task.setAutoAddColumn(request.autoAddColumn());
        task.setAutoDropColumn(request.autoDropColumn());
        task.setAutoAlterColumnType(request.autoAlterColumnType());
        task.setAutoRenameColumn(request.autoRenameColumn());
        task.setAllowDropTable(request.allowDropTable());
        task.setAutoNewTables(request.autoNewTables());
        task.setNewTableTargetDatabase(blankToNull(request.newTableTargetDatabase()));
        task.setNewTablePrefix(blankToNull(request.newTablePrefix()));
        task.setNewTableSuffix(blankToNull(request.newTableSuffix()));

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
            String yaml = yamlBuilder.build(task, source, target);
            Path dir = Path.of(properties.getPipelineDir());
            Files.createDirectories(dir);
            Path file = dir.resolve("task-" + task.getId() + ".yaml");
            Files.writeString(file, yaml);
            trySetOwnerOnly(file);

            task.setPipelineYaml(yaml);
            PipelineRunner.RunnerHandle handle = runner.start(task, file.toString(), yaml);
            task.setStatus(TaskStatus.RUNNING);
            task.setFlinkJobId(handle.jobId());
            task.setLastError(null);
            task.setStartedAt(Instant.now());
            task.setStoppedAt(null);
            taskRepository.save(task);

            TaskRunEntity run = new TaskRunEntity();
            run.setTaskId(task.getId());
            run.setStatus(RunStatus.RUNNING);
            run.setFlinkJobId(handle.jobId());
            run.setMessage(handle.message());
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

    private void markFailed(SyncTaskEntity task, String message) {
        task.setStatus(TaskStatus.FAILED);
        task.setLastError(message);
        taskRepository.save(task);
    }

    @Transactional
    public TaskResponse stop(Long id) {
        SyncTaskEntity task = find(id);
        runner.stop(task);
        task.setStatus(TaskStatus.STOPPED);
        task.setStoppedAt(Instant.now());
        taskRepository.save(task);
        runRepository.findTop50ByTaskIdOrderByIdDesc(id).stream().findFirst().ifPresent(run -> {
            run.setStatus(RunStatus.STOPPED);
            run.setStoppedAt(Instant.now());
            runRepository.save(run);
        });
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
                task.getNewTablePrefix(), task.getNewTableSuffix(), task.getStatus(), task.getFlinkJobId(), task.getLastError(),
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
