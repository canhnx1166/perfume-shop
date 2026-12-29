package vn.shop.perfume.payment;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình thanh toán, đọc từ biến môi trường (KHÔNG ghi khóa thật vào mã nguồn / application.yml).
 * Mỗi cổng tự bật khi đủ khóa, không còn chọn "một provider duy nhất":
 * MoMo -> ví MoMo; ZaloPay -> ví ZaloPay (+ thẻ nếu chưa có VNPay); VNPay -> thẻ;
 * PayOS -> chuyển khoản tự đối soát; bank -> chuyển khoản VietQR, admin xác nhận tay.
 * publicApiUrl: địa chỉ backend mà cổng gọi được từ Internet (IPN/callback); localhost thì cổng không gọi tới,
 * khi đó trang kết quả tự hỏi trạng thái giao dịch ở cổng (query) nên vẫn chạy được lúc phát triển.
 */
@ConfigurationProperties("app.payment")
record PaymentProperties(String returnUrl, String publicApiUrl, Duration connectTimeout, Duration readTimeout,
                         VnPay vnpay, Momo momo, ZaloPay zalopay, PayOs payos, Bank bank) {
    record VnPay(String tmnCode, String hashSecret, String payUrl) {}
    record Momo(String partnerCode, String accessKey, String secretKey, String endpoint) {}
    record ZaloPay(String appId, String key1, String key2, String endpoint) {}
    record PayOs(String clientId, String apiKey, String checksumKey, String endpoint) {}
    /** Tài khoản nhận chuyển khoản: bin = mã BIN ngân hàng theo NAPAS (VD 970436 Vietcombank). */
    record Bank(String bin, String accountNo, String accountName, String bankName) {
        boolean configured() { return notBlank(bin) && notBlank(accountNo) && notBlank(accountName); }
    }

    String ipnUrl(String path) { return publicApiUrl.replaceAll("/+$", "") + path; }

    static boolean notBlank(String s) { return s != null && !s.isBlank(); }
}
