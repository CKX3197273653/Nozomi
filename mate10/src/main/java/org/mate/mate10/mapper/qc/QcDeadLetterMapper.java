package org.mate.mate10.mapper.qc;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.mate.mate10.entity.qc.QcDeadLetter;

/**
 * 死信表 Mapper。只用到 BaseMapper 的 insert / selectPage，
 * 不写自定义 SQL —— 幂等靠数据库唯一键 uk_dlt_pos 兜底。
 */
@Mapper
public interface QcDeadLetterMapper extends BaseMapper<QcDeadLetter> {
}