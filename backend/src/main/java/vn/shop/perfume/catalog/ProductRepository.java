package vn.shop.perfume.catalog;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ProductRepository extends JpaRepository<Product, Long> {
    /** q rỗng = không lọc. Không truyền null: PostgreSQL suy kiểu tham số null là bytea và lỗi lower(bytea). */
    @EntityGraph(attributePaths = {"brand"})
    @Query("""
            select p from Product p where (:status is null or p.status = :status)
            and (:q = '' or lower(p.name) like lower(concat('%', :q, '%'))
                 or lower(p.brand.name) like lower(concat('%', :q, '%'))
                 or exists (select 1 from ProductVariant v where v.product = p and lower(v.sku) like lower(concat('%', :q, '%'))))
            """)
    Page<Product> adminSearch(String q, ProductStatus status, Pageable pageable);

    boolean existsByBrandId(Long brandId);

    boolean existsByCategoryId(Long categoryId);

    Optional<Product> findBySlug(String slug);
}
