package vn.shop.perfume.catalog;

import jakarta.persistence.*;

@Entity
@Table(name = "categories")
public class Category {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long parentId;
    private String name;
    private String slug;

    protected Category() {}

    public Category(Long parentId, String name, String slug) {
        this.parentId = parentId; this.name = name; this.slug = slug;
    }

    void update(Long parentId, String name, String slug) { this.parentId = parentId; this.name = name; this.slug = slug; }

    public Long getId() { return id; }
    public Long getParentId() { return parentId; }
    public String getName() { return name; }
    public String getSlug() { return slug; }
}
