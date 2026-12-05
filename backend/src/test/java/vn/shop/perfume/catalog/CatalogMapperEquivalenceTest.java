package vn.shop.perfume.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.AbstractIntegrationTest;
import vn.shop.perfume.catalog.CatalogDtos.*;

/** MapStruct phải cho ra JSON y hệt cách map viết tay trước đây (bản tham chiếu chép nguyên ở dưới). */
class CatalogMapperEquivalenceTest extends AbstractIntegrationTest {
    @Autowired CatalogMapper mapper;
    @Autowired ProductRepository products;
    @Autowired BrandRepository brands;
    @Autowired CategoryRepository categories;
    @Autowired FragranceNoteRepository notes;
    @Autowired TransactionTemplate tx;
    @Autowired JsonMapper json;

    @Test
    void sameJsonAsHandWrittenMapping() {
        tx.executeWithoutResult(s -> {
            List<Product> all = products.findAll();
            assertThat(all).isNotEmpty();
            for (Product p : all) assertThat(json.writeValueAsString(mapper.toAdminView(p))).isEqualTo(json.writeValueAsString(legacy(p)));
            for (Brand b : brands.findAll()) assertThat(mapper.toDto(b)).isEqualTo(legacy(b));
            for (Category c : categories.findAll())
                assertThat(mapper.toDto(c)).isEqualTo(new CategoryDto(c.getId(), c.getParentId(), c.getName(), c.getSlug()));
            for (FragranceNote n : notes.findAll())
                assertThat(mapper.toDto(n)).isEqualTo(new NoteDto(n.getId(), n.getName(), n.getSlug()));
        });
    }

    // ---- bản map viết tay cũ (trước MapStruct), giữ làm chuẩn so sánh ----
    static BrandDto legacy(Brand b) { return new BrandDto(b.getId(), b.getName(), b.getSlug(), b.getCountry(), b.getLogoUrl()); }

    static AdminProductView legacy(Product p) {
        return new AdminProductView(p.getId(), p.getSlug(), p.getName(), legacy(p.getBrand()), p.getCategoryId(),
                p.getConcentration(), p.getGender(), p.getLaunchYear(), p.getPerfumer(), p.getDescription(),
                p.getStatus(), p.getSeoTitle(), p.getSeoDescription(), p.getVersion(), p.getUpdatedAt(),
                p.getVariants().stream().map(v -> new AdminVariantView(v.getId(), v.getSku(), v.getVolumeMl(), v.getType(),
                        v.getPrice(), v.getCompareAtPrice(), v.getCostPrice(), v.getStockQty(), v.getReservedQty(),
                        v.getLowStockThreshold(), v.isActive(), v.getVersion())).toList(),
                p.getNotes().stream().map(n -> new NoteRef(n.getNoteId(), n.getLayer())).toList(),
                p.getImages().stream().map(i -> new ImageRequest(i.getVariantId(), i.getUrl(), i.getAltText(),
                        i.getWidth(), i.getHeight())).toList());
    }
}
