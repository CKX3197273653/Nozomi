package org.mate.mate10.common.qc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/*
* 从质检报告抽出5个头部字段
* 标签+分隔符+值 不做任何模糊猜测
* */
public final class QcReportFieldExtractor {

    private static final Map<String, List<String>> ALIASES = new LinkedHashMap<>();
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        // 不写"产品"泛化标签,容易把产品批次的值吃成"批次"
        ALIASES.put("reportNo", List.of("报告编号", "报告号", "质检单号", "单据编号"));
        ALIASES.put("productName", List.of("产品名称", "产品名", "品名"));
        ALIASES.put("productBatch", List.of("产品批次", "批次号", "批次", "批号"));
        ALIASES.put("productionLine", List.of("生产线", "产线", "线别"));
        ALIASES.put("inspector", List.of("检验员", "质检员", "检验人", "检查员"));

        LABELS.put("reportNo", "报告编号");
        LABELS.put("productName", "产品名称");
        LABELS.put("productBatch", "产品批次");
        LABELS.put("productionLine", "生产线");
        LABELS.put("inspector", "检验员");
    }

    private static final String RAW_VALUE = "([^\\s:：,，。;；|]{1,40})";

    /*
    * OCR(tesseract) 会在每个汉字之间插空格: "报 告 编 号 : R20260818001"。
    * 而下面 PATTERNS 的标签是硬匹配, 中间不许夹空格 —— 不归一就只能靠 REPORT_NO_FALLBACK 抽到编号,
    * 其余 4 个字段全部落空(实测: 真接口 missing = 产品名称/产品批次/生产线/检验员)。
    *
    * 只删【汉字之间的 空格/不间断空格】, 绝不动 TAB —— 也不能用 \s+ :
    *   \s+ 会把换行也吃掉 -> "质检报告\n\n报告编号" 粘成一行 -> 值串到下一个标签
    *   (实测 productName 抽出 "转向节左产品批次")。
    *   把 \t 纳入字符类则会吃掉 Word 表格的单元格分隔符:
    *   POI 的 XWPFWordExtractor 读表格输出 "产品名称<TAB>转向节（左）",
    *   汉字标签与汉字值之间那个 \t 一旦被删 -> 粘成 "产品名称转向节（左）"
    *   -> 正则的 [\s:：]+ 落空 -> 产品名称/生产线 双双抽不到
    *   (真接口实测: 识别=3项 未识别=[产品名称, 生产线]; 产品批次/质检员 因值是拉丁字母幸存)
    * 同时保留拉丁词之间的空格("Aston Martin" 不会被粘成 "AstonMartin")。
    *
    * 包可见是为了让测试能直接断言这条归一规则本身, 而不是只黑盒猜。
    * */
    static final Pattern CJK_GAP =
            Pattern.compile("(?<=[\\u4e00-\\u9fa5])[ \\u00a0]+(?=[\\u4e00-\\u9fa5])");

    private static final String ANY_LABEL = ALIASES.values().stream()
            .flatMap(List::stream)
            .sorted(java.util.Comparator.comparingInt(String::length).reversed())
            .collect(java.util.stream.Collectors.joining("|"));

    private static final String VALUE =
            "(?!(?:" + ANY_LABEL + ")[\\s:：])" + RAW_VALUE;

    private static final Map<String, Pattern> PATTERNS = new LinkedHashMap<>();

    static {
        ALIASES.forEach((field, labels) -> PATTERNS.put(field,
                Pattern.compile("(?:" + String.join("|", labels) + ")[\\s:：]+" + VALUE)));
    }

    private static final Pattern REPORT_NO_FALLBACK = Pattern.compile("\\bR\\d{10,12}\\b");

    private QcReportFieldExtractor() {
    }

    public static Extracted extract(String text) {
        if (text == null || text.isBlank()) {
            return new Extracted(null, null, null, null, null);
        }
        // 先做一次 OCR 字间空格归一: 对 PDF/Word/Excel 的文本是幂等空操作, 只对图片 OCR 生效
        text = CJK_GAP.matcher(text).replaceAll("");
        String reportNo = find(text, "reportNo");
        if (reportNo == null) {
            Matcher m = REPORT_NO_FALLBACK.matcher(text);
            if (m.find()) {
                reportNo = m.group();
            }
        }
        return new Extracted(reportNo,
                find(text, "productName"),
                find(text, "productBatch"),
                find(text, "productionLine"),
                find(text, "inspector"));
    }

    private static String find(String text, String field) {
        Matcher m = PATTERNS.get(field).matcher(text);
        if (!m.find()) {
            return null;
        }
        String value = m.group(1).trim();
        return value.isEmpty() ? null : value;
    }


    public record Extracted(String reportNo, String productName, String productBatch,
                            String productionLine, String inspector) {

        public Map<String, String> recognized() {
            Map<String, String> map = new LinkedHashMap<>();
            putIfPresent(map, "reportNo", reportNo);
            putIfPresent(map, "productName", productName);
            putIfPresent(map, "productBatch", productBatch);
            putIfPresent(map, "productionLine", productionLine);
            putIfPresent(map, "inspector", inspector);
            return map;
        }

        public List<String> missing() {
            List<String> missing = new ArrayList<>();
            addIfBlank(missing, "reportNo", reportNo);
            addIfBlank(missing, "productName", productName);
            addIfBlank(missing, "productBatch", productBatch);
            addIfBlank(missing, "productionLine", productionLine);
            addIfBlank(missing, "inspector", inspector);
            return missing;
        }

        private static void putIfPresent(Map<String, String> map, String field, String value) {
            if (value != null && !value.isBlank()) {
                map.put(field, value);
            }
        }

        private static void addIfBlank(List<String> missing, String field, String value) {
            if (value == null || value.isBlank()) {
                missing.add(LABELS.get(field));
            }
        }
    }
}