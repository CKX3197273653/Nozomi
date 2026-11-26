package org.mate.mate10.service.Impl.qc;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.EvictQcCache;
import org.mate.mate10.common.qc.QcReportStatus;
import org.mate.mate10.common.qc.QcSeverity;
import org.mate.mate10.common.qc.QcSeverityChangeType;
import org.mate.mate10.common.qc.QcSeverityRules;
import org.mate.mate10.common.qc.QcSeveritySnapshotFactory;
import org.mate.mate10.dto.ManualReportRequest;
import org.mate.mate10.entity.qc.QcDefect;
import org.mate.mate10.entity.qc.QcProductionParam;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.entity.qc.QcSeverityLog;
import org.mate.mate10.mapper.qc.QcReportMapper;
import org.mate.mate10.mapper.qc.QcSeverityLogMapper;
import org.mate.mate10.service.qc.QcDefectService;
import org.mate.mate10.service.qc.QcManualReportService;
import org.mate.mate10.service.qc.QcProductionParamService;
import org.mate.mate10.service.qc.QcReportNoConflictResolver;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class QcManualReportServiceImpl implements QcManualReportService {

    private static final int MAX_DEFECTS = 200;

    private final QcReportMapper qcReportMapper;
    private final QcDefectService qcDefectService;
    private final QcProductionParamService qcProductionParamService;
    private final QcSeverityLogMapper qcSeverityLogMapper;
    private final QcSeveritySnapshotFactory snapshotFactory;
    private final QcReportNoConflictResolver conflictResolver;

    @Override
    @Transactional(rollbackFor = Exception.class)
    @EvictQcCache
    public SubmitResult submit(ManualReportRequest request, String operator) {

        QcReport src = request == null ? null : request.getReport();
        if (src == null) {
            throw new IllegalArgumentException("缺少报告主体");
        }

        //五个业务字段：缺了就没法定位这份报告
        String reportNo = requireText("报告编号", src.getReportNo());
        String productName = requireText("产品名称", src.getProductName());
        String productBatch = requireText("产品批次", src.getProductBatch());
        String productionLine = requireText("生产线", src.getProductionLine());
        String inspector = requireText("检验员", src.getInspector());

        //缺陷：白名单 + 等级归一 + 0 缺陷显式确认
        List<QcDefect> defects = normalizeDefects(request.getDefects());
        if (defects.isEmpty() && !Boolean.TRUE.equals(request.getNoDefectConfirmed())) {
            throw new IllegalArgumentException("0 条缺陷提交前必须勾选「本次未发现缺陷」");
        }

        // 定级：同一套规则（QcSeverityRules 是唯一来源），不是另写一份
        boolean scrap = Integer.valueOf(1).equals(src.getScrap());
        QcSeverityRules.Damage damage = QcSeverityRules.count(defects, scrap);
        QcSeverityRules.Verdict verdict = QcSeverityRules.judge(damage);

        // 报告：白名单拷贝后插入。status 直接 COMPLETED（决策 a）—— 创建不是流转，不走状态机
        QcReport row = new QcReport();
        row.setReportNo(reportNo);
        row.setProductName(productName);
        row.setProductBatch(productBatch);
        row.setProductionLine(productionLine);
        row.setInspector(inspector);
        row.setInspectTime(src.getInspectTime() == null ? LocalDateTime.now() : src.getInspectTime());
        row.setStatus(QcReportStatus.COMPLETED.name());
        row.setTotalDefects(defects.size());
        row.setSeverityLevel(verdict.severity().label());
        row.setMachineSeverity(verdict.severity().label());
        row.setMachineSeverityRule(verdict.code());
        row.setSeverityOverride(0);
        row.setScrap(scrap ? 1 : 0);
        row.setFileUrl(null);   // 手工录入没有源文件
        row.setFileType(null);

        // 编号唯一性交给数据库 uk_report_no（先查后插有竞态，且并发下必翻车）
        // 冲突后再诊断"是谁占着"(归档的占用和活跃的占用,处置办法完全不同)
        try {
            qcReportMapper.insert(row);
        } catch (DuplicateKeyException e) {
            log.warn("[Manual][Conflict] 报告编号 {} 插入冲突: {}", reportNo,
                    e.getMostSpecificCause().getMessage());
            String hint = conflictResolver.explain(reportNo);
            throw new IllegalStateException(hint == null ? "报告编号 " + reportNo + " 已存在" : hint);
        }
        Long reportId = row.getId();

        for (QcDefect defect : defects) {
            defect.setReportId(reportId);
        }
        qcDefectService.batchAddDefects(defects);

        QcProductionParam param = request.getParam();
        if (param != null && hasAnyValue(param)) {
            param.setId(null);
            param.setReportId(reportId);
            param.setCreateTime(null);
            qcProductionParamService.addParam(param);
        }

        // 审计：这次定级是 人填 + 规则算，与 AI 链路的 MACHINE 分开记
        QcSeverityLog audit = new QcSeverityLog();
        audit.setReportId(reportId);
        audit.setReportNo(reportNo);
        audit.setChangeType(QcSeverityChangeType.MANUAL.name());
        audit.setOldSeverity(null);
        audit.setNewSeverity(verdict.severity().label());
        audit.setMachineSeverity(verdict.severity().label());
        audit.setMachineSeverityRule(verdict.code());
        audit.setDefectSnapshot(snapshotFactory.build(damage, defects));
        audit.setReason(defects.isEmpty()
                ? "人工录入 · 本次未发现缺陷"
                : "人工录入 · " + defects.size() + " 条缺陷");
        audit.setOperator(operator);
        audit.setCreateTime(LocalDateTime.now());
        qcSeverityLogMapper.insert(audit);

        log.info("[Manual] 手工建单完成 reportId={} reportNo={} 缺陷={} 等级={}/{} 报废={} 操作人={}",
                reportId, reportNo, defects.size(), verdict.severity().label(), verdict.code(), scrap, operator);

        return new SubmitResult(reportId, verdict.severity().label(), verdict.code(),
                defects.size(), scrap);
    }

    private List<QcDefect> normalizeDefects(List<QcDefect> raw) {
        List<QcDefect> cleaned = new ArrayList<>();
        if (raw == null) {
            return cleaned;
        }
        if (raw.size() > MAX_DEFECTS) {
            throw new IllegalArgumentException("单份报告最多 " + MAX_DEFECTS + " 条缺陷");
        }
        int index = 0;
        for (QcDefect input : raw) {
            index++;
            if (input == null) {
                continue;
            }
            String type = trimToNull(input.getDefectType());
            if (type == null) {
                throw new IllegalArgumentException("第 " + index + " 条缺陷缺少缺陷类型");
            }
            QcSeverity level = QcSeverity.parseExact(input.getSeverity());
            if (level == null) {
                throw new IllegalArgumentException("第 " + index + " 条缺陷等级无法识别："
                        + input.getSeverity() + "（只接受 轻微/一般/严重/致命）");
            }
            if (level == QcSeverity.QUALIFIED) {
                // 合格不是缺陷等级：填了它会让"缺陷数"和"等级"互相打脸
                throw new IllegalArgumentException("第 " + index + " 条缺陷等级是「合格」"
                        + "—— 没有缺陷请不要新增缺陷行");
            }
            QcDefect row = new QcDefect();
            row.setDefectType(type);
            row.setDefectPosition(trimToNull(input.getDefectPosition()));
            row.setSeverity(level.label());      // 入库即归一：HIGH -> 严重
            row.setDescription(trimToNull(input.getDescription()));
            row.setConfidence(null);             // 人工录入没有置信度，不编造一个 1.0
            row.setIsConfirmed(0);               // 分析后才允许复核确认，新建一律未确认
            cleaned.add(row);
        }
        return cleaned;
    }

    private boolean hasAnyValue(QcProductionParam p) {
        return p.getTemperature() != null || p.getPressure() != null
                || p.getHumidity() != null || p.getSpeed() != null
                || trimToNull(p.getOperator()) != null || trimToNull(p.getRemark()) != null;
    }

    private String requireText(String label, String value) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            throw new IllegalArgumentException(label + "不能为空");
        }
        return trimmed;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}