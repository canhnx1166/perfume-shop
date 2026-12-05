package vn.shop.perfume.shared;

import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/** Đọc người dùng hiện tại từ JWT (sub = email, claim uid = id). */
public final class CurrentUser {
    private CurrentUser() {}

    public static Optional<Jwt> jwt() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) return Optional.of(jwt);
        return Optional.empty();
    }

    public static Optional<String> subject() { return jwt().map(Jwt::getSubject); }

    public static Optional<Long> id() {
        return jwt().map(j -> j.getClaim("uid")).map(v -> ((Number) v).longValue());
    }
}
