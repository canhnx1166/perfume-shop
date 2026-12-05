package vn.shop.perfume.auth;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import vn.shop.perfume.customer.CustomerService;
import vn.shop.perfume.shared.ApiException;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth")
class AuthController {
    private final CustomerService customers;
    private final TokenService tokens;

    AuthController(CustomerService customers, TokenService tokens) { this.customers = customers; this.tokens = tokens; }

    record RegisterRequest(@NotBlank @Email @Size(max = 160) String email,
                           @NotBlank @Size(min = 8, max = 72) String password,
                           @NotBlank @Size(max = 120) String fullName,
                           @Pattern(regexp = "^(0|\\+84)[0-9]{9}$", message = "Số điện thoại không hợp lệ") String phone,
                           Boolean marketingConsent) {}
    record LoginRequest(@NotBlank String email, @NotBlank String password) {}
    record RefreshRequest(@NotBlank String refreshToken) {}

    @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
    TokenService.TokenPair register(@Valid @RequestBody RegisterRequest r) {
        return tokens.issue(customers.register(r.email(), r.password(), r.fullName(), r.phone(), Boolean.TRUE.equals(r.marketingConsent())));
    }

    @PostMapping("/login")
    TokenService.TokenPair login(@Valid @RequestBody LoginRequest r) {
        return customers.authenticate(r.email(), r.password()).map(tokens::issue)
                .orElseThrow(() -> ApiException.unauthorized("Sai email hoặc mật khẩu"));
    }

    @PostMapping("/refresh")
    TokenService.TokenPair refresh(@Valid @RequestBody RefreshRequest r) { return tokens.refresh(r.refreshToken()); }

    @PostMapping("/logout") @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@Valid @RequestBody RefreshRequest r) { tokens.revoke(r.refreshToken()); }
}
