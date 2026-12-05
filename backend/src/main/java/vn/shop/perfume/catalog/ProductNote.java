package vn.shop.perfume.catalog;

import jakarta.persistence.*;

@Embeddable
public class ProductNote {
    private Long noteId;
    @Enumerated(EnumType.STRING)
    private NoteLayer layer;

    protected ProductNote() {}

    public ProductNote(Long noteId, NoteLayer layer) { this.noteId = noteId; this.layer = layer; }

    public Long getNoteId() { return noteId; }
    public NoteLayer getLayer() { return layer; }
}
