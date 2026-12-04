package com.zj.dts.repository;

import com.zj.dts.domain.DataSourceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DataSourceRepository extends JpaRepository<DataSourceEntity, Long> {
    boolean existsByName(String name);
}
