package org.mate.mate10.entity.qc;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Kafka 死信记录（#17）。
 * 一行 = 一条落在 qc-report-topic-dlt 里的失败消息。
 */
@Data
@TableName("qc_dead_letter")
public class QcDeadLetter {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 死信所在 topic（目前固定 qc-report-topic-dlt） */
    private String dltTopic;
    /** 死信分区号 */
    private Integer dltPartition;
    /** 死信位点：(topic, partition, offset) 唯一 —— 天然幂等 */
    private Long dltOffset;

    private String msgKey;
    /** 原始消息体，原样保留（人工排查/重放都靠它） */
    private String payload;

    private String exceptionFqcn;
    private String exceptionMessage;
    private String exceptionStack;

    /** PENDING / IGNORED / REPLAYED */
    private String status;
    private LocalDateTime receivedAt;
}