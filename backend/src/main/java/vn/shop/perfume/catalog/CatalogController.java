package vn.shop.perfume.catalog;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.shop.perfume.catalog.CatalogDtos.*;
import vn.shop.perfume.shared.PageResponse;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Catalog (public)")
class CatalogController {
    private final CatalogQueryService query;
    private final CatalogAdminService admin;

    CatalogController(CatalogQueryService query, CatalogAdminService admin) { this.query = query; this.admin = admin; }

    @GetMapping("/products")
    @Operation(summary = "Lọc + tìm kiếm sản phẩm (tìm không dấu). sort = relevance|newest|price_asc|price_desc|best_selling|rating|name")
    PageResponse<ProductSummary> search(@RequestParam(required = false) String q,
                                        @RequestParam(required = false) String brand,
                                        @RequestParam(required = false) String category,
                                        @RequestParam(required = false) Gender gender,
                                        @RequestParam(required = false) Concentration concentration,
                                        @RequestParam(required = false) String note,
                                        @RequestParam(required = false) VariantType type,
                                        @RequestParam(required = false) Long minPrice,
                                        @RequestParam(required = false) Long maxPrice,
                                        @RequestParam(required = false) Boolean flashSale,
                                        @RequestParam(required = false) Boolean inStock,
                                        @RequestParam(required = false) Double minRating,
                                        @RequestParam(required = false) String sort,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        return query.search(new ProductSearchCriteria(q, brand, category, gender, concentration, note, type,
                minPrice, maxPrice, flashSale, inStock, minRating, sort, page, size));
    }

    @GetMapping("/products/suggest")
    @Operation(summary = "Gợi ý khi gõ ô tìm kiếm (thương hiệu + sản phẩm)")
    List<Suggestion> suggest(@RequestParam String q) { return query.suggest(q); }

    @GetMapping("/products/{slug}/related")
    List<ProductSummary> related(@PathVariable String slug, @RequestParam(defaultValue = "8") int limit) {
        return query.related(slug, limit);
    }

    @GetMapping("/products/{slug}")
    @Operation(summary = "Chi tiết sản phẩm. Slug cũ trả 301 + Location và body {redirectSlug}")
    ResponseEntity<?> detail(@PathVariable String slug) {
        return switch (query.findBySlug(slug)) {
            case CatalogQueryService.Found f -> ResponseEntity.ok(f.detail());
            case CatalogQueryService.Moved m -> ResponseEntity.status(HttpStatus.MOVED_PERMANENTLY)
                    .location(URI.create("/api/v1/products/" + m.newSlug()))
                    .body(new Redirect(m.newSlug()));
        };
    }

    @GetMapping("/brands")
    List<BrandDto> brands() { return admin.listBrands(); }

    @GetMapping("/categories")
    List<CategoryDto> categories() { return admin.listCategories(); }

    @GetMapping("/notes")
    List<NoteDto> notes() { return admin.listNotes(); }

    @GetMapping("/seo/sitemap-data")
    List<SitemapEntry> sitemap() { return query.sitemapData(); }

    /** Body của 301 khi slug sản phẩm đã đổi. */
    record Redirect(String redirectSlug) {}
}
