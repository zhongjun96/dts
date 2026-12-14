package com.zj.dts.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record AppendRequest(
        @NotEmpty @Valid List<TableMappingRequest> tableMappings
) {
}
