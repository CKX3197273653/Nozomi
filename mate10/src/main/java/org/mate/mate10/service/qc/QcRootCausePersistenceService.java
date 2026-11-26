package org.mate.mate10.service.qc;

public interface QcRootCausePersistenceService {
    //把状态同步到根因完成态  只允许从 COMPLETED 出发(CAS守卫)成功返回true
    boolean syncStatus(Long reportId, String status);

    //覆盖式保存根因结论,先删旧再写新,report_id唯一约束兜底
    boolean save(Long reportId, String reportNo, String resultJson, Long operatorId);
}
