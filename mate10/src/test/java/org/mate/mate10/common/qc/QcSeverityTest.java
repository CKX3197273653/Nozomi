package org.mate.mate10.common.qc;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 宽松解析 vs 严格解析 —— 这两个方法的差别是有意的，不是冗余。
 *
 * <p>{@code parse} 给 AI 输出用（"SEVERE(严重)" / "高" 都得认）；
 * {@code parseExact} 给表单/接口入参用（"超高" 必须拒绝，不能静默变成「严重」）。</p>
 */
class QcSeverityTest {

    @Test
    void 宽松解析会吃掉模糊写法_这是给AI用的() {
        assertEquals(QcSeverity.SEVERE, QcSeverity.parse("超高"));
        assertEquals(QcSeverity.SEVERE, QcSeverity.parse("SEVERE(严重)"));
        assertEquals(QcSeverity.GENERAL, QcSeverity.parse("WARNING"));
    }

    /** 这条是手工建单的护栏：表单里写"超高"必须被拒，而不是存成「严重」 */
    @Test
    void 严格解析拒绝模糊写法_这是给表单用的() {
        assertNull(QcSeverity.parseExact("超高"));
        assertNull(QcSeverity.parseExact("SEVERE(严重)"));
        assertNull(QcSeverity.parseExact("HIGHEST"));
        assertNull(QcSeverity.parseExact("比较严重"));
    }

    @Test
    void 严格解析认中文标签和已知英文别名() {
        assertEquals(QcSeverity.QUALIFIED, QcSeverity.parseExact("合格"));
        assertEquals(QcSeverity.MINOR, QcSeverity.parseExact("轻微"));
        assertEquals(QcSeverity.GENERAL, QcSeverity.parseExact("一般"));
        assertEquals(QcSeverity.SEVERE, QcSeverity.parseExact("严重"));
        assertEquals(QcSeverity.FATAL, QcSeverity.parseExact("致命"));

        assertEquals(QcSeverity.SEVERE, QcSeverity.parseExact("HIGH"));
        assertEquals(QcSeverity.SEVERE, QcSeverity.parseExact("  severe  "));
        assertEquals(QcSeverity.FATAL, QcSeverity.parseExact("CRITICAL"));
        assertEquals(QcSeverity.GENERAL, QcSeverity.parseExact("MEDIUM"));
        // WARNING 是 AI 工具说明里明写的合法值（QcAgentTools），parse 一直认，parseExact 曾漏
        assertEquals(QcSeverity.GENERAL, QcSeverity.parseExact("WARNING"));
        assertEquals(QcSeverity.MINOR, QcSeverity.parseExact("LOW"));
        assertEquals(QcSeverity.QUALIFIED, QcSeverity.parseExact("NONE"));
    }

    @Test
    void 严格解析对空值返回null而不是合格() {
        assertNull(QcSeverity.parseExact(null));
        assertNull(QcSeverity.parseExact(""));
        assertNull(QcSeverity.parseExact("   "));
    }
}