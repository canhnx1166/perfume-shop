package vn.shop.perfume.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import vn.shop.perfume.customer.CustomerService;
import vn.shop.perfume.customer.Role;

/** Tạo tài khoản ADMIN đầu tiên từ biến môi trường ADMIN_EMAIL / ADMIN_PASSWORD (nếu có). */
@Component
class AdminBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private final CustomerService customers;
    private final String email;
    private final String password;

    AdminBootstrap(CustomerService customers, @Value("${app.admin.email:}") String email,
                   @Value("${app.admin.password:}") String password) {
        this.customers = customers; this.email = email; this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) return;
        if (password.length() < 12) {
            log.warn("ADMIN_PASSWORD quá ngắn (<12 ký tự), bỏ qua việc tạo admin");
            return;
        }
        customers.ensureUser(email, password, "Quản trị viên", Role.ADMIN);
    }
}
