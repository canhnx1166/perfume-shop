package vn.shop.perfume.catalog;

import org.mapstruct.Mapper;
import vn.shop.perfume.catalog.CatalogDtos.AdminProductView;
import vn.shop.perfume.catalog.CatalogDtos.AdminVariantView;
import vn.shop.perfume.catalog.CatalogDtos.BrandDto;
import vn.shop.perfume.catalog.CatalogDtos.CategoryDto;
import vn.shop.perfume.catalog.CatalogDtos.ImageRequest;
import vn.shop.perfume.catalog.CatalogDtos.NoteDto;
import vn.shop.perfume.catalog.CatalogDtos.NoteRef;

/**
 * MapStruct: entity -> DTO của catalog. Mã sinh lúc biên dịch (target/generated-sources), không dùng reflection.
 * unmappedTargetPolicy=ERROR (pom) nên thêm field vào DTO mà quên map sẽ lỗi biên dịch, JSON không âm thầm đổi.
 */
@Mapper
interface CatalogMapper {
    BrandDto toDto(Brand b);
    CategoryDto toDto(Category c);
    NoteDto toDto(FragranceNote n);

    AdminVariantView toAdminView(ProductVariant v);
    AdminProductView toAdminView(Product p);

    NoteRef toRef(ProductNote n);
    ImageRequest toRef(ProductImage i);
}
