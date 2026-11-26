package org.mate.mate10.service.Impl.qc;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.qc.QcSeverityRules;
import org.mate.mate10.dto.AiAnalysisResult;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.mapper.qc.QcReportMapper;
import org.mate.mate10.service.qc.QcDefectService;
import org.mate.mate10.service.qc.QcProductionParamService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class QcAnalysisResultApplier {

    private final QcDefectService qcDefectService;
    private final QcProductionParamService qcProductionParamService;
    private final QcReportMapper qcReportMapper;
    
    @Transactional(rollbackFor = Exception.class)
    public int apply(Long reportId, AiAnalysisResult result) {
        //先删旧的再写新的,让消息重放不翻倍
        int removed = qcDefectService.deleteByReportId(reportId);
        if (removed > 0) {
            log.info("[Apply] 清理旧缺陷 {} 条 reportId={}", removed, reportId);
        }
        if (result.getDefects() != null && !result.getDefects().isEmpty()) {
            qcDefectService.batchAddDefects(result.getDefects());
        }

        //    生产参数只有 AI 抽到才替换,抽不到就保留原数据避免"重跑一次 AI"把人工补录的参数清空
        if (result.hasParam()) {
            int rp = qcProductionParamService.deleteByReportId(reportId);
            if (rp > 0) {
                log.info("[Apply] 清理旧参数 {} 条 reportId={}", rp, reportId);
            }
            qcProductionParamService.addParam(result.getParam());
            log.info("[Apply] 生产参数已写入 reportId={}", reportId);
        } else {
            log.warn("[Apply] AI 未抽取到生产参数，保留原数据 reportId={}", reportId);
        }

        //统计用库里的真实条数，不用"本批 size"
        int realCount = qcDefectService.countByReportId(reportId);

        //读一次当前状态,判断是否已经是人工覆盖,并给报废做事实兜底
        QcReport current = qcReportMapper.selectRawById(reportId);
        boolean overridden = current != null && Integer.valueOf(1).equals(current.getSeverityOverride());
        //AI这次抽到就以AI为准,抽不到(null)沿用库里的已有值,可以是人工纠正过的
        boolean scrap = result.getScrap() != null
                ? result.getScrap()
                : current != null && Integer.valueOf(1).equals(current.getScrap());

        //机器判定: 扫全部缺陷 + 报废事实 -> 等级 + 规则码
        QcSeverityRules.Verdict verdict = QcSeverityRules.judge(result.getDefects(), scrap);

        QcReport patch = new QcReport();
        patch.setId(reportId);
        patch.setTotalDefects(realCount);
        patch.setScrap(scrap ? 1 : 0);

        //机器列: 每次重跑都刷新,这是机器的判断,本来就可以重算
        patch.setMachineSeverity(verdict.severity().label());
        patch.setMachineSeverityRule(verdict.code());

        //覆盖过的报告只给新的机器列,不推翻人的最终结论
        if (overridden) {
            log.info("[Apply] 已被人工覆盖, 保留最终等级 reportId={} 最终={} 机器={}({})",
                    reportId, current.getSeverityLevel(), verdict.severity().label(), verdict.code());
        } else {
            patch.setSeverityLevel(verdict.severity().label());
        }

        qcReportMapper.updateById(patch);
        log.info("[Apply] 机器判定完成 reportId={} 等级={} 规则={} 缺陷数={}",
                reportId, verdict.severity().label(), verdict.code(), realCount);
        return realCount;
    }
}
