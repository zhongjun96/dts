package com.zj.dts.web;

import com.zj.dts.domain.DdlEventEntity;
import com.zj.dts.domain.TaskRunEntity;
import com.zj.dts.repository.DdlEventRepository;
import com.zj.dts.repository.TaskRunRepository;
import com.zj.dts.service.TaskService;
import com.zj.dts.service.TaskProgressService;
import com.zj.dts.service.TaskAppendService;
import com.zj.dts.web.dto.TaskRequest;
import com.zj.dts.web.dto.TaskResponse;
import com.zj.dts.web.dto.TaskProgressResponse;
import com.zj.dts.web.dto.AppendRequest;
import com.zj.dts.web.dto.AppendStatusResponse;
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
    private final TaskProgressService progressService;
    private final TaskAppendService appendService;

    public TaskController(TaskService service,
                          TaskRunRepository runRepository,
                          DdlEventRepository ddlEventRepository,
                          TaskProgressService progressService,
                          TaskAppendService appendService) {
        this.service = service;
        this.runRepository = runRepository;
        this.ddlEventRepository = ddlEventRepository;
        this.progressService = progressService;
        this.appendService = appendService;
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

    @GetMapping("/{id}/progress")
    public TaskProgressResponse progress(@PathVariable Long id) {
        return progressService.progress(id);
    }

    @PostMapping("/{id}/append")
    public AppendStatusResponse append(@PathVariable Long id, @RequestBody AppendRequest request) {
        return appendService.start(id, request);
    }

    @GetMapping("/{id}/append/status")
    public AppendStatusResponse appendStatus(@PathVariable Long id) {
        return appendService.status(id);
    }

    @PostMapping("/{id}/append/cancel")
    public AppendStatusResponse cancelAppend(@PathVariable Long id) {
        return appendService.cancel(id);
    }

    @GetMapping("/{id}/ddl-events")
    public List<DdlEventEntity> ddlEvents(@PathVariable Long id) {
        return ddlEventRepository.findTop100ByTaskIdOrderByIdDesc(id);
    }
}
