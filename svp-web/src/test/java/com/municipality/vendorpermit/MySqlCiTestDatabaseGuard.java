package com.municipality.vendorpermit;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fail-fast JUnit 5 guard ensuring {@code svp-web} MySQL integration tests connect
 * exclusively to {@code svp_ci_test} — never {@code svp} or {@code svp_test}.
 *
 * <ul>
 *   <li>{@link #beforeAll}: validates {@code SVP_CI_DB_URL}, {@code SVP_CI_DB_USERNAME},
 *       and {@code SVP_CI_DB_PASSWORD} are present, verifies the URL targets
 *       {@code svp_ci_test}, opens a direct JDBC connection, and executes
 *       {@code SELECT DATABASE()} before any test setup or mutation runs.</li>
 *   <li>{@link #beforeEach}: re-verifies {@code SELECT DATABASE()} on the active Spring
 *       {@link DataSource} before each test method executes.</li>
 * </ul>
 * Never prints credentials or full JDBC URLs containing query parameters.
 */
public final class MySqlCiTestDatabaseGuard implements BeforeAllCallback, BeforeEachCallback {

    public static final String EXPECTED_DB = "svp_ci_test";
    private static final Pattern MYSQL_URL_DB_PATTERN =
            Pattern.compile("^jdbc:mysql://[^/?#]+/([^/?#]+)(\\?.*)?$");

    @Override
    public void beforeAll(ExtensionContext context) {
        String url = requireEnv("SVP_CI_DB_URL");
        String user = requireEnv("SVP_CI_DB_USERNAME");
        String password = requireEnv("SVP_CI_DB_PASSWORD");
        validateUrlTargetsCiDb(url);
        validateDirectConnectionIdentity(url.trim(), user.trim(), password);
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        ApplicationContext appCtx = SpringExtension.getApplicationContext(context);
        DataSource dataSource = appCtx.getBean(DataSource.class);
        validateLiveDatabaseIdentity(dataSource);
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "ABORTING TEST: Required CI test environment variable '" + name
                    + "' is missing or blank. Expected database '" + EXPECTED_DB + "'.");
        }
        return value;
    }

    private static void validateDirectConnectionIdentity(String url, String user, String password) {
        try (Connection c = DriverManager.getConnection(url, user, password);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT DATABASE()")) {
            if (!rs.next()) {
                throw new IllegalStateException(
                        "ABORTING TEST: SELECT DATABASE() returned no rows. Expected '" + EXPECTED_DB + "'.");
            }
            String actualDb = rs.getString(1);
            if (!EXPECTED_DB.equals(actualDb)) {
                throw new IllegalStateException(
                        "ABORTING TEST: Connected database is '" + actualDb
                        + "', expected '" + EXPECTED_DB + "'. Refusing to run tests.");
            }
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "ABORTING TEST: Unable to verify direct JDBC target database identity as '"
                    + EXPECTED_DB + "'.", e);
        }
    }

    public static void validateUrlTargetsCiDb(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalStateException(
                    "ABORTING TEST: SVP_CI_DB_URL is missing or blank. "
                    + "Set SVP_CI_DB_URL to target database '" + EXPECTED_DB + "'.");
        }
        Matcher m = MYSQL_URL_DB_PATTERN.matcher(url.trim());
        if (!m.matches()) {
            throw new IllegalStateException(
                    "ABORTING TEST: SVP_CI_DB_URL does not specify a valid MySQL database path. "
                    + "Expected database '" + EXPECTED_DB + "'.");
        }
        String dbName = m.group(1);
        if (!EXPECTED_DB.equals(dbName)) {
            throw new IllegalStateException(
                    "ABORTING TEST: SVP_CI_DB_URL targets '" + dbName
                    + "', not '" + EXPECTED_DB + "'. Refusing to touch '" + dbName + "'.");
        }
    }

    private static void validateLiveDatabaseIdentity(DataSource dataSource) {
        try (Connection c = dataSource.getConnection();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT DATABASE()")) {
            if (!rs.next()) {
                throw new IllegalStateException(
                        "ABORTING TEST: SELECT DATABASE() returned no rows. Expected '" + EXPECTED_DB + "'.");
            }
            String actualDb = rs.getString(1);
            if (!EXPECTED_DB.equals(actualDb)) {
                throw new IllegalStateException(
                        "ABORTING TEST: Connected database is '" + actualDb
                        + "', expected '" + EXPECTED_DB + "'. Refusing to run tests.");
            }
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "ABORTING TEST: Unable to verify target database identity as '" + EXPECTED_DB + "'.", e);
        }
    }
}
