package com.svp.util;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fail-fast JUnit 5 guard ensuring {@code svp-core} integration tests connect
 * exclusively to the disposable {@code svp_ci_test} database — never {@code svp}
 * or the preserved {@code svp_test} demo database.
 *
 * <p>Attaches via {@code @ExtendWith(TestDbGuard.class)} so validation completes
 * before any test setup, mutation, or DDL can execute. Never prints credentials
 * or query-string parameters.</p>
 */
public final class TestDbGuard implements BeforeAllCallback {

    public static final String EXPECTED_DB = "svp_ci_test";
    private static final Pattern MYSQL_URL_DB_PATTERN =
            Pattern.compile("^jdbc:mysql://[^/?#]+/([^/?#]+)(\\?.*)?$");

    @Override
    public void beforeAll(ExtensionContext context) {
        assertCiTestDatabase();
    }

    public static void assertCiTestDatabase() {
        String url = loadConfiguredUrl();
        validateUrlTargetsCiDb(url);
        validateLiveDatabaseIdentity();
    }

    private static String loadConfiguredUrl() {
        Properties props = new Properties();
        try (InputStream in = TestDbGuard.class.getClassLoader().getResourceAsStream("db.properties")) {
            if (in == null) {
                throw new IllegalStateException(
                        "ABORTING TEST: db.properties not found on test classpath. "
                        + "Configure db.properties to point strictly to database '" + EXPECTED_DB + "'.");
            }
            props.load(in);
        } catch (IOException e) {
            throw new IllegalStateException("ABORTING TEST: Could not read db.properties.", e);
        }
        String url = props.getProperty("db.url");
        if (url == null || url.isBlank()) {
            throw new IllegalStateException(
                    "ABORTING TEST: db.url is missing or blank in db.properties. "
                    + "Expected database '" + EXPECTED_DB + "'.");
        }
        return url.trim();
    }

    public static void validateUrlTargetsCiDb(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalStateException(
                    "ABORTING TEST: JDBC URL is missing or blank. Expected database '" + EXPECTED_DB + "'.");
        }
        Matcher m = MYSQL_URL_DB_PATTERN.matcher(url);
        if (!m.matches()) {
            throw new IllegalStateException(
                    "ABORTING TEST: JDBC URL does not specify a valid MySQL database path. "
                    + "Expected database '" + EXPECTED_DB + "'.");
        }
        String dbName = m.group(1);
        if (!EXPECTED_DB.equals(dbName)) {
            throw new IllegalStateException(
                    "ABORTING TEST: Configured JDBC URL targets '" + dbName
                    + "', not '" + EXPECTED_DB + "'. Refusing to touch '" + dbName + "'.");
        }
    }

    private static void validateLiveDatabaseIdentity() {
        try (Connection c = Db.get();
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
