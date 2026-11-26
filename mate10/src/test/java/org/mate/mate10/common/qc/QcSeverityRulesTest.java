package org.mate.mate10.common.qc;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mate.mate10.entity.qc.QcDefect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QcSeverityRulesTest {

    /** 断言「等级 + 规则码」两件事 —— 只断言等级会漏掉"走错了规则" */
    private static void assertRule(QcSeverityRules.Damage damage,
                                   String expectedCode, QcSeverity expected) {
        QcSeverityRules.Verdict v = QcSeverityRules.judge(damage);
        assertEquals(expectedCode, v.code(), "命中的规则码不对");
        assertEquals(expected, v.severity(), "等级不对");
    }
    /** 按中文标签造缺陷 —— AI 现在吐的就是中文，用英文造等于没测真实路径 */
    private static QcDefect d(String severity) {
        QcDefect defect = new QcDefect();
        defect.setSeverity(severity);
        return defect;
    }

    private static List<QcDefect> defects(String... severities) {
        List<QcDefect> list = new ArrayList<>();
        for (String s : severities) {
            list.add(d(s));
        }
        return list;
    }
    /** 同一个断言，供"已经走完整链路"的用例用 —— judge(List, scrap) 产出的是 Verdict */
    private static void assertVerdict(QcSeverityRules.Verdict v,
                                      String expectedCode, QcSeverity expected) {
        assertEquals(expectedCode, v.code(), "命中的规则码不对");
        assertEquals(expected, v.severity(), "等级不对");
    }

    @Test
    @DisplayName("9 条规则各有最小样本：每条都活着，没被上面遮住")
    void eachRuleHasMinimalWitness() {
        assertRule(new QcSeverityRules.Damage(0, 0, 0, 0, true),  "SCRAP",        QcSeverity.FATAL);
        assertRule(new QcSeverityRules.Damage(1, 0, 0, 0, false), "HAS_FATAL",    QcSeverity.FATAL);
        assertRule(new QcSeverityRules.Damage(0, 2, 0, 0, false), "SEVERE_GE_2",  QcSeverity.FATAL);
        assertRule(new QcSeverityRules.Damage(0, 1, 0, 0, false), "SEVERE_1",     QcSeverity.SEVERE);
        assertRule(new QcSeverityRules.Damage(0, 0, 2, 0, false), "GENERAL_GE_2", QcSeverity.SEVERE);
        assertRule(new QcSeverityRules.Damage(0, 0, 1, 0, false), "GENERAL_1",    QcSeverity.GENERAL);
        assertRule(new QcSeverityRules.Damage(0, 0, 0, 3, false), "MINOR_GE_3",   QcSeverity.GENERAL);
        assertRule(new QcSeverityRules.Damage(0, 0, 0, 2, false), "MINOR_2",      QcSeverity.MINOR);
        assertRule(new QcSeverityRules.Damage(0, 0, 0, 0, false), "NONE",         QcSeverity.QUALIFIED);
    }

    @Test
    @DisplayName("阈值成对：k-1 落到下一条，k 命中本条，k+1 仍命中本条")
    void thresholdsArePaired() {
        // 严重：1 → SEVERE_1；2 与 9 → SEVERE_GE_2
        assertRule(new QcSeverityRules.Damage(0, 1, 0, 0, false), "SEVERE_1",    QcSeverity.SEVERE);
        assertRule(new QcSeverityRules.Damage(0, 2, 0, 0, false), "SEVERE_GE_2", QcSeverity.FATAL);
        assertRule(new QcSeverityRules.Damage(0, 9, 0, 0, false), "SEVERE_GE_2", QcSeverity.FATAL);
        // 一般：1 → GENERAL_1；2 → GENERAL_GE_2
        assertRule(new QcSeverityRules.Damage(0, 0, 1, 0, false), "GENERAL_1",    QcSeverity.GENERAL);
        assertRule(new QcSeverityRules.Damage(0, 0, 2, 0, false), "GENERAL_GE_2", QcSeverity.SEVERE);
        // 轻微：1 → TOLERATE_MINOR_1（业务容忍，仍合格）；2 → MINOR_2；3 → MINOR_GE_3
        assertRule(new QcSeverityRules.Damage(0, 0, 0, 1, false), "TOLERATE_MINOR_1", QcSeverity.QUALIFIED);
        assertRule(new QcSeverityRules.Damage(0, 0, 0, 2, false), "MINOR_2",    QcSeverity.MINOR);
        assertRule(new QcSeverityRules.Damage(0, 0, 0, 3, false), "MINOR_GE_3", QcSeverity.GENERAL);
    }

    @Test
    @DisplayName("顺序敏感性：强规则必须盖住弱规则，谁先谁后是设计的一部分")
    void strongRulesWinOverWeakOnes() {
        // 1 严重 + 5 轻微：SEVERE_1 和 MINOR_GE_3 同时为真，只有顺序能决定结果
        assertRule(new QcSeverityRules.Damage(0, 1, 0, 5, false), "SEVERE_1", QcSeverity.SEVERE);
        // 1 一般 + 3 轻微：GENERAL_1 必须先于 MINOR_GE_3
        assertRule(new QcSeverityRules.Damage(0, 0, 1, 3, false), "GENERAL_1", QcSeverity.GENERAL);
        // 报废 + 满坑：SCRAP 排第一，缺陷再多也得让位
        assertRule(new QcSeverityRules.Damage(0, 9, 9, 9, true), "SCRAP", QcSeverity.FATAL);
        // 1 致命 + 9 严重：HAS_FATAL 必须早于 SEVERE_GE_2
        assertRule(new QcSeverityRules.Damage(1, 9, 0, 0, false), "HAS_FATAL", QcSeverity.FATAL);
    }

    @Test
    @DisplayName("边界五问：空 / null / null 元素 / 空标签 / 非缺陷词，都不许炸")
    void boundariesDoNotBlowUp() {
        assertEquals("合格", QcSeverityRules.judge((List<QcDefect>) null, false).severity().label());
        assertEquals("合格", QcSeverityRules.judge(List.of(), false).severity().label());
        // 有个 null 元素：其余照常计数，不炸
        assertEquals("严重", QcSeverityRules.judge(
                Arrays.asList(d("严重"), null), false).severity().label());
        // severity 为 null / 空串 / 空白 / 认不出：全部跳过
        assertEquals("合格", QcSeverityRules.judge(
                Arrays.asList(d(null), d(""), d("   "), d("说不清")), false).severity().label());
        // "合格"不是一种缺陷，不进任何计数
        assertEquals("合格", QcSeverityRules.judge(
                List.of(d("合格"), d("合格")), false).severity().label());
    }
    @Test
    @DisplayName("真实样本：报告 8/12/6/11 走完整链路（中文标签，不是编的）")
    void realSamplesFromDatabase() {
        // 报告 8：严重×2 + 一般×2 → 致命（旧三级规则只判得出"一般"）
        assertVerdict(QcSeverityRules.judge(defects("严重", "严重", "一般", "一般"), false),
                "SEVERE_GE_2", QcSeverity.FATAL);
        // 报告 12：严重×1 + 一般×1 → 严重
        assertVerdict(QcSeverityRules.judge(defects("严重", "一般"), false),
                "SEVERE_1", QcSeverity.SEVERE);
        // 报告 6：一般×1 + 轻微×1 → 一般
        assertVerdict(QcSeverityRules.judge(defects("一般", "轻微"), false),
                "GENERAL_1", QcSeverity.GENERAL);
        // 报告 11：轻微×1 → 合格（容忍单条轻微）
        assertVerdict(QcSeverityRules.judge(defects("轻微"), false),
                "TOLERATE_MINOR_1", QcSeverity.QUALIFIED);
    }

    @Test
    @DisplayName("历史英文词表：CRITICAL→致命 / HIGH→严重 / MEDIUM→一般 / LOW→轻微 / WARNING→一般")
    void legacyEnglishVocabulary() {
        assertVerdict(QcSeverityRules.judge(defects("CRITICAL"), false), "HAS_FATAL", QcSeverity.FATAL);
        assertVerdict(QcSeverityRules.judge(defects("HIGH"), false),     "SEVERE_1",  QcSeverity.SEVERE);
        assertVerdict(QcSeverityRules.judge(defects("MEDIUM"), false),   "GENERAL_1", QcSeverity.GENERAL);
        assertVerdict(QcSeverityRules.judge(defects("LOW"), false),      "TOLERATE_MINOR_1", QcSeverity.QUALIFIED);
        assertVerdict(QcSeverityRules.judge(defects("WARNING"), false),  "GENERAL_1", QcSeverity.GENERAL);
    }

    @Test
    @DisplayName("count 必须全量扫描：两个严重不能被数成一个")
    void countScansTheWholeList() {
        QcSeverityRules.Damage damage =
                QcSeverityRules.count(defects("严重", "严重", "一般", "一般"), false);
        assertEquals(0, damage.fatal());
        assertEquals(2, damage.severe());
        assertEquals(2, damage.general());
        assertEquals(0, damage.minor());
        assertFalse(damage.scrap());
        // scrap 是外部事实，原样搬运，不参与计数
        assertTrue(QcSeverityRules.count(null, true).scrap());
    }

}