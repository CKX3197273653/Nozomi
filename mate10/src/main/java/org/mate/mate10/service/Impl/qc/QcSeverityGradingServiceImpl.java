package org.mate.mate10.service.Impl.qc;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.EvictQcCache;
import org.mate.mate10.common.qc.QcSeverityChangeType;
import org.mate.mate10.common.qc.QcSeverityRules;
import org.mate.mate10.common.qc.QcSeveritySnapshotFactory;
import org.mate.mate10.entity.qc.QcDefect;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.entity.qc.QcSeverityLog;
import org.mate.mate10.mapper.qc.QcReportMapper;
import org.mate.mate10.mapper.qc.QcSeverityLogMapper;
import org.mate.mate10.service.qc.QcDefectService;
import org.mate.mate10.service.qc.QcSeverityGradingService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;


@Slf4j
@Service
@RequiredArgsConstructor
/*
* 等级重算,拿库里现有的缺陷重新走一遍, 规则调整后的存量回填,人工手动纠正机器判定
*   机器列必写,最终列"被覆盖后就不写";三列全等时跳过写入(防重复调用把审计表灌满)
*
*   算 和 写  分开
*   compute()   —— 只读 + 判定,零副作用,预演和真跑共用这一份
*   recompute() —— compute() + 写报告 + 写审计（有事务、清缓存,三列无变化时不写）
*   preview()   —— 只 compute(),不写库（不需要事务,也没啥可清的）
* */
public class QcSeverityGradingServiceImpl implements QcSeverityGradingService {

    private final QcReportMapper qcReportMapper;
    private final QcDefectService qcDefectService;
    private final QcSeverityLogMapper qcSeverityLogMapper;
    private final QcSeveritySnapshotFactory snapshotFactory;

    // compute 产物：只说这次应该是什么，不回答写没写
    private record Computed(QcReport report, QcSeverityRules.Verdict verdict, String oldFinal,
                            String newFinal, boolean overridden, String snapshot, int defectCount) {
        boolean changed() {
            return !Objects.equals(oldFinal, newFinal);
        }
    }

    //只算不写, 报告不存在/已归档 返回null
    private Computed compute(Long reportId) {
        QcReport report = qcReportMapper.selectById(reportId);
        if (report == null) {
            return null;
        }

        List<QcDefect> defects = qcDefectService.getByReportId(reportId);
        boolean scrap = Integer.valueOf(1).equals(report.getScrap());
        boolean overridden = Integer.valueOf(1).equals(report.getSeverityOverride());

        QcSeverityRules.Damage damage = QcSeverityRules.count(defects, scrap);
        QcSeverityRules.Verdict verdict = QcSeverityRules.judge(damage);

        String oldFinal = report.getSeverityLevel();
        //让newFinal 先算出来 overridden ? oldFinal : 机器等级 -同时用于写报告和日志,  日志和事实不可能对不上
        String newFinal = overridden ? oldFinal : verdict.severity().label();

        return new Computed(report, verdict, oldFinal, newFinal, overridden,
                snapshotFactory.build(damage, defects), defects == null ? 0 : defects.size());
    }

    // 预演:只算不写,返回结构与真跑一模一样
    @Override
    public RecalcResult preview(Long reportId) {
        Computed c = compute(reportId);
        if (c == null) {
            log.warn("[Severity] 预演跳过: 报告不存在或已归档 reportId={}", reportId);
            return null;
        }
        return toResult(c, false);   //预演不写库
    }

    //重算单份报告,报告不存在/已归档  返回null,接口层来转404
    @Transactional(rollbackFor = Exception.class)
    @EvictQcCache
    @Override
    public RecalcResult recompute(Long reportId, String operator, QcSeverityChangeType changeType) {
        Computed c = compute(reportId);
        if (c == null) {
            log.warn("[Severity] 重算跳过: 报告不存在或已归档 reportId={}", reportId);
            return null;
        }

        //三列全等才算真无变化; changed 只看最终等级,等级不变但规则变了必须照写(否则回填白做)
        boolean noop = !c.changed()
                && Objects.equals(c.verdict.severity().label(), c.report.getMachineSeverity())
                && Objects.equals(c.verdict.code(), c.report.getMachineSeverityRule());
        if (noop) {
            log.info("[Severity] 重算跳过写入: 三列无变化 reportId={} 等级={} 规则={}",
                    reportId, c.oldFinal(), c.verdict.code());
            return toResult(c, false);
        }

        QcReport patch = new QcReport();
        patch.setId(reportId);
        patch.setMachineSeverity(c.verdict.severity().label());
        patch.setMachineSeverityRule(c.verdict.code());
        if (!c.overridden()) {
            patch.setSeverityLevel(c.newFinal());
        }
        qcReportMapper.updateById(patch);

        // 追加审计,只增
        QcSeverityLog logRow = new QcSeverityLog();
        logRow.setReportId(reportId);
        logRow.setReportNo(c.report.getReportNo());
        logRow.setChangeType(changeType.name());
        logRow.setOldSeverity(c.oldFinal());
        logRow.setNewSeverity(c.newFinal());
        logRow.setMachineSeverity(c.verdict.severity().label());
        logRow.setMachineSeverityRule(c.verdict.code());
        logRow.setDefectSnapshot(c.snapshot());
        logRow.setOperator(operator);
        logRow.setCreateTime(LocalDateTime.now());
        qcSeverityLogMapper.insert(logRow);

        log.info("[Severity] 重算完成 reportId={} {} -> {} (机器 {}/{}) 覆盖={} 变化={} 缺陷数={}",
                reportId, c.oldFinal(), c.newFinal(), c.verdict().severity().label(),
                c.verdict().code(), c.overridden(), c.changed(), c.defectCount());

        return toResult(c, true);   //走到这里必然落了库
    }
    private RecalcResult toResult(Computed c, boolean written) {
        return new RecalcResult(c.oldFinal(), c.newFinal(), c.verdict().severity().label(),
                c.verdict().code(), c.overridden(), c.changed(), written);
    }
}