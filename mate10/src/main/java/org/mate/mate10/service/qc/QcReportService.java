package org.mate.mate10.service.qc;


import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.mate.mate10.entity.qc.QcReport;
import org.springframework.cache.annotation.Cacheable;

import java.util.List;
import java.util.Map;

public interface QcReportService {

    //创建报告
    Long createReport(QcReport report);
    //更新报告
    boolean updateReport(QcReport report);
    //取消归档 -- 归档的反悔, operatorId 只进日志(表里没有 unarchived_by列)
    boolean unarchiveReport(Long id, Long operatorId);
    //删除报告
    boolean deleteReport(Long id, Long operatorId);

    boolean purgeReport(Long id);
    //ID查询
    QcReport getById(Long id);

    //分页查询
    Page<QcReport> pageList(int pageNum, int pageSize,
                            String reportNo, String productName,
                            String productBatch, String productionLine,
                            String status);

    //归档分页(只查 deleted=1)
    Page<QcReport> pageArchived(int pageNum, int pageSize, String reportNo, String productName);

    //归档单详情(带归档人用户名);不是归档行返回 null
    QcReport getArchivedById(Long id);
    //归档单详情(按业务编号);不是归档行返回空
    QcReport getArchivedByReportNo(String reportNo);
    //产品名称查询
    List<QcReport> getByProductName(String productName);
    //状态查询
    List<QcReport> getByStatus(String status);

    //更新处理状态
    boolean updateStatus(Long id,String status);

    //force=true 表示"不管指纹是否命中都重算"; 旧 4 参重载保留为 default -> 调用点零改动
    void sendAnalyzeTask(Long reportId, String fileUrl, String fileType, String prompt, boolean force);

    /** 首次分析/系统触发: 允许输入指纹短路 */
    default void sendAnalyzeTask(Long reportId, String fileUrl, String fileType, String prompt) {
        sendAnalyzeTask(reportId, fileUrl, fileType, prompt, false);
    }

    void processAnalyzeTask(Long reportId, String fileUrl, String fileType, String prompt, boolean force);

    default void processAnalyzeTask(Long reportId, String fileUrl, String fileType, String prompt) {
        processAnalyzeTask(reportId, fileUrl, fileType, prompt, false);
    }
    //时间趋势统计
    List<Map<String, Object>> countByTimeTrend(int days);
    //产品线缺陷统计
    List<Map<String, Object>> countByProductionLine();
    //产品批次缺陷统计
    List<Map<String, Object>> countByProductBatch(int limit);
    //仪表盘概览统计
    Map<String, Object> countOverview();
    //根因分析
    Map<String, Object> getSavedRootCause(Long reportId);

    Map<String, Object> analyzeAndSaveRootCause(Long reportId, boolean overwrite, Long operatorId);

    QcReport getByReportNo(String reportNo);
}
