package org.mate.mate10.common.qc;

import org.mate.mate10.entity.qc.QcDefect;

import java.util.List;

//兼容壳,判定逻辑在QcSeverityRules,  这里制作"枚举 + 中文标签"
public class QcSeverityUtil {

    public QcSeverityUtil() {
    }

    public static String from(List<QcDefect> defects) {
        return from(defects, false);
    }

    public static String from(List<QcDefect> defects, boolean scrap) {
        return QcSeverityRules.judge(defects, scrap).severity().label();
    }
}