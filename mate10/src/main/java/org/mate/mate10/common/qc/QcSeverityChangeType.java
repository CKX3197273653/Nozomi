package org.mate.mate10.common.qc;

//    qc_severity_log.change_type 的唯一取值来源。   存库用 name()，库里是短字符串；要加取值只改这里。
public enum  QcSeverityChangeType {
    MACHINE,   // AI 链路自动定级
    OVERRIDE,  // 人工覆盖
    RESET,     // 撤销覆盖
    RECALC,    // 单份手工重算（新增）
    BACKFILL,  // 全量回填
    MANUAL     // 手工填表建单时的首次定级（无源文件，创建即 COMPLETED）
}
