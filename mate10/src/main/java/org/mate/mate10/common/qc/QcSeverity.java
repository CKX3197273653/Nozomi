package org.mate.mate10.common.qc;

public enum QcSeverity {
    QUALIFIED(0, "合格"),
    MINOR(1, "轻微"),
    GENERAL(2, "一般"),
    SEVERE(3, "严重"),
    FATAL(4, "致命");

    private final int rank;
    private final String label;

    QcSeverity(int rank, String label){
        this.rank = rank;
        this.label = label;
    }

    public int rank(){
        return  rank;
    }
    public String label(){
        return label;
    }

    public boolean atLeast(QcSeverity other){
        return this.rank >= other.rank;
    }

    /*
    * 宽松解析: 认不出返回null.由调用方决定怎么报错(QcReportStatus.of)相同
    * 顺序必须"先强后弱":致命 -> 严重 -> 一般 -> 轻微 -> 合格,否则"致命"会被"严重"规则吃掉
    *
    * 【只给 AI 输出用】AI 会返回 "SEVERE(严重)" / "高" / "WARNING" 这类写法, 必须容错。
    * 表单输入不能用它 —— "超高" 含 "高" 会被判成「严重」, 错得毫无痕迹。表单请用 parseExact。
    * */
    public static QcSeverity parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim().toUpperCase();
        if (s.contains("致命") || s.contains("FATAL") || s.contains("CRITICAL")) return FATAL;
        if (s.contains("严重") || s.contains("SEVERE") || s.contains("HIGH") || s.contains("高")) return SEVERE;
        if (s.contains("一般") || s.contains("GENERAL") || s.contains("MEDIUM") || s.contains("WARNING")) return GENERAL;
        if (s.contains("轻微") || s.contains("MINOR") || s.contains("LOW")) return MINOR;
        if (s.contains("合格") || s.contains("QUALIFIED") || s.contains("NORMAL")) return QUALIFIED;
        return null;
    }

    /*
    * 严格解析: 只认"完整写法", 不做 contains 模糊匹配 —— 表单/接口入参用这个。
    * 中文标签(合格/轻微/一般/严重/致命) 或 已知英文别名(NONE/LOW/MEDIUM/WARNING/HIGH/CRITICAL…) 之外, 一律 null,
    * 由调用方报 400 让用户自己改。宁可他改一次, 也不要静默存一个错等级。
     * <p>
     * 注意: 别名表必须和 parse() 以及前端 severity.js 的 ALIAS 对齐。
     * 曾经漏过 WARNING —— parse 认、parseExact 不认、前端也不认, 同一个词三个答案。
    * */
    public static QcSeverity parseExact(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        for (QcSeverity value : values()) {
            if (value.label.equals(s)) {
                return value;
            }
        }
        return switch (s.toUpperCase()) {
            case "NONE", "NORMAL", "QUALIFIED" -> QUALIFIED;
            case "MINOR", "LOW" -> MINOR;
            case "GENERAL", "MEDIUM", "WARNING" -> GENERAL;
            case "SEVERE", "HIGH" -> SEVERE;
            case "FATAL", "CRITICAL" -> FATAL;
            default -> null;
        };
    }
}
