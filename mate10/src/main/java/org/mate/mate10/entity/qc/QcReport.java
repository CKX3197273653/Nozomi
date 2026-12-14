package org.mate.mate10.entity.qc;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.LocalTime;

@Data
@TableName("qc_report")
public class QcReport {
    @TableId(type = IdType.AUTO)
    private  Long id;
    //业务字段
    private String reportNo;
    private String productName;
    private String productBatch;
    private String productionLine;
    private String inspector;
    private LocalDateTime inspectTime;
    //文件信息
    private String fileUrl;
    private String fileType;
    private String status;
    private Integer totalDefects;
    private String severityLevel;
    // 时间字段
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    //归档 MP在所有CRUD上自动补deleted = 0
    @TableLogic
    private Integer deleted;
   //归档时间
    private LocalDateTime archiveTime;
    //归档操作人
    private Long archivedBy;

    //不落库
    @TableField(exist = false)
    private Boolean fileExists;

    //不落库:归档人用户名(归档列表/详情 LEFT JOIN sys_user 取,列表页不显示,只在查看弹窗用)
    @TableField(exist = false)
    private String archivedByName;

    //机器判定等级
    private String machineSeverity;
    //命中的规则码
    private String machineSeverityRule;
    //是否已被人工覆盖: 0-否 1-是
    private Integer severityOverride;
    //覆盖人
    private String severityOverrideBy;
    //覆盖时间
    private LocalDateTime severityOverrideTime;
    //覆盖理由
    private String severityOverrideReason;
    //零件是否不可用/整批报废: 0-否 1-是
    private Integer scrap;

    //输入指纹: sha256(文件字节+prompt+解析器版本+模型),64 hex;NULL=未计算
    private String inputFingerprint;
    //口径标识: b1|p1|open_ai:deepseek-chat(批量作废旧口径时按它 LIKE)
    private String inputFingerprintVer;
    //指纹计算时间(服务端时间)
    private LocalDateTime inputFingerprintAt;

}
