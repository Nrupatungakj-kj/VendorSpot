package com.municipality.vendorpermit.config;

import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("prod")
public class ProdAdminInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(ProdAdminInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminEmail;
    private final String adminPassword;
    private final String adminPhone;
    private final String adminName;

    public ProdAdminInitializer(UserRepository userRepository,
                                PasswordEncoder passwordEncoder,
                                @Value("${ADMIN_EMAIL:}") String adminEmail,
                                @Value("${ADMIN_PASSWORD:}") String adminPassword,
                                @Value("${ADMIN_PHONE:9000000000}") String adminPhone,
                                @Value("${ADMIN_NAME:Municipal Administrator}") String adminName) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.adminPhone = adminPhone;
        this.adminName = adminName;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (userRepository.countByRole(Role.ADMIN) > 0) {
            return;
        }
        if (adminEmail == null || adminEmail.isBlank() || adminPassword == null || adminPassword.isBlank()) {
            log.warn("No ADMIN account exists yet and ADMIN_EMAIL / ADMIN_PASSWORD environment variables are not set.");
            return;
        }
        String email = adminEmail.trim().toLowerCase();
        String phone = adminPhone != null && !adminPhone.isBlank() ? adminPhone.trim() : "9000000000";

        User admin = new User(
                adminName,
                email,
                phone,
                passwordEncoder.encode(adminPassword),
                Role.ADMIN
        );
        userRepository.save(admin);
        log.info("Created initial production ADMIN account for {}", email);
    }
}
