package com.zhongjun.dts.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhongjun.dts.config.DtsProperties;
import com.zhongjun.dts.domain.SyncTaskEntity;
import com.zhongjun.dts.domain.TaskStatus;
import com.zhongjun.dts.repository.SyncTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Service
public class TaskMonitor {

    private static final Logger log = LoggerFactory.getLogger(TaskMonitor.class);

    private final SyncTaskRepository taskRepository;
    private final DtsProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    public TaskMonitor(SyncTaskRepository taskRepository, DtsProperties properties, ObjectMapper objectMapper) {
        this.taskRepository = taskRepository;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelay = 15000)
    public void pollFlinkJobs() {
        for (SyncTaskEntity task : taskRepository.findAll()) {
            if (task.getStatus() != TaskStatus.RUNNING) continue;
            String jobId = task.getFlinkJobId();
            if (jobId == null || !jobId.matches("[0-9a-f]{32}")) continue;
            try {
                JsonNode job = get("/jobs/" + jobId);
                if (job == null) continue;
                String state = job.path("state").asText("");
                switch (state) {
                    case "FAILED", "CANCELED" -> {
                        task.setStatus(TaskStatus.FAILED);
                        task.setLastError(truncate(exception(jobId), 3000));
                        taskRepository.save(task);
                        log.warn("task {} flink job {} is {}", task.getId(), jobId, state);
                    }
                    case "FINISHED" -> {
                        task.setStatus(TaskStatus.STOPPED);
                        task.setLastError(null);
                        taskRepository.save(task);
                    }
                    case "RESTARTING" -> {
                        // keep RUNNING; the error is visible in Flink UI and will be captured on FAILED
                    }
                    default -> {
                    }
                }
            } catch (Exception e) {
                log.debug("poll flink job {} failed: {}", jobId, e.getMessage());
            }
        }
    }

    private JsonNode get(String path) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getFlink().getRestUrl() + path))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) return null;
            return objectMapper.readTree(response.body());
        } catch (Exception e) {
            return null;
        }
    }

    private String exception(String jobId) {
        JsonNode node = get("/jobs/" + jobId + "/exceptions");
        if (node == null) return "Flink job failed; check Flink UI";
        String root = node.path("root-exception").asText("");
        JsonNode all = node.path("all-exceptions");
        if (all.isArray()) {
            for (JsonNode item : all) {
                String text = item.path("exception").asText("");
                if (text.contains("no available backend")
                        || text.contains("Doris")
                        || text.contains("StarRocks")
                        || text.contains("Caused by")) {
                    return text;
                }
            }
            if (!all.isEmpty()) {
                String first = all.get(0).path("exception").asText("");
                if (!first.isBlank()) {
                    return root.isBlank() ? first : root + "\n\n" + first;
                }
            }
        }
        if (!root.isBlank()) return root;
        return "Flink job failed; check Flink UI";
    }

    private String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
