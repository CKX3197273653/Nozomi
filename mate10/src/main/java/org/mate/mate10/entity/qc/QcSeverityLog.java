package org.mate.mate10.entity.qc;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("qc_severity_log")
public class QcSeverityLog {
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long reportId;
    //不 join 就能按编号审计
    private String reportNo;
    //MACHINE-机器判定 OVERRIDE-人工覆盖 RESET-撤销覆盖 BACKFILL-存量回填
    private String changeType;
    //最终生效值 before / after
    private String oldSeverity;
    private String newSeverity;
    //当时的机器判定
    private String machineSeverity;
    private String machineSeverityRule;
    //判定时的缺陷快照
    private String defectSnapshot;
    private String reason;
    //AI 写入时记 SYSTEM
    private String operator;
    private LocalDateTime createTime;
}
