package vn.shop.perfume.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import vn.shop.perfume.AbstractIntegrationTest;
import vn.shop.perfume.TestDatabase;
import vn.shop.perfume.order.OrderEvents;
import vn.shop.perfume.order.PaymentMethod;

/** Kafka thật (Testcontainers): outbox -> Kafka -> consumer -> n8n, kể cả khi n8n hoặc Kafka ngừng. */
@Testcontainers(disabledWithoutDocker = true)
@ApplicationModuleTest
@TestInstance(TestInstance.Lifecycle.PER_METHOD)   // để Kafka khởi động trước context Spring
@ActiveProfiles("test")
@Import(TestDatabase.class)
class KafkaEventFlowTest {
    static final String TOPIC = "perfume.shop-events";
    static final LinkedBlockingQueue<String> RECEIVED = new LinkedBlockingQueue<>();
    static volatile int n8nStatus = 200;
    static final HttpServer N8N = startStub();

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:4.4.0");

    static HttpServer startStub() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", ex -> {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if (n8nStatus == 200) RECEIVED.add(body);
                ex.sendResponseHeaders(n8nStatus, -1);
                ex.close();
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        AbstractIntegrationTest.db(r);
        r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        r.add("app.kafka.enabled", () -> "true");
        r.add("app.kafka.resubmit-interval", () -> "PT1S");
        r.add("app.kafka.resubmit-min-age", () -> "PT1S");
        r.add("app.kafka.retry-initial", () -> "PT0.2S");
        r.add("app.kafka.retry-max-elapsed", () -> "PT3S");
        r.add("resilience4j.circuitbreaker.instances.n8n.wait-duration-in-open-state", () -> "200ms");
        r.add("resilience4j.circuitbreaker.instances.kafka.wait-duration-in-open-state", () -> "1s");
        r.add("app.n8n.webhook-url", () -> "http://127.0.0.1:" + N8N.getAddress().getPort() + "/webhook/orders");
    }

    @AfterAll
    static void stop() { N8N.stop(0); }

    @Autowired ApplicationContext ctx;
    @Autowired ApplicationEventPublisher events;
    @Autowired PlatformTransactionManager txm;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void reset() {
        n8nStatus = 200;
        RECEIVED.clear();
    }

    void placeOrder(String code) {
        new TransactionTemplate(txm).executeWithoutResult(tx -> events.publishEvent(
                new OrderEvents.OrderPlaced(code, "Nguyễn Văn A", "0900000000", 1_250_000, null, PaymentMethod.COD,
                        List.of(new OrderEvents.Line("SKU-1", "Nước hoa thử", 1, 1_250_000)), null)));
    }

    long publications(String code, String condition) {
        return jdbc.sql("SELECT count(*) FROM event_publication WHERE serialized_event LIKE :c AND " + condition)
                .param("c", "%" + code + "%").query(Long.class).single();
    }

    static void await(String what, Duration max, BooleanSupplier ok) throws InterruptedException {
        long end = System.nanoTime() + max.toNanos();
        while (!ok.getAsBoolean()) {
            assertThat(System.nanoTime()).as(what).isLessThan(end);
            Thread.sleep(100);
        }
    }

    @Test
    void eventReachesN8nOnceThroughKafka() throws Exception {
        assertThat(ctx.getBeansOfType(N8nOrderWebhook.class)).as("đường gửi thẳng phải tắt").isEmpty();
        placeOrder("PM-KAFKA-1");
        assertThat(RECEIVED.poll(30, TimeUnit.SECONDS))
                .contains("\"event\":\"order.placed\"").contains("PM-KAFKA-1").contains("Nguyễn Văn A");
        assertThat(RECEIVED.poll(2, TimeUnit.SECONDS)).as("không gửi trùng").isNull();
        assertThat(publications("PM-KAFKA-1", "completion_date IS NOT NULL")).isEqualTo(1);
    }

    @Test
    void messageGoesToDeadLetterTopicWhenN8nStaysDown() throws Exception {
        n8nStatus = 500;
        placeOrder("PM-KAFKA-DLT");
        try (var dlt = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-dlt", ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer())) {
            dlt.subscribe(List.of(TOPIC + "-dlt"));
            boolean[] found = {false};
            await("bản tin vào topic -dlt", Duration.ofSeconds(60), () -> {
                dlt.poll(Duration.ofMillis(500)).forEach(r -> found[0] |= "PM-KAFKA-DLT".equals(r.key()));
                return found[0];
            });
        }
        // bản tin lỗi không chặn các đơn sau
        n8nStatus = 200;
        placeOrder("PM-KAFKA-AFTER");
        assertThat(RECEIVED.poll(30, TimeUnit.SECONDS)).contains("PM-KAFKA-AFTER");
    }

    @Test
    void eventIsKeptAndResentWhenKafkaComesBack() throws Exception {
        var docker = KAFKA.getDockerClient();
        docker.pauseContainerCmd(KAFKA.getContainerId()).exec();
        try {
            long t0 = System.nanoTime();
            placeOrder("PM-KAFKA-DOWN");
            assertThat(Duration.ofNanos(System.nanoTime() - t0)).as("đặt đơn không chờ Kafka").isLessThan(Duration.ofSeconds(2));
            await("outbox đánh dấu FAILED", Duration.ofSeconds(40), () -> publications("PM-KAFKA-DOWN", "status = 'FAILED'") == 1);
            assertThat(RECEIVED).isEmpty();
        } finally {
            docker.unpauseContainerCmd(KAFKA.getContainerId()).exec();
        }
        await("n8n nhận sau khi Kafka sống lại", Duration.ofSeconds(90),
                () -> RECEIVED.stream().anyMatch(b -> b.contains("PM-KAFKA-DOWN")));
        await("outbox hoàn tất", Duration.ofSeconds(30), () -> publications("PM-KAFKA-DOWN", "completion_date IS NOT NULL") == 1);
    }
}
