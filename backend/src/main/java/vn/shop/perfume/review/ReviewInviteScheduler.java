package vn.shop.perfume.review;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.shared.SimulatedOrders;

/**
 * Mời đánh giá vài ngày sau khi giao. Kafka không có "gửi trễ", nên consumer chỉ ghi lịch vào review_invites,
 * job định kỳ mới phát {@link ReviewInviteDue} khi tới hạn. Backend tắt vài ngày thì lịch vẫn còn trong DB.
 *
 * <p>Mặc định chỉ mời đơn thử. Muốn mời khách thật: REVIEW_INVITE_ALL_ORDERS=true (chỉ áp dụng cho đơn giao từ lúc bật).
 */
@Component
@ConditionalOnProperty("app.kafka.enabled")
class ReviewInviteScheduler {
    private static final Logger log = LoggerFactory.getLogger(ReviewInviteScheduler.class);
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final SimulatedOrders simulated;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final boolean allOrders;
    private final Duration delay;
    private final Duration testDelay;
    private final String siteUrl;

    ReviewInviteScheduler(JdbcClient jdbc, JsonMapper json, SimulatedOrders simulated, ApplicationEventPublisher events,
                          PlatformTransactionManager txm,
                          @Value("${app.review-invite.all-orders}") boolean allOrders,
                          @Value("${app.review-invite.delay}") Duration delay,
                          @Value("${app.review-invite.test-delay}") Duration testDelay,
                          @Value("${app.site-url}") String siteUrl) {
        this.jdbc = jdbc;
        this.json = json;
        this.simulated = simulated;
        this.events = events;
        this.tx = new TransactionTemplate(txm);
        this.allOrders = allOrders;
        this.delay = delay;
        this.testDelay = testDelay;
        this.siteUrl = siteUrl;
    }

    private record Note(String note) {}

    @KafkaListener(id = "perfume-review-invite", topics = "${app.kafka.topic}")
    void on(ConsumerRecord<String, String> rec) {
        JsonNode message = json.readTree(rec.value());
        if (!"order.delivered".equals(message.path("event").asString())) return;
        String code = message.path("data").path("code").asString();
        Note order = jdbc.sql("SELECT note FROM orders WHERE code = :c").param("c", code).query(Note.class).optional().orElse(null);
        if (order == null) return;
        boolean test = simulated.matches(order.note());
        if (!test && !allOrders) return;
        // Khóa chính theo mã đơn: tin trùng không tạo thư thứ hai
        jdbc.sql("INSERT INTO review_invites(order_code, due_at) VALUES (:c, :due) ON CONFLICT DO NOTHING")
                .param("c", code)
                .param("due", Instant.ofEpochMilli(rec.timestamp()).plus(test ? testDelay : delay).atOffset(ZoneOffset.UTC))
                .update();
    }

    @Scheduled(fixedDelayString = "${app.review-invite.check-interval}", initialDelayString = "${app.review-invite.check-interval}")
    @SchedulerLock(name = "reviewInvites", lockAtMostFor = "PT5M")
    void sendDue() {
        List<String> due = jdbc.sql("SELECT order_code FROM review_invites WHERE status = 'PENDING' AND due_at <= now() ORDER BY due_at LIMIT 50")
                .query(String.class).list();
        for (String code : due) tx.executeWithoutResult(s -> handle(code));
    }

    private record Recipient(String email, String customerName, boolean reviewed) {}

    /** Đổi trạng thái và phát sự kiện trong cùng transaction (outbox): không mất thư, không gửi hai lần. */
    private void handle(String code) {
        Recipient r = jdbc.sql("""
                SELECT coalesce(nullif(o.customer_email, ''), u.email) AS email, o.customer_name,
                       EXISTS(SELECT 1 FROM reviews rv WHERE rv.order_id = o.id) AS reviewed
                FROM orders o LEFT JOIN users u ON u.id = o.user_id WHERE o.code = :c""")
                .param("c", code).query(Recipient.class).single();
        boolean send = r.email() != null && !r.reviewed();
        jdbc.sql("UPDATE review_invites SET status = :s, handled_at = now() WHERE order_code = :c")
                .param("s", send ? "SENT" : "SKIPPED").param("c", code).update();
        if (!send) {
            log.info("Không mời đánh giá đơn {}: {}", code, r.reviewed() ? "khách đã đánh giá" : "không có email");
            return;
        }
        List<String> products = jdbc.sql("""
                SELECT DISTINCT i.product_name_snapshot FROM order_items i JOIN orders o ON o.id = i.order_id WHERE o.code = :c""")
                .param("c", code).query(String.class).list();
        events.publishEvent(new ReviewInviteDue(code, r.email(), r.customerName(), products, siteUrl + "/don-hang?code=" + code));
    }
}
