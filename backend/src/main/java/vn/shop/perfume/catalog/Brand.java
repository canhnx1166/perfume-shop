package vn.shop.perfume.catalog;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "brands")
public class Brand {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String slug;
    private String country;
    private String logoUrl;
    @Column(insertable = false, updatable = false)
    private Instant createdAt;
    private Instant updatedAt = Instant.now();

    protected Brand() {}

    public Brand(String name, String slug, String country, String logoUrl) {
        update(name, slug, country, logoUrl);
    }

    public void update(String name, String slug, String country, String logoUrl) {
        this.name = name; this.slug = slug; this.country = country; this.logoUrl = logoUrl;
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getSlug() { return slug; }
    public String getCountry() { return country; }
    public String getLogoUrl() { return logoUrl; }
}
