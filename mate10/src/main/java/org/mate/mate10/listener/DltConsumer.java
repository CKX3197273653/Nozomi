package org.mate.mate10.listener;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.mate.mate10.entity.qc.QcDeadLetter;
import org.mate.mate10.mapper.qc.QcDeadLetterMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

/**
 * 死信消费者（#17）。
 *
 * <p>之前 qc-report-topic-dlt 无人订阅 —— 消息"投出去了、没人管"。
 * 这里把它收进 qc_dead_letter，让失败从"看不见"变成"可查"。
 *
 * <p>三条设计约束：
 * 1. 独立消费组 mate10-dlt-group：不与 mate10-group 互相 rebalance；
 * 2. 独立容器工厂 dltListenerContainerFactory：死信的"下一层"绝不能再投递；
 * 3. 落库失败也 ack：DLT 是最后兜底，不能因为"记不下来"就堵死整个分区。
 */
@Slf4j
@Component
public class DltConsumer {

    private final QcDeadLetterMapper dlqMapper;
    private final Counter received;

    public DltConsumer(QcDeadLetterMapper dlqMapper, MeterRegistry registry) {
        this.dlqMapper = dlqMapper;
        // Prometheus: kafka_dlt_received_total{topic="qc-report-topic-dlt"}
        this.received = Counter.builder("kafka.dlt.received")
                .description("收到的死信条数")
                .tag("topic", "qc-report-topic-dlt")
                .register(registry);
    }

    @KafkaListener(topics = "qc-report-topic-dlt", groupId = "mate10-dlt-group",
            containerFactory = "dltListenerContainerFactory")
    public void onDeadLetter(ConsumerRecord<String, String> record, Acknowledgment ack) {
        received.increment();

        QcDeadLetter doc = new QcDeadLetter();
        doc.setDltTopic(record.topic());
        doc.setDltPartition(record.partition());
        doc.setDltOffset(record.offset());
        doc.setMsgKey(record.key());
        doc.setPayload(record.value());
        doc.setExceptionFqcn(header(record, KafkaHeaders.DLT_EXCEPTION_FQCN));
        doc.setExceptionMessage(truncate(header(record, KafkaHeaders.DLT_EXCEPTION_MESSAGE), 1000));
        doc.setExceptionStack(header(record, KafkaHeaders.DLT_EXCEPTION_STACKTRACE));
        doc.setStatus("PENDING");
        doc.setReceivedAt(LocalDateTime.now());

        log.error("[DLT] 收到死信 topic={} partition={} offset={} key={} payload={}",
                record.topic(), record.partition(), record.offset(), record.key(), record.value());

        try {
            dlqMapper.insert(doc);
            log.info("[DLT] 已入 qc_dead_letter id={} partition={} offset={}",
                    doc.getId(), record.partition(), record.offset());
        } catch (DuplicateKeyException e) {
            // 唯一键 uk_dlt_pos 命中 = 该位点已入过库，重启/重复投递都走这里
            log.info("[DLT] 该位点已入库，跳过 partition={} offset={}",
                    record.partition(), record.offset());
        } catch (Exception e) {
            // 取舍（已与需求方确认）：宁可丢一条死信记录，也不让分区卡住
            log.error("[DLT] 落库失败（已 ack，不阻塞分区）partition={} offset={}",
                    record.partition(), record.offset(), e);
        } finally {
            ack.acknowledge();
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        var h = record.headers().lastHeader(name);
        return (h == null || h.value() == null) ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    private static String truncate(String s, int max) {
        return (s == null || s.length() <= max) ? s : s.substring(0, max);
    }
}