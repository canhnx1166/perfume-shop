package vn.shop.perfume.promotion;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.DbErrors;

/**
 * Mã giảm giá + suất flash sale. Logic kiểm tra và "giành suất" nằm trong stored function của PostgreSQL
 * (check_coupon, claim_coupon, release_coupon, claim_flash_sale_quota, release_flash_sale_quota –
 * xem V3__db_functions.sql), mỗi function là UPDATE có điều kiện/khóa dòng nên an toàn khi nhiều đơn cùng lúc.
 */
@Service
public class PromotionService {
    private final JdbcClient jdbc;

    PromotionService(JdbcClient jdbc) { this.jdbc = jdbc; }

    // ================= Coupon =================
    public record CouponCheck(String code, String description, long discount) {}

    /** Xem trước, không thay đổi dữ liệu. Ném ApiException 422 nếu mã không dùng được (không đánh dấu rollback). */
    @Transactional(readOnly = true, noRollbackFor = ApiException.class)
    public CouponCheck preview(String code, long subtotal, String phone) {
        // check_coupon không RAISE (trả error_message) nên transaction chỉ đọc không bị hỏng
        var r = jdbc.sql("SELECT code, description, discount, error_message FROM check_coupon(:c, :p, :s)")
                .param("c", code).param("p", phone).param("s", subtotal)
                .query((rs, i) -> new Object[] { rs.getString(1), rs.getString(2), rs.getLong(3), rs.getString(4) }).single();
        if (r[3] != null) throw ApiException.unprocessable((String) r[3]);
        return new CouponCheck((String) r[0], (String) r[1], (Long) r[2]);
    }

    /**
     * Trừ lượt dùng mã trong transaction đặt đơn (function claim_coupon). Trả về số tiền giảm.
     * Gọi {@link #recordUsage} sau khi có order id.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CouponCheck redeem(String code, long subtotal, String phone) {
        try {
            return jdbc.sql("SELECT code, description, discount FROM claim_coupon(:c, :p, :s)")
                    .param("c", code).param("p", phone).param("s", subtotal)
                    .query((rs, i) -> new CouponCheck(rs.getString(1), rs.getString(2), rs.getLong(3))).single();
        } catch (DataAccessException e) {
            throw DbErrors.translate(e);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordUsage(String code, long orderId, String phone) {
        jdbc.sql("""
                INSERT INTO coupon_usages(coupon_id, order_id, phone)
                SELECT id, :o, normalize_phone(:p) FROM coupons WHERE code = upper(trim(:c))
                """).param("o", orderId).param("p", phone).param("c", code).update();
    }

    /** Hủy đơn: trả lại lượt dùng mã (function release_coupon). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseCoupon(long orderId) {
        jdbc.sql("SELECT release_coupon(:o)").param("o", orderId).query(Integer.class).single();
    }

    // ================= Flash sale =================
    /** Giành suất flash sale cho qty sản phẩm. false = hết suất/hết giờ -> bán giá thường. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean claimFlash(long flashItemId, int qty) {
        return Boolean.TRUE.equals(jdbc.sql("SELECT claim_flash_sale_quota(:id, :q)")
                .param("id", flashItemId).param("q", qty).query(Boolean.class).single());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseFlash(long flashItemId, int qty) {
        jdbc.sql("SELECT release_flash_sale_quota(:id, :q)").param("id", flashItemId).param("q", qty).query().singleRow();
    }

    static Instant toInstant(Timestamp ts) { return ts == null ? null : ts.toInstant(); }

    /** Cùng quy tắc với function normalize_phone trong DB. */
    public static String normalizePhone(String p) {
        if (p == null) return null;
        String d = p.replaceAll("[^0-9+]", "");
        return d.startsWith("+84") ? "0" + d.substring(3) : d;
    }
}
