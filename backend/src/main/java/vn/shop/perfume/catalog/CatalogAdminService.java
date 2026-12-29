package vn.shop.perfume.catalog;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import vn.shop.perfume.shared.CacheNames;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.catalog.CatalogDtos.*;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.AuditLogger;
import vn.shop.perfume.shared.PageResponse;
import vn.shop.perfume.shared.Slugs;

@Service
@Transactional
public class CatalogAdminService {
    private final BrandRepository brands;
    private final CategoryRepository categories;
    private final FragranceNoteRepository notes;
    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final JdbcClient jdbc;
    private final AuditLogger audit;
    private final CatalogMapper mapper;

    CatalogAdminService(BrandRepository brands, CategoryRepository categories, FragranceNoteRepository notes,
                        ProductRepository products, ProductVariantRepository variants, JdbcClient jdbc, AuditLogger audit,
                        CatalogMapper mapper) {
        this.brands = brands; this.categories = categories; this.notes = notes;
        this.products = products; this.variants = variants; this.jdbc = jdbc; this.audit = audit;
        this.mapper = mapper;
    }

    // ---------- Brand ----------
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = CacheNames.BRANDS, key = "'all'")
    public List<BrandDto> listBrands() { return brands.findAllByOrderByNameAsc().stream().map(mapper::toDto).toList(); }

    @CacheEvict(cacheNames = {CacheNames.BRANDS, CacheNames.PRODUCT_DETAIL}, allEntries = true)
    public BrandDto createBrand(BrandRequest r) {
        Brand b = brands.save(new Brand(r.name(), slugOr(r.slug(), r.name()), r.country(), r.logoUrl()));
        audit.log("CREATE", "brand", b.getId(), null);
        return mapper.toDto(b);
    }

    @CacheEvict(cacheNames = {CacheNames.BRANDS, CacheNames.PRODUCT_DETAIL}, allEntries = true)
    public BrandDto updateBrand(Long id, BrandRequest r) {
        Brand b = brands.findById(id).orElseThrow(() -> ApiException.notFound("Thương hiệu " + id));
        b.update(r.name(), slugOr(r.slug(), r.name()), r.country(), r.logoUrl());
        audit.log("UPDATE", "brand", id, null);
        return mapper.toDto(b);
    }

    @CacheEvict(cacheNames = {CacheNames.BRANDS, CacheNames.PRODUCT_DETAIL}, allEntries = true)
    public void deleteBrand(Long id) {
        if (products.existsByBrandId(id)) throw ApiException.conflict("Thương hiệu đang có sản phẩm, không thể xóa");
        brands.deleteById(id);
        audit.log("DELETE", "brand", id, null);
    }

    // ---------- Category / Note ----------
    @CacheEvict(cacheNames = {CacheNames.CATEGORIES, CacheNames.PRODUCT_DETAIL}, allEntries = true)
    public CategoryDto updateCategory(Long id, CategoryRequest r) {
        Category c = categories.findById(id).orElseThrow(() -> ApiException.notFound("Danh mục " + id));
        checkParent(id, r.parentId());
        c.update(r.parentId(), r.name(), slugOr(r.slug(), r.name()));
        audit.log("UPDATE", "category", id, null);
        return mapper.toDto(c);
    }

    @CacheEvict(cacheNames = {CacheNames.CATEGORIES, CacheNames.PRODUCT_DETAIL}, allEntries = true)
    public void deleteCategory(Long id) {
        if (!categories.existsById(id)) throw ApiException.notFound("Danh mục " + id);
        if (products.existsByCategoryId(id)) throw ApiException.conflict("Danh mục đang có sản phẩm, không thể xóa");
        if (categories.existsByParentId(id)) throw ApiException.conflict("Danh mục đang có danh mục con, không thể xóa");
        categories.deleteById(id);
        audit.log("DELETE", "category", id, null);
    }

    /** Danh mục cha phải tồn tại và không được là chính nó hoặc một danh mục con của nó (tránh vòng lặp). */
    private void checkParent(Long id, Long parentId) {
        Long cur = parentId;
        for (int guard = 0; cur != null && guard < 100; guard++) {
            if (cur.equals(id)) throw ApiException.unprocessable("Không thể chọn chính danh mục này hoặc danh mục con của nó làm danh mục cha");
            cur = categories.findById(cur).orElseThrow(() -> ApiException.unprocessable("Danh mục cha không tồn tại")).getParentId();
        }
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = CacheNames.CATEGORIES, key = "'all'")
    public List<CategoryDto> listCategories() { return categories.findAllByOrderByNameAsc().stream().map(mapper::toDto).toList(); }

    @CacheEvict(cacheNames = {CacheNames.CATEGORIES, CacheNames.PRODUCT_DETAIL}, allEntries = true)
    public CategoryDto createCategory(CategoryRequest r) {
        checkParent(null, r.parentId());
        Category c = categories.save(new Category(r.parentId(), r.name(), slugOr(r.slug(), r.name())));
        audit.log("CREATE", "category", c.getId(), null);
        return mapper.toDto(c);
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = CacheNames.NOTES, key = "'all'")
    public List<NoteDto> listNotes() { return notes.findAllByOrderByNameAsc().stream().map(mapper::toDto).toList(); }

    @CacheEvict(cacheNames = CacheNames.NOTES, allEntries = true)
    public NoteDto createNote(NoteRequest r) {
        return mapper.toDto(notes.save(new FragranceNote(r.name(), Slugs.toSlug(r.name()))));
    }

    // ---------- Product ----------
    @Transactional(readOnly = true)
    public PageResponse<AdminProductView> listProducts(String q, ProductStatus status, int page, int size) {
        var p = products.adminSearch(q == null ? "" : q.trim(), status, PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100),
                Sort.by(Sort.Direction.DESC, "id")));
        return PageResponse.from(p, mapper::toAdminView);
    }

    @Transactional(readOnly = true)
    public AdminProductView getProduct(Long id) { return mapper.toAdminView(load(id)); }

    @CacheEvict(cacheNames = CacheNames.PRODUCT_DETAIL, allEntries = true)
    public AdminProductView createProduct(ProductRequest r) {
        Brand brand = brands.findById(r.brandId()).orElseThrow(() -> ApiException.notFound("Thương hiệu " + r.brandId()));
        String slug = uniqueProductSlug(r.slug(), brand.getName() + " " + r.name() + " " + r.concentration());
        Product p = new Product(brand, slug);
        applyInfo(p, brand, r);
        if (r.variants() != null) {
            checkDuplicateSkus(r.variants());
            r.variants().forEach(v -> p.addVariant(v.sku().trim().toUpperCase(), v.volumeMl(), v.type(), v.price(),
                    v.compareAtPrice(), v.costPrice() == null ? 0 : v.costPrice(), v.lowStockThreshold() == null ? 3 : v.lowStockThreshold()));
        }
        Product saved = products.saveAndFlush(p);
        audit.log("CREATE", "product", saved.getId(), null);
        return mapper.toAdminView(saved);
    }

    /** Cập nhật thông tin (không gồm biến thể). Đổi slug sẽ ghi slug_redirects để phục vụ 301. */
    @CacheEvict(cacheNames = CacheNames.PRODUCT_DETAIL, allEntries = true)
    public AdminProductView updateProduct(Long id, ProductRequest r) {
        Product p = load(id);
        Brand brand = brands.findById(r.brandId()).orElseThrow(() -> ApiException.notFound("Thương hiệu " + r.brandId()));
        applyInfo(p, brand, r);
        if (r.slug() != null && !r.slug().isBlank()) {
            String newSlug = Slugs.toSlug(r.slug());
            if (!newSlug.equals(p.getSlug())) {
                if (products.findBySlug(newSlug).isPresent())
                    throw ApiException.conflict("Slug \"" + newSlug + "\" đã được dùng cho sản phẩm khác");
                String old = p.getSlug();
                p.changeSlug(newSlug);
                // slug mới có thể từng là slug cũ -> xóa redirect cũ để không vòng lặp
                jdbc.sql("DELETE FROM slug_redirects WHERE old_slug = :s").param("s", newSlug).update();
                jdbc.sql("UPDATE slug_redirects SET new_slug = :n WHERE new_slug = :o").param("n", newSlug).param("o", old).update();
                jdbc.sql("INSERT INTO slug_redirects(old_slug, new_slug) VALUES (:o, :n) ON CONFLICT (old_slug) DO UPDATE SET new_slug = EXCLUDED.new_slug")
                        .param("o", old).param("n", newSlug).update();
            }
        }
        products.flush();
        audit.log("UPDATE", "product", id, null);
        return mapper.toAdminView(p);
    }

    @CacheEvict(cacheNames = CacheNames.PRODUCT_DETAIL, allEntries = true)
    public AdminProductView changeStatus(Long id, ProductStatus status) {
        Product p = load(id);
        if (status == ProductStatus.PUBLISHED && p.getVariants().stream().noneMatch(ProductVariant::isActive)) {
            throw ApiException.unprocessable("Cần ít nhất một biến thể đang bán trước khi xuất bản");
        }
        p.changeStatus(status);
        audit.log("STATUS_" + status, "product", id, null);
        return mapper.toAdminView(p);
    }

    /** Xóa hẳn sản phẩm. Chỉ cho phép khi chưa phát sinh đơn hàng, nhập kho hay flash sale; nếu đã có thì chỉ được Ẩn. */
    @CacheEvict(cacheNames = CacheNames.PRODUCT_DETAIL, allEntries = true)
    public void deleteProduct(Long id) {
        Product p = load(id);
        boolean used = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM product_variants v WHERE v.product_id = :id AND (
                    EXISTS (SELECT 1 FROM order_items oi WHERE oi.variant_id = v.id)
                 OR EXISTS (SELECT 1 FROM inventory_movements m WHERE m.variant_id = v.id)
                 OR EXISTS (SELECT 1 FROM flash_sale_items f WHERE f.variant_id = v.id)))""")
                .param("id", id).query(Boolean.class).single();
        if (used) throw ApiException.conflict("Sản phẩm đã có đơn hàng, nhập kho hoặc flash sale nên không thể xóa. Hãy dùng \"Ẩn\" thay thế.");
        jdbc.sql("DELETE FROM cart_items WHERE variant_id IN (SELECT id FROM product_variants WHERE product_id = :id)")
                .param("id", id).update();
        products.delete(p);
        products.flush();
        audit.log("DELETE", "product", id, null);
    }

    // ---------- Variant ----------
    @CacheEvict(cacheNames = CacheNames.PRODUCT_DETAIL, allEntries = true)
    public AdminVariantView addVariant(Long productId, VariantRequest v) {
        Product p = load(productId);
        ProductVariant created = p.addVariant(v.sku().trim().toUpperCase(), v.volumeMl(), v.type(), v.price(),
                v.compareAtPrice(), v.costPrice() == null ? 0 : v.costPrice(), v.lowStockThreshold() == null ? 3 : v.lowStockThreshold());
        // persist chính biến thể mới: products.saveAndFlush(p) = merge, tạo bản sao nên `created` không có id (API trả thiếu id)
        variants.saveAndFlush(created);
        audit.log("CREATE", "variant", created.getId(), null);
        return mapper.toAdminView(created);
    }

    @CacheEvict(cacheNames = CacheNames.PRODUCT_DETAIL, allEntries = true)
    public AdminVariantView updateVariant(Long variantId, VariantRequest v) {
        ProductVariant pv = variants.findById(variantId).orElseThrow(() -> ApiException.notFound("Biến thể " + variantId));
        pv.update(v.volumeMl(), v.type(), v.price(), v.compareAtPrice(), v.costPrice() == null ? pv.getCostPrice() : v.costPrice(),
                v.lowStockThreshold() == null ? pv.getLowStockThreshold() : v.lowStockThreshold());
        variants.flush();
        audit.log("UPDATE", "variant", variantId, null);
        return mapper.toAdminView(pv);
    }

    /** Không xóa cứng vì order_items tham chiếu tới; chỉ ngừng bán. */
    @CacheEvict(cacheNames = CacheNames.PRODUCT_DETAIL, allEntries = true)
    public void deactivateVariant(Long variantId) {
        ProductVariant pv = variants.findById(variantId).orElseThrow(() -> ApiException.notFound("Biến thể " + variantId));
        pv.setActive(false);
        audit.log("DEACTIVATE", "variant", variantId, null);
    }

    // ---------- helpers ----------
    private void applyInfo(Product p, Brand brand, ProductRequest r) {
        p.updateInfo(brand, r.categoryId(), r.name().trim(), r.concentration(), r.gender(), r.launchYear(),
                r.perfumer(), r.description(), r.seoTitle(), r.seoDescription());
        if (r.notes() != null) {
            Set<Long> ids = new HashSet<>();
            r.notes().forEach(n -> ids.add(n.noteId()));
            if (notes.findAllById(ids).size() != ids.size()) throw ApiException.badRequest("Có nốt hương không tồn tại");
            p.replaceNotes(r.notes().stream().distinct().map(n -> new ProductNote(n.noteId(), n.layer())).toList());
        }
        if (r.images() != null) {
            int[] i = {0};
            p.replaceImages(r.images().stream().map(im -> new ProductImage(im.variantId(), im.url(), im.altText(),
                    i[0]++, im.width(), im.height())).toList());
        }
    }

    private void checkDuplicateSkus(List<VariantRequest> vs) {
        Set<String> seen = new HashSet<>();
        for (VariantRequest v : vs) {
            if (!seen.add(v.sku().trim().toUpperCase())) throw ApiException.badRequest("SKU bị lặp: " + v.sku());
        }
    }

    private Product load(Long id) { return products.findById(id).orElseThrow(() -> ApiException.notFound("Sản phẩm " + id)); }

    /** Slug người dùng nhập mà trùng -> báo lỗi rõ; slug tự sinh mà trùng -> thêm hậu tố -2, -3, ... */
    private String uniqueProductSlug(String requested, String fallback) {
        String base = slugOr(requested, fallback);
        if (products.findBySlug(base).isEmpty()) return base;
        if (requested != null && !requested.isBlank())
            throw ApiException.conflict("Slug \"" + base + "\" đã được dùng cho sản phẩm khác");
        for (int i = 2; ; i++) {
            String candidate = base + "-" + i;
            if (products.findBySlug(candidate).isEmpty()) return candidate;
        }
    }

    private static String slugOr(String slug, String fallback) {
        String s = Slugs.toSlug(slug == null || slug.isBlank() ? fallback : slug);
        if (s.isEmpty()) throw ApiException.badRequest("Không tạo được slug");
        return s;
    }
}
