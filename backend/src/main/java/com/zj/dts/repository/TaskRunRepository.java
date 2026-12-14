package com.zj.dts.repository;

import com.zj.dts.domain.TaskRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import com.zj.dts.domain.RunStatus;

import java.util.Collection;
import java.util.List;

public interface TaskRunRepository extends JpaRepository<TaskRunEntity, Long> {
    List<TaskRunEntity> findTop50ByTaskIdOrderByIdDesc(Long taskId);

    List<TaskRunEntity> findByTaskIdAndStatusIn(Long taskId, Collection<RunStatus> statuses);

    List<TaskRunEntity> findByStatusIn(Collection<RunStatus> statuses);
}
