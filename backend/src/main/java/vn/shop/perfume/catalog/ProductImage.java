package vn.shop.perfume.catalog;

import jakarta.persistence.*;

@Embeddable
public class ProductImage {
    private Long variantId;
    private String url;
    private String altText;
    private int sortOrder;
    private Integer width;
    private Integer height;

    protected ProductImage() {}

    public ProductImage(Long variantId, String url, String altText, int sortOrder, Integer width, Integer height) {
        this.variantId = variantId; this.url = url; this.altText = altText;
        this.sortOrder = sortOrder; this.width = width; this.height = height;
    }

    public Long getVariantId() { return variantId; }
    public String getUrl() { return url; }
    public String getAltText() { return altText; }
    public int getSortOrder() { return sortOrder; }
    public Integer getWidth() { return width; }
    public Integer getHeight() { return height; }
}
