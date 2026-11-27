package com.yisen.dts.repository;

import com.yisen.dts.domain.SyncTaskEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SyncTaskRepository extends JpaRepository<SyncTaskEntity, Long> {
    List<SyncTaskEntity> findAllByOrderByIdDesc();
}
