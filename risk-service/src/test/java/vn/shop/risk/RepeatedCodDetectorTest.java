package vn.shop.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

@SuppressWarnings("unchecked")
class RepeatedCodDetectorTest {
    /** Có nano giây như giờ thật của shop. */
    static final Instant T0 = Instant.parse("2026-12-26T10:00:00.910108200Z");
    final List<String> alerts = new ArrayList<>();
    JdbcClient jdbc;
    RepeatedCodDetector detector;

    @BeforeEach
    void setUp() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:t" + System.nanoTime() + ";DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        jdbc = JdbcClient.create(ds);
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(eq("perfume.order-alerts"), anyString(), anyString())).thenAnswer(i -> {
            assertThat((String) i.getArgument(2)).doesNotContain("0912345678");
            alerts.add(i.getArgument(1));
            return CompletableFuture.completedFuture(null);
        });
        detector = new RepeatedCodDetector(jdbc, kafka, new JsonMapper(), 3, Duration.ofMinutes(10));
    }

    /** Mọi tin đều tới cùng một lúc (rec.timestamp mặc định), chỉ placedAt khác nhau. */
    void order(String code, String phone, String method, int minute) throws Exception {
        detector.on(new ConsumerRecord<>("perfume.shop-events", 0, 0, code,
                "{\"event\":\"order.placed\",\"data\":{\"code\":\"" + code + "\",\"customerPhone\":\"" + phone + "\",\"paymentMethod\":\""
                        + method + "\",\"placedAt\":\"" + T0.plus(Duration.ofMinutes(minute)) + "\"}}"));
    }

    @Test
    void thirdCodOrderFromSamePhoneIsReported() throws Exception {
        order("A", "0912345678", "COD", 0);
        order("B", "+84912345678", "COD", 3);
        assertThat(alerts).isEmpty();
        order("C", "0912345678", "COD", 6);
        assertThat(alerts).containsExactly("C");
        assertThat(jdbc.sql("SELECT phone_hash FROM cod_orders").query(String.class).list()).noneMatch(h -> h.contains("912345678"));
    }

    @Test
    void lateMessageStillTriggersTheRightOrder() throws Exception {
        order("C", "0912345678", "COD", 6);
        order("A", "0912345678", "COD", 0);
        order("B", "0912345678", "COD", 3);
        assertThat(alerts).containsExactly("C");
    }

    @Test
    void duplicatesOtherPhonesPrepaidAndSlowOrdersAreIgnored() throws Exception {
        for (int i = 0; i < 3; i++) order("DUP", "0911111111", "COD", 0);
        for (int i = 0; i < 3; i++) order("P" + i, "092222222" + i, "COD", 0);
        for (int i = 0; i < 3; i++) order("V" + i, "0933333333", "BANK_TRANSFER", i);
        for (int i = 0; i < 4; i++) order("S" + i, "0944444444", "COD", i * 6);
        assertThat(alerts).isEmpty();
    }
}
