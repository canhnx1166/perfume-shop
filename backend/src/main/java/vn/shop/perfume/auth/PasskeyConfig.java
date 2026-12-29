package vn.shop.perfume.auth;

import java.util.Set;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.management.JdbcPublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.JdbcUserCredentialRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;

/**
 * Dùng phần kiểm tra chữ ký WebAuthn của Spring Security nhưng không bật {@code http.webAuthn()}: các filter đó
 * giữ challenge và trạng thái đăng nhập trong session, còn API này stateless, đăng nhập xong phải trả JWT.
 */
@Configuration
@EnableConfigurationProperties(PasskeyProperties.class)
class PasskeyConfig {

    @Bean
    WebAuthnRelyingPartyOperations passkeyOperations(JdbcOperations jdbc, PasskeyProperties props) {
        var ops = new Webauthn4JRelyingPartyOperations(
                new JdbcPublicKeyCredentialUserEntityRepository(jdbc), new JdbcUserCredentialRepository(jdbc),
                PublicKeyCredentialRpEntity.builder().id(props.rpId()).name("Hương Lưu").build(),
                Set.copyOf(props.origins()));
        // REQUIRED: thiết bị phải kiểm vân tay/khuôn mặt/PIN. Mặc định PREFERRED của Spring chấp nhận chỉ chạm vào khóa.
        // residentKey REQUIRED: khóa tự biết thuộc tài khoản nào, nên đăng nhập không cần gõ email.
        ops.setCustomizeCreationOptions(o -> o.authenticatorSelection(AuthenticatorSelectionCriteria.builder()
                .userVerification(UserVerificationRequirement.REQUIRED)
                .residentKey(ResidentKeyRequirement.REQUIRED).build()));
        ops.setCustomizeRequestOptions(o -> o.userVerification(UserVerificationRequirement.REQUIRED));
        return ops;
    }
}
