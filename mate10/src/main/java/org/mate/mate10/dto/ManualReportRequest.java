package org.mate.mate10.dto;

import lombok.Data;
import org.mate.mate10.entity.qc.QcDefect;
import org.mate.mate10.entity.qc.QcProductionParam;
import org.mate.mate10.entity.qc.QcReport;

import java.util.List;


@Data
public class ManualReportRequest {

    //报告主题
    private QcReport report;

    //缺陷明细,可为空
    private List<QcDefect> defects;

    //生产参数,可为空
    private QcProductionParam param;

    // 零缺陷提交显式确认
    private Boolean noDefectConfirmed;
}