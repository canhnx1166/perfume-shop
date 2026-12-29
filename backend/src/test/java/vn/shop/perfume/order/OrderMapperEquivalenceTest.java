package vn.shop.perfume.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.AbstractIntegrationTest;
import vn.shop.perfume.order.OrderDtos.*;

/** OrderView qua MapStruct phải ra JSON y hệt cách map viết tay trước đây. */
class OrderMapperEquivalenceTest extends AbstractIntegrationTest {
    @Autowired OrderMapper mapper;
    @Autowired OrderService service;
    @Autowired OrderRepository orders;
    @Autowired TransactionTemplate tx;
    @Autowired JsonMapper json;

    @Test
    void sameJsonAsHandWrittenMapping() {
        tx.executeWithoutResult(s -> {
            List<Order> some = orders.findAll(PageRequest.of(0, 50)).getContent();
            for (Order o : some) {
                OrderView now = service.toView(o);
                assertThat(json.writeValueAsString(now)).isEqualTo(json.writeValueAsString(
                        legacy(o, now.shippingAddress(), now.history())));
            }
        });
    }

    // ---- bản map viết tay cũ ----
    static OrderView legacy(Order o, AddressRequest addr, List<StatusEvent> hist) {
        return new OrderView(o.getCode(), o.getStatus(), o.getPaymentMethod(), o.getPaymentStatus(), o.getPaymentProvider(), o.getCustomerName(),
                o.getCustomerPhone(), o.getCustomerEmail(), addr, o.getNote(),
                o.getItems().stream().map(i -> new OrderItemView(i.getSkuSnapshot(), i.getProductNameSnapshot(),
                        i.getUnitPrice(), i.getListPrice(), i.getQty(), i.lineTotal())).toList(),
                o.getSubtotal(), o.getDiscount(), o.getCouponCode(), o.getShippingFee(), o.getTotal(),
                o.getCancelReason(), o.getCreatedAt(), o.getPaidAt(), hist);
    }
}
