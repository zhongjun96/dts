package com.zhongjun.dts.web;

import com.zhongjun.dts.domain.SyncTaskEntity;
import com.zhongjun.dts.domain.TaskStatus;
import com.zhongjun.dts.repository.DataSourceRepository;
import com.zhongjun.dts.repository.SyncTaskRepository;
import com.zhongjun.dts.repository.TaskRunRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DataSourceRepository dataSourceRepository;
    private final SyncTaskRepository taskRepository;
    private final TaskRunRepository runRepository;

    public DashboardController(DataSourceRepository dataSourceRepository,
                               SyncTaskRepository taskRepository,
                               TaskRunRepository runRepository) {
        this.dataSourceRepository = dataSourceRepository;
        this.taskRepository = taskRepository;
        this.runRepository = runRepository;
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        List<SyncTaskEntity> tasks = taskRepository.findAll();
        Map<String, Long> status = new LinkedHashMap<>();
        for (TaskStatus value : TaskStatus.values()) {
            status.put(value.name(), tasks.stream().filter(t -> t.getStatus() == value).count());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("datasourceCount", dataSourceRepository.count());
        result.put("taskCount", tasks.size());
        result.put("tableCount", tasks.stream().mapToInt(t -> t.getTableMappings().size()).sum());
        result.put("status", status);
        result.put("recentRuns", runRepository.findAll().stream()
                .sorted((a, b) -> Long.compare(b.getId(), a.getId()))
                .limit(10)
                .toList());
        return result;
    }
}
