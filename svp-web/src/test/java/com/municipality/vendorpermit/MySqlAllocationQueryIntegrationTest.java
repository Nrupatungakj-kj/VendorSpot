package com.municipality.vendorpermit;

import com.municipality.vendorpermit.service.JdbcAllocationQueryService;
import com.svp.model.Shift;
import com.svp.model.SlotView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.junit.jupiter.api.Assertions;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MySqlCiTestDatabaseGuard.class)
@SpringBootTest
@ActiveProfiles("mysql-test")
@EnabledIfEnvironmentVariable(named = "SVP_CI_DB_PASSWORD", matches = ".+")
class MySqlAllocationQueryIntegrationTest {

    @Autowired
    private JdbcAllocationQueryService queryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM draw_log WHERE seed = 999888777");
        jdbcTemplate.update("DELETE FROM audit_log WHERE reason LIKE 'QUERY_TEST:%'");
        jdbcTemplate.update("DELETE FROM users WHERE phone LIKE '966660%'");
        jdbcTemplate.update("DELETE FROM allocation_window WHERE name = 'Query Test Window'");
    }

    private long createTestVendor(String suffix, String phone) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, 'hash', 'VENDOR', 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "Query Vendor " + suffix);
            ps.setString(2, "q_test_" + suffix + "@svp.local");
            ps.setString(3, phone);
            return ps;
        }, kh);
        long id = kh.getKey().longValue();
        jdbcTemplate.update(
                "INSERT INTO vendor_profile (vendor_id, vendor_code, phone, category, verification, review_state) VALUES (?, ?, ?, 'Food & beverages', 'VERIFIED', 'STAFF_VERIFIED')",
                id, "VND-Q-" + suffix, phone);
        return id;
    }

    private int createTestWindow() {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO allocation_window (name, status, permit_start, permit_end) VALUES ('Query Test Window', 'OPEN', ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setDate(1, Date.valueOf(LocalDate.now().plusDays(1)));
            ps.setDate(2, Date.valueOf(LocalDate.now().plusDays(180)));
            return ps;
        }, kh);
        return kh.getKey().intValue();
    }

    @Test
    void windowAndSlotQueriesReturnExpectedSeededDataAndHandleMissingIds() throws Exception {
        var windows = queryService.listWindows();
        assertThat(windows).isNotEmpty();
        assertThat(queryService.findWindowById(1)).isPresent();
        assertThat(queryService.findWindowById(999999)).isEmpty();

        var zones = queryService.listZonesWithCategories();
        assertThat(zones).hasSizeGreaterThanOrEqualTo(4);
        var marketRoad = zones.stream().filter(z -> z.zoneId() == 1).findFirst().orElseThrow();
        assertThat(marketRoad.vendingAllowed()).isTrue();
        assertThat(marketRoad.allowedCategories()).contains("Food & beverages");
        assertThat(marketRoad.totalSlots()).isEqualTo(10);

        List<SlotView> morningSlots = queryService.listSlots(1, Shift.MORNING);
        assertThat(morningSlots).hasSize(10);
        assertThat(queryService.findAllowedCategories(1)).contains("Food & beverages");
    }

    @Test
    void applicationQueuePermitsWaitlistAuditAndDrawQueriesWorkEndToEnd() throws Exception {
        long v1 = createTestVendor("1", "9666600001");
        long v2 = createTestVendor("2", "9666600002");
        int winId = createTestWindow();

        // Create SELECTED app for v1 with 2 ranked choices and RESERVED permit
        KeyHolder appKh1 = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO application (vendor_id, window_id, preferred_zone_id, status, stall_details) VALUES (?, ?, 1, 'SELECTED', 'Tea & snacks cart')",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, v1);
            ps.setInt(2, winId);
            return ps;
        }, appKh1);
        long app1 = appKh1.getKey().longValue();
        jdbcTemplate.update("INSERT INTO application_choice (app_id, rank_no, slot_id, shift) VALUES (?, 1, 1, 'MORNING'), (?, 2, 2, 'EVENING')", app1, app1);
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status, app_id) VALUES ('PRM-Q-001', ?, 1, 'MORNING', ?, ?, 'RESERVED', ?)",
                v1, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(90)), app1);

        // Create WAITLISTED app for v2 + waitlist row
        KeyHolder appKh2 = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO application (vendor_id, window_id, preferred_zone_id, status, reason_code, reason_text) VALUES (?, ?, 1, 'WAITLISTED', 'ALL_CHOICES_TAKEN', 'Slot taken')",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, v2);
            ps.setInt(2, winId);
            return ps;
        }, appKh2);
        long app2 = appKh2.getKey().longValue();
        jdbcTemplate.update("INSERT INTO waitlist (app_id, window_id, zone_id, shift, position, status) VALUES (?, ?, 1, 'MORNING', 1, 'WAITING')", app2, winId);

        // Audit & draw logs
        jdbcTemplate.update("INSERT INTO audit_log (entity_type, entity_id, old_status, new_status, old_detail, new_detail, actor_id, reason) VALUES ('APPLICATION', ?, 'SUBMITTED', 'SELECTED', 'rank=1', 'slot=M-01', 1, 'QUERY_TEST: selected')", app1);
        jdbcTemplate.update("INSERT INTO draw_log (window_id, seed, order_csv, run_by) VALUES (?, 999888777, ?, 1)", winId, app1 + "," + app2);

        // Vendor applications + choices + RESERVED permit
        var v1Apps = queryService.listVendorApplications((int) v1);
        assertThat(v1Apps).hasSize(1);
        assertThat(v1Apps.get(0).choices()).hasSize(2);
        assertThat(v1Apps.get(0).choices().get(0).rankNo()).isEqualTo(1);
        assertThat(v1Apps.get(0).stallDetails()).isEqualTo("Tea & snacks cart");
        assertThat(v1Apps.get(0).permit()).isNotNull();
        assertThat(v1Apps.get(0).permit().status()).isEqualTo("RESERVED");
        assertThat(v1Apps.get(0).permit().holdsSlot()).isTrue();

        // Missing vendor -> empty list
        assertThat(queryService.listVendorApplications(999999)).isEmpty();
        assertThat(queryService.listVendorPermits(999999)).isEmpty();

        // Admin queue grouping & pagination
        Map<String, List<JdbcAllocationQueryService.ApplicationSummary>> grouped = queryService.getAdminQueueGroupedByStatus(winId);
        assertThat(grouped.get("SELECTED")).hasSize(1);
        assertThat(grouped.get("WAITLISTED")).hasSize(1);
        assertThat(grouped.get("APPROVED")).isEmpty();

        var page0 = queryService.listAdminApplications(winId, null, 0, 1);
        assertThat(page0.totalElements()).isEqualTo(2);
        assertThat(page0.totalPages()).isEqualTo(2);
        assertThat(page0.items()).hasSize(1);

        var page1 = queryService.listAdminApplications(winId, null, 1, 1);
        assertThat(page1.items()).hasSize(1);
        Assertions.assertNotEquals(page0.items().get(0).appId(), page1.items().get(0).appId());

        // Permits
        assertThat(queryService.listVendorPermits((int) v1)).hasSize(1);
        assertThat(queryService.listAdminPermits("RESERVED", 0, 10).items())
                .anyMatch(p -> "PRM-Q-001".equals(p.permitNumber()));

        // Waitlist
        var wl = queryService.listWaitlist(winId, 0, 10);
        assertThat(wl.items()).hasSize(1);
        assertThat(wl.items().get(0).position()).isEqualTo(1);
        assertThat(wl.items().get(0).status()).isEqualTo("WAITING");

        // Audit & Draw history
        var audits = queryService.listAuditHistory("APPLICATION", 0, 10);
        assertThat(audits.items()).anyMatch(a -> "QUERY_TEST: selected".equals(a.reason()) && "slot=M-01".equals(a.newDetail()));

        var draws = queryService.listDrawHistory(winId);
        assertThat(draws).hasSize(1);
        assertThat(draws.get(0).seed()).isEqualTo(999888777L);
    }
}
