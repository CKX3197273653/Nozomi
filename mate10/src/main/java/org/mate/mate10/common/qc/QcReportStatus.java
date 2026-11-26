package org.mate.mate10.common.qc;

import java.util.Map;
import java.util.Set;

public enum QcReportStatus {
    PENDING,              //待分析
    PROCESSING,           //分析中
    COMPLETED,            //分析完成
    FAILED,               //分析失败
    ROOT_CAUSE_COMPLETED; //根因完成

    private static final Map<QcReportStatus, Set<QcReportStatus>> TRANSITIONS = Map.of(
            PENDING,              Set.of(PROCESSING),
            PROCESSING,           Set.of(COMPLETED, FAILED),
            FAILED,               Set.of(PROCESSING),
            COMPLETED,            Set.of(PROCESSING, ROOT_CAUSE_COMPLETED),
            ROOT_CAUSE_COMPLETED, Set.of(PROCESSING)
    );

    public boolean canTransitionTo(QcReportStatus target) {
        return TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }

    //宽松解析:未知/空 -> null,由调用方决定怎么报错
    public static QcReportStatus of(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
