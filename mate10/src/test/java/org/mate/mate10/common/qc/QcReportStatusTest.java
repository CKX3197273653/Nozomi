package org.mate.mate10.common.qc;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class QcReportStatusTest {

    @Test
    void legalTransitions(){
        assertTrue(QcReportStatus.PENDING.canTransitionTo(QcReportStatus.PROCESSING));
        assertTrue(QcReportStatus.PROCESSING.canTransitionTo(QcReportStatus.COMPLETED));
        assertTrue(QcReportStatus.PROCESSING.canTransitionTo(QcReportStatus.FAILED));
        assertTrue(QcReportStatus.FAILED.canTransitionTo(QcReportStatus.PROCESSING));
        assertTrue(QcReportStatus.COMPLETED.canTransitionTo(QcReportStatus.PROCESSING));
        assertTrue(QcReportStatus.COMPLETED.canTransitionTo(QcReportStatus.ROOT_CAUSE_COMPLETED));
        assertTrue(QcReportStatus.ROOT_CAUSE_COMPLETED.canTransitionTo(QcReportStatus.PROCESSING));
    }

    @Test
    void illegalTransitions() {
        //跳级
        assertFalse(QcReportStatus.PENDING.canTransitionTo(QcReportStatus.COMPLETED));
        assertFalse(QcReportStatus.PENDING.canTransitionTo(QcReportStatus.ROOT_CAUSE_COMPLETED));
        //倒退
        assertFalse(QcReportStatus.COMPLETED.canTransitionTo(QcReportStatus.PENDING));
        assertFalse(QcReportStatus.ROOT_CAUSE_COMPLETED.canTransitionTo(QcReportStatus.COMPLETED));
        assertFalse(QcReportStatus.FAILED.canTransitionTo(QcReportStatus.COMPLETED));
        //自转(未开放)
        assertFalse(QcReportStatus.PROCESSING.canTransitionTo(QcReportStatus.PROCESSING));
        assertFalse(QcReportStatus.COMPLETED.canTransitionTo(QcReportStatus.COMPLETED));
    }

    @Test
    void parse() {
        assertEquals(QcReportStatus.PROCESSING, QcReportStatus.of("processing"));
        assertEquals(QcReportStatus.PROCESSING, QcReportStatus.of(" PROCESSING "));
        assertNull(QcReportStatus.of("哈哈哈"));
        assertNull(QcReportStatus.of(""));
        assertNull(QcReportStatus.of(null));
    }
}
