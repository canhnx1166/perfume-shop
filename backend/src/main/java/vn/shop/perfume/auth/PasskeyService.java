package vn.shop.perfume.auth;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.webauthn.api.*;
import org.springframework.security.web.webauthn.jackson.WebauthnJacksonModule;
import org.springframework.security.web.webauthn.management.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.customer.CustomerService;
import vn.shop.perfume.customer.CustomerService.UserView;
import vn.shop.perfume.shared.ApiException;

/**
 * Passkey gồm hai bước: server phát challenge ngẫu nhiên, thiết bị ký challenge đó sau khi quét vân tay/khuôn mặt.
 * Các method hoàn tất cố ý không có @Transactional: challenge đã dùng phải mất hẳn dù bước kiểm chữ ký sau đó thất bại.
 */
@Service
class PasskeyService {
    private static final Logger log = LoggerFactory.getLogger(PasskeyService.class);
    private static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);
    static final int MAX_PER_USER = 10;

    /** JSON của WebAuthn có định dạng riêng (base64url...), tách khỏi JsonMapper chung của ứng dụng. */
    private static final JsonMapper WEBAUTHN_JSON = JsonMapper.builder().addModule(new WebauthnJacksonModule()).build();

    private final WebAuthnRelyingPartyOperations passkeys;
    private final CustomerService customers;
    private final TokenService tokens;
    private final JdbcClient jdbc;

    PasskeyService(WebAuthnRelyingPartyOperations passkeys, CustomerService customers, TokenService tokens, JdbcClient jdbc) {
        this.passkeys = passkeys; this.customers = customers; this.tokens = tokens; this.jdbc = jdbc;
    }

    record PasskeyView(String id, String label, Instant createdAt, Instant lastUsedAt) {}

    // ---------- Thêm Passkey (đã đăng nhập) ----------

    /** Hỏi lại mật khẩu: nếu không, ai lấy được access token có thể gắn Passkey của họ và giữ quyền vào kể cả khi chủ đổi mật khẩu. */
    JsonNode startRegistration(long userId, String password) {
        UserView u = activeUser(userId);
        if (customers.authenticate(u.email(), password).isEmpty()) throw ApiException.unprocessable("Mật khẩu không đúng");
        if (list(userId).size() >= MAX_PER_USER) throw ApiException.unprocessable("Tối đa " + MAX_PER_USER + " Passkey, hãy xóa bớt cái cũ");
        PublicKeyCredentialCreationOptions options = creationOptions(u);
        saveChallenge(options.getChallenge(), userId);
        return WEBAUTHN_JSON.valueToTree(options);
    }

    void finishRegistration(long userId, String challenge, String label, JsonNode credential) {
        UserView u = activeUser(userId);
        consumeChallenge(challenge, userId);
        PublicKeyCredentialCreationOptions fresh = creationOptions(u);
        PublicKeyCredentialCreationOptions issued = PublicKeyCredentialCreationOptions.builder()
                .rp(fresh.getRp()).user(fresh.getUser()).pubKeyCredParams(fresh.getPubKeyCredParams())
                .authenticatorSelection(fresh.getAuthenticatorSelection())
                .challenge(Bytes.fromBase64(challenge)).build();
        verify(() -> passkeys.registerCredential(new ImmutableRelyingPartyRegistrationRequest(issued, new RelyingPartyPublicKey(
                WEBAUTHN_JSON.convertValue(credential, new TypeReference<PublicKeyCredential<AuthenticatorAttestationResponse>>() {}),
                label.strip()))), ApiException.unprocessable("Không xác minh được Passkey, hãy thử lại"));
    }

    private PublicKeyCredentialCreationOptions creationOptions(UserView u) {
        return passkeys.createPublicKeyCredentialCreationOptions(new ImmutablePublicKeyCredentialCreationOptionsRequest(
                UsernamePasswordAuthenticationToken.authenticated(u.email(), null, List.of())));
    }

    // ---------- Đăng nhập ----------

    /** Không hỏi email nên không lộ email nào đã đăng ký. */
    JsonNode startLogin() {
        PublicKeyCredentialRequestOptions options = passkeys.createCredentialRequestOptions(
                new ImmutablePublicKeyCredentialRequestOptionsRequest(null));
        saveChallenge(options.getChallenge(), null);
        return WEBAUTHN_JSON.valueToTree(options);
    }

    TokenService.TokenPair finishLogin(String challenge, JsonNode credential) {
        consumeChallenge(challenge, null);
        PublicKeyCredentialRequestOptions fresh = passkeys.createCredentialRequestOptions(
                new ImmutablePublicKeyCredentialRequestOptionsRequest(null));
        PublicKeyCredentialRequestOptions issued = PublicKeyCredentialRequestOptions.builder()
                .rpId(fresh.getRpId()).userVerification(fresh.getUserVerification()).allowCredentials(List.of())
                .challenge(Bytes.fromBase64(challenge)).build();
        PublicKeyCredentialUserEntity owner = verify(() -> passkeys.authenticate(new RelyingPartyAuthenticationRequest(issued,
                WEBAUTHN_JSON.convertValue(credential, new TypeReference<PublicKeyCredential<AuthenticatorAssertionResponse>>() {}))),
                ApiException.unauthorized("Passkey này không dùng được, có thể đã bị xóa khỏi tài khoản. Hãy đăng nhập bằng mật khẩu"));
        return customers.findActiveByEmail(owner.getName()).map(tokens::issue)
                .orElseThrow(() -> ApiException.unauthorized("Tài khoản bị khóa"));
    }

    // ---------- Quản lý ----------

    List<PasskeyView> list(long userId) {
        return jdbc.sql("""
                SELECT c.credential_id, c.label, c.created, NULLIF(c.last_used, c.created) AS last_used
                FROM user_credentials c JOIN user_entities e ON e.id = c.user_entity_user_id JOIN users u ON u.email = e.name
                WHERE u.id = :u ORDER BY c.created
                """).param("u", userId).query((rs, i) -> {
                    Timestamp used = rs.getTimestamp("last_used");
                    return new PasskeyView(rs.getString("credential_id"), rs.getString("label"),
                            rs.getTimestamp("created").toInstant(), used == null ? null : used.toInstant());
                }).list();
    }

    void delete(long userId, String credentialId) {
        int n = jdbc.sql("""
                DELETE FROM user_credentials WHERE credential_id = :c AND user_entity_user_id =
                       (SELECT e.id FROM user_entities e JOIN users u ON u.email = e.name WHERE u.id = :u)
                """).param("c", credentialId).param("u", userId).update();
        if (n != 1) throw ApiException.notFound("Passkey");
    }

    // ---------- Dùng chung ----------

    private UserView activeUser(long userId) {
        return customers.findActiveById(userId).orElseThrow(() -> ApiException.unauthorized("Tài khoản bị khóa"));
    }

    private void saveChallenge(Bytes challenge, Long userId) {
        jdbc.sql("DELETE FROM passkey_challenges WHERE expires_at < now()").update();
        jdbc.sql("INSERT INTO passkey_challenges(challenge, user_id, expires_at) VALUES (:c, :u, :e)")
                .param("c", challenge.toBase64UrlString()).param("u", userId)
                .param("e", Timestamp.from(Instant.now().plus(CHALLENGE_TTL))).update();
    }

    /** DELETE là thao tác nguyên tử: hai request cùng gửi một challenge thì chỉ một cái đi tiếp. */
    private void consumeChallenge(String challenge, Long userId) {
        int n = jdbc.sql("""
                DELETE FROM passkey_challenges
                WHERE challenge = :c AND expires_at > now() AND user_id IS NOT DISTINCT FROM CAST(:u AS BIGINT)
                """).param("c", challenge).param("u", userId).update();
        if (n != 1) throw ApiException.unprocessable("Yêu cầu Passkey đã hết hạn, hãy thử lại");
    }

    /** Thư viện ném nhiều loại RuntimeException khi dữ liệu/chữ ký sai. Lỗi DB thì để nguyên, đó không phải lỗi của khách. */
    private static <T> T verify(Supplier<T> check, ApiException failure) {
        try {
            return check.get();
        } catch (DataAccessException | TransactionException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("Từ chối Passkey: {}", e.toString());
            throw failure;
        }
    }
}
