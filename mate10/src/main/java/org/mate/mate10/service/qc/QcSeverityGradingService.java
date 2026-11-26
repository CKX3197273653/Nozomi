package org.mate.mate10.service.qc;

import org.mate.mate10.common.qc.QcSeverityChangeType;

/*
* 等级重算
* */
public interface QcSeverityGradingService {



    //重算结果,返回值是契约的一部分,跟在接口中
    //changed = 业务语义(最终等级变没变)  written = 技术语义(这次有没有真写库)  两者不是一回事:
    //等级不变但规则码变了(如 NONE -> TOLERATE_MINOR_1) => changed=false, written=true
    record RecalcResult(String oldSeverity, String newSeverity, String machineSeverity,
                        String ruleCode, boolean overridden, boolean changed, boolean written) {
    }

    // 预演:只算不写,返回结构与真跑一模一样
    RecalcResult preview(Long reportId);

    //重算报告,  AI 触发记 SYSTEM  重算结果: 报告不存在或已归档返回空,接口层转404
    // 审计用途：单份重算传 RECALC，全量回填传 BACKFILL
    RecalcResult recompute(Long reportId, String operator, QcSeverityChangeType changeType);

}