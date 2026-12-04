package com.zhongjun.dts.domain;

public enum SchemaChangeBehavior {
    /** 所有 DDL 都尝试下推，失败则任务失败 */
    EVOLVE,
    /** 尝试下推，不支持的 DDL 容忍并继续 */
    TRY_EVOLVE,
    /** 把不支持的 DDL 转换成兼容操作，尽量不丢数据 */
    LENIENT,
    /** 忽略所有 DDL */
    IGNORE
}
