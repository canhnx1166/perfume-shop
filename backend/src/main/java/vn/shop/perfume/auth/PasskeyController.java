package vn.shop.perfume.auth;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.CurrentUser;

/** Đăng nhập bằng Passkey (công khai, dưới /auth) và quản lý Passkey của tài khoản đang đăng nhập (dưới /me). */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Passkey")
class PasskeyController {
    private final PasskeyService passkeys;

    PasskeyController(PasskeyService passkeys) { this.passkeys = passkeys; }

    record LoginRequest(@NotBlank @Size(max = 64) String challenge, @NotNull JsonNode credential) {}
    record StartRequest(@NotBlank String password) {}
    record RegisterRequest(@NotBlank @Size(max = 64) String challenge, @NotBlank @Size(max = 60) String label,
                           @NotNull JsonNode credential) {}

    @PostMapping("/auth/passkey/options")
    JsonNode loginOptions() { return passkeys.startLogin(); }

    @PostMapping("/auth/passkey/login")
    TokenService.TokenPair login(@Valid @RequestBody LoginRequest r) { return passkeys.finishLogin(r.challenge(), r.credential()); }

    @GetMapping("/me/passkeys") @SecurityRequirement(name = "bearer")
    List<PasskeyService.PasskeyView> list() { return passkeys.list(uid()); }

    @PostMapping("/me/passkeys/options") @SecurityRequirement(name = "bearer")
    JsonNode registerOptions(@Valid @RequestBody StartRequest r) { return passkeys.startRegistration(uid(), r.password()); }

    @PostMapping("/me/passkeys") @ResponseStatus(HttpStatus.CREATED) @SecurityRequirement(name = "bearer")
    List<PasskeyService.PasskeyView> register(@Valid @RequestBody RegisterRequest r) {
        passkeys.finishRegistration(uid(), r.challenge(), r.label(), r.credential());
        return passkeys.list(uid());
    }

    @DeleteMapping("/me/passkeys/{id}") @SecurityRequirement(name = "bearer")
    List<PasskeyService.PasskeyView> delete(@PathVariable String id) {
        passkeys.delete(uid(), id);
        return passkeys.list(uid());
    }

    private static long uid() { return CurrentUser.id().orElseThrow(() -> ApiException.unauthorized("Cần đăng nhập")); }
}
