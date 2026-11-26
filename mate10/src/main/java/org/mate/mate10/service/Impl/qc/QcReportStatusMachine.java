package org.mate.mate10.service.Impl.qc;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.qc.QcReportStatus;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.mapper.qc.QcReportMapper;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class QcReportStatusMachine {
    private final QcReportMapper qcReportMapper;

    public boolean transition(Long reportId, String targetRaw) {
        QcReportStatus target = QcReportStatus.of(targetRaw);
        if (reportId == null || target == null) {
            throw new IllegalArgumentException("未知状态: " + targetRaw);
        }
        QcReport current = qcReportMapper.selectById(reportId);
        if (current == null) {
            return false;
        }
        QcReportStatus from = QcReportStatus.of(current.getStatus());
        if (from == null || !from.canTransitionTo(target)) {
            throw new IllegalStateException(
                    "非法状态流转: " + current.getStatus() + " → " + target.name());
        }
        //CAS 状态还是期望的旧值才更新,防止并发抢先
        int rows = qcReportMapper.update(null,
                new LambdaUpdateWrapper<QcReport>()
                        .set(QcReport::getStatus, target.name())
                        .eq(QcReport::getId, reportId)
                        .eq(QcReport::getStatus, from.name()));
        if (rows == 0) {
            throw new IllegalStateException("状态已被并发修改,流转失败: reportId=" + reportId);
        }
        log.info("[StateMachine] reportId={} {} → {}", reportId, from, target);
        return true;
    }
}
