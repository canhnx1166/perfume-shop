package vn.shop.perfume.catalog;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import vn.shop.perfume.shared.CacheNames;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.catalog.CatalogDtos.*;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.PageResponse;

/** Truy vấn đọc cho khách: SQL thuần qua JdbcClient để lọc/tìm kiếm linh hoạt. */
@Service
@Transactional(readOnly = true)
public class CatalogQueryService {
    private final JdbcClient jdbc;

    public CatalogQueryService(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** Giá đang bán của 1 biến thể = giá flash sale (nếu có) hoặc giá thường. */
    private static final String EFFECTIVE_PRICE = "coalesce(af.sale_price, v.price)";
    private static final String VARIANT_JOIN = " FROM product_variants v LEFT JOIN active_flash_items af ON af.variant_id = v.id ";

    private static final String SUMMARY_SELECT = """
            SELECT p.id, p.slug, p.name, b.name AS brand_name, b.slug AS brand_slug, p.concentration, p.gender,
                   (SELECT min(%1$s) %2$s WHERE v.product_id = p.id AND v.active%3$s) AS min_price,
                   (SELECT max(%1$s) %2$s WHERE v.product_id = p.id AND v.active%3$s) AS max_price,
                   (SELECT min(v.price) FROM product_variants v WHERE v.product_id = p.id AND v.active) AS list_min_price,
                   EXISTS (SELECT 1 FROM product_variants v JOIN active_flash_items af ON af.variant_id = v.id
                           WHERE v.product_id = p.id AND v.active) AS on_flash,
                   EXISTS (SELECT 1 FROM product_variants v WHERE v.product_id = p.id AND v.active AND v.stock_qty - v.reserved_qty > 0) AS in_stock,
                   img.url AS image_url, img.alt_text AS image_alt,
                   ps.sold_count, ps.rating_avg, ps.rating_count
            """;
    private static final String SUMMARY_FROM = """
             FROM products p JOIN brands b ON b.id = p.brand_id
             LEFT JOIN categories cat ON cat.id = p.category_id
             JOIN product_stats ps ON ps.product_id = p.id
             LEFT JOIN LATERAL (SELECT url, alt_text FROM product_images i WHERE i.product_id = p.id ORDER BY sort_order LIMIT 1) img ON TRUE
            """;

    public PageResponse<ProductSummary> search(ProductSearchCriteria c) {
        int size = Math.clamp(c.size(), 1, 60);
        int page = Math.max(c.page(), 0);
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE p.status = 'PUBLISHED' ");

        boolean hasQuery = c.q() != null && !c.q().isBlank();
        if (hasQuery) {
            // Full-text (không dấu) HOẶC gần đúng theo trigram trên tên / thương hiệu / danh mục
            where.append("""
                     AND (p.search_vector @@ plainto_tsquery('simple', f_unaccent(lower(:q)))
                          OR f_unaccent(lower(p.name)) %> f_unaccent(lower(:q))
                          OR f_unaccent(lower(p.name)) LIKE '%' || f_unaccent(lower(:q)) || '%'
                          OR f_unaccent(lower(b.name)) LIKE '%' || f_unaccent(lower(:q)) || '%'
                          OR f_unaccent(lower(cat.name)) LIKE '%' || f_unaccent(lower(:q)) || '%')
                    """);
            params.put("q", c.q().trim());
        }
        if (c.brand() != null && !c.brand().isBlank()) { where.append(" AND b.slug = :brand "); params.put("brand", c.brand()); }
        if (c.category() != null && !c.category().isBlank()) { where.append(" AND cat.slug = :cat "); params.put("cat", c.category()); }
        if (c.gender() != null) { where.append(" AND p.gender = :gender "); params.put("gender", c.gender().name()); }
        if (c.concentration() != null) { where.append(" AND p.concentration = :conc "); params.put("conc", c.concentration().name()); }
        if (c.note() != null && !c.note().isBlank()) {
            where.append(" AND EXISTS (SELECT 1 FROM product_notes pn JOIN fragrance_notes fn ON fn.id = pn.note_id WHERE pn.product_id = p.id AND fn.slug = :note) ");
            params.put("note", c.note());
        }
        if (Boolean.TRUE.equals(c.flashSale())) {
            where.append(" AND EXISTS (SELECT 1 FROM product_variants v JOIN active_flash_items af ON af.variant_id = v.id WHERE v.product_id = p.id AND v.active) ");
        }
        if (Boolean.TRUE.equals(c.inStock())) {
            where.append(" AND EXISTS (SELECT 1 FROM product_variants v WHERE v.product_id = p.id AND v.active AND v.stock_qty - v.reserved_qty > 0) ");
        }
        if (c.minRating() != null) { where.append(" AND ps.rating_avg >= :minRating "); params.put("minRating", c.minRating()); }

        // Lọc theo biến thể: loại (chiết/full), khoảng giá (theo giá đang bán)
        List<String> vConds = new ArrayList<>();
        if (c.type() != null) { vConds.add("v.type = :vtype"); params.put("vtype", c.type().name()); }
        if (c.minPrice() != null) { vConds.add(EFFECTIVE_PRICE + " >= :minPrice"); params.put("minPrice", c.minPrice()); }
        if (c.maxPrice() != null) { vConds.add(EFFECTIVE_PRICE + " <= :maxPrice"); params.put("maxPrice", c.maxPrice()); }
        String vFilter = vConds.isEmpty() ? "" : " AND " + String.join(" AND ", vConds);
        where.append(" AND EXISTS (SELECT 1").append(VARIANT_JOIN).append("WHERE v.product_id = p.id AND v.active").append(vFilter).append(") ");

        String order = switch (c.sort() == null ? "" : c.sort()) {
            case "price_asc" -> " ORDER BY min_price ASC NULLS LAST, p.id DESC";
            case "price_desc" -> " ORDER BY min_price DESC NULLS LAST, p.id DESC";
            case "best_selling" -> " ORDER BY ps.sold_count DESC, p.id DESC";
            case "rating" -> " ORDER BY ps.rating_avg DESC NULLS LAST, ps.rating_count DESC, p.id DESC";
            case "name" -> " ORDER BY p.name ASC";
            case "newest" -> " ORDER BY p.created_at DESC, p.id DESC";
            default -> hasQuery
                    ? " ORDER BY ts_rank(p.search_vector, plainto_tsquery('simple', f_unaccent(lower(:q)))) DESC, similarity(f_unaccent(lower(p.name)), f_unaccent(lower(:q))) DESC, p.id DESC"
                    : " ORDER BY p.created_at DESC, p.id DESC";
        };

        long total = jdbc.sql("SELECT count(*)" + SUMMARY_FROM + where).params(params).query(Long.class).single();
        params.put("limit", size);
        params.put("offset", (long) page * size);
        String sql = SUMMARY_SELECT.formatted(EFFECTIVE_PRICE, VARIANT_JOIN, vFilter) + SUMMARY_FROM + where + order
                + " LIMIT :limit OFFSET :offset";
        List<ProductSummary> rows = jdbc.sql(sql).params(params).query(this::mapSummary).list();
        return PageResponse.of(rows, page, size, total);
    }

    /** Dùng cho danh sách yêu thích, sản phẩm liên quan... (chỉ sản phẩm đang bán). Giữ thứ tự ids. */
    public List<ProductSummary> summariesByIds(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        String sql = SUMMARY_SELECT.formatted(EFFECTIVE_PRICE, VARIANT_JOIN, "") + SUMMARY_FROM
                + " WHERE p.status = 'PUBLISHED' AND p.id IN (:ids)";
        Map<Long, ProductSummary> byId = new HashMap<>();
        jdbc.sql(sql).param("ids", ids).query(this::mapSummary).list().forEach(s -> byId.put(s.id(), s));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    /** Sản phẩm cùng thương hiệu hoặc cùng giới tính, ưu tiên bán chạy. */
    public List<ProductSummary> related(String slug, int limit) {
        List<Long> ids = jdbc.sql("""
                SELECT p2.id FROM products p JOIN products p2 ON p2.id <> p.id AND p2.status = 'PUBLISHED'
                JOIN product_stats ps ON ps.product_id = p2.id
                WHERE p.slug = :slug AND (p2.brand_id = p.brand_id OR p2.gender = p.gender OR p2.gender = 'UNISEX')
                ORDER BY (p2.brand_id = p.brand_id) DESC, ps.sold_count DESC, p2.id DESC LIMIT :limit
                """).param("slug", slug).param("limit", Math.clamp(limit, 1, 24)).query(Long.class).list();
        return summariesByIds(ids);
    }

    public List<Suggestion> suggest(String q) {
        if (q == null || q.isBlank()) return List.of();
        String term = q.trim();
        List<Suggestion> out = new ArrayList<>(jdbc.sql("""
                SELECT b.name, b.slug FROM brands b
                WHERE f_unaccent(lower(b.name)) LIKE '%' || f_unaccent(lower(:q)) || '%' ORDER BY b.name LIMIT 3
                """).param("q", term).query((rs, i) -> new Suggestion("brand", rs.getString(1), rs.getString(2), null)).list());
        out.addAll(jdbc.sql("""
                SELECT b.name || ' ' || p.name || ' ' || p.concentration AS label, p.slug, b.slug AS bslug
                FROM products p JOIN brands b ON b.id = p.brand_id
                WHERE p.status = 'PUBLISHED' AND (
                      f_unaccent(lower(p.name)) LIKE '%' || f_unaccent(lower(:q)) || '%'
                   OR f_unaccent(lower(b.name || ' ' || p.name)) LIKE '%' || f_unaccent(lower(:q)) || '%'
                   OR f_unaccent(lower(p.name)) %> f_unaccent(lower(:q)))
                ORDER BY similarity(f_unaccent(lower(b.name || ' ' || p.name)), f_unaccent(lower(:q))) DESC LIMIT 7
                """).param("q", term).query((rs, i) -> new Suggestion("product", rs.getString(1), rs.getString(2), rs.getString(3))).list());
        return out;
    }

    public Optional<Long> productIdBySlug(String slug) {
        return jdbc.sql("SELECT id FROM products WHERE slug = :s AND status = 'PUBLISHED'").param("s", slug)
                .query(Long.class).optional();
    }

    private ProductSummary mapSummary(ResultSet rs, int i) throws SQLException {
        return new ProductSummary(rs.getLong("id"), rs.getString("slug"), rs.getString("name"), rs.getString("brand_name"),
                rs.getString("brand_slug"), Concentration.valueOf(rs.getString("concentration")),
                Gender.valueOf(rs.getString("gender")), rs.getObject("min_price", Long.class),
                rs.getObject("max_price", Long.class), rs.getObject("list_min_price", Long.class),
                rs.getBoolean("on_flash"), rs.getBoolean("in_stock"),
                rs.getString("image_url"), rs.getString("image_alt"), rs.getInt("sold_count"),
                rs.getObject("rating_avg", Double.class), rs.getInt("rating_count"));
    }

    /** Kết quả tra slug: hoặc chi tiết, hoặc slug mới cần redirect 301. */
    public sealed interface SlugLookup extends java.io.Serializable permits Found, Moved {}
    public record Found(ProductDetail detail) implements SlugLookup {}
    public record Moved(String newSlug) implements SlugLookup {}

    /** Cache 30 giây (CacheConfig): tồn kho/flash sale hiển thị có thể trễ tối đa 30s; đặt hàng vẫn kiểm kho thật. */
    @Cacheable(cacheNames = CacheNames.PRODUCT_DETAIL, key = "#slug")
    public SlugLookup findBySlug(String slug) {
        List<Map<String, Object>> rows = jdbc.sql("""
                SELECT p.id, p.slug, p.name, p.concentration, p.gender, p.launch_year, p.perfumer, p.description,
                       p.seo_title, p.seo_description, p.updated_at,
                       b.id AS b_id, b.name AS b_name, b.slug AS b_slug, b.country AS b_country, b.logo_url AS b_logo,
                       cat.name AS cat_name, cat.slug AS cat_slug,
                       ps.sold_count, ps.rating_avg, ps.rating_count
                FROM products p JOIN brands b ON b.id = p.brand_id
                LEFT JOIN categories cat ON cat.id = p.category_id
                JOIN product_stats ps ON ps.product_id = p.id
                WHERE p.slug = :slug AND p.status = 'PUBLISHED'
                """).param("slug", slug).query().listOfRows();
        if (rows.isEmpty()) {
            return resolveRedirect(slug).<SlugLookup>map(Moved::new)
                    .orElseThrow(() -> ApiException.notFound("Không có sản phẩm " + slug));
        }
        Map<String, Object> r = rows.getFirst();
        long id = ((Number) r.get("id")).longValue();

        List<VariantView> variants = jdbc.sql("""
                SELECT v.sku, v.volume_ml, v.type, v.price, v.compare_at_price,
                       greatest(v.stock_qty - v.reserved_qty, 0) AS available,
                       af.sale_price, af.ends_at, af.quota - af.sold_qty AS flash_remaining
                FROM product_variants v LEFT JOIN active_flash_items af ON af.variant_id = v.id
                WHERE v.product_id = :id AND v.active ORDER BY v.type, v.volume_ml
                """).param("id", id).query((rs, n) -> new VariantView(rs.getString("sku"), rs.getInt("volume_ml"),
                VariantType.valueOf(rs.getString("type")), rs.getLong("price"),
                rs.getObject("compare_at_price", Long.class), rs.getInt("available"),
                rs.getObject("sale_price", Long.class), toInstant(rs.getTimestamp("ends_at")),
                rs.getObject("flash_remaining", Integer.class))).list();

        List<NoteView> notes = jdbc.sql("""
                SELECT fn.name, fn.slug, pn.layer FROM product_notes pn JOIN fragrance_notes fn ON fn.id = pn.note_id
                WHERE pn.product_id = :id
                ORDER BY CASE pn.layer WHEN 'TOP' THEN 0 WHEN 'MIDDLE' THEN 1 ELSE 2 END, fn.name
                """).param("id", id).query((rs, n) -> new NoteView(rs.getString(1), rs.getString(2),
                NoteLayer.valueOf(rs.getString(3)))).list();

        List<ImageView> images = jdbc.sql("""
                SELECT url, alt_text, width, height FROM product_images WHERE product_id = :id ORDER BY sort_order
                """).param("id", id).query((rs, n) -> new ImageView(rs.getString(1), rs.getString(2),
                rs.getObject(3, Integer.class), rs.getObject(4, Integer.class))).list();

        BrandDto brand = new BrandDto(((Number) r.get("b_id")).longValue(), (String) r.get("b_name"),
                (String) r.get("b_slug"), (String) r.get("b_country"), (String) r.get("b_logo"));
        Object upd = r.get("updated_at");
        Instant updated = upd instanceof Timestamp ts ? ts.toInstant()
                : upd instanceof java.time.OffsetDateTime odt ? odt.toInstant() : null;
        Object avg = r.get("rating_avg");

        return new Found(new ProductDetail((String) r.get("slug"), (String) r.get("name"), brand,
                Concentration.valueOf((String) r.get("concentration")), Gender.valueOf((String) r.get("gender")),
                (Integer) r.get("launch_year"), (String) r.get("perfumer"), (String) r.get("description"),
                (String) r.get("seo_title"), (String) r.get("seo_description"), updated, variants, notes, images,
                ((Number) r.get("sold_count")).intValue(), avg == null ? null : ((Number) avg).doubleValue(),
                ((Number) r.get("rating_count")).intValue(), (String) r.get("cat_name"), (String) r.get("cat_slug")));
    }

    private static Instant toInstant(Timestamp ts) { return ts == null ? null : ts.toInstant(); }

    /** Theo chuỗi redirect (tối đa 5 bước để tránh vòng lặp). */
    private Optional<String> resolveRedirect(String slug) {
        String current = slug;
        for (int i = 0; i < 5; i++) {
            List<String> next = jdbc.sql("SELECT new_slug FROM slug_redirects WHERE old_slug = :s")
                    .param("s", current).query(String.class).list();
            if (next.isEmpty()) break;
            current = next.getFirst();
        }
        return current.equals(slug) ? Optional.empty() : Optional.of(current);
    }

    public List<SitemapEntry> sitemapData() {
        List<SitemapEntry> out = new ArrayList<>();
        out.addAll(jdbc.sql("""
                SELECT b.slug AS bs, p.slug AS ps, p.updated_at FROM products p JOIN brands b ON b.id = p.brand_id
                WHERE p.status = 'PUBLISHED' ORDER BY p.id
                """).query((rs, n) -> new SitemapEntry("product", "/nuoc-hoa/" + rs.getString("bs") + "/" + rs.getString("ps"),
                rs.getTimestamp("updated_at").toInstant())).list());
        out.addAll(jdbc.sql("SELECT slug, updated_at FROM brands ORDER BY id")
                .query((rs, n) -> new SitemapEntry("brand", "/tim-kiem?brand=" + rs.getString("slug"),
                        rs.getTimestamp("updated_at").toInstant())).list());
        return out;
    }
}
