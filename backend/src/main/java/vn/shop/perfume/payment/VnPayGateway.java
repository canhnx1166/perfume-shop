package vn.shop.perfume.payment;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * VNPay 2.1.0: không gọi HTTP, chỉ dựng URL thanh toán có chữ ký HMAC-SHA512.
 * Callback (Return URL + IPN) gửi lại tham số vnp_* kèm vnp_SecureHash để kiểm.
 * vnp_TxnRef = mã đơn + "-" + hậu tố thời gian: VNPay không nhận trùng TxnRef, mà khách có thể thanh toán lại.
 * Thanh toán thẻ: vnp_BankCode=INTCARD mở thẳng form thẻ quốc tế (Visa/Master/JCB).
 */
class VnPayGateway implements PaymentGateway {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private final PaymentProperties.VnPay cfg;

    VnPayGateway(PaymentProperties.VnPay cfg) { this.cfg = cfg; }

    @Override public String name() { return "vnpay"; }

    @Override
    public Checkout createCheckout(CheckoutRequest r) {
        ZonedDateTime now = ZonedDateTime.now(VN);
        String txnRef = r.orderCode() + "-" + now.format(DateTimeFormatter.ofPattern("HHmmss"));
        Map<String, String> p = new TreeMap<>();
        p.put("vnp_Version", "2.1.0");
        p.put("vnp_Command", "pay");
        p.put("vnp_TmnCode", cfg.tmnCode());
        p.put("vnp_Amount", String.valueOf(r.amount() * 100));
        p.put("vnp_CurrCode", "VND");
        p.put("vnp_TxnRef", txnRef);
        if (r.card()) p.put("vnp_BankCode", "INTCARD");
        p.put("vnp_OrderInfo", "Thanh toan don " + r.orderCode());
        p.put("vnp_OrderType", "other");
        p.put("vnp_Locale", "vn");
        p.put("vnp_ReturnUrl", r.returnUrl());
        p.put("vnp_IpAddr", r.clientIp() == null ? "127.0.0.1" : r.clientIp());
        p.put("vnp_CreateDate", TS.format(now));
        p.put("vnp_ExpireDate", TS.format(now.plusMinutes(15)));
        String query = canonical(p);
        return new Checkout(name(), cfg.payUrl() + "?" + query + "&vnp_SecureHash=" + Signatures.hmacSha512(cfg.hashSecret(), query), txnRef);
    }

    /** Kiểm chữ ký tham số VNPay trả về; empty nếu chữ ký sai. */
    Optional<Confirmation> verify(Map<String, String> params) {
        Map<String, String> p = new TreeMap<>(params);
        String hash = p.remove("vnp_SecureHash");
        p.remove("vnp_SecureHashType");
        p.values().removeIf(v -> v == null || v.isEmpty());
        if (!Signatures.equalsHex(Signatures.hmacSha512(cfg.hashSecret(), canonical(p)), hash)) return Optional.empty();
        boolean ok = "00".equals(p.get("vnp_ResponseCode")) && "00".equals(p.getOrDefault("vnp_TransactionStatus", "00"));
        long amount = Long.parseLong(p.getOrDefault("vnp_Amount", "0")) / 100;
        return Optional.of(new Confirmation(PaymentGateway.orderCodeOf(p.get("vnp_TxnRef"), '-'), null, amount, ok, p.get("vnp_TransactionNo")));
    }

    /** Cách ký của VNPay: sắp theo tên, key=URLEncode(value) nối bằng &. */
    static String canonical(Map<String, String> sorted) {
        return sorted.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.US_ASCII) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.US_ASCII))
                .collect(Collectors.joining("&"));
    }
}
