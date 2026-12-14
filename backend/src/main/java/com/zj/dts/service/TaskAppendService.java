package com.zj.dts.service;

import com.zj.dts.common.ApiException;
import com.zj.dts.domain.DataSourceEntity;
import com.zj.dts.domain.DbType;
import com.zj.dts.domain.SyncTaskEntity;
import com.zj.dts.domain.TableMappingEntity;
import com.zj.dts.domain.TaskStatus;
import com.zj.dts.domain.StartupMode;
import com.zj.dts.repository.SyncTaskRepository;
import com.zj.dts.web.dto.AppendRequest;
import com.zj.dts.web.dto.AppendStatusResponse;
import com.zj.dts.web.dto.TableMappingRequest;
import com.zj.dts.web.dto.TaskProgressResponse;
import com.zj.dts.web.dto.TaskRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * 追加表流程：
 * 1. 暂停原任务，记录暂停时间；
 * 2. 为新表创建一个临时任务，做一次全量快照；
 * 3. 临时任务快照完成、停止；
 * 4. 把新表合并进原任务，原任务从暂停时间点继续增量。
 */
@Service
public class TaskAppendService {

    private static final Logger log = LoggerFactory.getLogger(TaskAppendService.class);

    private final TaskService taskService;
    private final SyncTaskRepository taskRepository;
    private final TaskProgressService progressService;
    private final DataSourceService dataSourceService;

    public TaskAppendService(TaskService taskService,
                             SyncTaskRepository taskRepository,
                             TaskProgressService progressService,
                             DataSourceService dataSourceService) {
        this.taskService = taskService;
        this.taskRepository = taskRepository;
        this.progressService = progressService;
        this.dataSourceService = dataSourceService;
    }

    public AppendStatusResponse start(Long taskId, AppendRequest request) {
        SyncTaskEntity original = find(taskId);
        if ("RUNNING".equals(original.getAppendStatus())) {
            throw new ApiException("已有追加表流程正在进行");
        }
        if (original.isRebuildTargetTable()) {
            throw new ApiException("追加表不支持勾选「重建目标表」，请先取消该选项");
        }
        DataSourceEntity target = dataSourceService.find(original.getTargetId());
        if (target.getType() == DbType.MYSQL) {
            throw new ApiException("MySQL 目标使用 Flink SQL 模式，暂不支持追加表；请新建任务同步新表");
        }
        List<TableMappingRequest> newMappings = request.tableMappings();
        validateNewMappings(original, newMappings);

        if (original.getStatus() != TaskStatus.RUNNING) {
            throw new ApiException("只有运行中的增量任务才能追加表；请先完成原任务全量同步");
        }
        TaskProgressResponse progress = progressService.progress(taskId);
        if (progress == null || !"INCREMENTAL".equals(progress.phase())) {
            throw new ApiException("原任务还没有进入增量阶段，不能安全追加表");
        }
        Long checkpointMs = progressService.latestCompletedCheckpointMs(original.getFlinkJobId());
        if (checkpointMs == null) {
            throw new ApiException("原任务还没有完成的 checkpoint，不能安全追加表");
        }
        // 以最近一次已完成 checkpoint 为恢复下界：checkpoint 之前的状态已在目标端，
        // 从 checkpoint 时间重放会覆盖 checkpoint 之后可能未落库的变更，重复部分幂等。
        long resumeFrom = Math.max(0L, checkpointMs - 5_000L);
        taskService.stop(taskId);
        original = find(taskId);
        original.setAppendStatus("RUNNING");
        original.setAppendPauseAtMs(resumeFrom);
        original.setAppendMessage("正在创建追加临时任务");
        taskRepository.save(original);

        Long tempId;
        try {
            TaskRequest tempRequest = tempRequest(original, newMappings);
            tempId = taskService.create(tempRequest).id();
            original.setAppendTempTaskId(tempId);
            original.setAppendMessage("临时任务已创建，正在同步新表");
            taskRepository.save(original);
            taskService.start(tempId);
        } catch (Exception e) {
            original = find(taskId);
            original.setAppendStatus("FAILED");
            original.setAppendMessage("创建/启动临时任务失败: " + e.getMessage());
            taskRepository.save(original);
            throw new ApiException("追加表失败: " + e.getMessage());
        }

        Long finalTempId = tempId;
        CompletableFuture.runAsync(() -> waitAndFinish(taskId, finalTempId, resumeFrom));
        return status(taskId);
    }

    public AppendStatusResponse status(Long taskId) {
        SyncTaskEntity task = find(taskId);
        return new AppendStatusResponse(task.getId(), task.getAppendStatus(), task.getAppendTempTaskId(),
                task.getAppendPauseAtMs(), task.getAppendMessage());
    }

    public AppendStatusResponse cancel(Long taskId) {
        SyncTaskEntity task = find(taskId);
        Long tempId = task.getAppendTempTaskId();
        if (tempId != null) {
            try {
                taskService.stop(tempId);
            } catch (Exception e) {
                log.warn("stop append temp task {} failed: {}", tempId, e.getMessage());
            }
        }
        task.setAppendStatus("FAILED");
        task.setAppendMessage("追加表已取消");
        task.setAppendTempTaskId(null);
        taskRepository.save(task);
        return status(taskId);
    }

    private void waitAndFinish(Long originalId, Long tempId, long pauseAt) {
        long deadline = System.currentTimeMillis() + 12 * 60 * 60 * 1000L;
        try {
            while (System.currentTimeMillis() < deadline) {
                SyncTaskEntity temp = taskRepository.findById(tempId).orElse(null);
                if (temp == null) {
                    fail(originalId, "临时任务不存在");
                    return;
                }
                if (temp.getStatus() == TaskStatus.FAILED || temp.getStatus() == TaskStatus.STOPPED) {
                    fail(originalId, "临时任务已失败/停止: " + (temp.getLastError() == null ? temp.getStatus().name() : temp.getLastError()));
                    return;
                }
                TaskProgressResponse progress = progressService.progress(tempId);
                if (progress != null) {
                    boolean snapshotDone = "FINISHED".equals(progress.flinkState())
                            || "INCREMENTAL".equals(progress.phase())
                            || (progress.snapshotPercent() != null && progress.snapshotPercent() >= 99.5);
                    if (snapshotDone) {
                        finish(originalId, tempId, pauseAt);
                        return;
                    }
                }
                Thread.sleep(10_000L);
            }
            fail(originalId, "临时任务超时（12 小时）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(originalId, "追加流程被中断");
        } catch (Exception e) {
            log.error("append flow failed", e);
            fail(originalId, "追加流程异常: " + e.getMessage());
        }
    }

    private void finish(Long originalId, Long tempId, long pauseAt) {
        try {
            taskService.stop(tempId);
            SyncTaskEntity original = find(originalId);
            List<TableMappingRequest> merged = new ArrayList<>(toRequests(original.getTableMappings()));
            SyncTaskEntity temp = taskRepository.findById(tempId).orElseThrow();
            merged.addAll(toRequests(temp.getTableMappings()));

            taskService.update(originalId, originalRequest(original, merged));
            original = find(originalId);
            original.setResumeTimestampMs(Math.max(0L, pauseAt));
            original.setAppendStatus("SUCCEEDED");
            original.setAppendMessage("追加完成，原任务已从暂停位点恢复");
            original.setAppendTempTaskId(null);
            taskRepository.save(original);
            taskService.start(originalId);
            try {
                taskService.delete(tempId);
            } catch (Exception e) {
                log.warn("delete append temp task {} failed: {}", tempId, e.getMessage());
            }
        } catch (Exception e) {
            log.error("finish append failed", e);
            fail(originalId, "恢复原任务失败: " + e.getMessage());
        }
    }

    private void fail(Long originalId, String message) {
        SyncTaskEntity task = taskRepository.findById(originalId).orElse(null);
        if (task == null) return;
        Long tempId = task.getAppendTempTaskId();
        if (tempId != null) {
            try {
                taskService.stop(tempId);
            } catch (Exception ignored) {
            }
        }
        task.setAppendStatus("FAILED");
        task.setAppendMessage(message);
        task.setAppendTempTaskId(null);
        taskRepository.save(task);
    }

    private void validateNewMappings(SyncTaskEntity original, List<TableMappingRequest> mappings) {
        Set<String> existing = new HashSet<>();
        for (TableMappingEntity mapping : original.getTableMappings()) {
            existing.add((mapping.getSourceDatabase() + "." + mapping.getSourceTable()).toLowerCase());
        }
        Set<String> keys = new HashSet<>();
        for (TableMappingRequest mapping : mappings) {
            String key = (mapping.sourceDatabase() + "." + mapping.sourceTable()).toLowerCase();
            if (existing.contains(key)) {
                throw new ApiException("表已在原任务中: " + mapping.sourceDatabase() + "." + mapping.sourceTable());
            }
            existing.add(key);
            if (mapping.enabled() == null || mapping.enabled()) {
                String keyColumns = mapping.keyColumns() == null ? "" : mapping.keyColumns().trim();
                if (!keyColumns.isEmpty()) {
                    keys.add(keyColumns.toLowerCase());
                }
            }
        }
        if (keys.size() > 1) {
            throw new ApiException("追加表只能使用同一种业务主键（uGUID 或 id）");
        }
    }

    private TaskRequest tempRequest(SyncTaskEntity original, List<TableMappingRequest> mappings) {
        String name = original.getName() + " [append " + System.currentTimeMillis() + "]";
        if (name.length() > 180) {
            name = name.substring(0, 180);
        }
        return new TaskRequest(
                name, original.getSourceId(), original.getTargetId(), StartupMode.SNAPSHOT,
                null, null, null, null,
                original.getParallelism(), original.getCheckpointIntervalMs(),
                original.getSchemaChangeBehavior(),
                true, original.isAutoAddColumn(), original.isAutoDropColumn(),
                original.isAutoAlterColumnType(), original.isAutoRenameColumn(),
                false, false, null, null, null,
                true, mappings);
    }

    private TaskRequest originalRequest(SyncTaskEntity original, List<TableMappingRequest> mappings) {
        return new TaskRequest(
                original.getName(), original.getSourceId(), original.getTargetId(), original.getStartupMode(),
                original.getBinlogFile(), original.getBinlogPos(), original.getGtidSet(),
                original.getStartTimestampMs(), original.getParallelism(), original.getCheckpointIntervalMs(),
                original.getSchemaChangeBehavior(),
                original.isAutoCreateTable(), original.isAutoAddColumn(), original.isAutoDropColumn(),
                original.isAutoAlterColumnType(), original.isAutoRenameColumn(), original.isAllowDropTable(),
                original.isAutoNewTables(), original.getNewTableTargetDatabase(),
                original.getNewTablePrefix(), original.getNewTableSuffix(),
                false, mappings);
    }

    private List<TableMappingRequest> toRequests(List<TableMappingEntity> mappings) {
        List<TableMappingRequest> result = new ArrayList<>();
        for (TableMappingEntity mapping : mappings) {
            result.add(new TableMappingRequest(
                    mapping.getSourceDatabase(), mapping.getSourceTable(),
                    mapping.getTargetDatabase(), mapping.getTargetTable(),
                    mapping.getFilterCondition(), mapping.getKeyColumns(), mapping.isEnabled()));
        }
        return result;
    }

    private SyncTaskEntity find(Long taskId) {
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new ApiException("任务不存在: " + taskId));
    }
}
