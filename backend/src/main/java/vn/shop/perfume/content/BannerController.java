package vn.shop.perfume.content;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Banners")
class BannerController {
    private final BannerService svc;

    BannerController(BannerService svc) { this.svc = svc; }

    @GetMapping("/banners")
    List<BannerService.Banner> active() { return svc.list(true); }

    @GetMapping("/admin/banners") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    List<BannerService.Banner> all() { return svc.list(false); }

    @PostMapping("/admin/banners") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    void create(@Valid @RequestBody BannerService.BannerRequest r) { svc.create(r); }

    @PutMapping("/admin/banners/{id}") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    void update(@PathVariable long id, @Valid @RequestBody BannerService.BannerRequest r) { svc.update(id, r); }

    @DeleteMapping("/admin/banners/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    void delete(@PathVariable long id) { svc.delete(id); }
}
