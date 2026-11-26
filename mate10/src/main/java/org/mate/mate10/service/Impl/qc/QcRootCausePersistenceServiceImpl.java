package org.mate.mate10.service.Impl.qc;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.EvictQcCache;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.entity.qc.QcRootCause;
import org.mate.mate10.mapper.qc.QcReportMapper;
import org.mate.mate10.mapper.qc.QcRootCauseMapper;
import org.mate.mate10.service.qc.QcRootCausePersistenceService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class QcRootCausePersistenceServiceImpl implements QcRootCausePersistenceService {
    private final QcReportStatusMachine statusMachine;
    private final QcRootCauseMapper qcRootCauseMapper;

    @Override
    @EvictQcCache
    public boolean syncStatus(Long reportId, String status) {
        //状态流转统一走状态机,白名单+CAS不再单独写一份
        return statusMachine.transition(reportId, status);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean save(Long reportId, String reportNo, String resultJson, Long operatorId) {
        if (reportId == null || resultJson == null || resultJson.isBlank()) return false;
        //先删后写:同一报告重跑覆盖旧结论, uk_report_id 唯一约束兜底
        qcRootCauseMapper.delete(new LambdaQueryWrapper<QcRootCause>()
                .eq(QcRootCause::getReportId, reportId));
        QcRootCause record = new QcRootCause();
        record.setReportId(reportId);
        record.setReportNo(reportNo);
        record.setResult(resultJson);
        record.setAnalyzedAt(LocalDateTime.now());
        record.setAnalyzedBy(operatorId);
        boolean ok = qcRootCauseMapper.insert(record) > 0;
        log.info("[RootCause] 结论入档 reportId={} 操作人={} -> {}", reportId, operatorId, ok ? "成功" : "失败");
        return ok;
    }

}
