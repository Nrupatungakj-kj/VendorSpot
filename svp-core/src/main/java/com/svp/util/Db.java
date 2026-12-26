package com.svp.util;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/**
 * Opens connections to MySQL either from a configured {@link DataSource}
 * (such as Spring Boot's HikariCP pool) or lazily from {@code db.properties}
 * for standalone P1 execution and tests.
 */
public final class Db {

    private static volatile DataSource dataSource;
    private static volatile Properties standaloneConfig;

    private Db() { }

    /**
     * Configures a shared {@link DataSource} for all subsequent {@link #get()} calls.
     * Passing {@code null} clears the override and restores {@code db.properties} fallback.
     */
    public static void configureDataSource(DataSource ds) {
        dataSource = ds;
    }

    /** Returns {@code true} if a shared {@link DataSource} is currently configured. */
    public static boolean hasConfiguredDataSource() {
        return dataSource != null;
    }

    private static Properties getStandaloneConfig() {
        Properties config = standaloneConfig;
        if (config == null) {
            synchronized (Db.class) {
                config = standaloneConfig;
                if (config == null) {
                    config = loadConfig();
                    standaloneConfig = config;
                }
            }
        }
        return config;
    }

    private static Properties loadConfig() {
        Properties p = new Properties();
        try (InputStream in = Db.class.getClassLoader().getResourceAsStream("db.properties")) {
            if (in == null) {
                throw new IllegalStateException(
                    "db.properties not found. Copy src/main/resources/db.properties.example to "
                  + "src/main/resources/db.properties and put your MySQL password in it.");
            }
            p.load(in);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read db.properties", e);
        }
        return p;
    }

    /** A new connection. Callers must close it (use try-with-resources). */
    public static Connection get() throws SQLException {
        DataSource ds = dataSource;
        if (ds != null) {
            return ds.getConnection();
        }
        Properties config = getStandaloneConfig();
        return DriverManager.getConnection(
            config.getProperty("db.url"),
            config.getProperty("db.user"),
            config.getProperty("db.password"));
    }

    /** True if this error means "a UNIQUE rule in the database refused the row" (MySQL error 1062). */
    public static boolean isDuplicateKey(SQLException e) {
        return e.getErrorCode() == 1062;
    }
}
