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