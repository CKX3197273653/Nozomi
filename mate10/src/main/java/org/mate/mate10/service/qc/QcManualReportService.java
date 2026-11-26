package org.mate.mate10.service.qc;

import org.mate.mate10.dto.ManualReportRequest;

public interface QcManualReportService {

    record SubmitResult(Long reportId, String severityLevel, String ruleCode,
                        int defectCount, boolean scrap) {
    }

    SubmitResult submit(ManualReportRequest request, String operator);
}