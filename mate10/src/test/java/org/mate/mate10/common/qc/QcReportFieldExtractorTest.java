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

    /* ==================== OCR 汉字间空格 ====================
     * tesseract 对中文逐字插空格："报 告 编 号 : R20260818001"。
     * 标签是硬匹配，不归一就只有 reportNo 能靠兜底正则命中。
     * 归一本身有两个坑，各配一条反例。 */

    /**
     * 正例：OCR 文本五个字段都要抽到，且值必须干净。
     * 无归一 -> productName 为 null（FAIL）；
     * 归一写成 \s+ -> 换行被吃掉，值串成 "转向节左产品批次"（也 FAIL）。
     */
    @Test
    void 正例_OCR字间空格也能抽到且值不串行() {
        QcReportFieldExtractor.Extracted e = QcReportFieldExtractor.extract("""
                报 告 编 号 : R20260818001
                产 品 名 称 : 转 向 节 左
                产 品 批 次 : SY-20261018-A
                生 产 线 : 悬 挂 产 线
                检 验 员 : 小 王
                """);

        assertEquals("R20260818001", e.reportNo());
        assertEquals("转向节左", e.productName());
        assertEquals("SY-20261018-A", e.productBatch());
        assertEquals("悬挂产线", e.productionLine());
        assertEquals("小王", e.inspector());
        assertTrue(e.missing().isEmpty(), "五字段都该抽到, 实际 missing=" + e.missing());
    }

    /** 反例守卫：两行汉字之间夹换行时，换行不能被当成"字间空白"删掉 */
    @Test
    void 反例_归一不能吃掉换行() {
        String normalized = QcReportFieldExtractor.CJK_GAP
                .matcher("质 检 报 告\n报 告 编 号 : R20260818001").replaceAll("");

        assertEquals(2, normalized.split("\n").length,
                "换行必须保留, 实际归一结果=[" + normalized + "]");
    }

    /** 反例守卫：拉丁词内部的空格不能被粘掉（否则 "Aston Martin" -> "AstonMartin"） */
    @Test
    void 反例_归一不碰拉丁词之间的空格() {
        String normalized = QcReportFieldExtractor.CJK_GAP
                .matcher("产 品 名 称 : Aston Martin").replaceAll("");

        assertTrue(normalized.contains("Aston Martin"), "实际归一结果=[" + normalized + "]");
    }

    /* ==================== Word 表格：单元格用 TAB 分隔 ====================
     * POI 的 XWPFWordExtractor 读表格时把单元格用 \t 连起来（实测 1796806305725.docx）：
     *     产品名称<TAB>转向节（左）<LF>生产线<TAB>悬挂产线
     * 值也是汉字时，若归一化连 \t 一起删，会粘成 "产品名称转向节（左）"，
     * 正则的 [\s:：]+ 落空 -> 产品名称/生产线 双双抽不到
     * （产品批次/质检员 因值是拉丁字母得以幸存，真接口实测 识别=3项）。 */

    /** 正例：Word 表格（标签与值是相邻单元格，TAB 分隔）五字段都要抽到 */
    @Test
    void 正例_Word表格用TAB分隔也能抽到() {
        QcReportFieldExtractor.Extracted e = QcReportFieldExtractor.extract(
                "产品质量检验报告\n"
                        + "报告编号：R20261018001\n"
                        + "产品名称\t转向节（左）\n"
                        + "产品批次\tSY-20261018-A\n"
                        + "生产线\t悬挂产线\n"
                        + "质检员\ttest001\n");

        assertEquals("R20261018001", e.reportNo());
        assertEquals("转向节（左）", e.productName(), "汉字标签+汉字值之间的 TAB 必须当分隔符");
        assertEquals("SY-20261018-A", e.productBatch());
        assertEquals("悬挂产线", e.productionLine());
        assertEquals("test001", e.inspector());
        assertTrue(e.missing().isEmpty(), "五字段都该抽到, 实际 missing=" + e.missing());
    }

    /** 反例守卫：归一化不许吃掉 TAB（它是表格的结构分隔符） */
    @Test
    void 反例_归一不能吃掉TAB() {
        String normalized = QcReportFieldExtractor.CJK_GAP
                .matcher("产品名称\t转向节").replaceAll("");

        assertTrue(normalized.contains("\t"),
                "TAB 必须保留, 实际归一结果=[" + normalized + "]");
    }
}