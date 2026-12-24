package com.municipality.vendorpermit.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Isolated H2 (MySQL-mode) tests for {@link MysqlAdminBootstrapRunner}.
 * Never touches {@code svp}, {@code svp_test}, or {@code svp_ci_test}.
 */
class MysqlAdminBootstrapTest {

    private static final String STRONG_PASS = "Str0ng!Admin#Pass9";

    private HikariDataSource ds;
    private final PasswordEncoder encoder = new BCryptPasswordEncoder();
    private ListAppender<ILoggingEvent> logAppender;
    private Logger runnerLogger;

    @BeforeEach
    void setUp() throws Exception {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl("jdbc:h2:mem:admin_bootstrap_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        cfg.setUsername("sa");
        cfg.setPassword("");
        cfg.setMaximumPoolSize(4);
        cfg.setMinimumIdle(0);
        ds = new HikariDataSource(cfg);

        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE users (
                        user_id INT AUTO_INCREMENT PRIMARY KEY,
                        full_name VARCHAR(90) NOT NULL,
                        email VARCHAR(120) UNIQUE,
                        phone VARCHAR(20) UNIQUE,
                        password_hash VARCHAR(100) NOT NULL,
                        role VARCHAR(20) NOT NULL,
                        enabled TINYINT NOT NULL DEFAULT 1
                    )
                    """);
            st.execute("""
                    CREATE TABLE user_role_assignments (
                        user_id INT NOT NULL,
                        authority VARCHAR(20) NOT NULL,
                        assigned_by INT,
                        PRIMARY KEY (user_id, authority)
                    )
                    """);
        }

        runnerLogger = (Logger) LoggerFactory.getLogger(MysqlAdminBootstrapRunner.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        runnerLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        if (runnerLogger != null && logAppender != null) {
            runnerLogger.detachAppender(logAppender);
        }
        if (ds != null) {
            ds.close();
        }
    }

    private MysqlAdminBootstrapRunner runner(boolean enabled, String email, String password, String name, String phone) {
        return new MysqlAdminBootstrapRunner(ds, encoder, enabled, email, password, name, phone);
    }

    @Test
    void disabledBootstrapDoesNothingEvenWithoutCredentials() throws Exception {
        var r = runner(false, "", "", "", "");
        assertThat(r.provisionIfConfigured()).isEqualTo(MysqlAdminBootstrapRunner.BootstrapOutcome.DISABLED);
        assertThat(countTable("users")).isZero();
    }

    @Test
    void missingOrInvalidCredentialsFailSafelyWithoutLoggingSecrets() {
        assertThatThrownBy(() -> runner(true, "", STRONG_PASS, "Admin", "").provisionIfConfigured())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_ADMIN_BOOTSTRAP_EMAIL");

        assertThatThrownBy(() -> runner(true, "not-an-email", STRONG_PASS, "Admin", "").provisionIfConfigured())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("valid email");

        assertThatThrownBy(() -> runner(true, "admin@example.org", "", "Admin", "").provisionIfConfigured())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_ADMIN_BOOTSTRAP_PASSWORD");

        String weak = "weak123";
        assertThatThrownBy(() -> runner(true, "admin@example.org", weak, "Admin", "").provisionIfConfigured())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 12")
                .hasMessageNotContaining(weak);

        String noSpecial = "StrongPass1234";
        assertThatThrownBy(() -> runner(true, "admin@example.org", noSpecial, "Admin", "").provisionIfConfigured())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("special")
                .hasMessageNotContaining(noSpecial);

        String containsLocal = "Admin@2026!Secret";
        assertThatThrownBy(() -> runner(true, "admin@example.org", containsLocal, "Admin", "").provisionIfConfigured())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("email username")
                .hasMessageNotContaining(containsLocal);

        assertThat(countTable("users")).isZero();
    }

    @Test
    void provisionsFirstAdminWithBcryptAndLogsNoSensitiveValues() throws Exception {
        String email = "bootstrap.chief@example.org";
        var r = runner(true, email, STRONG_PASS, "Chief Admin", "9876543210");

        assertThat(r.provisionIfConfigured()).isEqualTo(MysqlAdminBootstrapRunner.BootstrapOutcome.CREATED);
        assertThat(countTable("users")).isEqualTo(1);
        assertThat(countTable("user_role_assignments")).isEqualTo(1);

        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT email, role, enabled, password_hash FROM users");
             ResultSet rs = ps.executeQuery()) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("email")).isEqualTo(email);
            assertThat(rs.getString("role")).isEqualTo("ADMIN");
            assertThat(rs.getInt("enabled")).isEqualTo(1);
            String hash = rs.getString("password_hash");
            assertThat(hash).startsWith("$2").isNotEqualTo(STRONG_PASS);
            assertThat(encoder.matches(STRONG_PASS, hash)).isTrue();
        }

        // Verify zero sensitive values in logs
        String allLogs = logAppender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .reduce("", (a, b) -> a + "\n" + b);
        assertThat(allLogs)
                .doesNotContain(STRONG_PASS)
                .doesNotContain("$2a$")
                .doesNotContain("$2b$")
                .doesNotContain(email)
                .doesNotContain("9876543210")
                .contains("APP_ADMIN_BOOTSTRAP_ENABLED=false");

        // Second run is strictly idempotent and does not overwrite or duplicate
        assertThat(r.provisionIfConfigured()).isEqualTo(MysqlAdminBootstrapRunner.BootstrapOutcome.SKIPPED_ADMIN_EXISTS);
        assertThat(countTable("users")).isEqualTo(1);
    }

    @Test
    void neverPromotesExistingVendorMatchingEmail() throws Exception {
        String email = "vendor.one@example.org";
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES ('Vendor', ?, '9111122222', 'existing-hash', 'VENDOR', 1)")) {
            ps.setString(1, email);
            ps.executeUpdate();
        }

        assertThatThrownBy(() -> runner(true, email, STRONG_PASS, "New Admin", "").provisionIfConfigured())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("non-admin");

        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT role, password_hash FROM users WHERE email = ?")) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("role")).isEqualTo("VENDOR");
                assertThat(rs.getString("password_hash")).isEqualTo("existing-hash");
            }
        }
    }

    @Test
    void existingAdminIsProtectedAndUnchanged() throws Exception {
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES ('Existing Admin', 'existing.boss@example.org', '9000011111', 'orig-hash', 'ADMIN', 1)")) {
            ps.executeUpdate();
        }

        var outcome = runner(true, "other.boss@example.org", STRONG_PASS, "Second Admin", "").provisionIfConfigured();
        assertThat(outcome).isEqualTo(MysqlAdminBootstrapRunner.BootstrapOutcome.SKIPPED_ADMIN_EXISTS);
        assertThat(countTable("users")).isEqualTo(1);

        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT password_hash FROM users WHERE email = 'existing.boss@example.org'");
             ResultSet rs = ps.executeQuery()) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("password_hash")).isEqualTo("orig-hash");
        }
    }

    @Test
    void concurrentProvisioningCreatesAtMostOneAdmin() throws Exception {
        ExecutorService exec = Executors.newFixedThreadPool(2);
        try {
            CyclicBarrier barrier = new CyclicBarrier(2);
            Future<MysqlAdminBootstrapRunner.BootstrapOutcome> f1 = exec.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return runner(true, "chief1@example.org", STRONG_PASS, "Chief One", "").provisionIfConfigured();
            });
            Future<MysqlAdminBootstrapRunner.BootstrapOutcome> f2 = exec.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return runner(true, "chief2@example.org", STRONG_PASS, "Chief Two", "").provisionIfConfigured();
            });

            int created = 0;
            for (var f : new Future<?>[]{f1, f2}) {
                try {
                    if (f.get(10, TimeUnit.SECONDS) == MysqlAdminBootstrapRunner.BootstrapOutcome.CREATED) {
                        created++;
                    }
                } catch (Exception ignored) {
                    // Concurrent loser may be skipped or hit unique constraint safely
                }
            }
            assertThat(created).isEqualTo(1);
            assertThat(countTable("users")).isEqualTo(1);
        } finally {
            exec.shutdownNow();
        }
    }

    private int countTable(String table) {
        try (Connection c = ds.getConnection();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
