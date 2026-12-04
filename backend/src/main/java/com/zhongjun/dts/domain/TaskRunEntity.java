package com.zhongjun.dts.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "dts_task_run")
public class TaskRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long taskId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RunStatus status;

    @Column(length = 200)
    private String flinkJobId;

    @Column(length = 2000)
    private String message;

    @Column(nullable = false)
    private Instant startedAt;

    private Instant stoppedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public RunStatus getStatus() { return status; }
    public void setStatus(RunStatus status) { this.status = status; }
    public String getFlinkJobId() { return flinkJobId; }
    public void setFlinkJobId(String flinkJobId) { this.flinkJobId = flinkJobId; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getStoppedAt() { return stoppedAt; }
    public void setStoppedAt(Instant stoppedAt) { this.stoppedAt = stoppedAt; }
}
