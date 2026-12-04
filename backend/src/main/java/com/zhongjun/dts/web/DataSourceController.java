package com.zhongjun.dts.web;

import com.zhongjun.dts.service.DataSourceService;
import com.zhongjun.dts.web.dto.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/datasources")
public class DataSourceController {

    private final DataSourceService service;

    public DataSourceController(DataSourceService service) {
        this.service = service;
    }

    @GetMapping
    public List<DataSourceResponse> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public DataSourceResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    public DataSourceResponse create(@Valid @RequestBody DataSourceRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    public DataSourceResponse update(@PathVariable Long id, @Valid @RequestBody DataSourceRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        service.delete(id);
        return Map.of("ok", true);
    }

    @PostMapping("/test")
    public Map<String, Object> test(@Valid @RequestBody DataSourceRequest request) {
        service.test(request);
        return Map.of("ok", true, "message", "连接成功");
    }

    @PostMapping("/{id}/test")
    public Map<String, Object> test(@PathVariable Long id) {
        service.test(service.find(id));
        return Map.of("ok", true, "message", "连接成功");
    }

    @GetMapping("/{id}/databases")
    public List<String> databases(@PathVariable Long id) {
        return service.listDatabases(id);
    }

    @GetMapping("/{id}/tables")
    public List<TableInfo> tables(@PathVariable Long id, @RequestParam(required = false) String database) {
        return service.listTables(id, database);
    }

    @GetMapping("/{id}/columns")
    public List<ColumnInfo> columns(@PathVariable Long id,
                                    @RequestParam String database,
                                    @RequestParam String table) {
        return service.listColumns(id, database, table);
    }
}
