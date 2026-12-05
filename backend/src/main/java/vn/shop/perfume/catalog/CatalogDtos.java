package vn.shop.perfume.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

/** DTO công khai của module catalog. */
public final class CatalogDtos {
    private CatalogDtos() {}

    // ---------- Public read models ----------
    public record BrandDto(Long id, String name, String slug, String country, String logoUrl) {
        static BrandDto of(Brand b) { return new BrandDto(b.getId(), b.getName(), b.getSlug(), b.getCountry(), b.getLogoUrl()); }
    }

    public record CategoryDto(Long id, Long parentId, String name, String slug) {
        static CategoryDto of(Category c) { return new CategoryDto(c.getId(), c.getParentId(), c.getName(), c.getSlug()); }
    }

    public record NoteDto(Long id, String name, String slug) {
        static NoteDto of(FragranceNote n) { return new NoteDto(n.getId(), n.getName(), n.getSlug()); }
    }

    /** minPrice/maxPrice là giá đang bán (đã tính flash sale); listMinPrice là giá gốc thấp nhất để gạch ngang. */
    public record ProductSummary(Long id, String slug, String name, String brandName, String brandSlug,
                                 Concentration concentration, Gender gender,
                                 Long minPrice, Long maxPrice, Long listMinPrice, boolean onFlashSale, boolean inStock,
                                 String imageUrl, String imageAlt, int soldCount, Double ratingAvg, int ratingCount) {}

    public record Suggestion(String type, String label, String slug, String brandSlug) {}

    public record VariantView(String sku, int volumeMl, VariantType type, long price, Long compareAtPrice,
                              int available, Long flashPrice, Instant flashEndsAt, Integer flashRemaining) {}

    public record NoteView(String name, String slug, NoteLayer layer) {}

    public record ImageView(String url, String altText, Integer width, Integer height) {}

    public record ProductDetail(String slug, String name, BrandDto brand, Concentration concentration, Gender gender,
                                Integer launchYear, String perfumer, String description,
                                String seoTitle, String seoDescription, Instant updatedAt,
                                List<VariantView> variants, List<NoteView> notes, List<ImageView> images,
                                int soldCount, Double ratingAvg, int ratingCount, String categoryName, String categorySlug) {}

    public record SitemapEntry(String type, String path, Instant updatedAt) {}

    // ---------- Admin write models ----------
    public record BrandRequest(@NotBlank @Size(max = 120) String name,
                               @Size(max = 140) String slug,
                               @Size(max = 80) String country,
                               @Size(max = 500) String logoUrl) {}

    public record CategoryRequest(Long parentId, @NotBlank @Size(max = 120) String name, @Size(max = 140) String slug) {}

    public record NoteRequest(@NotBlank @Size(max = 80) String name) {}

    public record NoteRef(@NotNull Long noteId, @NotNull NoteLayer layer) {}

    public record VariantRequest(@NotBlank @Size(max = 60) @Pattern(regexp = "[A-Za-z0-9._-]+") String sku,
                                 @Positive int volumeMl,
                                 @NotNull VariantType type,
                                 @PositiveOrZero long price,
                                 @PositiveOrZero Long compareAtPrice,
                                 @PositiveOrZero Long costPrice,
                                 @PositiveOrZero Integer lowStockThreshold) {}

    public record ImageRequest(Long variantId, @NotBlank @Size(max = 500) String url,
                               @NotBlank @Size(max = 200) String altText, Integer width, Integer height) {}

    public record ProductRequest(@NotNull Long brandId,
                                 Long categoryId,
                                 @NotBlank @Size(max = 200) String name,
                                 @Size(max = 220) String slug,
                                 @NotNull Concentration concentration,
                                 @NotNull Gender gender,
                                 @Min(1700) @Max(2100) Integer launchYear,
                                 @Size(max = 160) String perfumer,
                                 String description,
                                 @Size(max = 70) String seoTitle,
                                 @Size(max = 170) String seoDescription,
                                 List<@Valid NoteRef> notes,
                                 List<@Valid VariantRequest> variants,
                                 List<@Valid ImageRequest> images) {}

    public record StatusRequest(@NotNull ProductStatus status) {}

    public record AdminVariantView(Long id, String sku, int volumeMl, VariantType type, long price, Long compareAtPrice,
                                   long costPrice, int stockQty, int reservedQty, int lowStockThreshold,
                                   boolean active, long version) {
        static AdminVariantView of(ProductVariant v) {
            return new AdminVariantView(v.getId(), v.getSku(), v.getVolumeMl(), v.getType(), v.getPrice(),
                    v.getCompareAtPrice(), v.getCostPrice(), v.getStockQty(), v.getReservedQty(),
                    v.getLowStockThreshold(), v.isActive(), v.getVersion());
        }
    }

    public record AdminProductView(Long id, String slug, String name, BrandDto brand, Long categoryId,
                                   Concentration concentration, Gender gender, Integer launchYear, String perfumer,
                                   String description, ProductStatus status, String seoTitle, String seoDescription,
                                   long version, Instant updatedAt,
                                   List<AdminVariantView> variants, List<NoteRef> notes, List<ImageRequest> images) {
        static AdminProductView of(Product p) {
            return new AdminProductView(p.getId(), p.getSlug(), p.getName(), BrandDto.of(p.getBrand()), p.getCategoryId(),
                    p.getConcentration(), p.getGender(), p.getLaunchYear(), p.getPerfumer(), p.getDescription(),
                    p.getStatus(), p.getSeoTitle(), p.getSeoDescription(), p.getVersion(), p.getUpdatedAt(),
                    p.getVariants().stream().map(AdminVariantView::of).toList(),
                    p.getNotes().stream().map(n -> new NoteRef(n.getNoteId(), n.getLayer())).toList(),
                    p.getImages().stream().map(i -> new ImageRequest(i.getVariantId(), i.getUrl(), i.getAltText(),
                            i.getWidth(), i.getHeight())).toList());
        }
    }
}
