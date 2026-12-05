package vn.shop.perfume.content;

import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;

@Service
public class BannerService {
    private final JdbcClient jdbc;

    BannerService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public record Banner(long id, String title, String subtitle, String imageUrl, String linkUrl, String bgColor,
                         int sortOrder, boolean active) {}

    public record BannerRequest(@NotBlank @Size(max = 120) String title, @Size(max = 200) String subtitle,
                                @Size(max = 500) String imageUrl, @Size(max = 300) String linkUrl,
                                @Pattern(regexp = "^#[0-9a-fA-F]{6}$") String bgColor, Integer sortOrder, Boolean active) {}

    @Transactional(readOnly = true)
    public List<Banner> list(boolean onlyActive) {
        return jdbc.sql("SELECT * FROM banners" + (onlyActive ? " WHERE active" : "") + " ORDER BY sort_order, id")
                .query((rs, i) -> new Banner(rs.getLong("id"), rs.getString("title"), rs.getString("subtitle"),
                        rs.getString("image_url"), rs.getString("link_url"), rs.getString("bg_color"),
                        rs.getInt("sort_order"), rs.getBoolean("active"))).list();
    }

    @Transactional
    public void create(BannerRequest r) {
        jdbc.sql("""
                INSERT INTO banners(title, subtitle, image_url, link_url, bg_color, sort_order, active)
                VALUES (:t, :s, :i, :l, :b, :o, :a)
                """).param("t", r.title()).param("s", r.subtitle()).param("i", r.imageUrl()).param("l", r.linkUrl())
                .param("b", r.bgColor()).param("o", r.sortOrder() == null ? 0 : r.sortOrder())
                .param("a", r.active() == null || r.active()).update();
    }

    @Transactional
    public void update(long id, BannerRequest r) {
        int n = jdbc.sql("""
                UPDATE banners SET title = :t, subtitle = :s, image_url = :i, link_url = :l, bg_color = :b,
                       sort_order = :o, active = :a WHERE id = :id
                """).param("t", r.title()).param("s", r.subtitle()).param("i", r.imageUrl()).param("l", r.linkUrl())
                .param("b", r.bgColor()).param("o", r.sortOrder() == null ? 0 : r.sortOrder())
                .param("a", r.active() == null || r.active()).param("id", id).update();
        if (n != 1) throw ApiException.notFound("Banner " + id);
    }

    @Transactional
    public void delete(long id) { jdbc.sql("DELETE FROM banners WHERE id = :id").param("id", id).update(); }
}
