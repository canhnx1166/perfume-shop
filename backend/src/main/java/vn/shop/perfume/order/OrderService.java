package vn.shop.perfume.order;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.catalog.VariantLookup;
import vn.shop.perfume.catalog.VariantLookup.VariantSnapshot;
import vn.shop.perfume.inventory.InventoryService;
import vn.shop.perfume.order.OrderDtos.*;
import vn.shop.perfume.promotion.DealService;
import vn.shop.perfume.promotion.DealService.DealPrice;
import vn.shop.perfume.promotion.PromotionService;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.CurrentUser;
import vn.shop.perfume.shared.PageResponse;

@Service
public class OrderService {
    private static final DateTimeFormatter CODE_DATE = DateTimeFormatter.ofPattern("yyMMdd").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private static final char[] CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    private final OrderRepository orders;
    private final VariantLookup variants;
    private final InventoryService inventory;
    private final PromotionService promotions;
    private final DealService deals;
    private final CartService carts;
    private final ShippingProperties shipping;
    private final JsonMapper json;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final OrderMapper mapper;
    private final ObjectProvider<PaymentMethodPolicy> paymentPolicy;
    private final SecureRandom random = new SecureRandom();

    OrderService(OrderRepository orders, VariantLookup variants, InventoryService inventory, PromotionService promotions,
                 DealService deals, CartService carts, ShippingProperties shipping, JsonMapper json, JdbcClient jdbc,
                 PlatformTransactionManager txm, ApplicationEventPublisher events, OrderMapper mapper,
                 ObjectProvider<PaymentMethodPolicy> paymentPolicy) {
        this.orders = orders; this.variants = variants; this.inventory = inventory; this.promotions = promotions;
        this.deals = deals;
        this.carts = carts; this.shipping = shipping; this.json = json; this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txm);
        this.events = events;
        this.mapper = mapper;
        this.paymentPolicy = paymentPolicy;
    }

    /** COD luôn bật; phương thức trả trước chỉ bật khi module payment có đủ khóa của cổng tương ứng. */
    public boolean paymentEnabled(PaymentMethod m) {
        if (m == PaymentMethod.COD) return true;
        PaymentMethodPolicy p = paymentPolicy.getIfAvailable();
        return p != null && p.enabled(m);
    }

    public record PlaceResult(OrderView order, boolean replayed) {}

    // ======================= Báo giá (không ghi gì) =======================
    @Transactional(readOnly = true)
    public Quote quote(QuoteRequest req) {
        Map<String, Integer> qtyBySku = mergeLines(resolveItems(req.cartId(), req.selectedSkus(), req.items()));
        Map<String, VariantSnapshot> snaps = loadSellable(qtyBySku.keySet());
        Map<Long, DealPrice> dealPrices = dealPrices(qtyBySku, snaps);
        List<QuoteLine> lines = new ArrayList<>();
        qtyBySku.forEach((sku, qty) -> {
            VariantSnapshot v = snaps.get(sku);
            for (PricedPart p : split(v, qty, dealPrices.get(v.variantId()), v.flashItemId() != null)) {
                lines.add(new QuoteLine(sku, v.displayName(), v.imageUrl(), v.productSlug(), v.brandSlug(), p.unitPrice(), v.price(),
                        p.flash(), p.deal() == null ? null : p.deal().dealName(), p.qty(), v.available(), p.unitPrice() * p.qty()));
            }
        });
        long subtotal = lines.stream().mapToLong(QuoteLine::lineTotal).sum();
        long discount = 0;
        String couponError = null;
        String code = blankToNull(req.couponCode());
        if (code != null) {
            try {
                discount = promotions.preview(code, subtotal, req.customerPhone()).discount();
            } catch (ApiException e) {
                couponError = e.getMessage();
                code = null;
            }
        }
        long fee = shipping.feeFor(subtotal);
        return new Quote(lines, subtotal, discount, code == null ? null : code.toUpperCase(), couponError, fee,
                subtotal - discount + fee, shipping.freeThreshold());
    }

    // ======================= Đặt đơn =======================
    /**
     * Đặt đơn idempotent: cùng Idempotency-Key + cùng nội dung -> trả lại đơn cũ; khác nội dung -> 422.
     * Toàn bộ (kiểm giá, giành suất flash sale, trừ lượt mã giảm giá, giữ kho, tạo đơn) nằm trong 1 transaction.
     */
    public PlaceResult place(String idempotencyKey, PlaceOrderRequest req) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 80) {
            throw ApiException.badRequest("Header Idempotency-Key là bắt buộc (<= 80 ký tự)");
        }
        String hash = sha256(json.writeValueAsString(req));
        Optional<PlaceResult> replay = replayIfExists(idempotencyKey, hash);
        if (replay.isPresent()) return replay.get();
        try {
            OrderView created = tx.execute(s -> doPlace(idempotencyKey, hash, req));
            return new PlaceResult(created, false);
        } catch (DataIntegrityViolationException e) {
            // Hai request cùng key chạy song song: request thua bị rollback hết, trả về đơn của request thắng
            return replayIfExists(idempotencyKey, hash).orElseThrow(() -> e);
        }
    }

    private Optional<PlaceResult> replayIfExists(String key, String hash) {
        return tx.execute(s -> orders.findByIdempotencyKey(key).map(o -> {
            if (!o.getRequestHash().equals(hash)) {
                throw ApiException.unprocessable("Idempotency-Key đã dùng cho một đơn có nội dung khác");
            }
            return new PlaceResult(toView(o), true);
        }));
    }

    private OrderView doPlace(String key, String hash, PlaceOrderRequest req) {
        if (!paymentEnabled(req.paymentMethod())) {
            throw ApiException.unprocessable("Phương thức thanh toán " + req.paymentMethod() + " hiện chưa bật");
        }
        Map<String, Integer> qtyBySku = mergeLines(resolveItems(req.cartId(), req.selectedSkus(), req.items()));
        Map<String, VariantSnapshot> snaps = loadSellable(qtyBySku.keySet());
        Map<Long, DealPrice> dealPrices = dealPrices(qtyBySku, snaps);

        // Trả trước: chờ cổng xác nhận tiền (PENDING_PAYMENT), quá hạn thì job tự hủy và trả kho
        Order order = new Order(newCode(), CurrentUser.id().orElse(null),
                req.paymentMethod().prepaid() ? OrderStatus.PENDING_PAYMENT : OrderStatus.NEW, req.paymentMethod(), key, hash, req.customerName().trim(), req.customerPhone(),
                req.customerEmail(), json.writeValueAsString(req.shippingAddress()), req.note());

        // Giữ kho theo thứ tự variant_id tăng dần để tránh deadlock giữa các đơn nhiều dòng
        List<Map.Entry<String, Integer>> sorted = qtyBySku.entrySet().stream()
                .sorted(Comparator.comparingLong(e -> snaps.get(e.getKey()).variantId())).toList();
        for (var e : sorted) inventory.reserve(snaps.get(e.getKey()).variantId(), e.getKey(), e.getValue());

        for (var e : sorted) {
            VariantSnapshot v = snaps.get(e.getKey());
            int qty = e.getValue();
            // Giành suất flash sale; hết suất thì bán giá thường (khách đã thấy giá ở bước báo giá)
            DealPrice deal = dealPrices.get(v.variantId());
            List<PricedPart> parts = split(v, qty, deal, v.flashItemId() != null);
            int flashQty = parts.stream().filter(PricedPart::flash).mapToInt(PricedPart::qty).sum();
            if (flashQty > 0 && !promotions.claimFlash(v.flashItemId(), flashQty)) parts = split(v, qty, deal, false);
            for (PricedPart p : parts) {
                order.addItem(v.variantId(), v.sku(), v.displayName(), p.unitPrice(), v.price(),
                        p.flash() ? v.flashItemId() : null, p.deal() == null ? null : p.deal().dealId(), v.costPrice(), p.qty());
            }
        }
        long subtotal = order.getItems().stream().mapToLong(OrderItem::lineTotal).sum();
        String code = blankToNull(req.couponCode());
        long discount = code == null ? 0 : promotions.redeem(code, subtotal, req.customerPhone()).discount();
        order.price(discount, code == null ? null : code.toUpperCase(), shipping.feeFor(subtotal));

        orders.saveAndFlush(order);
        if (code != null) promotions.recordUsage(code, order.getId(), req.customerPhone());
        history(order.getId(), null, order.getStatus(), "Khách đặt đơn", CurrentUser.subject().orElse("guest"));
        if (req.cartId() != null) {
            if (req.selectedSkus() == null) carts.clear(req.cartId());
            else carts.removeItems(req.cartId(), qtyBySku.keySet());
        }
        // Lưu vào event_publication cùng transaction; listener (n8n, báo cáo...) chạy sau khi commit
        events.publishEvent(new OrderEvents.OrderPlaced(order.getCode(), order.getCustomerName(), order.getCustomerPhone(),
                order.getTotal(), order.getCouponCode(), order.getPaymentMethod(), order.getItems().stream()
                .map(i -> new OrderEvents.Line(i.getSkuSnapshot(), i.getProductNameSnapshot(), i.getQty(), i.getUnitPrice())).toList(), order.getCreatedAt()));
        return toView(order);
    }

    private Map<Long, DealPrice> dealPrices(Map<String, Integer> qtyBySku, Map<String, VariantSnapshot> snaps) {
        return deals.priceFor(qtyBySku.entrySet().stream().map(e -> {
            VariantSnapshot v = snaps.get(e.getKey());
            return new DealService.Line(v.variantId(), e.getValue(), v.price());
        }).toList());
    }

    /** Phần của một dòng hàng có cùng đơn giá. */
    private record PricedPart(long unitPrice, int qty, boolean flash, DealPrice deal) {}

    /** Giá deal và flash sale không cộng dồn: mỗi sản phẩm lấy giá thấp hơn, deal chỉ áp cho số suất được hưởng. */
    private static List<PricedPart> split(VariantSnapshot v, int qty, DealPrice deal, boolean flashOk) {
        long base = flashOk ? v.flashPrice() : v.price();
        int dealQty = deal == null || deal.unitPrice() >= base ? 0 : Math.min(deal.units(), qty);
        List<PricedPart> parts = new ArrayList<>();
        if (dealQty > 0) parts.add(new PricedPart(deal.unitPrice(), dealQty, false, deal));
        if (qty > dealQty) parts.add(new PricedPart(base, qty - dealQty, flashOk, null));
        return parts;
    }

    private List<ItemRequest> resolveItems(UUID cartId, List<String> selectedSkus, List<ItemRequest> items) {
        List<ItemRequest> list = items != null && !items.isEmpty() ? items
                : cartId != null ? selected(carts.itemsOf(cartId), selectedSkus) : List.of();
        if (list.isEmpty()) throw ApiException.badRequest("Đơn hàng không có sản phẩm");
        if (list.size() > CartService.MAX_LINES) throw ApiException.badRequest("Tối đa " + CartService.MAX_LINES + " dòng");
        return list;
    }

    private static List<ItemRequest> selected(List<ItemRequest> cart, List<String> skus) {
        if (skus == null) return cart;
        Set<String> wanted = skus.stream().map(s -> s.trim().toUpperCase()).collect(Collectors.toSet());
        List<ItemRequest> list = cart.stream().filter(i -> wanted.contains(i.sku())).toList();
        if (list.size() != wanted.size()) throw ApiException.unprocessable("Giỏ hàng đã thay đổi, vui lòng kiểm tra lại các món đã chọn");
        return list;
    }

    private static Map<String, Integer> mergeLines(List<ItemRequest> items) {
        Map<String, Integer> qtyBySku = new LinkedHashMap<>();
        items.forEach(i -> qtyBySku.merge(i.sku().trim().toUpperCase(), i.qty(), Integer::sum));
        return qtyBySku;
    }

    private Map<String, VariantSnapshot> loadSellable(Collection<String> skus) {
        Map<String, VariantSnapshot> snaps = variants.bySkus(skus).stream()
                .collect(Collectors.toMap(VariantSnapshot::sku, Function.identity()));
        for (String sku : skus) {
            VariantSnapshot v = snaps.get(sku);
            if (v == null) throw ApiException.notFound("SKU " + sku);
            if (!v.sellable()) throw ApiException.unprocessable("Sản phẩm " + sku + " hiện không bán");
        }
        return snaps;
    }

    // ======================= Tra cứu =======================
    /** Khách tra cứu: phải khớp SĐT (hoặc là chủ đơn đã đăng nhập) để không lộ thông tin qua mã đơn. */
    @Transactional(readOnly = true)
    public OrderView lookup(String code, String phone) {
        return toView(findOwned(code, phone));
    }

    /** Đơn của người gọi: chủ tài khoản, hoặc khách vãng lai đưa đúng SĐT. Sai thì 404 (không lộ đơn tồn tại). */
    private Order findOwned(String code, String phone) {
        Order o = orders.findByCode(code.toUpperCase()).orElseThrow(() -> ApiException.notFound("Đơn " + code));
        boolean owner = o.getUserId() != null && CurrentUser.id().map(o.getUserId()::equals).orElse(false);
        if (!owner && (phone == null || !PromotionService.normalizePhone(phone).equals(PromotionService.normalizePhone(o.getCustomerPhone())))) {
            throw ApiException.notFound("Đơn " + code);
        }
        return o;
    }

    // ---------- Thanh toán online (module payment gọi vào) ----------

    /** Thông tin để tạo phiên thanh toán: id số (PayOS cần orderCode dạng số), mã đơn, số tiền, phương thức. */
    public record PaymentTarget(long id, String code, long amount, PaymentMethod method, OrderStatus status,
                                PaymentStatus paymentStatus, String provider, String ref, Instant createdAt) {}

    private static PaymentTarget target(Order o) {
        return new PaymentTarget(o.getId(), o.getCode(), o.getTotal(), o.getPaymentMethod(), o.getStatus(),
                o.getPaymentStatus(), o.getPaymentProvider(), o.getPaymentRef(), o.getCreatedAt());
    }

    /**
     * Đơn sắp thanh toán (khách là chủ đơn hoặc đưa đúng SĐT). method != null: khách đổi sang phương thức trả trước
     * khác (lần trước hủy/lỗi). Đơn COD đã đặt thì không chuyển sang trả trước được (đơn đã ở luồng gọi xác nhận).
     */
    @Transactional
    public PaymentTarget paymentTarget(String code, String phone, PaymentMethod method) {
        Order found = findOwned(code, phone);
        Order o = orders.lockByCode(found.getCode()).orElseThrow();
        if (o.getStatus() == OrderStatus.CANCELLED) throw ApiException.conflict("Đơn " + o.getCode() + " đã hủy");
        if (o.getPaymentStatus() != PaymentStatus.UNPAID) throw ApiException.conflict("Đơn " + o.getCode() + " đã thanh toán");
        if (o.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw ApiException.conflict("Đơn " + o.getCode() + " thanh toán khi nhận hàng (COD), không cần thanh toán online");
        }
        if (method != null && method != o.getPaymentMethod()) {
            if (!method.prepaid() || !paymentEnabled(method)) throw ApiException.unprocessable("Không đổi sang " + method + " được");
            history(o.getId(), o.getStatus(), o.getStatus(), "Khách đổi thanh toán " + o.getPaymentMethod() + " -> " + method,
                    CurrentUser.subject().orElse("guest"));
            o.changePaymentMethod(method);
        }
        return target(o);
    }

    /** Trạng thái thanh toán cho trang kết quả (khách là chủ đơn hoặc đưa đúng SĐT). */
    @Transactional(readOnly = true)
    public PaymentTarget paymentState(String code, String phone) {
        return target(findOwned(code, phone));
    }

    /** Module payment đọc đơn theo mã sau khi ĐÃ kiểm chữ ký callback (không cần SĐT). */
    @Transactional(readOnly = true)
    public Optional<PaymentTarget> paymentStateByCode(String code) {
        return orders.findByCode(code).map(OrderService::target);
    }

    /** Ghi lại lần tạo phiên thanh toán (cổng + mã giao dịch phía shop) để sau còn tra cứu được. */
    @Transactional
    public void recordPaymentAttempt(String code, String provider, String ref) {
        orders.lockByCode(code).ifPresent(o -> o.paymentAttempt(provider, ref));
    }

    /**
     * Cổng báo thanh toán không thành (khách hủy, hết hạn, lỗi). Chỉ ghi lịch sử + phát sự kiện 1 lần cho mỗi mã
     * giao dịch (khách F5 trang kết quả không bắn lại sang n8n). Đơn vẫn PENDING_PAYMENT để khách thử lại.
     */
    @Transactional
    public void paymentFailed(String code, String provider, String ref, String reason) {
        Order o = orders.lockByCode(code).orElse(null);
        if (o == null || o.getPaymentStatus() != PaymentStatus.UNPAID || o.getStatus() != OrderStatus.PENDING_PAYMENT) return;
        String note = "Thanh toán " + provider + " không thành" + (ref == null ? "" : " (" + ref + ")") + (reason == null ? "" : ": " + reason);
        boolean seen = jdbc.sql("SELECT EXISTS(SELECT 1 FROM order_status_history WHERE order_id = :o AND note = :n)")
                .param("o", o.getId()).param("n", note).query(Boolean.class).single();
        if (seen) return;
        history(o.getId(), o.getStatus(), o.getStatus(), note, provider);
        events.publishEvent(new OrderEvents.OrderPaymentFailed(o.getCode(), provider, reason));
    }

    /** Admin đối chiếu sao kê, xác nhận đã nhận chuyển khoản (VietQR không qua cổng tự đối soát). */
    @Transactional
    public OrderView adminMarkPaid(String code, String actor) {
        Order o = orders.lockByCode(code).orElseThrow(() -> ApiException.notFound("Đơn " + code));
        if (o.getPaymentMethod() == PaymentMethod.COD) throw ApiException.conflict("Đơn COD tự chuyển sang đã thanh toán khi giao xong");
        if (o.getPaymentStatus() == PaymentStatus.PAID) throw ApiException.conflict("Đơn " + code + " đã thanh toán");
        markPaid(code, o.getTotal(), "admin", "xác nhận bởi " + actor);
        return toView(o);
    }

    @Transactional(readOnly = true)
    public Optional<String> codeOf(long orderId) {
        return orders.findById(orderId).map(Order::getCode);
    }

    /**
     * Cổng thanh toán báo đã nhận tiền (callback ĐÃ kiểm chữ ký). Idempotent: gọi lại lần 2 trả false.
     * Số tiền phải khớp tổng đơn; đơn PENDING_PAYMENT chuyển sang CONFIRMED.
     */
    @Transactional
    public boolean markPaid(String code, long amount, String provider, String providerRef) {
        Order o = orders.lockByCode(code).orElseThrow(() -> ApiException.notFound("Đơn " + code));
        if (o.getPaymentStatus() == PaymentStatus.PAID) return false;
        if (o.getStatus() == OrderStatus.CANCELLED) throw ApiException.conflict("Đơn " + code + " đã hủy, cần hoàn tiền thủ công");
        if (amount != o.getTotal()) throw ApiException.unprocessable("Số tiền " + amount + " không khớp tổng đơn " + o.getTotal());
        o.markPaid();
        String note = "Đã thanh toán qua " + provider + (providerRef == null ? "" : " (mã GD " + providerRef + ")");
        if (o.getStatus() == OrderStatus.PENDING_PAYMENT) applyTransition(o, OrderStatus.CONFIRMED, note, provider);
        else history(o.getId(), o.getStatus(), o.getStatus(), note, provider);
        events.publishEvent(new OrderEvents.OrderPaid(o.getCode(), amount, provider, providerRef));
        return true;
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderView> myOrders(OrderStatus status, int page, int size) {
        Long uid = CurrentUser.id().orElseThrow(() -> ApiException.unauthorized("Cần đăng nhập"));
        var pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 50), Sort.by(Sort.Direction.DESC, "createdAt"));
        var p = status == null ? orders.findByUserId(uid, pageable) : orders.findByUserIdAndStatus(uid, status, pageable);
        return PageResponse.from(p, this::toView);
    }

    /** Khách tự hủy khi đơn còn ở trạng thái chờ xác nhận. */
    @Transactional
    public OrderView cancelByCustomer(String code, String reason) {
        Long uid = CurrentUser.id().orElseThrow(() -> ApiException.unauthorized("Cần đăng nhập"));
        Order o = orders.lockByCode(code.toUpperCase()).orElseThrow(() -> ApiException.notFound("Đơn " + code));
        if (!uid.equals(o.getUserId())) throw ApiException.notFound("Đơn " + code);
        if (o.getStatus() != OrderStatus.NEW && o.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw ApiException.conflict("Đơn đã được shop xác nhận, vui lòng liên hệ shop để hủy");
        }
        return applyTransition(o, OrderStatus.CANCELLED, reason == null || reason.isBlank() ? "Khách hủy" : reason,
                CurrentUser.subject().orElse("customer"));
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderView> adminList(OrderStatus status, String q, int page, int size) {
        var pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100), Sort.by(Sort.Direction.DESC, "createdAt"));
        return PageResponse.from(orders.adminSearch(status, q == null ? "" : q.trim(), pageable), this::toView);
    }

    @Transactional(readOnly = true)
    public OrderView adminGet(String code) {
        return toView(orders.findByCode(code).orElseThrow(() -> ApiException.notFound("Đơn " + code)));
    }

    @Transactional(readOnly = true)
    public Map<OrderStatus, Long> countByStatus(Long userId) {
        Map<OrderStatus, Long> out = new EnumMap<>(OrderStatus.class);
        for (OrderStatus s : OrderStatus.values()) out.put(s, 0L);
        String sql = "SELECT status, count(*) FROM orders " + (userId == null ? "" : "WHERE user_id = :u ") + "GROUP BY status";
        var spec = jdbc.sql(sql);
        if (userId != null) spec = spec.param("u", userId);
        spec.query((rs, i) -> Map.entry(OrderStatus.valueOf(rs.getString(1)), rs.getLong(2))).list()
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    // ======================= Đổi trạng thái =======================
    /** Đổi trạng thái + tác động tồn kho/khuyến mãi, khóa dòng đơn để tránh 2 nhân viên thao tác cùng lúc. */
    @Transactional
    public OrderView changeStatus(String code, OrderStatus next, String note, String actor) {
        Order o = orders.lockByCode(code).orElseThrow(() -> ApiException.notFound("Đơn " + code));
        return applyTransition(o, next, note, actor);
    }

    @Transactional(readOnly = true)
    public Optional<String> noteOf(String code) {
        return orders.findByCode(code).map(o -> o.getNote() == null ? "" : o.getNote());
    }

    /**
     * Đơn vị giao hàng báo SHIPPING / DELIVERED. Trả về false nếu tin không làm đổi gì: trùng, tới muộn, đơn đã hủy.
     * "Đã giao" tới trước "đang giao" thì đi bù bước SHIPPING rồi mới DELIVERED, vì kho chỉ trừ ở bước SHIPPING.
     */
    @Transactional
    public boolean applyDelivery(String code, OrderStatus target, String note) {
        if (target != OrderStatus.SHIPPING && target != OrderStatus.DELIVERED) throw new IllegalArgumentException("" + target);
        Order o = orders.lockByCode(code).orElseThrow(() -> ApiException.notFound("Đơn " + code));
        OrderStatus before = o.getStatus();
        if (o.getStatus() == OrderStatus.CONFIRMED) applyTransition(o, OrderStatus.SHIPPING, note, "giao hàng");
        if (target == OrderStatus.DELIVERED && o.getStatus() == OrderStatus.SHIPPING) applyTransition(o, target, note, "giao hàng");
        return o.getStatus() != before;
    }

    private OrderView applyTransition(Order o, OrderStatus next, String note, String actor) {
        OrderStatus from = o.getStatus();
        if (!from.canMoveTo(next)) throw ApiException.conflict("Không thể chuyển đơn từ " + from + " sang " + next);
        if (next == OrderStatus.CANCELLED && from.holdsReservation()) {
            o.getItems().forEach(i -> {
                inventory.release(i.getVariantId(), i.getQty(), o.getCode());
                if (i.getFlashSaleItemId() != null) promotions.releaseFlash(i.getFlashSaleItemId(), i.getQty());
            });
            if (o.getCouponCode() != null) promotions.releaseCoupon(o.getId());
            o.cancel(note);
        } else {
            if (next == OrderStatus.SHIPPING) {
                o.getItems().forEach(i -> inventory.commitSale(i.getVariantId(), i.getQty(), o.getCode()));
            }
            o.moveTo(next);
        }
        history(o.getId(), from, next, note, actor);
        events.publishEvent(next == OrderStatus.CANCELLED
                ? new OrderEvents.OrderCancelled(o.getCode(), note, actor)
                : new OrderEvents.OrderStatusChanged(o.getCode(), from, next));
        return toView(o);
    }

    /**
     * Dùng bởi job tự hủy đơn chờ thanh toán quá hạn. Chuyển khoản đối soát tay cho hạn dài hơn (bankBefore):
     * khách cần thời gian mở app ngân hàng, shop cần thời gian đối chiếu sao kê.
     */
    @Transactional(readOnly = true)
    public List<String> expiredPendingPayment(Instant before, Instant bankBefore) {
        return orders.findExpiredPendingPayment(before, bankBefore);
    }

    private void history(Long orderId, OrderStatus from, OrderStatus to, String note, String actor) {
        jdbc.sql("""
                INSERT INTO order_status_history(order_id, from_status, to_status, changed_by, note)
                VALUES (:o, :f, :t, :by, :n)
                """).param("o", orderId).param("f", from == null ? null : from.name()).param("t", to.name())
                .param("by", actor).param("n", note).update();
    }

    OrderView toView(Order o) {
        AddressRequest addr = json.readValue(o.getShippingAddress(), AddressRequest.class);
        List<StatusEvent> hist = o.getId() == null ? List.of() : jdbc.sql("""
                SELECT to_status, note, created_at FROM order_status_history WHERE order_id = :o ORDER BY id
                """).param("o", o.getId()).query((rs, i) -> new StatusEvent(OrderStatus.valueOf(rs.getString(1)),
                rs.getString(2), rs.getTimestamp(3).toInstant())).list();
        return mapper.toView(o, addr, hist);
    }

    private String newCode() {
        StringBuilder sb = new StringBuilder("PS").append(CODE_DATE.format(Instant.now()));
        for (int i = 0; i < 6; i++) sb.append(CODE_CHARS[random.nextInt(CODE_CHARS.length)]);
        return sb.toString();
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
