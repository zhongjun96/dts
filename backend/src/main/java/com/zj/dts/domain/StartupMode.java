package com.zj.dts.domain;

public enum StartupMode {
    /** 全量快照 + 增量，自动切换 */
    INITIAL,
    /** 只从当前最新位点开始增量 */
    LATEST_OFFSET,
    /** 从指定 binlog file + pos 开始增量 */
    SPECIFIC_OFFSET,
    /** 从指定时间戳开始增量 */
    TIMESTAMP,
    /** 仅做一次全量快照，完成后结束（追加表临时任务用） */
    SNAPSHOT
}
