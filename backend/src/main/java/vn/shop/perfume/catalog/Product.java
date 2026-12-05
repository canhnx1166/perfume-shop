package vn.shop.perfume.catalog;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "products")
public class Product {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "brand_id")
    private Brand brand;
    private Long categoryId;
    private String name;
    private String slug;
    @Enumerated(EnumType.STRING)
    private Concentration concentration;
    @Enumerated(EnumType.STRING)
    private Gender gender;
    private Integer launchYear;
    private String perfumer;
    private String description;
    @Enumerated(EnumType.STRING)
    private ProductStatus status = ProductStatus.DRAFT;
    private String seoTitle;
    private String seoDescription;
    @Version
    private long version;
    @Column(insertable = false, updatable = false)
    private Instant createdAt;
    private Instant updatedAt = Instant.now();

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("volumeMl ASC")
    private List<ProductVariant> variants = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "product_notes", joinColumns = @JoinColumn(name = "product_id"))
    private List<ProductNote> notes = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "product_images", joinColumns = @JoinColumn(name = "product_id"))
    @OrderBy("sortOrder ASC")
    private List<ProductImage> images = new ArrayList<>();

    protected Product() {}

    public Product(Brand brand, String slug) { this.brand = brand; this.slug = slug; }

    public void updateInfo(Brand brand, Long categoryId, String name, Concentration concentration, Gender gender,
                           Integer launchYear, String perfumer, String description, String seoTitle, String seoDescription) {
        this.brand = brand; this.categoryId = categoryId; this.name = name; this.concentration = concentration;
        this.gender = gender; this.launchYear = launchYear; this.perfumer = perfumer; this.description = description;
        this.seoTitle = seoTitle; this.seoDescription = seoDescription;
        this.updatedAt = Instant.now();
    }

    public void changeSlug(String slug) { this.slug = slug; this.updatedAt = Instant.now(); }

    public void changeStatus(ProductStatus status) { this.status = status; this.updatedAt = Instant.now(); }

    public ProductVariant addVariant(String sku, int volumeMl, VariantType type, long price, Long compareAtPrice,
                                     long costPrice, int lowStockThreshold) {
        ProductVariant v = new ProductVariant(this, sku, volumeMl, type, price, compareAtPrice, costPrice, lowStockThreshold);
        variants.add(v);
        updatedAt = Instant.now();
        return v;
    }

    public void replaceNotes(List<ProductNote> newNotes) { notes.clear(); notes.addAll(newNotes); updatedAt = Instant.now(); }

    public void replaceImages(List<ProductImage> newImages) { images.clear(); images.addAll(newImages); updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public Brand getBrand() { return brand; }
    public Long getCategoryId() { return categoryId; }
    public String getName() { return name; }
    public String getSlug() { return slug; }
    public Concentration getConcentration() { return concentration; }
    public Gender getGender() { return gender; }
    public Integer getLaunchYear() { return launchYear; }
    public String getPerfumer() { return perfumer; }
    public String getDescription() { return description; }
    public ProductStatus getStatus() { return status; }
    public String getSeoTitle() { return seoTitle; }
    public String getSeoDescription() { return seoDescription; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public List<ProductVariant> getVariants() { return variants; }
    public List<ProductNote> getNotes() { return notes; }
    public List<ProductImage> getImages() { return images; }
}
