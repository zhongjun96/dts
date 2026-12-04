package com.zhongjun.dts.domain;

public enum StartupMode {
    /** 全量快照 + 增量，自动切换 */
    INITIAL,
    /** 只从当前最新位点开始增量 */
    LATEST_OFFSET,
    /** 从指定 binlog file + pos 开始增量 */
    SPECIFIC_OFFSET,
    /** 从指定时间戳开始增量 */
    TIMESTAMP
}
