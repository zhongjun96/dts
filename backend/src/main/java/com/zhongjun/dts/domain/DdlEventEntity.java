package com.zhongjun.dts.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "dts_ddl_event")
public class DdlEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long taskId;

    @Column(length = 120)
    private String sourceTable;

    @Column(length = 120)
    private String targetTable;

    @Column(nullable = false, length = 40)
    private String eventType;

    @Lob
    private String ddlSql;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(length = 2000)
    private String message;

    @Column(nullable = false)
    private Instant createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getSourceTable() { return sourceTable; }
    public void setSourceTable(String sourceTable) { this.sourceTable = sourceTable; }
    public String getTargetTable() { return targetTable; }
    public void setTargetTable(String targetTable) { this.targetTable = targetTable; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getDdlSql() { return ddlSql; }
    public void setDdlSql(String ddlSql) { this.ddlSql = ddlSql; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
