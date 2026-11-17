package com.svp.util;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/** Opens connections to MySQL using the settings in db.properties. */
public final class Db {

    private static final Properties CONFIG = loadConfig();

    private Db() { }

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
        return DriverManager.getConnection(
            CONFIG.getProperty("db.url"),
            CONFIG.getProperty("db.user"),
            CONFIG.getProperty("db.password"));
    }

    /** True if this error means "a UNIQUE rule in the database refused the row" (MySQL error 1062). */
    public static boolean isDuplicateKey(SQLException e) {
        return e.getErrorCode() == 1062;
    }
}
