package vn.shop.perfume.catalog;

import jakarta.persistence.*;

@Entity
@Table(name = "fragrance_notes")
public class FragranceNote {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String slug;

    protected FragranceNote() {}

    public FragranceNote(String name, String slug) { this.name = name; this.slug = slug; }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getSlug() { return slug; }
}
