package vn.shop.perfume.delivery;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Hai topic, mỗi chiều một topic: shop ghi REQUESTS, dịch vụ giao hàng (delivery-service/) ghi UPDATES. */
@Configuration
@ConditionalOnProperty("app.kafka.enabled")
class DeliveryConfig {
    static final String REQUESTS = "perfume.delivery-requests";
    static final String UPDATES = "perfume.delivery-updates";

    @Bean
    NewTopic deliveryRequestsTopic() { return TopicBuilder.name(REQUESTS).partitions(3).replicas(1).build(); }

    @Bean
    NewTopic deliveryUpdatesTopic() { return TopicBuilder.name(UPDATES).partitions(3).replicas(1).build(); }

    @Bean
    NewTopic deliveryUpdatesDeadLetterTopic() { return TopicBuilder.name(UPDATES + "-dlt").partitions(3).replicas(1).build(); }
}
