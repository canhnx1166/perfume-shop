package vn.shop.perfume.customer;

import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;

@Service
@Transactional
public class CustomerService {
    private final UserRepository users;
    private final PasswordEncoder encoder;

    CustomerService(UserRepository users, PasswordEncoder encoder) { this.users = users; this.encoder = encoder; }

    public record UserView(Long id, String email, String fullName, String phone, Role role, boolean marketingConsent) {
        static UserView of(User u) {
            return new UserView(u.getId(), u.getEmail(), u.getFullName(), u.getPhone(), u.getRole(), u.isMarketingConsent());
        }
    }

    public UserView register(String email, String rawPassword, String fullName, String phone, boolean consent) {
        String normalized = email.trim().toLowerCase();
        if (users.existsByEmailIgnoreCase(normalized)) throw ApiException.conflict("Email đã được đăng ký");
        return UserView.of(users.save(new User(normalized, encoder.encode(rawPassword), fullName.trim(), phone, Role.CUSTOMER, consent)));
    }

    /** Dùng khi khởi động để tạo tài khoản admin đầu tiên. */
    public void ensureUser(String email, String rawPassword, String fullName, Role role) {
        if (!users.existsByEmailIgnoreCase(email)) {
            users.save(new User(email.toLowerCase(), encoder.encode(rawPassword), fullName, null, role, false));
        }
    }

    @Transactional(readOnly = true)
    public Optional<UserView> authenticate(String email, String rawPassword) {
        return users.findByEmailIgnoreCase(email.trim())
                .filter(User::isEnabled)
                .filter(u -> encoder.matches(rawPassword, u.getPasswordHash()))
                .map(UserView::of);
    }

    @Transactional(readOnly = true)
    public Optional<UserView> findActiveById(Long id) {
        return users.findById(id).filter(User::isEnabled).map(UserView::of);
    }

    @Transactional(readOnly = true)
    public Optional<UserView> findActiveByEmail(String email) {
        return users.findByEmailIgnoreCase(email).filter(User::isEnabled).map(UserView::of);
    }
}
