package org.mate.mate10.mapper.qc;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.mate.mate10.entity.qc.QcRootCause;

@Mapper
public interface QcRootCauseMapper extends BaseMapper<QcRootCause> {
    @Select("SELECT * FROM qc_root_cause WHERE report_id = #{reportId} LIMIT 1")
    QcRootCause selectByReportId(@Param("reportId") Long reportId);
}
