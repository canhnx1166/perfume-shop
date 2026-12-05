package vn.shop.perfume.catalog;

import jakarta.persistence.*;

/**
 * stock_qty / reserved_qty chỉ được sửa bằng câu UPDATE có điều kiện trong module inventory
 * (chống oversell), nên JPA không ghi 2 cột này.
 */
@Entity
@Table(name = "product_variants")
public class ProductVariant {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id")
    private Product product;
    private String sku;
    private int volumeMl;
    @Enumerated(EnumType.STRING)
    private VariantType type;
    private long price;
    private Long compareAtPrice;
    private long costPrice;
    @Column(insertable = false, updatable = false)
    private int stockQty;
    @Column(insertable = false, updatable = false)
    private int reservedQty;
    private int lowStockThreshold;
    private boolean active = true;
    @Version
    private long version;

    protected ProductVariant() {}

    ProductVariant(Product product, String sku, int volumeMl, VariantType type, long price,
                   Long compareAtPrice, long costPrice, int lowStockThreshold) {
        this.product = product;
        this.sku = sku;
        update(volumeMl, type, price, compareAtPrice, costPrice, lowStockThreshold);
    }

    public void update(int volumeMl, VariantType type, long price, Long compareAtPrice, long costPrice, int lowStockThreshold) {
        this.volumeMl = volumeMl; this.type = type; this.price = price;
        this.compareAtPrice = compareAtPrice; this.costPrice = costPrice; this.lowStockThreshold = lowStockThreshold;
    }

    public void setActive(boolean active) { this.active = active; }

    public Long getId() { return id; }
    public Product getProduct() { return product; }
    public String getSku() { return sku; }
    public int getVolumeMl() { return volumeMl; }
    public VariantType getType() { return type; }
    public long getPrice() { return price; }
    public Long getCompareAtPrice() { return compareAtPrice; }
    public long getCostPrice() { return costPrice; }
    public int getStockQty() { return stockQty; }
    public int getReservedQty() { return reservedQty; }
    public int getLowStockThreshold() { return lowStockThreshold; }
    public boolean isActive() { return active; }
    public long getVersion() { return version; }
}
