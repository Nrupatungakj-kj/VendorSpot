package com.municipality.vendorpermit.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Secure, idempotent, concurrency-safe one-time administrator bootstrap for
 * {@code mysql} cloud deployments.
 *
 * <p>Disabled by default ({@code app.admin-bootstrap.enabled=false}).
 * Never hardcodes credentials, never promotes existing non-admin accounts,
 * never resets an existing administrator, and never logs passwords or hashes.</p>
 */
@Component
@Profile("mysql")
public class MysqlAdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MysqlAdminBootstrapRunner.class);
    private static final String LOCK_NAME = "vendorspot_admin_bootstrap";
    private static final Object LOCAL_LOCK = new Object();
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^\\d{10,15}$");
    private static final int MIN_PASSWORD_LENGTH = 12;

    public enum BootstrapOutcome {
        DISABLED,
        SKIPPED_ADMIN_EXISTS,
        CREATED
    }

    private final DataSource dataSource;
    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;
    private final String email;
    private final String password;
    private final String name;
    private final String phone;

    public MysqlAdminBootstrapRunner(
            DataSource dataSource,
            PasswordEncoder passwordEncoder,
            @Value("${app.admin-bootstrap.enabled:false}") boolean enabled,
            @Value("${app.admin-bootstrap.email:}") String email,
            @Value("${app.admin-bootstrap.password:}") String password,
            @Value("${app.admin-bootstrap.name:Municipal Administrator}") String name,
            @Value("${app.admin-bootstrap.phone:}") String phone) {
        this.dataSource = dataSource;
        this.passwordEncoder = passwordEncoder;
        this.enabled = enabled;
        this.email = email;
        this.password = password;
        this.name = name;
        this.phone = phone;
    }

    @Override
    public void run(ApplicationArguments args) {
        provisionIfConfigured();
    }

    public BootstrapOutcome provisionIfConfigured() {
        if (!enabled) {
            return BootstrapOutcome.DISABLED;
        }

        String normalizedEmail = validateEmail(email);
        String rawPassword = validatePassword(password, normalizedEmail);
        String trimmedName = validateName(name);
        String trimmedPhone = validatePhone(phone);

        synchronized (LOCAL_LOCK) {
            try (Connection c = dataSource.getConnection()) {
                boolean useMysqlLock = isMySqlConnection(c);
                if (useMysqlLock && !acquireAdvisoryLock(c)) {
                    throw new IllegalStateException("Unable to acquire admin bootstrap advisory lock; retry startup.");
                }
                try {
                    boolean prevAutoCommit = c.getAutoCommit();
                    c.setAutoCommit(false);
                    try {
                        if (adminAlreadyExists(c)) {
                            c.rollback();
                            log.info("Admin bootstrap skipped: an ADMIN account already exists. "
                                    + "Set APP_ADMIN_BOOTSTRAP_ENABLED=false to disable bootstrap.");
                            return BootstrapOutcome.SKIPPED_ADMIN_EXISTS;
                        }

                        if (emailAlreadyExists(c, normalizedEmail)) {
                            c.rollback();
                            throw new IllegalStateException(
                                    "Admin bootstrap refused: an existing non-admin account already uses the configured email.");
                        }

                        if (trimmedPhone != null && phoneAlreadyExists(c, trimmedPhone)) {
                            c.rollback();
                            throw new IllegalStateException(
                                    "Admin bootstrap refused: an existing account already uses the configured phone number.");
                        }

                        String bcryptHash = passwordEncoder.encode(rawPassword);
                        int userId = insertAdminUser(c, trimmedName, normalizedEmail, trimmedPhone, bcryptHash);
                        insertAdminRoleAssignment(c, userId);

                        c.commit();
                        log.info("Initial ADMIN account provisioned successfully (user_id={}). "
                                + "Set APP_ADMIN_BOOTSTRAP_ENABLED=false to disable bootstrap.", userId);
                        return BootstrapOutcome.CREATED;
                    } catch (SQLException | RuntimeException ex) {
                        try {
                            c.rollback();
                        } catch (SQLException suppressed) {
                            ex.addSuppressed(suppressed);
                        }
                        throw ex;
                    } finally {
                        c.setAutoCommit(prevAutoCommit);
                    }
                } finally {
                    if (useMysqlLock) {
                        releaseAdvisoryLock(c);
                    }
                }
            } catch (SQLException ex) {
                throw new IllegalStateException("Admin bootstrap failed due to a database error.", ex);
            }
        }
    }

    static String validateEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            throw new IllegalStateException(
                    "Admin bootstrap configuration error: APP_ADMIN_BOOTSTRAP_EMAIL is required.");
        }
        String normalized = rawEmail.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > 120 || !EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new IllegalStateException(
                    "Admin bootstrap configuration error: APP_ADMIN_BOOTSTRAP_EMAIL is not a valid email address.");
        }
        return normalized;
    }

    static String validatePassword(String rawPassword, String normalizedEmail) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalStateException(
                    "Admin bootstrap configuration error: APP_ADMIN_BOOTSTRAP_PASSWORD is required.");
        }
        if (rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                    "Admin bootstrap configuration error: password must be at least " + MIN_PASSWORD_LENGTH + " characters.");
        }
        if ("CHANGE_ME_BCRYPT".equals(rawPassword)) {
            throw new IllegalStateException(
                    "Admin bootstrap configuration error: placeholder password is not permitted.");
        }
        boolean hasUpper = false, hasLower = false, hasDigit = false, hasSpecial = false;
        for (char ch : rawPassword.toCharArray()) {
            if (Character.isUpperCase(ch)) hasUpper = true;
            else if (Character.isLowerCase(ch)) hasLower = true;
            else if (Character.isDigit(ch)) hasDigit = true;
            else hasSpecial = true;
        }
        if (!(hasUpper && hasLower && hasDigit && hasSpecial)) {
            throw new IllegalStateException(
                    "Admin bootstrap configuration error: password must contain uppercase, lowercase, digit, and special characters.");
        }
        int atIdx = normalizedEmail.indexOf('@');
        if (atIdx > 2) {
            String localPart = normalizedEmail.substring(0, atIdx);
            if (rawPassword.toLowerCase(Locale.ROOT).contains(localPart)) {
                throw new IllegalStateException(
                        "Admin bootstrap configuration error: password must not contain the email username.");
            }
        }
        return rawPassword;
    }

    static String validateName(String rawName) {
        String trimmed = (rawName == null || rawName.isBlank()) ? "Municipal Administrator" : rawName.trim();
        if (trimmed.length() > 90) {
            throw new IllegalStateException(
                    "Admin bootstrap configuration error: APP_ADMIN_BOOTSTRAP_NAME exceeds 90 characters.");
        }
        return trimmed;
    }

    static String validatePhone(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            return null;
        }
        String trimmed = rawPhone.trim();
        if (!PHONE_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalStateException(
                    "Admin bootstrap configuration error: APP_ADMIN_BOOTSTRAP_PHONE must be 10-15 digits.");
        }
        return trimmed;
    }

    private static boolean isMySqlConnection(Connection c) throws SQLException {
        String product = c.getMetaData().getDatabaseProductName();
        return product != null && product.toLowerCase(Locale.ROOT).contains("mysql");
    }

    private static boolean acquireAdvisoryLock(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT GET_LOCK(?, 10)")) {
            ps.setString(1, LOCK_NAME);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) == 1;
            }
        }
    }

    private static void releaseAdvisoryLock(Connection c) {
        try (PreparedStatement ps = c.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            ps.setString(1, LOCK_NAME);
            ps.execute();
        } catch (SQLException ex) {
            log.warn("Unable to release admin bootstrap advisory lock cleanly.");
        }
    }

    private static boolean adminAlreadyExists(Connection c) throws SQLException {
        String sql = """
                SELECT (
                    SELECT COUNT(*) FROM users WHERE role = 'ADMIN'
                ) + (
                    SELECT COUNT(*) FROM user_role_assignments WHERE authority = 'ADMIN'
                )
                """;
        try (PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() && rs.getInt(1) > 0;
        }
    }

    private static boolean emailAlreadyExists(Connection c, String normalizedEmail) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM users WHERE LOWER(email) = LOWER(?) LIMIT 1")) {
            ps.setString(1, normalizedEmail);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean phoneAlreadyExists(Connection c, String phone) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM users WHERE phone = ? LIMIT 1")) {
            ps.setString(1, phone);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static int insertAdminUser(Connection c, String name, String email, String phone, String bcryptHash)
            throws SQLException {
        String sql = """
                INSERT INTO users (full_name, email, phone, password_hash, role, enabled)
                VALUES (?, ?, ?, ?, 'ADMIN', 1)
                """;
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setString(2, email);
            if (phone != null) {
                ps.setString(3, phone);
            } else {
                ps.setNull(3, Types.VARCHAR);
            }
            ps.setString(4, bcryptHash);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("Failed to retrieve generated user_id for initial ADMIN.");
                }
                return keys.getInt(1);
            }
        }
    }

    private static void insertAdminRoleAssignment(Connection c, int userId) throws SQLException {
        String sql = """
                INSERT INTO user_role_assignments (user_id, authority, assigned_by)
                VALUES (?, 'ADMIN', ?)
                """;
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setInt(2, userId);
            ps.executeUpdate();
        }
    }
}
