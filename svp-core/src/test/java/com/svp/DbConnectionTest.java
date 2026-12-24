
package com.svp;

import com.svp.util.Db;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DbConnectionTest {

    @Test
    void shouldConnectToTestDatabase() throws Exception {
        try (Connection connection = Db.get();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT DATABASE()")) {

            resultSet.next();

            String databaseName = resultSet.getString(1);

            System.out.println("Connected database: " + databaseName);

            assertEquals("svp_ci_test", databaseName,
                    "Tests must connect to svp_ci_test, never svp or svp_test.");
        }
    }
}
