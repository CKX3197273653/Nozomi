package org.mate.mate10.common.qc;

import org.junit.jupiter.api.Test;
import org.mate.mate10.entity.qc.QcDefect;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QcSeverityUtilTest {
    private QcDefect defect(String severity) {
        QcDefect d = new QcDefect();
        d.setSeverity(severity);
        return d;
    }

    @Test
    void killerCase_highBeforeCritical() {
        //旧代码在这里返回"一般",新代码必须返回"严重"
        assertEquals("严重", QcSeverityUtil.from(
                List.of(defect("HIGH"), defect("CRITICAL"))));
    }

    @Test
    void orderDoesNotMatter() {
        assertEquals("严重", QcSeverityUtil.from(
                List.of(defect("CRITICAL"), defect("HIGH"))));
        assertEquals("严重", QcSeverityUtil.from(
                List.of(defect("MEDIUM"), defect("CRITICAL"), defect("LOW"))));
    }

    @Test
    void noDefects_normal() {
        assertEquals("合格", QcSeverityUtil.from(null));
        assertEquals("合格", QcSeverityUtil.from(List.of()));
    }

    @Test
    void onlyLow_normal() {
        assertEquals("合格", QcSeverityUtil.from(List.of(defect("LOW"), defect("LOW"))));
    }

    @Test
    void highOrMedium_warning() {
        assertEquals("一般", QcSeverityUtil.from(List.of(defect("HIGH"))));
        assertEquals("一般", QcSeverityUtil.from(List.of(defect("MEDIUM"), defect("LOW"))));
    }

    @Test
    void chineseSeverity_normalized() {
        assertEquals("严重", QcSeverityUtil.from(List.of(defect("严重"))));
        assertEquals("一般", QcSeverityUtil.from(List.of(defect("高"))));
    }
}
