package com.zj.dts.repository;

import com.zj.dts.domain.SyncTaskEntity;
import com.zj.dts.domain.TaskStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface SyncTaskRepository extends JpaRepository<SyncTaskEntity, Long> {
    List<SyncTaskEntity> findAllByOrderByIdDesc();

    List<SyncTaskEntity> findByStatusIn(Collection<TaskStatus> statuses);
}
