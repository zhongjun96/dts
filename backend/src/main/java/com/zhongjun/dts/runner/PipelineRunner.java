package com.zhongjun.dts.runner;

import com.zhongjun.dts.domain.SyncTaskEntity;

public interface PipelineRunner {

    RunnerHandle start(SyncTaskEntity task, String yamlPath, String yaml);

    void stop(SyncTaskEntity task);

    boolean isRunning(SyncTaskEntity task);

    record RunnerHandle(String jobId, String message) {
    }
}
