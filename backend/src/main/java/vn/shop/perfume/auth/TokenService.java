package vn.shop.perfume.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.customer.CustomerService;
import vn.shop.perfume.customer.CustomerService.UserView;
import vn.shop.perfume.shared.ApiException;

/** Access token JWT ngắn hạn + refresh token ngẫu nhiên lưu hash trong DB, xoay vòng mỗi lần dùng. */
@Service
class TokenService {
    private final JwtEncoder encoder;
    private final JwtProperties props;
    private final JdbcClient jdbc;
    private final CustomerService customers;
    private final SecureRandom random = new SecureRandom();

    TokenService(JwtEncoder encoder, JwtProperties props, JdbcClient jdbc, CustomerService customers) {
        this.encoder = encoder; this.props = props; this.jdbc = jdbc; this.customers = customers;
    }

    record TokenPair(String accessToken, String refreshToken, long expiresIn, String tokenType, UserView user) {}

    @Transactional
    TokenPair issue(UserView u) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(props.issuer()).issuedAt(now).expiresAt(now.plus(props.accessTtl()))
                .subject(u.email()).claim("uid", u.id()).claim("roles", List.of(u.role().name()))
                .build();
        String access = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();

        byte[] buf = new byte[32];
        random.nextBytes(buf);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
        jdbc.sql("INSERT INTO refresh_tokens(user_id, token_hash, expires_at) VALUES (:u, :h, :e)")
                .param("u", u.id()).param("h", sha256(refresh)).param("e", Timestamp.from(now.plus(props.refreshTtl())))
                .update();
        return new TokenPair(access, refresh, props.accessTtl().toSeconds(), "Bearer", u);
    }

    /** Thu hồi refresh token cũ (một lần dùng) và cấp cặp mới. */
    @Transactional
    TokenPair refresh(String refreshToken) {
        List<Long> userIds = jdbc.sql("""
                UPDATE refresh_tokens SET revoked_at = now()
                WHERE token_hash = :h AND revoked_at IS NULL AND expires_at > now()
                RETURNING user_id
                """).param("h", sha256(refreshToken)).query(Long.class).list();
        if (userIds.isEmpty()) throw ApiException.unauthorized("Refresh token không hợp lệ hoặc đã hết hạn");
        UserView u = customers.findActiveById(userIds.getFirst())
                .orElseThrow(() -> ApiException.unauthorized("Tài khoản bị khóa"));
        return issue(u);
    }

    @Transactional
    void revoke(String refreshToken) {
        jdbc.sql("UPDATE refresh_tokens SET revoked_at = now() WHERE token_hash = :h AND revoked_at IS NULL")
                .param("h", sha256(refreshToken)).update();
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
