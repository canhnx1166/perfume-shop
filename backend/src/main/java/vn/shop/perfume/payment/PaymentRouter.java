package vn.shop.perfume.payment;

import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import vn.shop.perfume.order.PaymentMethod;
import vn.shop.perfume.order.PaymentMethodPolicy;

/**
 * Phương thức khách chọn -> cổng xử lý:
 * MOMO -> MoMo; ZALOPAY -> ZaloPay; CARD -> VNPay (form thẻ quốc tế), chưa có VNPay thì ZaloPay (bank_code=CC);
 * BANK_TRANSFER -> PayOS (VietQR tự đối soát), chưa có PayOS thì VietQR tĩnh + admin xác nhận tay.
 */
@Component
class PaymentRouter implements PaymentMethodPolicy {
    static final String MANUAL_BANK = "bank";

    private final PaymentProperties props;
    private final ObjectProvider<VnPayGateway> vnpay;
    private final ObjectProvider<MomoGateway> momo;
    private final ObjectProvider<ZaloPayGateway> zalopay;
    private final ObjectProvider<PayOsGateway> payos;

    PaymentRouter(PaymentProperties props, ObjectProvider<VnPayGateway> vnpay, ObjectProvider<MomoGateway> momo,
                  ObjectProvider<ZaloPayGateway> zalopay, ObjectProvider<PayOsGateway> payos) {
        this.props = props; this.vnpay = vnpay; this.momo = momo; this.zalopay = zalopay; this.payos = payos;
    }

    Optional<PaymentGateway> gatewayFor(PaymentMethod m) {
        return Optional.ofNullable(switch (m) {
            case COD -> null;
            case MOMO -> momo.getIfAvailable();
            case ZALOPAY -> zalopay.getIfAvailable();
            case CARD -> vnpay.getIfAvailable() != null ? vnpay.getIfAvailable() : zalopay.getIfAvailable();
            case BANK_TRANSFER -> payos.getIfAvailable();
        });
    }

    /** Chuyển khoản không qua cổng: hiện mã VietQR của tài khoản shop, admin đối chiếu sao kê rồi xác nhận. */
    boolean manualBank(PaymentMethod m) {
        return m == PaymentMethod.BANK_TRANSFER && payos.getIfAvailable() == null && props.bank() != null && props.bank().configured();
    }

    @Override
    public boolean enabled(PaymentMethod m) {
        return m == PaymentMethod.COD || gatewayFor(m).isPresent() || manualBank(m);
    }

    Optional<PaymentGateway> byName(String provider) {
        if (provider == null) return Optional.empty();
        return Optional.ofNullable(switch (provider) {
            case "vnpay" -> vnpay.getIfAvailable();
            case "momo" -> momo.getIfAvailable();
            case "zalopay" -> zalopay.getIfAvailable();
            case "payos" -> payos.getIfAvailable();
            default -> null;
        });
    }

    VnPayGateway vnpay() { return vnpay.getIfAvailable(); }
    MomoGateway momo() { return momo.getIfAvailable(); }
    ZaloPayGateway zalopay() { return zalopay.getIfAvailable(); }
    PayOsGateway payos() { return payos.getIfAvailable(); }
}
