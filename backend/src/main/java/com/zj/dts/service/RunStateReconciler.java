package com.zj.dts.service;

import com.zj.dts.domain.RunStatus;
import com.zj.dts.domain.SyncTaskEntity;
import com.zj.dts.domain.TaskRunEntity;
import com.zj.dts.domain.TaskStatus;
import com.zj.dts.repository.SyncTaskRepository;
import com.zj.dts.repository.TaskRunRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * 容器/服务重启后 Flink 作业不会幸存，启动时把遗留的 RUNNING 状态清理掉，
 * 避免运行记录里出现多条一直“运行中”的旧记录。
 */
@Component
public class RunStateReconciler implements ApplicationRunner {

    private final SyncTaskRepository taskRepository;
    private final TaskRunRepository runRepository;

    public RunStateReconciler(SyncTaskRepository taskRepository, TaskRunRepository runRepository) {
        this.taskRepository = taskRepository;
        this.runRepository = runRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (TaskRunEntity run : runRepository.findByStatusIn(List.of(RunStatus.STARTING, RunStatus.RUNNING))) {
            run.setStatus(RunStatus.STOPPED);
            run.setStoppedAt(Instant.now());
            run.setMessage("服务重启，运行状态已重置");
            runRepository.save(run);
        }
        for (SyncTaskEntity task : taskRepository.findByStatusIn(List.of(TaskStatus.STARTING, TaskStatus.RUNNING))) {
            task.setStatus(TaskStatus.FAILED);
            task.setLastError("服务重启，任务状态已重置");
            task.setStoppedAt(Instant.now());
            taskRepository.save(task);
        }
    }
}
