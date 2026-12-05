package vn.shop.perfume.catalog;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface FragranceNoteRepository extends JpaRepository<FragranceNote, Long> {
    List<FragranceNote> findAllByOrderByNameAsc();
}
