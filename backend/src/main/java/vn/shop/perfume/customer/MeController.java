package vn.shop.perfume.customer;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import vn.shop.perfume.catalog.CatalogDtos.ProductSummary;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.CurrentUser;

@RestController
@RequestMapping("/api/v1/me")
@SecurityRequirement(name = "bearer")
@Tag(name = "Customer account")
class MeController {
    private final CustomerService svc;
    private final AccountService account;

    MeController(CustomerService svc, AccountService account) { this.svc = svc; this.account = account; }

    @GetMapping
    CustomerService.UserView me() {
        Long id = CurrentUser.id().orElseThrow(() -> ApiException.unauthorized("Cần đăng nhập"));
        return svc.findActiveById(id).orElseThrow(() -> ApiException.notFound("Tài khoản"));
    }

    @PutMapping
    CustomerService.UserView update(@Valid @RequestBody AccountService.ProfileRequest r) {
        account.updateProfile(r);
        return me();
    }

    @PostMapping("/password") @ResponseStatus(HttpStatus.NO_CONTENT)
    void password(@Valid @RequestBody AccountService.PasswordRequest r) { account.changePassword(r); }

    @GetMapping("/addresses")
    List<AccountService.AddressView> addresses() { return account.addresses(); }

    @PostMapping("/addresses") @ResponseStatus(HttpStatus.CREATED)
    List<AccountService.AddressView> addAddress(@Valid @RequestBody AccountService.AddressRequest r) {
        account.addAddress(r);
        return account.addresses();
    }

    @PutMapping("/addresses/{id}")
    List<AccountService.AddressView> updateAddress(@PathVariable long id, @Valid @RequestBody AccountService.AddressRequest r) {
        account.updateAddress(id, r);
        return account.addresses();
    }

    @DeleteMapping("/addresses/{id}")
    List<AccountService.AddressView> deleteAddress(@PathVariable long id) {
        account.deleteAddress(id);
        return account.addresses();
    }

    @GetMapping("/wishlist")
    List<ProductSummary> wishlist() { return account.wishlist(); }

    @GetMapping("/wishlist/slugs")
    List<String> wishlistSlugs() { return account.wishlistSlugs(); }

    @PutMapping("/wishlist/{slug}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void addWish(@PathVariable String slug) { account.addWish(slug); }

    @DeleteMapping("/wishlist/{slug}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeWish(@PathVariable String slug) { account.removeWish(slug); }
}
