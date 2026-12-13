package vn.shop.perfume.inventory;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/inventory")
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
@SecurityRequirement(name = "bearer")
@Tag(name = "Inventory (admin)")
class InventoryAdminController {
    private final InventoryService svc;

    InventoryAdminController(InventoryService svc) { this.svc = svc; }

    record ImportItem(@NotBlank String sku, @Positive int qty, @PositiveOrZero long unitCost) {}
    record ImportRequest(@NotEmpty List<@Valid ImportItem> items, @Size(max = 300) String note) {}
    record ImportResult(String ref) {}
    record AdjustRequest(@NotBlank String sku, int qtyChange, @NotBlank @Size(max = 300) String note) {}

    @PostMapping("/imports") @ResponseStatus(HttpStatus.CREATED)
    ImportResult importStock(@Valid @RequestBody ImportRequest r) {
        String ref = svc.importStock(r.items().stream()
                .map(i -> new InventoryService.ImportLine(i.sku(), i.qty(), i.unitCost())).toList(), r.note());
        return new ImportResult(ref);
    }

    @PostMapping("/adjustments") @ResponseStatus(HttpStatus.NO_CONTENT)
    void adjust(@Valid @RequestBody AdjustRequest r) { svc.adjust(r.sku(), r.qtyChange(), r.note()); }

    @GetMapping("/low-stock")
    List<InventoryService.LowStockRow> lowStock() { return svc.lowStock(); }
}
