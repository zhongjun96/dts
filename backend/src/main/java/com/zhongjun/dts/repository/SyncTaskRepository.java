package com.zhongjun.dts.repository;

import com.zhongjun.dts.domain.SyncTaskEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SyncTaskRepository extends JpaRepository<SyncTaskEntity, Long> {
    List<SyncTaskEntity> findAllByOrderByIdDesc();
}
