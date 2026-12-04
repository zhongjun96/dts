package com.zhongjun.dts.web;

import com.zhongjun.dts.domain.DdlEventEntity;
import com.zhongjun.dts.domain.TaskRunEntity;
import com.zhongjun.dts.repository.DdlEventRepository;
import com.zhongjun.dts.repository.TaskRunRepository;
import com.zhongjun.dts.service.TaskService;
import com.zhongjun.dts.web.dto.TaskRequest;
import com.zhongjun.dts.web.dto.TaskResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final TaskService service;
    private final TaskRunRepository runRepository;
    private final DdlEventRepository ddlEventRepository;

    public TaskController(TaskService service,
                          TaskRunRepository runRepository,
                          DdlEventRepository ddlEventRepository) {
        this.service = service;
        this.runRepository = runRepository;
        this.ddlEventRepository = ddlEventRepository;
    }

    @GetMapping
    public List<TaskResponse> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public TaskResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    public TaskResponse create(@Valid @RequestBody TaskRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    public TaskResponse update(@PathVariable Long id, @Valid @RequestBody TaskRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        service.delete(id);
        return Map.of("ok", true);
    }

    @PostMapping("/{id}/start")
    public TaskResponse start(@PathVariable Long id) {
        return service.start(id);
    }

    @PostMapping("/{id}/stop")
    public TaskResponse stop(@PathVariable Long id) {
        return service.stop(id);
    }

    @GetMapping(value = "/{id}/yaml", produces = MediaType.TEXT_PLAIN_VALUE)
    public String yaml(@PathVariable Long id) {
        return service.previewYaml(id);
    }

    @GetMapping("/{id}/runs")
    public List<TaskRunEntity> runs(@PathVariable Long id) {
        return runRepository.findTop50ByTaskIdOrderByIdDesc(id);
    }

    @GetMapping("/{id}/ddl-events")
    public List<DdlEventEntity> ddlEvents(@PathVariable Long id) {
        return ddlEventRepository.findTop100ByTaskIdOrderByIdDesc(id);
    }
}
