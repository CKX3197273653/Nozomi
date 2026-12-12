package org.mate.mate10.agent.qc;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.document.ReportMemoryDocument;
import org.mate.mate10.entity.qc.QcDefect;
import org.mate.mate10.entity.qc.QcProductionParam;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.service.RagService;
import org.mate.mate10.service.ReportMemoryService;
import org.mate.mate10.service.qc.QcDefectService;
import org.mate.mate10.service.qc.QcProductionParamService;
import org.mate.mate10.service.qc.QcReportService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
//质检 Agent 工具及
public class QcAgentTools {
    private final QcReportService reportService;
    private final QcDefectService defectService;
    private final QcProductionParamService paramService;
    private final RagService ragService;
    private final ReportMemoryService reportMemoryService;

    //相似度阈值外置(application.yml: app.rag.similar.min-score)
    //理由: 数据量还小(27 条缺陷), 0.30 只能靠"该挡的挡住"来校准; 将来样本变多要能调, 不硬编码
    @Value("${app.rag.similar.min-score:0.3}")
    private double similarMinScore;

    //统计工具的参数上限: 模型可能传 9999, 不夹取会拖慢查询
    private static final int MAX_TREND_DAYS = 90;
    private static final int MAX_BATCH_LIMIT = 20;
    private static final int MAX_SIMILAR_LIMIT = 10;

    public QcAgentTools(QcReportService reportService, QcDefectService defectService, RagService ragService,
                        QcProductionParamService paramService, ReportMemoryService reportMemoryService) {
        this.reportService = reportService;
        this.defectService = defectService;
        this.ragService = ragService;
        this.paramService = paramService;
        this.reportMemoryService = reportMemoryService;

    }
    @Tool("""
        获取质检报告的基本信息。
        返回：报告编号、产品名称、产品批次、生产线、质检员、
             报告状态、缺陷总数、严重等级(NORMAL/WARNING/CRITICAL)。
        用途：分析某个报告时，建议先调用本工具了解背景。
        注意：reportId 必须是数字，若不知道 ID 请先向用户询问。
        """)
    public String getReport(@P("质检报告 ID，整数") Long reportId) {
        log.info("[Tool] getReport(reportId={})", reportId);
        QcReport r = reportService.getById(reportId);
        if (r == null) {
            return "未找到 ID 为 " + reportId + " 的质检报告。";
        }
        return """
            报告ID: %s
            报告编号: %s
            产品名称: %s
            产品批次: %s
            生产线: %s
            质检员: %s
            质检时间: %s
            状态: %s
            缺陷总数: %s
            严重等级: %s
            """.formatted(
                r.getId(), r.getReportNo(), r.getProductName(), r.getProductBatch(),
                r.getProductionLine(), r.getInspector(), r.getInspectTime(),
                r.getStatus(), r.getTotalDefects(), r.getSeverityLevel());
    }

    @Tool("""
        查询指定质检报告下的全部缺陷记录。
        返回每条缺陷的：类型、位置、严重程度(LOW/MEDIUM/HIGH/CRITICAL)、
        描述、AI置信度、是否已人工确认。
        用途：了解报告的缺陷构成，判断是否存在某种问题模式
             （例如集中在某个位置、某类缺陷占比异常高）。
        """)
    public String getDefects(@P("质检报告 ID，整数") Long reportId) {
        log.info("[Tool] getDefects(reportId={})", reportId);
        List<QcDefect> list = defectService.getByReportId(reportId);
        if (list == null || list.isEmpty()) {
            return "报告 " + reportId + " 下没有缺陷记录（可能是合格品）。";
        }
        return list.stream()
                .map(d -> "  - 类型=%s | 位置=%s | 严重=%s | 置信度=%s | 已确认=%s | 描述=%s"
                        .formatted(d.getDefectType(), d.getDefectPosition(), d.getSeverity(),
                                d.getConfidence(),
                                (d.getIsConfirmed() != null && d.getIsConfirmed() == 1 ? "是" : "否"),
                                d.getDescription()))
                .collect(Collectors.joining("\n", "共 " + list.size() + " 条缺陷：\n", ""));
    }

    @Tool("""
        检索质检知识库，获取质量标准、检验规范、缺陷处理建议等资料。
        用途：需要判断"该缺陷是否超标""应当如何处理"时调用。
        建议：用具体的问题检索，例如"尺寸偏差的允差范围"，
             不要用宽泛的"质检标准"。
        """)
    public String searchKnowledge(
            @P("检索问题，用自然语言描述") String question) {
        log.info("[Tool] searchKnowledge(question={})", question);
        String result = ragService.retrieve(question);
        return (result == null || result.isBlank())
                ? "知识库中没有检索到与该问题相关的内容。"
                : result;
    }


    @Tool("""
    按【报告编号】查询质检报告。
    报告编号是业务编号（形如 R20260808001），
    与数据库主键 ID（纯数字，如 15）不同。
    当用户提供的是带字母前缀的编号时，先用本工具换取数字 ID。
    返回：报告ID、产品名称、批次、生产线、状态、缺陷总数、严重等级。
    用途：拿到报告ID 后，再调用 getReport / getDefects 继续调查。
    """)
    public String getReportByNo(@P("报告编号，形如 R20260808001") String reportNo) {
        log.info("[Tool] getReportByNo(reportNo={})", reportNo);
        QcReport r = reportService.getByReportNo(reportNo);
        if (r == null) {
            return "未找到报告编号为 " + reportNo + " 的质检报告。"
                    + "请确认编号是否正确（形如 R20260808001），或改用数字 ID 查询。";
        }
        return """
                报告ID: %s      ← 后续请用这个数字 ID 调用 getReport / getDefects
                报告编号: %s
                产品名称: %s
                产品批次: %s
                生产线: %s
                质检员: %s
                状态: %s
                缺陷总数: %s
                严重等级: %s
                """.formatted(
                r.getId(), r.getReportNo(), r.getProductName(), r.getProductBatch(),
                r.getProductionLine(), r.getInspector(), r.getStatus(),
                r.getTotalDefects(), r.getSeverityLevel());
    }
    @Tool("""
        查询指定报告的【生产参数】（工艺实测数据）。
        返回：温度(°C)、压力(MPa)、湿度(%)、速度(rpm)、操作员、备注。
        用途：判断缺陷是否由工艺参数异常导致时，必须调用本工具获取【实测值】，
             不要用知识库案例里的参数代替 —— 那是别的报告的记录。
        提示：报告里的 remark 字段常包含工艺异常的直接线索（如"温度严重超标"）。
        """)
    public String getProductionParams(@P("质检报告 ID，整数") Long reportId) {
        log.info("[Tool] getProductionParams(reportId={})", reportId);

        QcProductionParam p = paramService.getByReportId(reportId);
        if (p == null) {
            return "报告 " + reportId + " 没有生产参数记录。";
        }
        return """
            温度: %s °C
            压力: %s MPa
            湿度: %s %%
            速度: %s rpm
            操作员: %s
            备注: %s
            """.formatted(
                p.getTemperature(),
                p.getPressure(),
                p.getHumidity(),
                p.getSpeed(),
                p.getOperator(),
                p.getRemark() == null ? "-" : p.getRemark());
    }

    // ==================== 统计类工具（全部只读） ====================
    //口径统一说明: 所有统计 SQL 都带 deleted = 0, 已归档报告不计入。
    //这不是可选项 —— 归档 = 业务下线, 让它继续进统计会把合格率算歪。

    @Tool("""
            获取全局质检概览：报告总数、合格报告数、合格率、待处理数、缺陷总数。
            口径：已归档报告不计入；合格判定看 severity_level = '合格'，与缺陷数是否为 0 无关。
            用途：回答"整体质量怎么样""合格率多少""还有多少待处理"这类全局问题；
                 也可作为横向对比的起点 —— 先看全局，再下钻到生产线 / 批次 / 缺陷类型。
            注意：本工具不需要报告编号，用户问全局问题时直接调用，不要因为"没有编号"就拒绝回答。
            """)
    public String getQualityOverview() {
        log.info("[Tool] getQualityOverview()");
        Map<String, Object> m = reportService.countOverview();
        if (m == null || m.isEmpty()) {
            return "暂无质检数据。";
        }
        long total = toLong(m.get("total"));
        long qualified = toLong(m.get("qualified"));
        long pending = toLong(m.get("pending"));
        long defects = toLong(m.get("defects"));
        String rate = total == 0 ? "-" : String.format("%.1f%%", 100.0 * qualified / total);
        return """
                全局质检概览（已归档报告不计入）：
                  报告总数: %d
                  合格报告: %d
                  合格率: %s        ← 口径: severity_level = '合格'
                  待处理(PENDING): %d
                  缺陷总数: %d
                """.formatted(total, qualified, rate, pending, defects);
    }

    @Tool("""
            获取最近 N 天的质检趋势（按天）：每天的报告数、缺陷数。
            用途：回答"最近质量在变好吗""哪天问题最多""这周比上周如何"这类趋势问题。
            注意：days 取 1~90 的整数（超出会被夹取）；
                 按【质检时间 inspect_time】归日，不是创建时间。
            """)
    public String getReportTrend(@P("统计天数，1~90 的整数") int days) {
        int d = Math.max(1, Math.min(days, MAX_TREND_DAYS));
        log.info("[Tool] getReportTrend(days={} -> {})", days, d);
        List<Map<String, Object>> rows = reportService.countByTimeTrend(d);
        if (rows == null || rows.isEmpty()) {
            return "最近 " + d + " 天没有质检记录。";
        }
        long sumReport = 0;
        long sumDefect = 0;
        StringBuilder sb = new StringBuilder("最近 " + d + " 天质检趋势（按 inspect_time 归日，已归档不计入）：\n");
        for (Map<String, Object> r : rows) {
            long rc = toLong(r.get("totalCount"));
            long dc = toLong(r.get("defectCount"));
            sumReport += rc;
            sumDefect += dc;
            sb.append("  ").append(r.get("date"))
              .append("  报告 ").append(rc)
              .append("  缺陷 ").append(dc).append("\n");
        }
        sb.append("  合计: 报告 ").append(sumReport).append(", 缺陷 ").append(sumDefect);
        return sb.toString();
    }

    @Tool("""
            按【生产线】统计报告数与缺陷数，按报告数降序。
            口径：已归档报告不计入。
            用途：回答"哪条产线问题最多""各产线质量对比"这类问题；
                 拿到生产线名后，可再用 getProductBatchStats 继续下钻到批次。
            """)
    public String getProductionLineStats() {
        log.info("[Tool] getProductionLineStats()");
        List<Map<String, Object>> rows = reportService.countByProductionLine();
        if (rows == null || rows.isEmpty()) {
            return "暂无生产线统计数据。";
        }
        StringBuilder sb = new StringBuilder("各生产线统计（已归档不计入，按报告数降序）：\n");
        long sumReport = 0;
        long sumDefect = 0;
        for (Map<String, Object> r : rows) {
            long rc = toLong(r.get("totalCount"));
            long dc = toLong(r.get("defectCount"));
            sumReport += rc;
            sumDefect += dc;
            sb.append("  生产线=").append(nullSafe(r.get("production_line")))
              .append("  报告 ").append(rc)
              .append("  缺陷 ").append(dc).append("\n");
        }
        sb.append("  合计: 报告 ").append(sumReport).append(", 缺陷 ").append(sumDefect);
        return sb.toString();
    }

    @Tool("""
            按【产品批次】统计：报告数、缺陷条数、合格率(%)，按缺陷条数降序。
            口径：已归档报告不计入；合格率 = 该批次中 severity_level='合格' 的报告数 / 该批次报告数。
            用途：回答"哪个批次最差""某批次合格率多少"这类问题。
            注意：limit 取 1~20 的整数（超出会被夹取）。
                 「报告数」与「缺陷条数」是两个不同口径，回答时不要混用。
            """)
    public String getProductBatchStats(@P("返回批次数，1~20 的整数") int limit) {
        int n = Math.max(1, Math.min(limit, MAX_BATCH_LIMIT));
        log.info("[Tool] getProductBatchStats(limit={} -> {})", limit, n);
        List<Map<String, Object>> rows = reportService.countByProductBatch(n);
        if (rows == null || rows.isEmpty()) {
            return "暂无产品批次统计数据。";
        }
        StringBuilder sb = new StringBuilder("产品批次统计 Top " + n + "（已归档不计入，按缺陷条数降序）：\n");
        for (Map<String, Object> r : rows) {
            Object pr = r.get("passRate");
            sb.append("  批次=").append(nullSafe(r.get("product_batch")))
              .append("  生产线=").append(nullSafe(r.get("production_line")))
              .append("  报告 ").append(toLong(r.get("totalCount")))
              .append("  缺陷 ").append(toLong(r.get("count")))
              .append("  合格率 ").append(pr == null ? "-" : String.format("%.1f%%", toDouble(pr)))
              .append("\n");
        }
        sb.append("  说明：报告数=该批次的报告条数，缺陷=这些报告下的缺陷记录总数");
        return sb.toString();
    }

    @Tool("""
            按【缺陷类型】统计缺陷条数，降序。
            口径：只统计未归档报告下的缺陷。
            用途：回答"哪种缺陷最常见""缺陷构成是怎样的"这类问题；
                 拿到高发类型后，可用 searchKnowledge 查该类缺陷的判定标准与处理建议。
            """)
    public String getDefectTypeStats() {
        log.info("[Tool] getDefectTypeStats()");
        List<Map<String, Object>> rows = defectService.countByDefectType();
        if (rows == null || rows.isEmpty()) {
            return "暂无缺陷类型统计数据。";
        }
        StringBuilder sb = new StringBuilder("缺陷类型分布（已归档报告下的缺陷不计入）：\n");
        long sum = 0;
        for (Map<String, Object> r : rows) {
            long c = toLong(r.get("defectCount"));
            sum += c;
            sb.append("  ").append(nullSafe(r.get("defect_type")))
              .append("  ").append(c).append("\n");
        }
        sb.append("  合计: ").append(sum);
        return sb.toString();
    }

    @Tool("""
            按【严重程度】统计缺陷条数，降序（如 合格/轻微/一般/严重/致命）。
            口径：只统计未归档报告下的缺陷；严重程度可能被人工确认覆盖，值可能为空。
            用途：回答"严重或致命缺陷有多少""风险分布如何"这类问题。
            """)
    public String getSeverityStats() {
        log.info("[Tool] getSeverityStats()");
        List<Map<String, Object>> rows = defectService.countBySeverity();
        if (rows == null || rows.isEmpty()) {
            return "暂无严重程度统计数据。";
        }
        StringBuilder sb = new StringBuilder("缺陷严重程度分布（已归档不计入）：\n");
        long sum = 0;
        for (Map<String, Object> r : rows) {
            long c = toLong(r.get("count"));
            sum += c;
            sb.append("  ").append(nullSafe(r.get("severity")))
              .append("  ").append(c).append("\n");
        }
        sb.append("  合计: ").append(sum);
        return sb.toString();
    }

    // ==================== F2-1 相似报告（只读） ====================
    //相似的定义（2026-12-12 与用户定稿）:
    //  症状相似 = IDF 加权的缺陷类型重合度。罕见缺陷权重大、大众缺陷权重小,
    //  所以"只共用一个常见缺陷"(如尺寸超差)不会被判为相似 —— 这是用户明确要求的判据。
    //  根因相似 = report_memory 里已有有效结论时带出来, 由 Agent 自己比对, 代码不做语义判断
    //  （LLM 每次措辞不同, 字符串比较永远匹配不上; 模型读两段结论就能判断）。
    //参数不参与打分: 用户指出"按温度数值接近算会把无关报告混进来", 且正常范围内参数趋同、没有区分度。

    @Tool("""
            查找与指定报告【相似】的历史报告，回答"这个问题以前出现过吗、上次怎么处理的"。
            相似度 = IDF 加权的缺陷类型重合度：在【本系统历史报告】中出现的份数越少，权重越高；出现越频繁，权重越低。
            因此"只共享一个常见缺陷"的报告不会被判为相似（阈值默认 30%）。
            重要：权重的高低【只由本系统历史报告的数据频率决定】，与知识库标准里的"常规条目/罕见条目"分类无关。
            回答时不要混用这两个口径（例如不要因为某缺陷在标准处理表里是常规项，就说它"IDF 权重低"）。
            若相似报告已有【根因结论档案】，会附上结论摘要 —— 你可据此判断是否同一根因、可否复用处置建议。
            返回按相似度降序，最多 topK 条；低于阈值的候选不返回。
            注意：reportNo 是业务编号（形如 R20261018999），不是数字 ID。
            """)
    public String findSimilarReports(
            @P("报告编号，形如 R20261018999") String reportNo,
            @P("返回条数，1~10 的整数") int topK) {
        int k = Math.max(1, Math.min(topK, MAX_SIMILAR_LIMIT));
        log.info("[Tool] findSimilarReports(reportNo={}, topK={} -> {})", reportNo, topK, k);

        QcReport base = reportService.getByReportNo(reportNo);
        if (base == null) {
            return "未找到报告编号为 " + reportNo + " 的质检报告。请确认编号（形如 R20261018999）。";
        }

        // ① 一次取回全部未归档报告的缺陷类型分布，避免逐份报告做 N+1 查询
        List<Map<String, Object>> rows = defectService.getTypeDistribution();
        Map<Long, Set<String>> typesByReport = new HashMap<>();
        Map<String, Integer> df = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Long rid = toLongOrNull(row.get("report_id"));
            Object tv = row.get("defect_type");
            if (rid == null || tv == null) {
                continue;
            }
            String type = tv.toString().trim();
            if (type.isEmpty()) {
                continue;
            }
            typesByReport.computeIfAbsent(rid, x -> new LinkedHashSet<>()).add(type);
            df.merge(type, 1, Integer::sum);
        }

        Set<String> baseTypes = typesByReport.getOrDefault(base.getId(), new LinkedHashSet<>());
        if (baseTypes.isEmpty()) {
            return "报告 " + reportNo + " 没有缺陷记录（可能是合格品），无法计算相似度。";
        }

        // ② IDF 权重：分母用「未归档报告总数」，与 df 的统计口径（JOIN 且 deleted=0）保持一致
        int n = typesByReport.size();
        Map<String, Object> overview = reportService.countOverview();
        if (overview != null) {
            long total = toLong(overview.get("total"));
            if (total > 0) {
                n = (int) total;
            }
        }
        Map<String, Double> weight = new HashMap<>();
        for (Map.Entry<String, Integer> e : df.entrySet()) {
            weight.put(e.getKey(), Math.log((n + 1.0) / (e.getValue() + 1.0)) + 1.0);
        }

        // ③ 加权 Jaccard：任一方为空或分母为 0 直接跳过，避免 NaN 污染排序
        List<SimilarHit> hits = new ArrayList<>();
        for (Map.Entry<Long, Set<String>> e : typesByReport.entrySet()) {
            Long rid = e.getKey();
            if (rid.equals(base.getId())) {
                continue;
            }
            Set<String> other = e.getValue();
            if (other.isEmpty()) {
                continue;
            }

            double inter = 0D;
            double union = 0D;
            Set<String> common = new LinkedHashSet<>();
            for (String t : baseTypes) {
                double w = weight.getOrDefault(t, 1.0);
                union += w;
                if (other.contains(t)) {
                    inter += w;
                    common.add(t);
                }
            }
            for (String t : other) {
                if (!baseTypes.contains(t)) {
                    union += weight.getOrDefault(t, 1.0);
                }
            }
            if (union <= 0D) {
                continue;
            }

            double score = inter / union;
            if (score >= similarMinScore) {
                hits.add(new SimilarHit(rid, score, common, other.size()));
            }
        }
        log.info("[Similar] 基准={} 类型数={} 候选池={} 有缺陷报告={} 阈值={} 命中={}",
                reportNo, baseTypes.size(), n, typesByReport.size(), similarMinScore, hits.size());

        StringBuilder sb = new StringBuilder();
        sb.append("基准：").append(base.getReportNo())
                .append("（").append(nullSafe(base.getProductName()))
                .append(" / ").append(nullSafe(base.getProductionLine()))
                .append(" / ").append(nullSafe(base.getSeverityLevel())).append("）\n");
        sb.append("缺陷构成：").append(String.join("、", baseTypes))
                .append("（共 ").append(baseTypes.size()).append(" 类）\n");
        sb.append("候选池：").append(n).append(" 份未归档报告，阈值 ")
                .append(String.format("%.0f%%", similarMinScore * 100)).append("\n");

        if (hits.isEmpty()) {
            sb.append("\n没有找到相似度达到阈值的报告。");
            return sb.toString();
        }

        // ④ 分数降序；同分时报告 ID 大者（更新）优先
        Comparator<SimilarHit> byScore = Comparator
                .comparingDouble((SimilarHit h) -> h.score)
                .reversed()
                .thenComparing((SimilarHit h) -> h.reportId, Comparator.reverseOrder());
        hits.sort(byScore);
        List<SimilarHit> top = hits.size() > k ? new ArrayList<>(hits.subList(0, k)) : hits;

        // ⑤ 批量取根因档案，避免逐条查 Mongo
        List<String> reportNos = new ArrayList<>(top.size());
        List<QcReport> details = new ArrayList<>(top.size());
        for (SimilarHit h : top) {
            QcReport r = reportService.getById(h.reportId);
            details.add(r);
            if (r != null && r.getReportNo() != null) {
                reportNos.add(r.getReportNo());
            }
        }
        Map<String, ReportMemoryDocument> memories = new HashMap<>();
        if (!reportNos.isEmpty()) {
            List<ReportMemoryDocument> docs = reportMemoryService.getCurrentConclusions(reportNos);
            if (docs != null) {
                for (ReportMemoryDocument d : docs) {
                    if (d != null && d.getReportNo() != null) {
                        memories.put(d.getReportNo(), d);
                    }
                }
            }
        }

        sb.append("\n找到 ").append(top.size()).append(" 份相似报告：\n");
        for (int i = 0; i < top.size(); i++) {
            SimilarHit h = top.get(i);
            QcReport r = details.get(i);
            if (r == null) {
                continue;
            }
            sb.append(i + 1).append(". ").append(nullSafe(r.getReportNo()))
                    .append("  相似度 ").append(String.format("%.1f%%", h.score * 100))
                    .append("  ").append(nullSafe(r.getProductName()))
                    .append(" / ").append(nullSafe(r.getProductionLine()))
                    .append(" / ").append(nullSafe(r.getSeverityLevel())).append("\n");
            sb.append("   共同缺陷：").append(String.join("、", h.common));
            if (h.score >= 0.9999 && h.otherSize == baseTypes.size()) {
                sb.append("（与基准构成完全相同）");
            }
            sb.append("\n");

            ReportMemoryDocument mem = r.getReportNo() == null ? null : memories.get(r.getReportNo());
            if (mem != null && mem.getConclusion() != null && !mem.getConclusion().isBlank()) {
                sb.append("   [根因档案] ");
                if (mem.getAnalyzedAt() != null) {
                    sb.append(mem.getAnalyzedAt().toLocalDate()).append(" ");
                }
                sb.append("结论：").append(clip(mem.getConclusion(), 160));
                String advice = clip(mem.getAdvice(), 120);
                if (advice != null && !advice.isEmpty()) {
                    sb.append("；建议：").append(advice);
                }
                sb.append("\n");
            }
        }
        return sb.toString();
    }

    //相似度命中的中间结果
    private static final class SimilarHit {
        final Long reportId;
        final double score;
        final Set<String> common;
        final int otherSize;

        SimilarHit(Long reportId, double score, Set<String> common, int otherSize) {
            this.reportId = reportId;
            this.score = score;
            this.common = common;
            this.otherSize = otherSize;
        }
    }

    //BIGINT 在 MySQL 驱动里可能是 Long / BigInteger，转不成返回 null（区别于 toLong 的 0，0 是合法 ID 区外的值）
    private static Long toLongOrNull(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(v.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    //截断长文本：根因/建议原文可能上千字，直接塞进工具返回会吃掉上下文预算
    private static String clip(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) {
            return null;
        }
        return t.length() <= max ? t : t.substring(0, max) + "…";
    }

    //SUM/COUNT 在 MySQL 驱动里可能是 Long 也可能是 BigDecimal, 统一走 Number
    private static long toLong(Object v) {
        if (v == null) {
            return 0L;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(v.toString());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static double toDouble(Object v) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0D;
        }
    }

    private static String nullSafe(Object v) {
        return v == null ? "(空)" : v.toString();
    }
}
