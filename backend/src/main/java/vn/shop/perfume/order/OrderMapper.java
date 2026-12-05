package vn.shop.perfume.order;

import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import vn.shop.perfume.order.OrderDtos.AddressRequest;
import vn.shop.perfume.order.OrderDtos.OrderItemView;
import vn.shop.perfume.order.OrderDtos.OrderView;
import vn.shop.perfume.order.OrderDtos.StatusEvent;

/** MapStruct: Order -> OrderView. Địa chỉ (JSON) và lịch sử trạng thái do OrderService nạp rồi truyền vào. */
@Mapper
interface OrderMapper {
    @Mapping(target = "shippingAddress", source = "address")
    @Mapping(target = "history", source = "history")
    OrderView toView(Order order, AddressRequest address, List<StatusEvent> history);

    @Mapping(target = "sku", source = "skuSnapshot")
    @Mapping(target = "productName", source = "productNameSnapshot")
    @Mapping(target = "lineTotal", expression = "java(item.lineTotal())")
    OrderItemView toView(OrderItem item);
}
