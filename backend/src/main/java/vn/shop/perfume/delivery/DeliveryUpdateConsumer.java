package vn.shop.perfume.delivery;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.order.OrderService;
import vn.shop.perfume.order.OrderStatus;
import vn.shop.perfume.shared.SimulatedOrders;

/**
 * Chiều về: dịch vụ giao hàng báo SHIPPING / DELIVERED, shop cập nhật đơn.
 * Tin trùng, tin tới muộn hoặc tin của đơn đã hủy thì bỏ qua (xem {@link OrderService#applyDelivery}).
 */
@Component
@ConditionalOnProperty("app.kafka.enabled")
class DeliveryUpdateConsumer {
    private static final Logger log = LoggerFactory.getLogger(DeliveryUpdateConsumer.class);
    private final OrderService orders;
    private final SimulatedOrders simulated;
    private final JsonMapper json;

    DeliveryUpdateConsumer(OrderService orders, SimulatedOrders simulated, JsonMapper json) {
        this.orders = orders;
        this.simulated = simulated;
        this.json = json;
    }

    @KafkaListener(id = "perfume-delivery-updates", topics = DeliveryConfig.UPDATES)
    void on(ConsumerRecord<String, String> rec) {
        JsonNode data = json.readTree(rec.value()).path("data");
        String code = data.path("code").asString();
        String reported = data.path("status").asString();
        OrderStatus target = switch (reported) {
            case "SHIPPING" -> OrderStatus.SHIPPING;
            case "DELIVERED" -> OrderStatus.DELIVERED;
            default -> null;
        };
        // Đơn không tồn tại hoặc không phải đơn thử: thử lại vô ích, và không được đụng vào đơn thật
        if (target == null || !orders.noteOf(code).map(simulated::matches).orElse(false)) {
            log.warn("Bỏ qua tin giao hàng {} của đơn {}: không phải đơn thử hoặc trạng thái lạ", reported, code);
            return;
        }
        if (!orders.applyDelivery(code, target, "Vận đơn " + data.path("trackingNo").asString())) {
            log.info("Tin giao hàng {} của đơn {} không làm đổi trạng thái (trùng, tới muộn hoặc đơn đã hủy)", reported, code);
        }
    }
}
