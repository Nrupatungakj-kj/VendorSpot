package com.svp.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies {@link Db#configureDataSource(DataSource)} delegation,
 * connection close semantics, cross-thread visibility, and DriverManager fallback.
 */
class DbDataSourceBridgeTest {

    @AfterEach
    void resetDataSource() {
        Db.configureDataSource(null);
    }

    @Test
    void configuredDataSourceIsUsedAndConnectionClosesCleanly() throws Exception {
        AtomicInteger getCalls = new AtomicInteger(0);
        AtomicBoolean closed = new AtomicBoolean(false);

        Connection stubConnection = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if ("close".equals(method.getName())) {
                        closed.set(true);
                        return null;
                    }
                    if ("isClosed".equals(method.getName())) {
                        return closed.get();
                    }
                    throw new UnsupportedOperationException("Unexpected method: " + method.getName());
                }
        );

        DataSource stubDataSource = new StubDataSource() {
            @Override
            public Connection getConnection() {
                getCalls.incrementAndGet();
                return stubConnection;
            }
        };

        Db.configureDataSource(stubDataSource);
        assertTrue(Db.hasConfiguredDataSource());

        try (Connection c = Db.get()) {
            assertSame(stubConnection, c);
            assertFalse(c.isClosed());
        }

        assertEquals(1, getCalls.get());
        assertTrue(closed.get(), "try-with-resources must call close() on pooled connection");

        // Verify cross-thread visibility of configured DataSource
        Connection workerConnection = CompletableFuture.supplyAsync(() -> {
            try {
                return Db.get();
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        }).get();
        assertSame(stubConnection, workerConnection);
        assertEquals(2, getCalls.get());
    }

    @Test
    void clearingDataSourceRestoresStandaloneTestDatabaseFallback() throws Exception {
        Db.configureDataSource(null);
        assertFalse(Db.hasConfiguredDataSource());

        try (Connection c = Db.get();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT DATABASE()")) {
            assertTrue(rs.next());
            assertEquals("svp_ci_test", rs.getString(1));
        }
    }

    private abstract static class StubDataSource implements DataSource {
        @Override public Connection getConnection(String u, String p) throws SQLException { return getConnection(); }
        @Override public PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(PrintWriter out) { }
        @Override public void setLoginTimeout(int seconds) { }
        @Override public int getLoginTimeout() { return 0; }
        @Override public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            throw new SQLFeatureNotSupportedException();
        }
        @Override public <T> T unwrap(Class<T> iface) throws SQLException { throw new SQLException(); }
        @Override public boolean isWrapperFor(Class<?> iface) { return false; }
    }
}
