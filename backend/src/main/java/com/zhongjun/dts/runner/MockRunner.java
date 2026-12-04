package com.zhongjun.dts.runner;

import com.zhongjun.dts.domain.SyncTaskEntity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnProperty(name = "dts.runner.mode", havingValue = "mock", matchIfMissing = true)
public class MockRunner implements PipelineRunner {

    private final Map<Long, String> running = new ConcurrentHashMap<>();

    @Override
    public RunnerHandle start(SyncTaskEntity task, String yamlPath, String yaml) {
        String jobId = "mock-" + task.getId();
        running.put(task.getId(), jobId);
        return new RunnerHandle(jobId, "mock runner started, yaml=" + yamlPath);
    }

    @Override
    public void stop(SyncTaskEntity task) {
        running.remove(task.getId());
    }

    @Override
    public boolean isRunning(SyncTaskEntity task) {
        return running.containsKey(task.getId());
    }
}
