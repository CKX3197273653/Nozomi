package org.mate.mate10.config;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.*;
import org.springframework.kafka.listener.ContainerProperties;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@EnableKafka
@Configuration
public class KafkaConfig {

    //kafka地址
    @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
    private String bootstrapServers;
    //消费者组
    @Value("${spring.kafka.consumer.group-id:mate10-group}")
    private String groupId;
    // 生产者
    @Bean
    public ProducerFactory<String, String> producerFactory() {
        Map<String, Object> configProps = new HashMap<>();
        configProps.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        configProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        configProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        configProps.put(ProducerConfig.ACKS_CONFIG, "all");
        configProps.put(ProducerConfig.RETRIES_CONFIG, 3);
        configProps.put(ProducerConfig.LINGER_MS_CONFIG, 1);
        configProps.put(ProducerConfig.BUFFER_MEMORY_CONFIG, 33554432);
        return new DefaultKafkaProducerFactory<>(configProps);
    }
    @Bean
    public KafkaTemplate<String, String> kafkaTemplate() {
        return new KafkaTemplate<>(producerFactory());
    }
    // 消费者
    @Bean
    public ConsumerFactory<String, String> consumerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"); //从头读取
        //关掉自动提交 :offset 统一交给容器(AckMode.Batch)提交
        //开着会和容器提交并存 -> 可能"还没处理完就已经提交了"  -> 崩溃就丢消息
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        //一次只拉5条,单条要跑 OCR + AI(秒级),100条会超过 max.poll.interval.ms -> 提出组 -> rebalance -> 整批重放
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 5);
        //单次最长处理时间放宽到10分钟,(5条 * 最长约1分钟,留余量)
        props.put(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, 600_000);
        return new DefaultKafkaConsumerFactory<>(props);
    }

    @Bean
    public org.springframework.kafka.listener.DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        org.springframework.kafka.listener.DeadLetterPublishingRecoverer recoverer =
                new org.springframework.kafka.listener.DeadLetterPublishingRecoverer(kafkaTemplate);
        //重试 3次(每次间隔1S)->不行进死信
        org.springframework.kafka.listener.DefaultErrorHandler handler =
                new org.springframework.kafka.listener.DefaultErrorHandler(
                        recoverer, new org.springframework.util.backoff.FixedBackOff(1000L, 3L));
        //消息本身有问题,重试再多次没有用 -> 直接进死信.
        handler.addNotRetryableExceptions(
                IllegalArgumentException.class,
                com.fasterxml.jackson.core.JsonProcessingException.class);
        return handler;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            org.springframework.kafka.listener.DefaultErrorHandler kafkaErrorHandler) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory());
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.BATCH);
        //挂上错误处理器,失败进 qc-report-topic.DLT
        factory.setCommonErrorHandler(kafkaErrorHandler);
        //MANUAL_IMMEDIATE手动提交且立刻提交 , AUTO自动提交,由后台线程自动提交
        factory.setConcurrency(3);
        return factory;
    }

    /**
     * 死信专用容器工厂（#17）。
     *
     * <p>【为什么不复用上面的 kafkaListenerContainerFactory】
     * 上面那个挂了 DeadLetterPublishingRecoverer：一旦 DLT 消费者自己处理失败，
     * 消息会被再投到 qc-report-topic-dlt-dlt —— 垃圾套垃圾，永远收不完。
     *
     * <p>【为什么 recoverer 不能传 null】
     * DefaultErrorHandler 没有 recoverer 时，重试耗尽后会把位点 seek 回去（recoverable=false），
     * 结果就是无限重试、分区彻底堵死。所以这里挂一个"只打日志"的 recoverer，
     * 再 setCommitRecovered(true) 让容器把这条跳过。
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> dltListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        //DLT 只有 1 个分区,1 个线程足够
        factory.setConcurrency(1);
        //手动提交:落库成功(或按约定放弃)后才提交位点
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);

        org.springframework.kafka.listener.DefaultErrorHandler handler =
                new org.springframework.kafka.listener.DefaultErrorHandler(
                        (rec, ex) -> log.error("[DLT] 二次处理失败,已跳过 topic={} partition={} offset={}",
                                rec.topic(), rec.partition(), rec.offset(), ex),
                        new org.springframework.util.backoff.FixedBackOff(0L, 0L));
        handler.setCommitRecovered(true);
        factory.setCommonErrorHandler(handler);
        return factory;
    }
}
