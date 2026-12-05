package vn.shop.perfume.catalog;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import vn.shop.perfume.catalog.CatalogDtos.*;
import vn.shop.perfume.shared.PageResponse;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
@SecurityRequirement(name = "bearer")
@Tag(name = "Catalog (admin)")
class CatalogAdminController {
    private final CatalogAdminService svc;

    CatalogAdminController(CatalogAdminService svc) { this.svc = svc; }

    @PostMapping("/brands") @ResponseStatus(HttpStatus.CREATED)
    BrandDto createBrand(@Valid @RequestBody BrandRequest r) { return svc.createBrand(r); }

    @PutMapping("/brands/{id}")
    BrandDto updateBrand(@PathVariable Long id, @Valid @RequestBody BrandRequest r) { return svc.updateBrand(id, r); }

    @DeleteMapping("/brands/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasRole('ADMIN')")
    void deleteBrand(@PathVariable Long id) { svc.deleteBrand(id); }

    @PostMapping("/categories") @ResponseStatus(HttpStatus.CREATED)
    CategoryDto createCategory(@Valid @RequestBody CategoryRequest r) { return svc.createCategory(r); }

    @PutMapping("/categories/{id}")
    CategoryDto updateCategory(@PathVariable Long id, @Valid @RequestBody CategoryRequest r) { return svc.updateCategory(id, r); }

    @DeleteMapping("/categories/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasRole('ADMIN')")
    void deleteCategory(@PathVariable Long id) { svc.deleteCategory(id); }

    @PostMapping("/notes") @ResponseStatus(HttpStatus.CREATED)
    NoteDto createNote(@Valid @RequestBody NoteRequest r) { return svc.createNote(r); }

    @GetMapping("/products")
    PageResponse<AdminProductView> list(@RequestParam(required = false) String q,
                                        @RequestParam(required = false) ProductStatus status,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) { return svc.listProducts(q, status, page, size); }

    @GetMapping("/products/{id}")
    AdminProductView get(@PathVariable Long id) { return svc.getProduct(id); }

    @PostMapping("/products") @ResponseStatus(HttpStatus.CREATED)
    AdminProductView create(@Valid @RequestBody ProductRequest r) { return svc.createProduct(r); }

    @PutMapping("/products/{id}")
    AdminProductView update(@PathVariable Long id, @Valid @RequestBody ProductRequest r) { return svc.updateProduct(id, r); }

    @DeleteMapping("/products/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasRole('ADMIN')")
    void delete(@PathVariable Long id) { svc.deleteProduct(id); }

    @PatchMapping("/products/{id}/status")
    AdminProductView status(@PathVariable Long id, @Valid @RequestBody StatusRequest r) { return svc.changeStatus(id, r.status()); }

    @PostMapping("/products/{id}/variants") @ResponseStatus(HttpStatus.CREATED)
    AdminVariantView addVariant(@PathVariable Long id, @Valid @RequestBody VariantRequest r) { return svc.addVariant(id, r); }

    @PutMapping("/variants/{id}")
    AdminVariantView updateVariant(@PathVariable Long id, @Valid @RequestBody VariantRequest r) { return svc.updateVariant(id, r); }

    @DeleteMapping("/variants/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deactivate(@PathVariable Long id) { svc.deactivateVariant(id); }
}
