package org.mate.mate10.entity.qc;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("qc_root_cause")
public class QcRootCause {
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long reportId;
    private String reportNo;
    private String result;
    private LocalDateTime analyzedAt;
    private Long analyzedBy;
}