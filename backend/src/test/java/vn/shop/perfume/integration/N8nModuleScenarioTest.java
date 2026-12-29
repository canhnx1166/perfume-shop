package vn.shop.perfume.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.shop.perfume.AbstractIntegrationTest;
import vn.shop.perfume.TestDatabase;
import vn.shop.perfume.order.OrderEvents;

/**
 * Spring Modulith: chỉ khởi động module integration (không có catalog/order/...), phát OrderPlaced như module order
 * và kiểm tra n8n nhận webhook sau khi transaction commit (qua Event Publication Registry).
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestDatabase.class)
class N8nModuleScenarioTest {
    static final LinkedBlockingQueue<String> RECEIVED = new LinkedBlockingQueue<>();
    static final HttpServer N8N = startStub();

    static HttpServer startStub() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/webhook/orders", ex -> {
                RECEIVED.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                ex.sendResponseHeaders(200, -1);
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
        r.add("app.n8n.webhook-url", () -> "http://127.0.0.1:" + N8N.getAddress().getPort() + "/webhook/orders");
    }

    @AfterAll
    static void stop() { N8N.stop(0); }

    @Test
    void orderPlacedIsForwardedToN8n(Scenario scenario) {
        var event = new OrderEvents.OrderPlaced("PM-MODULE-1", "Nguyễn Văn A", "0900000000", 1_250_000, null, vn.shop.perfume.order.PaymentMethod.COD,
                List.of(new OrderEvents.Line("SKU-1", "Nước hoa thử", 1, 1_250_000)), null);
        scenario.publish(event)
                .andWaitForStateChange(RECEIVED::peek)
                .andVerify(body -> assertThat(body).contains("PM-MODULE-1").contains("order.placed"));
    }
}
