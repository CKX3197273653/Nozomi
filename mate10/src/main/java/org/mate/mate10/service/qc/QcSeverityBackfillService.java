package org.mate.mate10.service.qc;

import java.util.List;


public interface QcSeverityBackfillService {

    //dryRun true == 只算不写  false == 真落库
    RecalcAllResult recomputeAll(String operator, boolean dryRun);

//   changed + unchanged + overridden + failed == scanned   ← 业务维度(最终等级变没变)
//   written <= scanned                                     ← 技术维度(真的落库了几份),与上面四项有交集
    record RecalcAllResult(int scanned, int changed, int unchanged, int overridden, int written,
                           List<Failure> failed, List<Change> changes, boolean dryRun) {

    }

    public record Failure(Long reportId, String reason){

    }
        // 清单要的只有三样：哪份、从什么变成什么、按哪条规则
    public record Change(Long reportId, String oldSeverity, String newSeverity, String ruleCode) {
    }

}
