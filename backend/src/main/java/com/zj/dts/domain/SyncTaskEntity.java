package com.zj.dts.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "dts_task")
public class SyncTaskEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false)
    private Long sourceId;

    @Column(nullable = false)
    private Long targetId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private StartupMode startupMode = StartupMode.INITIAL;

    @Column(length = 120)
    private String binlogFile;

    private Long binlogPos;

    @Column(length = 512)
    private String gtidSet;

    private Long startTimestampMs;

    @Column(nullable = false)
    private int parallelism = 4;

    @Column(nullable = false)
    private int checkpointIntervalMs = 5000;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private SchemaChangeBehavior schemaChangeBehavior = SchemaChangeBehavior.TRY_EVOLVE;

    @Column(nullable = false)
    private boolean autoCreateTable = true;

    /** 启动全量前删除已存在的目标表，由 sink 重新建表 */
    @Column(nullable = false)
    private boolean rebuildTargetTable = false;

    /** 一次性恢复位点：非空时下一次启动按 timestamp 启动，启动后清空 */
    private Long resumeTimestampMs;

    /** 追加表流程状态：RUNNING / SUCCEEDED / FAILED */
    @Column(length = 20)
    private String appendStatus;

    private Long appendTempTaskId;

    private Long appendPauseAtMs;

    @Column(length = 1000)
    private String appendMessage;

    @Column(nullable = false)
    private boolean autoAddColumn = true;

    @Column(nullable = false)
    private boolean autoDropColumn = true;

    @Column(nullable = false)
    private boolean autoAlterColumnType = true;

    @Column(nullable = false)
    private boolean autoRenameColumn = true;

    @Column(nullable = false)
    private boolean allowDropTable = false;

    /** 运行中新建的表是否自动纳入同步 */
    @Column(nullable = false)
    private boolean autoNewTables = false;

    @Column(length = 120)
    private String newTableTargetDatabase;

    @Column(length = 64)
    private String newTablePrefix;

    @Column(length = 64)
    private String newTableSuffix;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TaskStatus status = TaskStatus.DRAFT;

    @Column(length = 200)
    private String flinkJobId;

    @Lob
    private String pipelineYaml;

    @Column(length = 4000)
    private String lastError;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant startedAt;

    private Instant stoppedAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "task_id")
    @OrderBy("id ASC")
    private List<TableMappingEntity> tableMappings = new ArrayList<>();

    @PrePersist
    void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Long getSourceId() { return sourceId; }
    public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }
    public StartupMode getStartupMode() { return startupMode; }
    public void setStartupMode(StartupMode startupMode) { this.startupMode = startupMode; }
    public String getBinlogFile() { return binlogFile; }
    public void setBinlogFile(String binlogFile) { this.binlogFile = binlogFile; }
    public Long getBinlogPos() { return binlogPos; }
    public void setBinlogPos(Long binlogPos) { this.binlogPos = binlogPos; }
    public String getGtidSet() { return gtidSet; }
    public void setGtidSet(String gtidSet) { this.gtidSet = gtidSet; }
    public Long getStartTimestampMs() { return startTimestampMs; }
    public void setStartTimestampMs(Long startTimestampMs) { this.startTimestampMs = startTimestampMs; }
    public int getParallelism() { return parallelism; }
    public void setParallelism(int parallelism) { this.parallelism = parallelism; }
    public int getCheckpointIntervalMs() { return checkpointIntervalMs; }
    public void setCheckpointIntervalMs(int checkpointIntervalMs) { this.checkpointIntervalMs = checkpointIntervalMs; }
    public SchemaChangeBehavior getSchemaChangeBehavior() { return schemaChangeBehavior; }
    public void setSchemaChangeBehavior(SchemaChangeBehavior schemaChangeBehavior) { this.schemaChangeBehavior = schemaChangeBehavior; }
    public boolean isAutoCreateTable() { return autoCreateTable; }
    public void setAutoCreateTable(boolean autoCreateTable) { this.autoCreateTable = autoCreateTable; }
    public boolean isRebuildTargetTable() { return rebuildTargetTable; }
    public void setRebuildTargetTable(boolean rebuildTargetTable) { this.rebuildTargetTable = rebuildTargetTable; }
    public Long getResumeTimestampMs() { return resumeTimestampMs; }
    public void setResumeTimestampMs(Long resumeTimestampMs) { this.resumeTimestampMs = resumeTimestampMs; }
    public String getAppendStatus() { return appendStatus; }
    public void setAppendStatus(String appendStatus) { this.appendStatus = appendStatus; }
    public Long getAppendTempTaskId() { return appendTempTaskId; }
    public void setAppendTempTaskId(Long appendTempTaskId) { this.appendTempTaskId = appendTempTaskId; }
    public Long getAppendPauseAtMs() { return appendPauseAtMs; }
    public void setAppendPauseAtMs(Long appendPauseAtMs) { this.appendPauseAtMs = appendPauseAtMs; }
    public String getAppendMessage() { return appendMessage; }
    public void setAppendMessage(String appendMessage) { this.appendMessage = appendMessage; }
    public boolean isAutoAddColumn() { return autoAddColumn; }
    public void setAutoAddColumn(boolean autoAddColumn) { this.autoAddColumn = autoAddColumn; }
    public boolean isAutoDropColumn() { return autoDropColumn; }
    public void setAutoDropColumn(boolean autoDropColumn) { this.autoDropColumn = autoDropColumn; }
    public boolean isAutoAlterColumnType() { return autoAlterColumnType; }
    public void setAutoAlterColumnType(boolean autoAlterColumnType) { this.autoAlterColumnType = autoAlterColumnType; }
    public boolean isAutoRenameColumn() { return autoRenameColumn; }
    public void setAutoRenameColumn(boolean autoRenameColumn) { this.autoRenameColumn = autoRenameColumn; }
    public boolean isAllowDropTable() { return allowDropTable; }
    public void setAllowDropTable(boolean allowDropTable) { this.allowDropTable = allowDropTable; }
    public boolean isAutoNewTables() { return autoNewTables; }
    public void setAutoNewTables(boolean autoNewTables) { this.autoNewTables = autoNewTables; }
    public String getNewTableTargetDatabase() { return newTableTargetDatabase; }
    public void setNewTableTargetDatabase(String newTableTargetDatabase) { this.newTableTargetDatabase = newTableTargetDatabase; }
    public String getNewTablePrefix() { return newTablePrefix; }
    public void setNewTablePrefix(String newTablePrefix) { this.newTablePrefix = newTablePrefix; }
    public String getNewTableSuffix() { return newTableSuffix; }
    public void setNewTableSuffix(String newTableSuffix) { this.newTableSuffix = newTableSuffix; }
    public TaskStatus getStatus() { return status; }
    public void setStatus(TaskStatus status) { this.status = status; }
    public String getFlinkJobId() { return flinkJobId; }
    public void setFlinkJobId(String flinkJobId) { this.flinkJobId = flinkJobId; }
    public String getPipelineYaml() { return pipelineYaml; }
    public void setPipelineYaml(String pipelineYaml) { this.pipelineYaml = pipelineYaml; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getStoppedAt() { return stoppedAt; }
    public void setStoppedAt(Instant stoppedAt) { this.stoppedAt = stoppedAt; }
    public List<TableMappingEntity> getTableMappings() { return tableMappings; }
    public void setTableMappings(List<TableMappingEntity> tableMappings) { this.tableMappings = tableMappings; }
}
