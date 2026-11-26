package org.mate.mate10.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mate.mate10.common.qc.QcSeverity;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 缺陷等级归一：AI 吐什么，落库只能是中文五级。
 * 旧实现在这一组里会有 2 条挂：「严重」被判成 CRITICAL、「合格」原样落库。
 */
class AiResultParserSeverityTest {

    private static final Set<String> LEGAL = Stream.of(QcSeverity.values())
            .map(QcSeverity::label).collect(Collectors.toSet());

    private static String severityOf(String raw) {
        String json = raw == null
                ? "{\"defects\":[{\"defectType\":\"划痕\"}]}"
                : "{\"defects\":[{\"defectType\":\"划痕\",\"severity\":\"" + raw + "\"}]}";
        List<?> defects = new AiResultParser().parse(json, 1L).getDefects();
        assertEquals(1, defects.size(), "缺陷条数应保持 1");
        return ((org.mate.mate10.entity.qc.QcDefect) defects.get(0)).getSeverity();
    }

    @Test
    @DisplayName("中文五级：原样通过，且「严重」不许被抬成致命")
    void chineseLabelsPassThrough() {
        assertEquals("轻微", severityOf("轻微"));
        assertEquals("一般", severityOf("一般"));
        assertEquals("严重", severityOf("严重"));
        assertEquals("致命", severityOf("致命"));
    }

    @Test
    @DisplayName("英文词表：CRITICAL→致命 / HIGH→严重 / MEDIUM→一般 / LOW→轻微")
    void englishAliasesMapToChinese() {
        assertEquals("致命", severityOf("CRITICAL"));
        assertEquals("致命", severityOf("FATAL"));
        assertEquals("严重", severityOf("HIGH"));
        assertEquals("严重", severityOf("SEVERE"));
        assertEquals("一般", severityOf("MEDIUM"));
        assertEquals("一般", severityOf("GENERAL"));
        assertEquals("轻微", severityOf("LOW"));
        assertEquals("轻微", severityOf("MINOR"));
    }

    @Test
    @DisplayName("兜底：缺省 / 空串 / 认不出 / 「合格」，一律落「一般」而不是静默变合格")
    void unknownFallsBackToGeneral() {
        assertEquals("一般", severityOf(null));
        assertEquals("一般", severityOf(""));
        assertEquals("一般", severityOf("中"));
        assertEquals("一般", severityOf("说不清"));
        // 缺陷的等级不可能是「合格」，这是矛盾数据 —— 必须被兜底掉
        assertEquals("一般", severityOf("合格"));
        assertEquals("一般", severityOf("NORMAL"));
    }

    @Test
    @DisplayName("不变量：任何输入落库后都必须属于五级词表")
    void alwaysLegal() {
        for (String raw : List.of("合格", "轻微", "一般", "严重", "致命",
                "CRITICAL", "HIGH", "MEDIUM", "LOW", "NONE", "中", "", "???", "超高")) {
            assertTrue(LEGAL.contains(severityOf(raw)), "非法等级落库: " + raw + " -> " + severityOf(raw));
        }
    }
}