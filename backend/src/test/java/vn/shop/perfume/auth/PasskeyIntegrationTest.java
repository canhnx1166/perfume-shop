package vn.shop.perfume.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.data.PublicKeyCredentialCreationOptions;
import com.webauthn4j.data.PublicKeyCredentialRequestOptions;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.test.authenticator.webauthn.NoneAttestationAuthenticator;
import com.webauthn4j.test.authenticator.webauthn.WebAuthnAuthenticatorAdaptor;
import com.webauthn4j.test.client.ClientPlatform;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.shop.perfume.AbstractIntegrationTest;

/** Đăng ký và đăng nhập Passkey qua HTTP thật, với thiết bị giả lập của webauthn4j ký bằng khóa thật. */
class PasskeyIntegrationTest extends AbstractIntegrationTest {
    static final String ORIGIN = "http://localhost:3000";
    static final String PASSWORD = "password123";

    @Value("${local.server.port}") int port;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;
    final HttpClient http = HttpClient.newHttpClient();
    final ObjectConverter webauthn = new ObjectConverter();
    final ClientPlatform device = device(ORIGIN);
    String email;
    String token;

    record Res(int status, JsonNode body) {}

    static ClientPlatform device(String origin) {
        return new ClientPlatform(new Origin(origin), new WebAuthnAuthenticatorAdaptor(new NoneAttestationAuthenticator()));
    }

    Res call(String method, String path, Object body, String bearer) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Res(r.statusCode(), r.body().isBlank() ? null : json.readTree(r.body()));
    }

    String registerUser(String mail) throws Exception {
        Res r = call("POST", "/auth/register", Map.of("email", mail, "password", PASSWORD, "fullName", "Khách Passkey"), null);
        assertThat(r.status()).isEqualTo(201);
        return r.body().get("accessToken").asString();
    }

    @BeforeEach
    void newUser() throws Exception {
        email = "passkey" + System.nanoTime() + "@test.local";
        token = registerUser(email);
    }

    static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    JsonNode addOptions(String bearer) throws Exception {
        Res r = call("POST", "/me/passkeys/options", Map.of("password", PASSWORD), bearer);
        assertThat(r.status()).isEqualTo(200);
        return r.body();
    }

    Map<String, Object> create(ClientPlatform device, JsonNode options) {
        var c = device.create(webauthn.getJsonConverter().readValue(options.toString(), PublicKeyCredentialCreationOptions.class));
        return Map.of("challenge", options.get("challenge").asString(), "label", "Máy test", "credential", Map.of(
                "id", c.getId(), "rawId", b64(c.getRawId()), "type", "public-key", "clientExtensionResults", Map.of(),
                "response", Map.of("attestationObject", b64(c.getResponse().getAttestationObject()),
                        "clientDataJSON", b64(c.getResponse().getClientDataJSON()), "transports", List.of("internal"))));
    }

    Map<String, Object> sign(ClientPlatform device, JsonNode options) {
        // Trình duyệt tự tìm Passkey đã lưu cho rpId; thiết bị giả lập thì phải chỉ rõ id
        ObjectNode o = (ObjectNode) options.deepCopy();
        o.putArray("allowCredentials").addObject().put("type", "public-key").put("id", credentialId());
        var c = device.get(webauthn.getJsonConverter().readValue(o.toString(), PublicKeyCredentialRequestOptions.class));
        return Map.of("challenge", options.get("challenge").asString(), "credential", Map.of(
                "id", c.getId(), "rawId", b64(c.getRawId()), "type", "public-key", "clientExtensionResults", Map.of(),
                "response", Map.of("authenticatorData", b64(c.getResponse().getAuthenticatorData()),
                        "clientDataJSON", b64(c.getResponse().getClientDataJSON()), "signature", b64(c.getResponse().getSignature()))));
    }

    String credentialId() {
        return jdbc.sql("SELECT credential_id FROM user_credentials c JOIN user_entities e ON e.id = c.user_entity_user_id WHERE e.name = :n")
                .param("n", email).query(String.class).single();
    }

    void addPasskey() throws Exception {
        Res r = call("POST", "/me/passkeys", create(device, addOptions(token)), token);
        assertThat(r.status()).as("%s", r.body()).isEqualTo(201);
        assertThat(r.body()).hasSize(1);
        assertThat(r.body().get(0).get("label").asString()).isEqualTo("Máy test");
        assertThat(r.body().get(0).has("lastUsedAt")).isFalse();
    }

    JsonNode loginOptions() throws Exception { return call("POST", "/auth/passkey/options", null, null).body(); }

    Res login(Object body) throws Exception { return call("POST", "/auth/passkey/login", body, null); }

    @Test
    @DisplayName("Thêm Passkey rồi đăng nhập không cần mật khẩu, JWT nhận được dùng được")
    void addThenLogin() throws Exception {
        addPasskey();
        JsonNode options = loginOptions();
        assertThat(options.get("userVerification").asString()).isEqualTo("required");
        assertThat(options.get("rpId").asString()).isEqualTo("localhost");
        Res r = login(sign(device, options));
        assertThat(r.status()).as("%s", r.body()).isEqualTo(200);
        assertThat(r.body().get("refreshToken").asString()).isNotBlank();
        String access = r.body().get("accessToken").asString();
        assertThat(call("GET", "/me", null, access).body().get("email").asString()).isEqualTo(email);
        assertThat(call("GET", "/me/passkeys", null, access).body().get(0).has("lastUsedAt")).isTrue();
    }

    @Test
    @DisplayName("Challenge chỉ dùng một lần, và challenge hết hạn hoặc tự bịa bị từ chối")
    void challengeIsSingleUse() throws Exception {
        addPasskey();
        Map<String, Object> signed = sign(device, loginOptions());
        assertThat(login(signed).status()).isEqualTo(200);
        assertThat(login(signed).status()).isEqualTo(422);

        JsonNode expired = loginOptions();
        jdbc.sql("UPDATE passkey_challenges SET expires_at = now() - interval '1 second' WHERE challenge = :c")
                .param("c", expired.get("challenge").asString()).update();
        assertThat(login(sign(device, expired)).status()).isEqualTo(422);

        ObjectNode forged = (ObjectNode) loginOptions().deepCopy();
        forged.put("challenge", b64(new byte[32]));
        assertThat(login(sign(device, forged)).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("Chữ ký từ trang giả mạo, chữ ký bị sửa, hoặc dữ liệu rác đều bị từ chối")
    void rejectsBadAssertions() throws Exception {
        addPasskey();
        device.setOrigin(new Origin("http://localhost:6666"));
        assertThat(login(sign(device, loginOptions())).status()).isEqualTo(401);
        device.setOrigin(new Origin(ORIGIN));

        // ký challenge A nhưng gửi kèm challenge B
        Map<String, Object> a = sign(device, loginOptions());
        assertThat(login(Map.of("challenge", loginOptions().get("challenge").asString(), "credential", a.get("credential"))).status()).isEqualTo(401);

        assertThat(login(Map.of("challenge", loginOptions().get("challenge").asString(), "credential", Map.of("id", "x"))).status()).isEqualTo(401);
        assertThat(login(sign(device, loginOptions())).status()).as("thiết bị thật vẫn vào được").isEqualTo(200);
    }

    @Test
    @DisplayName("Thiết bị không kiểm vân tay/khuôn mặt/PIN (UV) thì không đăng nhập được")
    void requiresUserVerification() throws Exception {
        addPasskey();
        ObjectNode weak = (ObjectNode) loginOptions().deepCopy();
        weak.put("userVerification", "discouraged");
        assertThat(login(sign(device, weak)).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("Thêm Passkey phải có mật khẩu đúng; challenge của người này không dùng cho người khác hay để đăng nhập")
    void registrationIsBoundToUser() throws Exception {
        assertThat(call("POST", "/me/passkeys/options", Map.of("password", "sai-mat-khau"), token).status()).isEqualTo(422);
        assertThat(call("POST", "/me/passkeys/options", Map.of("password", PASSWORD), null).status()).isEqualTo(401);

        String other = registerUser("other" + System.nanoTime() + "@test.local");
        Map<String, Object> mine = create(device, addOptions(token));
        assertThat(call("POST", "/me/passkeys", mine, other).status()).isEqualTo(422);
        assertThat(login(mine).status()).isEqualTo(422);
        assertThat(call("POST", "/me/passkeys", mine, token).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("Không xóa được Passkey của người khác; xóa rồi hoặc tài khoản bị khóa thì không đăng nhập được")
    void deleteAndDisabled() throws Exception {
        addPasskey();
        String id = credentialId();
        String other = registerUser("other" + System.nanoTime() + "@test.local");
        assertThat(call("DELETE", "/me/passkeys/" + id, null, other).status()).isEqualTo(404);
        assertThat(call("GET", "/me/passkeys", null, other).body()).isEmpty();

        jdbc.sql("UPDATE users SET enabled = FALSE WHERE email = :e").param("e", email).update();
        assertThat(login(sign(device, loginOptions())).status()).isEqualTo(401);
        jdbc.sql("UPDATE users SET enabled = TRUE WHERE email = :e").param("e", email).update();

        Map<String, Object> signed = sign(device, loginOptions());
        assertThat(call("DELETE", "/me/passkeys/" + id, null, token).body()).isEmpty();
        assertThat(login(signed).status()).isEqualTo(401);
    }
}
