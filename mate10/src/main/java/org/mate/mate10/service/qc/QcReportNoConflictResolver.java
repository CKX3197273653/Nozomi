package org.mate.mate10.service.qc;

import lombok.RequiredArgsConstructor;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.mapper.qc.QcReportMapper;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;

/**
 * 报告编号撞唯一索引(uk_report_no)时,负责回答一个问题:到底是谁占着这个编号?
 *
 * 设计要点:
 *   1. 只在"冲突已确定"之后才查库 —— 不在插入前预检,避免先查后插的竞态,
 *      也不给正常插入增加一次无用查询;唯一性永远由数据库兜底。
 *   2. 只读,不改任何数据;查不到就返回 null,由调用方决定兜底文案。
 *   3. 归档行也会占号(删的是 deleted 标记,不是索引条目) —— 这里必须能分辨
 *      "被归档的占用"和"被活跃的占用",否则用户不知道该去恢复还是该换号。
 */
@Component
@RequiredArgsConstructor
public class QcReportNoConflictResolver {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final QcReportMapper qcReportMapper;

    public String explain(String reportNo) {
        if (reportNo == null || reportNo.isBlank()) {
            return null;
        }
        // ① 归档行仍占着编号:给出解放办法(恢复 / 彻底删除都在归档区)
        QcReport archived = qcReportMapper.selectArchivedByReportNo(reportNo);
        if (archived != null) {
            return "报告编号 " + reportNo + " 已被【已归档】的报告占用（归档于 "
                    + (archived.getArchiveTime() == null ? "-" : archived.getArchiveTime().format(FMT))
                    + "）。如需复用该编号，请到下方「报告归档」区恢复或彻底删除它";
        }
        // ② 活跃行占用:这才是真正"该换号"的情形
        QcReport active = qcReportMapper.selectByReportNo(reportNo);
        if (active != null) {
            return "报告编号 " + reportNo + " 已存在（id=" + active.getId()
                    + "，状态 " + active.getStatus() + "），请更换编号或先处理原报告";
        }
        // ③ 查不到(并发下被删了/大小写差异等):交给调用方兜底
        return null;
    }
}