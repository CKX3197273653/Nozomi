package org.mate.mate10.mapper.qc;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.*;
import org.mate.mate10.entity.qc.QcReport;

import java.util.List;
import java.util.Map;

@Mapper
public interface QcReportMapper extends BaseMapper<QcReport> {
    @Select("SELECT * FROM qc_report WHERE product_name = #{productName} AND deleted = 0 ORDER BY inspect_time DESC")
    List<QcReport> selectByProductName(String productName);

    @Select("SELECT * FROM qc_report WHERE status = #{status} AND deleted = 0 ORDER BY create_time DESC")
    List<QcReport> selectByStatus(String status);

    //时间趋势统计
    @Select("SELECT DATE(r.inspect_time) as date, " +
            "COUNT(DISTINCT r.id) as totalCount, " +
            "COUNT(d.id) as defectCount " +
            "FROM qc_report r " +
            "LEFT JOIN qc_defect d ON r.id = d.report_id " +
            "WHERE r.deleted = 0 " +
            "  AND r.inspect_time >= DATE_SUB(CURDATE(), INTERVAL #{days} DAY) " +
            "GROUP BY DATE(r.inspect_time) " +
            "ORDER BY date ASC")
    List<Map<String, Object>> countByTimeTrend(@Param("days") int days);

    //产品线缺陷统计
    @Select("SELECT r.production_line, " +
            "COUNT(DISTINCT r.id) as totalCount, " +
            "COUNT(d.id) as defectCount " +
            "FROM qc_report r " +
            "LEFT JOIN qc_defect d ON r.id = d.report_id " +
            "WHERE r.deleted = 0 " +
            "GROUP BY r.production_line " +
            "ORDER BY totalCount DESC")
    List<Map<String, Object>> countByProductionLine();

    //产品批次缺陷统计
    //合格率同样走 severity_level:它才是判定口径,total_defects 只当计数
    @Select("SELECT r.product_batch, " +
            "MAX(r.production_line) AS production_line, " +
            "COUNT(DISTINCT r.id) AS totalCount, " +
            "COUNT(d.id) AS count, " +
            "ROUND(100.0 * COUNT(DISTINCT CASE WHEN r.severity_level = '合格' THEN r.id END) " +
            "  / COUNT(DISTINCT r.id), 1) AS passRate " +
            "FROM qc_report r " +
            "LEFT JOIN qc_defect d ON r.id = d.report_id " +
            "WHERE r.deleted = 0 " +
            "GROUP BY r.product_batch " +
            "ORDER BY count DESC " +
            "LIMIT #{limit}")
    List<Map<String, Object>> countByProductBatch(@Param("limit") int limit);

    //合格率口径:severity_level,不是 total_defects = 0
    @Select("SELECT COUNT(*) AS total, " +
            "IFNULL(SUM(severity_level = '合格'), 0) AS qualified, " +
            "IFNULL(SUM(status = 'PENDING'), 0) AS pending, " +
            "IFNULL(SUM(total_defects), 0) AS defects " +
            "FROM qc_report WHERE deleted = 0")
    Map<String, Object> countOverview();

    @Select("SELECT * FROM qc_report WHERE report_no = #{reportNo} AND deleted = 0 LIMIT 1")
    QcReport selectByReportNo(@Param("reportNo") String reportNo);

    @Select("SELECT * FROM qc_report WHERE id = #{id} LIMIT 1")
    QcReport selectRawById(@Param("id") Long id);

    //编号冲突诊断:归档行是否占着这个编号(@TableLogic 会把 selectByReportNo 的归档行过滤掉)
    @Select("SELECT * FROM qc_report WHERE report_no = #{reportNo} AND deleted = 1 " +
            "ORDER BY archive_time DESC LIMIT 1")
    QcReport selectArchivedByReportNo(@Param("reportNo") String reportNo);

    //归档分页:必须手写 SQL —— @TableLogic 会给 Wrapper 自动补 deleted = 0,归档行永远查不出来
    @Select("<script>" +
            "SELECT * FROM qc_report WHERE deleted = 1 " +
            "<if test='reportNo != null and reportNo != \"\"'>" +
            "  AND report_no LIKE CONCAT('%', #{reportNo}, '%')" +
            "</if>" +
            "<if test='productName != null and productName != \"\"'>" +
            "  AND product_name LIKE CONCAT('%', #{productName}, '%')" +
            "</if>" +
            " ORDER BY archive_time DESC, id DESC" +
            "</script>")
    IPage<QcReport> selectArchivedPage(IPage<QcReport> page,
                                       @Param("reportNo") String reportNo,
                                       @Param("productName") String productName);

    //归档单详情:带上归档人用户名(单条 JOIN,不进列表,不需要额外索引)
    @Select("SELECT r.*, u.username AS archivedByName FROM qc_report r " +
            "LEFT JOIN sys_user u ON u.id = r.archived_by " +
            "WHERE r.id = #{id} AND r.deleted = 1 LIMIT 1")
    QcReport selectArchivedDetail(@Param("id") Long id);

    @Delete("DELETE FROM qc_report WHERE id = #{id}")
    int deleteRawById(@Param("id") Long id);

    @Update("UPDATE qc_report SET deleted = 0, archive_time = NULL, archived_by = NULL WHERE id = #{id}")
    int unarchiveRawById(@Param("id") Long id);
}
