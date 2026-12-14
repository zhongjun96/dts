package com.zj.dts.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zj.dts.common.ApiException;
import com.zj.dts.config.DtsProperties;
import com.zj.dts.domain.DataSourceEntity;
import com.zj.dts.domain.DbType;
import com.zj.dts.domain.SyncTaskEntity;
import com.zj.dts.domain.TableMappingEntity;
import com.zj.dts.repository.DataSourceRepository;
import com.zj.dts.repository.SyncTaskRepository;
import com.zj.dts.web.dto.TaskProgressResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 读取 Flink REST 里 CDC Source 的指标，给任务详情页展示全量进度和增量延迟。
 */
@Service
public class TaskProgressService {

    private static final Logger log = LoggerFactory.getLogger(TaskProgressService.class);
    private static final long TOTAL_ROWS_TTL_MS = 5 * 60 * 1000L;

    private final SyncTaskRepository taskRepository;
    private final DataSourceRepository dataSourceRepository;
    private final DataSourceService dataSourceService;
    private final DtsProperties properties;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    private final Map<String, CachedRows> rowsCache = new ConcurrentHashMap<>();

    public TaskProgressService(SyncTaskRepository taskRepository,
                               DataSourceRepository dataSourceRepository,
                               DataSourceService dataSourceService,
                               DtsProperties properties) {
        this.taskRepository = taskRepository;
        this.dataSourceRepository = dataSourceRepository;
        this.dataSourceService = dataSourceService;
        this.properties = properties;
    }

    public TaskProgressResponse progress(Long taskId) {
        SyncTaskEntity task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "任务不存在: " + taskId));
        String jobId = task.getFlinkJobId();
        if (jobId == null || jobId.isBlank()) {
            return empty(task, "任务还没有提交到 Flink");
        }
        if (task.getStatus() != com.zj.dts.domain.TaskStatus.RUNNING
                && task.getStatus() != com.zj.dts.domain.TaskStatus.STARTING) {
            // 已停止/失败的任务不再读 Flink，避免历史作业被清理后一直报 404。
            return empty(task, null);
        }
        try {
            DataSourceEntity target = dataSourceRepository.findById(task.getTargetId()).orElse(null);
            boolean sqlMode = target != null && target.getType().isJdbcTarget();
            JsonNode job = get("/jobs/" + jobId);
            String flinkState = job.path("state").asText(null);

            JsonNode vertices = job.path("vertices");
            String vertexId = null;
            for (JsonNode vertex : vertices) {
                String name = vertex.path("name").asText("");
                if (name.startsWith("Source")) {
                    vertexId = vertex.path("id").asText();
                    break;
                }
            }
            if (vertexId == null) {
                return empty(task, flinkState, "没有找到 Source 算子");
            }

            Metrics metrics = readMetrics(jobId, vertexId);
            Long total = totalRows(task);
            Double percent = null;
            if (total != null && total > 0) {
                percent = Math.min(100.0, metrics.snapshotRecords * 100.0 / total);
            }
            String phase;
            if (metrics.snapshotRecords == 0 && metrics.insertRecords == 0
                    && metrics.updateRecords == 0 && metrics.deleteRecords == 0) {
                phase = "WAITING";
            } else if (percent != null && percent < 99.5) {
                phase = "SNAPSHOT";
            } else {
                phase = "INCREMENTAL";
            }
            String message = "RUNNING".equalsIgnoreCase(flinkState) ? null : "Flink 作业状态: " + flinkState;
            if (sqlMode) {
                // SQL 模式没有 pipeline 的全量总数/快照指标，只能按读取条数展示。
                String note = "MySQL 目标（Flink SQL 模式）：按读取条数统计，DDL 不同步";
                message = message == null ? note : note + "；" + message;
            }
            return new TaskProgressResponse(task.getId(), task.getStatus().name(), flinkState, phase,
                    metrics.snapshotRecords, total, percent,
                    metrics.insertRecords, metrics.updateRecords, metrics.deleteRecords,
                    metrics.lagMs, message);
        } catch (Exception e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            if (message.contains("404")) {
                // 刚提交时 Flink 可能还没注册好，或者作业已被清理，不再当成错误刷屏。
                log.debug("flink job for task {} not ready: {}", taskId, message);
                return new TaskProgressResponse(task.getId(), task.getStatus().name(), null, "WAITING",
                        0, null, null, 0, 0, 0, null, "等待 Flink 作业注册或作业已结束");
            }
            log.warn("read flink progress for task {} failed: {}", taskId, message);
            return empty(task, "读取 Flink 指标失败: " + message);
        }
    }

    private TaskProgressResponse empty(SyncTaskEntity task, String message) {
        return empty(task, null, message);
    }

    private TaskProgressResponse empty(SyncTaskEntity task, String flinkState, String message) {
        return new TaskProgressResponse(task.getId(), task.getStatus().name(), flinkState, "WAITING",
                0, null, null, 0, 0, 0, null, message);
    }

    /** 最近一次已完成 checkpoint 的触发时间；没有完成过 checkpoint 时返回 null。 */
    public Long latestCompletedCheckpointMs(String jobId) {
        if (jobId == null || jobId.isBlank()) {
            return null;
        }
        try {
            JsonNode checkpoints = get("/jobs/" + jobId + "/checkpoints");
            long timestamp = checkpoints.path("latest").path("completed")
                    .path("trigger_timestamp").asLong(0);
            return timestamp > 0 ? timestamp : null;
        } catch (Exception e) {
            log.warn("read checkpoints for job {} failed: {}", jobId, e.getMessage());
            return null;
        }
    }

    private Metrics readMetrics(String jobId, String vertexId) throws Exception {
        String path = "/jobs/" + jobId + "/vertices/" + vertexId + "/subtasks/metrics";
        JsonNode available = get(path);
        List<String> ids = new java.util.ArrayList<>();
        for (JsonNode metric : available) {
            ids.add(metric.path("id").asText(""));
        }
        String snapshotId = pick(ids, "numSnapshotRecords");
        String insertId = pick(ids, "numInsertDMLRecords");
        String updateId = pick(ids, "numUpdateDMLRecords");
        String deleteId = pick(ids, "numDeleteDMLRecords");
        String readId = pick(ids, "numRecordsIn");
        String lagId = pick(ids, "currentFetchEventTimeLag");

        Map<String, Double> counters = fetchAgg(path,
                java.util.Arrays.asList(snapshotId, insertId, updateId, deleteId, readId), "sum");
        long snapshot = (long) value(counters, snapshotId);
        long read = (long) value(counters, readId);
        if (snapshot == 0) {
            snapshot = read;
        }
        long insert = (long) value(counters, insertId);
        long update = (long) value(counters, updateId);
        long delete = (long) value(counters, deleteId);

        Map<String, Double> lagValues = fetchAgg(path, java.util.Collections.singletonList(lagId), "max");
        Double lagValue = lagValues.get(lagId);
        Long lagMs = lagValue != null && lagValue > 0 ? lagValue.longValue() : null;
        return new Metrics(snapshot, insert, update, delete, lagMs);
    }

    /** 选算子级指标，排除 namespace/table 维度的同名指标。 */
    private String pick(List<String> ids, String suffix) {
        String best = null;
        for (String id : ids) {
            if (!id.endsWith("." + suffix)) continue;
            if (id.contains(".namespace.") || id.contains(".table.")) continue;
            if ("numRecordsIn".equals(suffix) && !id.contains("Source")) continue;
            if (best == null || id.length() < best.length()) {
                best = id;
            }
        }
        return best;
    }

    private Map<String, Double> fetchAgg(String path, List<String> ids, String agg) throws Exception {
        List<String> valid = ids.stream().filter(java.util.Objects::nonNull).toList();
        if (valid.isEmpty()) {
            return Map.of();
        }
        String url = path + "?get=" + java.net.URLEncoder.encode(
                String.join(",", valid), java.nio.charset.StandardCharsets.UTF_8) + "&agg=" + agg;
        JsonNode result = get(url);
        Map<String, Double> values = new HashMap<>();
        for (JsonNode metric : result) {
            String id = metric.path("id").asText("");
            JsonNode value = metric.get(agg);
            if (value != null && value.isNumber()) {
                values.put(id, value.asDouble());
            }
        }
        return values;
    }

    private double value(Map<String, Double> values, String id) {
        return id == null ? 0 : values.getOrDefault(id, 0.0);
    }

    private Long totalRows(SyncTaskEntity task) {
        List<TableMappingEntity> tables = task.getTableMappings().stream()
                .filter(TableMappingEntity::isEnabled)
                .toList();
        if (tables.isEmpty()) return null;
        DataSourceEntity source = dataSourceRepository.findById(task.getSourceId()).orElse(null);
        if (source == null || source.getType() != DbType.SQLSERVER) return null;

        Map<String, Long> rows = new HashMap<>();
        for (String database : tables.stream().map(TableMappingEntity::getSourceDatabase).distinct().toList()) {
            rows.putAll(tableRows(source, database));
        }
        long total = 0;
        boolean found = false;
        for (TableMappingEntity table : tables) {
            Long value = rows.get(table.getSourceTable().toLowerCase());
            if (value != null) {
                total += value;
                found = true;
            }
        }
        return found ? total : null;
    }

    private Map<String, Long> tableRows(DataSourceEntity source, String database) {
        String cacheKey = source.getId() + "|" + database.toLowerCase();
        CachedRows cached = rowsCache.get(cacheKey);
        long now = System.currentTimeMillis();
        if (cached != null && now - cached.at() < TOTAL_ROWS_TTL_MS) {
            return cached.rows();
        }
        Map<String, Long> result = new LinkedHashMap<>();
        String db = database.replace("]", "]]");
        String sql = "SELECT s.name + '.' + t.name AS table_name, SUM(p.rows) AS row_count "
                + "FROM [" + db + "].sys.tables t "
                + "JOIN [" + db + "].sys.schemas s ON s.schema_id = t.schema_id "
                + "JOIN [" + db + "].sys.partitions p ON p.object_id = t.object_id AND p.index_id IN (0,1) "
                + "WHERE t.is_ms_shipped = 0 GROUP BY s.name, t.name";
        try (Connection connection = dataSourceService.openConnection(source);
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                result.put(rs.getString(1).toLowerCase(), rs.getLong(2));
            }
        } catch (Exception e) {
            log.warn("count rows of {} failed: {}", database, e.getMessage());
            return Map.of();
        }
        rowsCache.put(cacheKey, new CachedRows(now, result));
        return result;
    }

    private JsonNode get(String path) throws Exception {
        String base = properties.getFlink().getRestUrl();
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(base + path))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Flink HTTP " + response.statusCode());
        }
        return json.readTree(response.body());
    }

    private record Metrics(long snapshotRecords, long insertRecords, long updateRecords,
                           long deleteRecords, Long lagMs) {
    }

    private record CachedRows(long at, Map<String, Long> rows) {
    }
}
