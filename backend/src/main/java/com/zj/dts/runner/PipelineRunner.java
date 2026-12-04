package com.zj.dts.runner;

import com.zj.dts.domain.SyncTaskEntity;

public interface PipelineRunner {

    RunnerHandle start(SyncTaskEntity task, String yamlPath, String yaml);

    void stop(SyncTaskEntity task);

    boolean isRunning(SyncTaskEntity task);

    record RunnerHandle(String jobId, String message) {
    }
}
