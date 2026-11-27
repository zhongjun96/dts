package com.yisen.dts.repository;

import com.yisen.dts.domain.DdlEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DdlEventRepository extends JpaRepository<DdlEventEntity, Long> {
    List<DdlEventEntity> findTop100ByTaskIdOrderByIdDesc(Long taskId);
}
