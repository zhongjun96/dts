package com.zhongjun.dts.runner;

import com.zhongjun.dts.common.ApiException;
import com.zhongjun.dts.config.DtsProperties;
import com.zhongjun.dts.domain.SyncTaskEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@ConditionalOnProperty(name = "dts.runner.mode", havingValue = "flink-cdc")
public class ProcessRunner implements PipelineRunner {

    private static final Logger log = LoggerFactory.getLogger(ProcessRunner.class);
    private static final Pattern JOB_ID = Pattern.compile("Job ID:\\s*([0-9a-f]{32})");

    private final DtsProperties properties;
    private final Map<Long, Process> processes = new ConcurrentHashMap<>();

    public ProcessRunner(DtsProperties properties) {
        this.properties = properties;
    }

    @Override
    public RunnerHandle start(SyncTaskEntity task, String yamlPath, String yaml) {
        try {
            Path logDir = Path.of(properties.getLogDir());
            Files.createDirectories(logDir);
            File logFile = logDir.resolve("task-" + task.getId() + ".log").toFile();
            ProcessBuilder builder = new ProcessBuilder(
                    properties.getRunner().getCommand(),
                    String.valueOf(task.getId()),
                    yamlPath);
            builder.redirectErrorStream(true);
            builder.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile));
            Process process = builder.start();

            // Flink CDC CLI submits the job and exits. Give it a short window so
            // connection/config errors are surfaced in the Web instead of a false RUNNING.
            boolean exited = process.waitFor(15, TimeUnit.SECONDS);
            if (exited) {
                int code = process.exitValue();
                if (code != 0) {
                    throw new ApiException("Flink CDC 启动失败（exit=" + code + "）：" + tail(logFile, 14));
                }
                String jobId = parseJobId(logFile);
                return new RunnerHandle(jobId != null ? jobId : "submitted-" + task.getId(),
                        "Flink CDC job submitted. Check Flink UI at http://127.0.0.1:8081 and log " + logFile);
            }

            processes.put(task.getId(), process);
            long pid = process.pid();
            return new RunnerHandle("local-" + pid, "process started, pid=" + pid + ", log=" + logFile);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException("启动同步进程失败: " + e.getMessage());
        }
    }

    @Override
    public void stop(SyncTaskEntity task) {
        Process process = processes.remove(task.getId());
        if (process != null) {
            process.destroy();
            try {
                if (!process.waitFor(10, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        }
        cancelFlinkJob(task.getFlinkJobId());
        log.info("stopped task {}", task.getId());
    }

    private void cancelFlinkJob(String jobId) {
        if (jobId == null || !jobId.matches("[0-9a-f]{32}")) return;
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(java.time.Duration.ofSeconds(2))
                    .build();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getFlink().getRestUrl() + "/jobs/" + jobId + "?mode=cancel"))
                    .timeout(java.time.Duration.ofSeconds(5))
                    .method("PATCH", HttpRequest.BodyPublishers.noBody())
                    .build();
            client.send(request, HttpResponse.BodyHandlers.discarding());
        } catch (Exception e) {
            log.warn("cancel flink job {} failed: {}", jobId, e.getMessage());
        }
    }

    @Override
    public boolean isRunning(SyncTaskEntity task) {
        Process process = processes.get(task.getId());
        return process != null && process.isAlive();
    }

    private String parseJobId(File logFile) {
        try {
            List<String> lines = Files.readAllLines(logFile.toPath());
            for (int i = lines.size() - 1; i >= 0; i--) {
                Matcher matcher = JOB_ID.matcher(lines.get(i));
                if (matcher.find()) return matcher.group(1);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String tail(File file, int lines) {
        try {
            List<String> all = Files.readAllLines(file.toPath());
            int from = Math.max(0, all.size() - lines);
            return String.join("\n", all.subList(from, all.size()));
        } catch (Exception e) {
            return "(无法读取日志: " + e.getMessage() + ")";
        }
    }
}
