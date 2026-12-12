package org.mate.mate10.mapper.qc;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.mate.mate10.entity.qc.QcDefect;

import java.util.List;
import java.util.Map;

@Mapper
public interface QcDefectMapper extends BaseMapper<QcDefect> {
    @Select("SELECT * FROM qc_defect WHERE report_id = #{reportId} ORDER BY severity DESC")
    List<QcDefect> selectByReportId(Long reportId);

    //统计口径:必须排除已归档报告 —— 归档不等于报告还在账上
    //别名必须保持 defect_type / defectCount:前端 Dashboard、Defect 两个页面直接读这两个 key
    @Select("SELECT d.defect_type AS defect_type, COUNT(*) AS defectCount FROM qc_defect d " +
            "JOIN qc_report r ON r.id = d.report_id AND r.deleted = 0 " +
            "GROUP BY d.defect_type ORDER BY defectCount DESC")
    List<Map<String, Object>> countByDefectType();
    @Select("SELECT d.severity AS severity, COUNT(*) AS count FROM qc_defect d " +
            "JOIN qc_report r ON r.id = d.report_id AND r.deleted = 0 " +
            "GROUP BY d.severity ORDER BY count DESC")
    List<Map<String, Object>> countBySeverity();

    //F2-1 相似报告: 一次取回"未归档报告"的缺陷类型分布
    //口径必须与 countByDefectType 一致(JOIN qc_report 且 deleted = 0) —— 归档报告的缺陷不能进相似度池
    //按 (report_id, defect_type) 去重: 同一报告同一类型可能出现在多个位置, 重复计入会虚增分母
    @Select("SELECT d.report_id AS report_id, d.defect_type AS defect_type FROM qc_defect d " +
            "JOIN qc_report r ON r.id = d.report_id AND r.deleted = 0 " +
            "GROUP BY d.report_id, d.defect_type")
    List<Map<String, Object>> selectTypeDistribution();

    @Insert("<script>" +
            "INSERT INTO qc_defect (report_id, defect_type, defect_position, severity, description, confidence, is_confirmed) VALUES " +
            "<foreach collection='list' item='item' separator=','>" +
            "(#{item.reportId}, #{item.defectType}, #{item.defectPosition}, #{item.severity}, #{item.description}, #{item.confidence}, #{item.isConfirmed})" +
            "</foreach>" +
            "</script>")
    int batchInsert(@Param("list") List<QcDefect> list);

    // 按 批次号/生产线 模糊查询缺陷（关联报告表,已归档报告不参与检索）
    @Select("<script>" +
            "SELECT d.* FROM qc_defect d " +
            "JOIN qc_report r ON d.report_id = r.id " +
            "WHERE r.deleted = 0 " +
            "<if test='productBatch != null and productBatch != \"\"'>" +
            "  AND r.product_batch LIKE CONCAT('%', #{productBatch}, '%')" +
            "</if>" +
            "<if test='productionLine != null and productionLine != \"\"'>" +
            "  AND r.production_line LIKE CONCAT('%', #{productionLine}, '%')" +
            "</if>" +
            "ORDER BY d.create_time DESC" +
            "</script>")
    List<QcDefect> selectByBatchAndLine(@Param("productBatch") String productBatch,
                                        @Param("productionLine") String productionLine);

}
