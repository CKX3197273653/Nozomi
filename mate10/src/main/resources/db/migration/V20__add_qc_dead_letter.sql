-- V20: #17 Kafka 死信落库表（qc-report-topic-dlt 有人消费了）
--
-- 幂等键用 DLT 消息【自己的】(topic, partition, offset)：
--   Kafka 的 offset 在一个分区内单调且不可重复，比 kafka_dlt-original-* header 硬。
--   实测（2026-12-10）：DLT 里那条历史消息的 header 只有 4 个 exception-*，
--   【没有】original-topic / original-partition / original-offset —— 靠 header 做幂等会漏。
CREATE TABLE IF NOT EXISTS qc_dead_letter (
    id                BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    dlt_topic         VARCHAR(128)  NOT NULL COMMENT '死信所在 topic',
    dlt_partition     INT           NOT NULL COMMENT '死信分区号',
    dlt_offset        BIGINT        NOT NULL COMMENT '死信位点',
    msg_key           VARCHAR(255)  DEFAULT NULL COMMENT 'Kafka 消息 key',
    payload           MEDIUMTEXT    COMMENT '原始消息体（原样保留，便于人工重放）',
    exception_fqcn    VARCHAR(255)  DEFAULT NULL COMMENT '异常类名',
    exception_message VARCHAR(1000) DEFAULT NULL COMMENT '异常消息（截断到 1000）',
    exception_stack   MEDIUMTEXT    COMMENT '异常栈',
    status            VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / IGNORED / REPLAYED',
    received_at       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '落库时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_dlt_pos (dlt_topic, dlt_partition, dlt_offset)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT ='Kafka 死信记录（qc-report-topic-dlt）';