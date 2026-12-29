package vn.shop.perfume.order;

import jakarta.persistence.*;

@Entity
@Table(name = "order_items")
public class OrderItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    private Order order;
    private Long variantId;
    private String skuSnapshot;
    private String productNameSnapshot;
    private long unitPrice;
    private long costPriceSnapshot;
    private int qty;
    private Long listPrice;
    private Long flashSaleItemId;
    private Long dealId;

    protected OrderItem() {}

    OrderItem(Order order, Long variantId, String sku, String name, long unitPrice, long listPrice, Long flashSaleItemId,
              Long dealId, long costPrice, int qty) {
        this.order = order; this.variantId = variantId; this.skuSnapshot = sku; this.productNameSnapshot = name;
        this.unitPrice = unitPrice; this.listPrice = listPrice; this.flashSaleItemId = flashSaleItemId; this.dealId = dealId;
        this.costPriceSnapshot = costPrice; this.qty = qty;
    }

    public Long getListPrice() { return listPrice; }
    public Long getFlashSaleItemId() { return flashSaleItemId; }
    public Long getDealId() { return dealId; }

    public Long getVariantId() { return variantId; }
    public String getSkuSnapshot() { return skuSnapshot; }
    public String getProductNameSnapshot() { return productNameSnapshot; }
    public long getUnitPrice() { return unitPrice; }
    public long getCostPriceSnapshot() { return costPriceSnapshot; }
    public int getQty() { return qty; }
    public long lineTotal() { return unitPrice * qty; }
}
