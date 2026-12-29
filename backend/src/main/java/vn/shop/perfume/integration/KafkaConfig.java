package vn.shop.perfume.integration;

import java.time.Duration;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.LoggingProducerListener;
import org.springframework.util.backoff.ExponentialBackOff;
import tools.jackson.core.JacksonException;

/**
 * Kafka (tùy chọn, KAFKA_ENABLED=true). Topic khóa theo mã đơn nên sự kiện của một đơn nằm cùng partition.
 * Consumer lỗi thì thử lại giãn dần, quá hạn thì chuyển bản tin sang topic "-dlt" để không chặn các đơn sau.
 */
@Configuration
@ConditionalOnProperty("app.kafka.enabled")
class KafkaConfig {
    private static final int PARTITIONS = 3;

    @Bean
    NewTopic shopEventsTopic(@Value("${app.kafka.topic}") String topic) {
        return TopicBuilder.name(topic).partitions(PARTITIONS).replicas(1).build();
    }

    @Bean
    NewTopic shopEventsDeadLetterTopic(@Value("${app.kafka.topic}") String topic) {
        return TopicBuilder.name(topic + "-dlt").partitions(PARTITIONS).replicas(1).build();
    }

    /** Gửi lỗi thì chỉ log lỗi, không log nội dung bản tin (có tên, SĐT khách). */
    @Bean
    LoggingProducerListener<Object, Object> kafkaProducerListener() {
        LoggingProducerListener<Object, Object> listener = new LoggingProducerListener<>();
        listener.setIncludeContents(false);
        return listener;
    }

    /** Spring Boot tự gắn bean này vào mọi @KafkaListener. */
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka,
                                          @Value("${app.kafka.retry-initial}") Duration initial,
                                          @Value("${app.kafka.retry-max-elapsed}") Duration maxElapsed) {
        ExponentialBackOff backOff = new ExponentialBackOff(initial.toMillis(), 2);
        backOff.setMaxInterval(30_000);
        backOff.setMaxElapsedTime(maxElapsed.toMillis());
        DefaultErrorHandler handler = new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafka,
                (rec, ex) -> new TopicPartition(rec.topic() + "-dlt", rec.partition())), backOff);
        handler.addNotRetryableExceptions(JacksonException.class);   // JSON hỏng: thử lại vô ích
        return handler;
    }
}
