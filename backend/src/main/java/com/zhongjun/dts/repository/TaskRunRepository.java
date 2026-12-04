package com.zhongjun.dts.repository;

import com.zhongjun.dts.domain.TaskRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TaskRunRepository extends JpaRepository<TaskRunEntity, Long> {
    List<TaskRunEntity> findTop50ByTaskIdOrderByIdDesc(Long taskId);
}
