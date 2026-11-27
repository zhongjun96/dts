package com.yisen.dts.runner;

import com.yisen.dts.domain.SyncTaskEntity;

public interface PipelineRunner {

    RunnerHandle start(SyncTaskEntity task, String yamlPath, String yaml);

    void stop(SyncTaskEntity task);

    boolean isRunning(SyncTaskEntity task);

    record RunnerHandle(String jobId, String message) {
    }
}
