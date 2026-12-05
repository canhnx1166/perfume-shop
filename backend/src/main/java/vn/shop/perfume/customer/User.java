package vn.shop.perfume.customer;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "users")
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String email;
    private String passwordHash;
    private String fullName;
    private String phone;
    @Enumerated(EnumType.STRING)
    private Role role = Role.CUSTOMER;
    private boolean marketingConsent;
    private boolean enabled = true;
    @Column(insertable = false, updatable = false)
    private Instant createdAt;

    protected User() {}

    public User(String email, String passwordHash, String fullName, String phone, Role role, boolean marketingConsent) {
        this.email = email; this.passwordHash = passwordHash; this.fullName = fullName;
        this.phone = phone; this.role = role; this.marketingConsent = marketingConsent;
    }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getFullName() { return fullName; }
    public String getPhone() { return phone; }
    public Role getRole() { return role; }
    public boolean isMarketingConsent() { return marketingConsent; }
    public boolean isEnabled() { return enabled; }
}
