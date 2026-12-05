package vn.shop.perfume.customer;

import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.catalog.CatalogDtos.ProductSummary;
import vn.shop.perfume.catalog.CatalogQueryService;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.CurrentUser;

/** Hồ sơ, sổ địa chỉ, danh sách yêu thích của khách đã đăng nhập. */
@Service
@Transactional
public class AccountService {
    private final JdbcClient jdbc;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final CatalogQueryService catalog;

    AccountService(JdbcClient jdbc, UserRepository users, PasswordEncoder encoder, CatalogQueryService catalog) {
        this.jdbc = jdbc; this.users = users; this.encoder = encoder; this.catalog = catalog;
    }

    private long uid() { return CurrentUser.id().orElseThrow(() -> ApiException.unauthorized("Cần đăng nhập")); }

    // ---------- Hồ sơ ----------
    public record ProfileRequest(@NotBlank @Size(max = 120) String fullName,
                                 @Pattern(regexp = "^(0|\\+84)[0-9]{9}$", message = "Số điện thoại không hợp lệ") String phone,
                                 Boolean marketingConsent) {}
    public record PasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(min = 8, max = 72) String newPassword) {}

    public void updateProfile(ProfileRequest r) {
        jdbc.sql("UPDATE users SET full_name = :n, phone = :p, marketing_consent = :m WHERE id = :id")
                .param("n", r.fullName().trim()).param("p", r.phone()).param("m", Boolean.TRUE.equals(r.marketingConsent()))
                .param("id", uid()).update();
    }

    /** Đổi mật khẩu và thu hồi mọi refresh token (đăng xuất thiết bị khác). */
    public void changePassword(PasswordRequest r) {
        User u = users.findById(uid()).orElseThrow(() -> ApiException.notFound("Tài khoản"));
        if (!encoder.matches(r.currentPassword(), u.getPasswordHash())) throw ApiException.unprocessable("Mật khẩu hiện tại không đúng");
        jdbc.sql("UPDATE users SET password_hash = :h WHERE id = :id").param("h", encoder.encode(r.newPassword())).param("id", u.getId()).update();
        jdbc.sql("UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = :id AND revoked_at IS NULL").param("id", u.getId()).update();
    }

    // ---------- Địa chỉ ----------
    public record AddressRequest(@NotBlank @Size(max = 120) String recipient,
                                 @NotBlank @Pattern(regexp = "^(0|\\+84)[0-9]{9}$", message = "Số điện thoại không hợp lệ") String phone,
                                 @NotBlank @Size(max = 255) String line1, @Size(max = 120) String ward,
                                 @Size(max = 120) String district, @NotBlank @Size(max = 120) String province,
                                 Boolean isDefault) {}
    public record AddressView(long id, String recipient, String phone, String line1, String ward, String district,
                              String province, boolean isDefault) {}

    @Transactional(readOnly = true)
    public List<AddressView> addresses() {
        return jdbc.sql("SELECT * FROM addresses WHERE user_id = :u ORDER BY is_default DESC, id")
                .param("u", uid()).query((rs, i) -> new AddressView(rs.getLong("id"), rs.getString("recipient"),
                        rs.getString("phone"), rs.getString("line1"), rs.getString("ward"), rs.getString("district"),
                        rs.getString("province"), rs.getBoolean("is_default"))).list();
    }

    public void addAddress(AddressRequest r) {
        long u = uid();
        int count = jdbc.sql("SELECT count(*) FROM addresses WHERE user_id = :u").param("u", u).query(Integer.class).single();
        if (count >= 10) throw ApiException.unprocessable("Tối đa 10 địa chỉ");
        boolean def = count == 0 || Boolean.TRUE.equals(r.isDefault());
        if (def) clearDefault(u);
        jdbc.sql("""
                INSERT INTO addresses(user_id, recipient, phone, line1, ward, district, province, is_default)
                VALUES (:u, :r, :p, :l, :w, :d, :pr, :def)
                """).param("u", u).param("r", r.recipient()).param("p", r.phone()).param("l", r.line1())
                .param("w", r.ward()).param("d", r.district()).param("pr", r.province()).param("def", def).update();
    }

    public void updateAddress(long id, AddressRequest r) {
        long u = uid();
        if (Boolean.TRUE.equals(r.isDefault())) clearDefault(u);
        int n = jdbc.sql("""
                UPDATE addresses SET recipient = :r, phone = :p, line1 = :l, ward = :w, district = :d, province = :pr,
                       is_default = CASE WHEN :def THEN TRUE ELSE is_default END
                WHERE id = :id AND user_id = :u
                """).param("r", r.recipient()).param("p", r.phone()).param("l", r.line1()).param("w", r.ward())
                .param("d", r.district()).param("pr", r.province()).param("def", Boolean.TRUE.equals(r.isDefault()))
                .param("id", id).param("u", u).update();
        if (n != 1) throw ApiException.notFound("Địa chỉ " + id);
    }

    public void deleteAddress(long id) {
        long u = uid();
        jdbc.sql("DELETE FROM addresses WHERE id = :id AND user_id = :u").param("id", id).param("u", u).update();
        // Nếu xóa địa chỉ mặc định thì chọn địa chỉ còn lại đầu tiên
        jdbc.sql("""
                UPDATE addresses SET is_default = TRUE WHERE id = (SELECT id FROM addresses WHERE user_id = :u ORDER BY id LIMIT 1)
                AND NOT EXISTS (SELECT 1 FROM addresses WHERE user_id = :u AND is_default)
                """).param("u", u).update();
    }

    private void clearDefault(long u) {
        jdbc.sql("UPDATE addresses SET is_default = FALSE WHERE user_id = :u").param("u", u).update();
    }

    // ---------- Yêu thích ----------
    @Transactional(readOnly = true)
    public List<ProductSummary> wishlist() {
        List<Long> ids = jdbc.sql("SELECT product_id FROM wishlists WHERE user_id = :u ORDER BY created_at DESC")
                .param("u", uid()).query(Long.class).list();
        return catalog.summariesByIds(ids);
    }

    @Transactional(readOnly = true)
    public List<String> wishlistSlugs() {
        return jdbc.sql("SELECT p.slug FROM wishlists w JOIN products p ON p.id = w.product_id WHERE w.user_id = :u")
                .param("u", uid()).query(String.class).list();
    }

    public void addWish(String slug) {
        long pid = catalog.productIdBySlug(slug).orElseThrow(() -> ApiException.notFound("Sản phẩm " + slug));
        jdbc.sql("INSERT INTO wishlists(user_id, product_id) VALUES (:u, :p) ON CONFLICT DO NOTHING")
                .param("u", uid()).param("p", pid).update();
    }

    public void removeWish(String slug) {
        jdbc.sql("DELETE FROM wishlists WHERE user_id = :u AND product_id = (SELECT id FROM products WHERE slug = :s)")
                .param("u", uid()).param("s", slug).update();
    }
}
