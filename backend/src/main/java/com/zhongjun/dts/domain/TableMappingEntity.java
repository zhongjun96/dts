package com.zhongjun.dts.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "dts_task_table")
public class TableMappingEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String sourceDatabase;

    @Column(nullable = false, length = 120)
    private String sourceTable;

    @Column(nullable = false, length = 120)
    private String targetDatabase;

    @Column(nullable = false, length = 120)
    private String targetTable;

    @Column(length = 2000)
    private String filterCondition;

    /** 无主键表需要指定业务主键，逗号分隔 */
    @Column(length = 512)
    private String keyColumns;

    @Column(nullable = false)
    private boolean enabled = true;

    /** 过滤字段在源表中不存在时，自动跳过过滤而不是让任务失败 */
    @Column(nullable = false)
    private boolean filterSkipped = false;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSourceDatabase() { return sourceDatabase; }
    public void setSourceDatabase(String sourceDatabase) { this.sourceDatabase = sourceDatabase; }
    public String getSourceTable() { return sourceTable; }
    public void setSourceTable(String sourceTable) { this.sourceTable = sourceTable; }
    public String getTargetDatabase() { return targetDatabase; }
    public void setTargetDatabase(String targetDatabase) { this.targetDatabase = targetDatabase; }
    public String getTargetTable() { return targetTable; }
    public void setTargetTable(String targetTable) { this.targetTable = targetTable; }
    public String getFilterCondition() { return filterCondition; }
    public void setFilterCondition(String filterCondition) { this.filterCondition = filterCondition; }
    public String getKeyColumns() { return keyColumns; }
    public void setKeyColumns(String keyColumns) { this.keyColumns = keyColumns; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isFilterSkipped() { return filterSkipped; }
    public void setFilterSkipped(boolean filterSkipped) { this.filterSkipped = filterSkipped; }
}
