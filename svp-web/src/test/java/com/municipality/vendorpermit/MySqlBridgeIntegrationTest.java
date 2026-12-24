package com.municipality.vendorpermit;

import com.svp.model.Shift;
import com.svp.model.SlotView;
import com.svp.service.SlotService;
import com.svp.util.Db;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MySqlCiTestDatabaseGuard.class)
@SpringBootTest
@ActiveProfiles("mysql-test")
@EnabledIfEnvironmentVariable(named = "SVP_CI_DB_PASSWORD", matches = ".+")
class MySqlBridgeIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void springBootSharesSingleHikariPoolWithP1DbAndConnectsToSvpTest() throws Exception {
        assertThat(dataSource).isInstanceOf(HikariDataSource.class);
        HikariDataSource hikari = (HikariDataSource) dataSource;
        assertThat(hikari.getPoolName()).isEqualTo("VendorSpotHikariPool");
        assertThat(hikari.isClosed()).isFalse();

        assertThat(Db.hasConfiguredDataSource()).isTrue();

        // 1. Verify active database metadata via P1 Db.get()
        try (Connection c1 = Db.get();
             Statement st = c1.createStatement();
             ResultSet rs = st.executeQuery("SELECT DATABASE()")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("svp_ci_test");
        }

        // 2. Closing c1 must NOT shut down HikariCP; a second connection must succeed
        assertThat(hikari.isClosed()).isFalse();
        try (Connection c2 = Db.get();
             Statement st = c2.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'svp_ci_test'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt(1)).isEqualTo(19);
        }

        // 3. Execute a harmless read-only P1 service call through Spring context
        List<SlotView> slots = SlotService.listSlots(1, Shift.MORNING);
        assertThat(slots).isNotEmpty();
        assertThat(slots.get(0).zoneId()).isEqualTo(1);
    }
}
