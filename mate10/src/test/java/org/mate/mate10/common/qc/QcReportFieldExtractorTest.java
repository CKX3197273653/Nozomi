package org.mate.mate10.common.qc;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class QcReportFieldExtractorTest {

    private static final String FULL = """
            质检报告
            报告编号: R20260809003
            产品名称: 铝合金外壳
            产品批次: B2026-08
            生产线: 3号线
            检验员: 张三
            结论: 表面有轻微划痕
            """;

    @Test
    void 正例_五字段齐全() {
        QcReportFieldExtractor.Extracted e = QcReportFieldExtractor.extract(FULL);

        assertEquals("R20260809003", e.reportNo());
        assertEquals("铝合金外壳", e.productName());
        assertEquals("B2026-08", e.productBatch());
        assertEquals("3号线", e.productionLine());
        assertEquals("张三", e.inspector());
        assertTrue(e.missing().isEmpty(), "五字段都识别到, missing 必须为空");
        assertEquals(5, e.recognized().size());
    }

    @Test
    void 反例_无关文本一律不猜() {
        QcReportFieldExtractor.Extracted e = QcReportFieldExtractor.extract("今天天气不错, 车间很干净");

        assertNull(e.reportNo());
        assertNull(e.productName());
        assertNull(e.productBatch());
        assertNull(e.productionLine());
        assertNull(e.inspector());
        assertTrue(e.recognized().isEmpty(), "一个都没识别到, 不能凭猜填任何字段");
        assertEquals(5, e.missing().size());
    }

    @Test
    void 反例_空文本不抛异常() {
        QcReportFieldExtractor.Extracted e = QcReportFieldExtractor.extract(null);
        assertTrue(e.recognized().isEmpty());
        assertEquals(5, e.missing().size());
        assertTrue(QcReportFieldExtractor.extract("   ").recognized().isEmpty());
    }

    /**
     * 这条是"防串味"的护栏：别名里若混进泛化标签（如 产品），
     * "产品" 会先命中 "产品批次: B2026-08"，把值吃成 "批次"。
     */
    @Test
    void 反例_产品批次不能被产品名称抢走() {
        QcReportFieldExtractor.Extracted e =
                QcReportFieldExtractor.extract("产品批次: B2026-08");

        assertEquals("B2026-08", e.productBatch());
        assertNull(e.productName(), "没有产品名称标签, productName 必须是 null, 不能是 '批次'");
    }

    @Test
    void 反例_没有分隔符就不认() {
        QcReportFieldExtractor.Extracted e =
                QcReportFieldExtractor.extract("产品名称铝合金外壳 产品批次B2026-08");

        assertNull(e.productName());
        assertNull(e.productBatch());
    }

    @Test
    void 正例_全角冒号与换行混排() {
        QcReportFieldExtractor.Extracted e = QcReportFieldExtractor.extract("""
                报告编号：R20260811002
                检验员：
                李四
                """);

        assertEquals("R20260811002", e.reportNo());
        assertEquals("李四", e.inspector(), "标签与值之间隔了换行也要认出来");
        assertNull(e.productName());
    }

    @Test
    void 正例_只有编号没有标签时走兜底() {
        QcReportFieldExtractor.Extracted e =
                QcReportFieldExtractor.extract("本单编号见附件, 关联 R20260809003 号单据");

        assertEquals("R20260809003", e.reportNo());
    }

    @Test
    void 标签存在但值为空时不乱给值() {
        QcReportFieldExtractor.Extracted e =
                QcReportFieldExtractor.extract("报告编号:\n检验员:");

        assertNull(e.reportNo());
        assertNull(e.inspector());
    }

    @Test
    void recognized只包含识别到的字段() {
        Map<String, String> fields = QcReportFieldExtractor
                .extract("产品名称: 铝合金外壳").recognized();

        assertEquals(1, fields.size());
        assertEquals("铝合金外壳", fields.get("productName"));
        assertFalse(fields.containsKey("productBatch"), "识别不到的字段不能以 null 出现在 map 里");
    }
}