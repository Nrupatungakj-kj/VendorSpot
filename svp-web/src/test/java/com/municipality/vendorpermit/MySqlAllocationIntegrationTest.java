package com.municipality.vendorpermit;

import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.AdminAllocationService;
import com.svp.model.Choice;
import com.svp.model.DrawResult;
import com.svp.model.Shift;
import com.svp.service.ApplicationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MySqlCiTestDatabaseGuard.class)
@SpringBootTest
@ActiveProfiles("mysql-test")
@EnabledIfEnvironmentVariable(named = "SVP_CI_DB_PASSWORD", matches = ".+")
class MySqlAllocationIntegrationTest {

    @Autowired
    private AdminAllocationService adminAllocationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_test_fail_audit_alloc");
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_test_fail_waitlist_promote");
        jdbcTemplate.update("DELETE FROM draw_log WHERE run_by IN (SELECT user_id FROM users WHERE phone LIKE '955550%')");
        jdbcTemplate.update("DELETE FROM audit_log WHERE actor_id IN (SELECT user_id FROM users WHERE phone LIKE '955550%')");
        jdbcTemplate.update("DELETE FROM users WHERE phone LIKE '955550%'");
        jdbcTemplate.update("DELETE FROM allocation_window WHERE name LIKE 'Alloc Test Window%'");
    }

    private void authenticateAs(long userId, Role role) {
        User u = new User("Test " + role.name(), "alloc_test_" + userId + "@svp.local", "9555500099", "hash", role);
        u.setId(userId);
        CustomUserDetails principal = new CustomUserDetails(
                u, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())), role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private int createAdmin(String suffix, String phone) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, 'hash', 'ADMIN', 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "Alloc Admin " + suffix);
            ps.setString(2, "alloc_adm_" + suffix + "@svp.local");
            ps.setString(3, phone);
            return ps;
        }, kh);
        return kh.getKey().intValue();
    }

    private int createVerifiedVendor(String suffix, String phone) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, 'hash', 'VENDOR', 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "Alloc Vendor " + suffix);
            ps.setString(2, "alloc_vnd_" + suffix + "@svp.local");
            ps.setString(3, phone);
            return ps;
        }, kh);
        int id = kh.getKey().intValue();
        jdbcTemplate.update(
                "INSERT INTO vendor_profile (vendor_id, vendor_code, phone, category, verification, review_state) VALUES (?, ?, ?, 'Food & beverages', 'VERIFIED', 'STAFF_VERIFIED')",
                id, "VND-A-" + suffix, phone);
        return id;
    }

    private int createOpenWindow(String suffix) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO allocation_window (name, status, permit_start, permit_end) VALUES (?, 'OPEN', ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "Alloc Test Window " + suffix);
            ps.setDate(2, Date.valueOf(LocalDate.now().plusDays(1)));
            ps.setDate(3, Date.valueOf(LocalDate.now().plusDays(180)));
            return ps;
        }, kh);
        return kh.getKey().intValue();
    }

    // --- DRAW & DUPLICATE DRAW PREVENTION ---

    @Test
    void drawDelegatesToP1AndPreventsSecondDraw() throws Exception {
        int adminId = createAdmin("D1", "9555500001");
        int v1 = createVerifiedVendor("D1", "9555500002");
        int v2 = createVerifiedVendor("D2", "9555500003");
        int winId = createOpenWindow("D1");

        // Both compete for slot 1 MORNING
        ApplicationService.submit(v1, winId, 1, List.of(new Choice(1, Shift.MORNING)));
        ApplicationService.submit(v2, winId, 1, List.of(new Choice(1, Shift.MORNING)));

        authenticateAs(adminId, Role.ADMIN);
        DrawResult draw = adminAllocationService.runDraw(winId, adminId, 42L);
        assertThat(draw.selected()).isEqualTo(1);
        assertThat(draw.waitlisted()).isEqualTo(1);

        // Second draw rejected by P1
        assertThatThrownBy(() -> adminAllocationService.runDraw(winId, adminId, 42L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("OPEN");
    }

    // --- APPROVAL, REJECTION & WAITLIST PROMOTION ---

    @Test
    void approveAndRejectWithWaitlistPromotionAndRollbackWorkAtomically() throws Exception {
        int adminId = createAdmin("A1", "9555500011");
        int v1 = createVerifiedVendor("A1", "9555500012");
        int v2 = createVerifiedVendor("A2", "9555500013");
        int v3 = createVerifiedVendor("A3", "9555500014");
        int v4OtherZone = createVerifiedVendor("A4", "9555500015");
        int v5OtherHolder = createVerifiedVendor("A5", "9555500016");
        int winId = createOpenWindow("A1");

        long app1 = ApplicationService.submit(v1, winId, 1, List.of(new Choice(1, Shift.MORNING))).appId();
        long app2 = ApplicationService.submit(v2, winId, 1, List.of(new Choice(1, Shift.MORNING))).appId();
        long app3 = ApplicationService.submit(v3, winId, 1, List.of(new Choice(2, Shift.MORNING))).appId();
        // Competing in zone 2 EVENING (slot 11 is in zone 2) so v4OtherZone is waitlisted in another zone/shift
        ApplicationService.submit(v5OtherHolder, winId, 2, List.of(new Choice(11, Shift.EVENING)));
        long app4OtherZone = ApplicationService.submit(v4OtherZone, winId, 2, List.of(new Choice(11, Shift.EVENING))).appId();

        authenticateAs(adminId, Role.ADMIN);
        adminAllocationService.runDraw(winId, adminId, 101L);

        String app1Status = jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, app1);
        long selectedForSlot1 = "SELECTED".equals(app1Status) ? app1 : app2;
        long waitlistedForSlot1 = (selectedForSlot1 == app1) ? app2 : app1;

        // 1. Injected failure during approval rolls back application + permit + audit
        jdbcTemplate.execute("""
                CREATE TRIGGER trg_test_fail_audit_alloc
                BEFORE INSERT ON audit_log
                FOR EACH ROW
                BEGIN
                    IF NEW.entity_type = 'PERMIT' AND NEW.new_status = 'ACTIVE' THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Simulated audit failure';
                    END IF;
                END
                """);
        try {
            assertThatThrownBy(() -> adminAllocationService.approveSelectedApplication(app3, adminId, "Approve app3"))
                    .isInstanceOf(Exception.class);
        } finally {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_test_fail_audit_alloc");
        }
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, app3))
                .isEqualTo("SELECTED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE app_id = ?", String.class, app3))
                .isEqualTo("RESERVED");

        // 2. Successful approval -> APPROVED + ACTIVE + permit_number + audit
        var approval = adminAllocationService.approveSelectedApplication(app3, adminId, "Approved cleanly");
        assertThat(approval.permitNumber()).startsWith("SVP-");
        Map<String, Object> app3Row = jdbcTemplate.queryForMap(
                "SELECT status, reviewed_by_user_id, admin_remarks FROM application WHERE app_id = ?", app3);
        assertThat(app3Row.get("status")).isEqualTo("APPROVED");
        assertThat(((Number) app3Row.get("reviewed_by_user_id")).intValue()).isEqualTo(adminId);
        assertThat(app3Row.get("admin_remarks")).isEqualTo("Approved cleanly");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE permit_id = ?", String.class, approval.permitId()))
                .isEqualTo("ACTIVE");

        // Re-approving APPROVED application fails
        assertThatThrownBy(() -> adminAllocationService.approveSelectedApplication(app3, adminId, "Again"))
                .isInstanceOf(BusinessRuleException.class);

        // 3. Injected failure during waitlist promotion rolls back rejection + permit release
        jdbcTemplate.execute("""
                CREATE TRIGGER trg_test_fail_waitlist_promote
                BEFORE UPDATE ON waitlist
                FOR EACH ROW
                BEGIN
                    IF NEW.status = 'PROMOTED' THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Simulated waitlist failure';
                    END IF;
                END
                """);
        try {
            assertThatThrownBy(() -> adminAllocationService.rejectSelectedApplication(selectedForSlot1, adminId, "Reject test"))
                    .isInstanceOf(Exception.class);
        } finally {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_test_fail_waitlist_promote");
        }
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, selectedForSlot1))
                .isEqualTo("SELECTED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE app_id = ?", String.class, selectedForSlot1))
                .isEqualTo("RESERVED");

        // 4. Successful rejection -> REJECTED + CANCELLED + waitlisted vendor promoted to SELECTED + RESERVED
        var rejection = adminAllocationService.rejectSelectedApplication(selectedForSlot1, adminId, "Incomplete setup");
        assertThat(rejection.promotedApplicationId()).contains(waitlistedForSlot1);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, selectedForSlot1))
                .isEqualTo("REJECTED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE permit_id = ?", String.class, rejection.releasedPermitId()))
                .isEqualTo("CANCELLED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, waitlistedForSlot1))
                .isEqualTo("SELECTED");
        Map<String, Object> promotedPermit = jdbcTemplate.queryForMap(
                "SELECT status, slot_id, shift FROM permit WHERE app_id = ? AND status = 'RESERVED'", waitlistedForSlot1);
        assertThat(promotedPermit.get("status")).isEqualTo("RESERVED");
        assertThat(((Number) promotedPermit.get("slot_id")).intValue()).isEqualTo(1);
        assertThat(promotedPermit.get("shift")).isEqualTo("MORNING");

        // Unrelated waitlisted vendor in zone 2 EVENING must NOT be promoted
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM waitlist WHERE app_id = ?", String.class, app4OtherZone))
                .isEqualTo("WAITING");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, app4OtherZone))
                .isEqualTo("WAITLISTED");

        // 5. Non-ADMIN denied
        authenticateAs(v1, Role.VENDOR);
        assertThatThrownBy(() -> adminAllocationService.approveSelectedApplication(waitlistedForSlot1, v1, "Hack"))
                .isInstanceOf(AccessDeniedException.class);
    }

    // --- MANUAL OVERRIDE ---

    @Test
    void manualOverrideMovesReservationAuditsDetailsAndRollsBackOnOccupiedSlot() throws Exception {
        int adminId = createAdmin("O1", "9555500021");
        int v1 = createVerifiedVendor("O1", "9555500022");
        int v2 = createVerifiedVendor("O2", "9555500023");
        int winId = createOpenWindow("O1");

        long app1 = ApplicationService.submit(v1, winId, 1, List.of(new Choice(3, Shift.MORNING))).appId();
        long app2 = ApplicationService.submit(v2, winId, 1, List.of(new Choice(4, Shift.MORNING))).appId();

        authenticateAs(adminId, Role.ADMIN);
        adminAllocationService.runDraw(winId, adminId, 7L);

        // Occupied target slot (4, MORNING held by v2) -> rejected & rolls back v1's reservation on slot 3
        assertThatThrownBy(() -> adminAllocationService.overrideAllocation(app1, 4, Shift.MORNING, adminId, "Move to occupied"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("unavailable");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT slot_id FROM permit WHERE app_id = ? AND status = 'RESERVED'", Integer.class, app1))
                .isEqualTo(3);

        // Disallowed zone (slot 25 is in zone 4 School Gate where vending_allowed = 0) -> rejected
        assertThatThrownBy(() -> adminAllocationService.overrideAllocation(app1, 25, Shift.MORNING, adminId, "Move to school"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("does not allow vending");

        // Valid override to slot 5 EVENING
        var ov = adminAllocationService.overrideAllocation(app1, 5, Shift.EVENING, adminId, "Corner stall accessibility");
        assertThat(ov.newSlotId()).isEqualTo(5);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, app1))
                .isEqualTo("SELECTED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE permit_id = ?", String.class, ov.oldPermitId()))
                .isEqualTo("CANCELLED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE permit_id = ?", String.class, ov.newPermitId()))
                .isEqualTo("RESERVED");

        Map<String, Object> audit = jdbcTemplate.queryForMap(
                "SELECT old_detail, new_detail, reason FROM audit_log WHERE entity_type = 'ALLOCATION_OVERRIDE' AND entity_id = ? ORDER BY log_id DESC LIMIT 1",
                app1);
        assertThat(audit.get("old_detail")).isEqualTo("zone=1,slot=3,shift=MORNING");
        assertThat(audit.get("new_detail")).isEqualTo("zone=1,slot=5,shift=EVENING");
        assertThat(audit.get("reason")).isEqualTo("Corner stall accessibility");
    }

    // --- CONCURRENCY ---

    @Test
    void concurrentApproveVsRejectAndDoubleApproveOnlyAllowOneWinner() throws Exception {
        int adminId = createAdmin("C1", "9555500031");
        int v1 = createVerifiedVendor("C1", "9555500032");
        int v2 = createVerifiedVendor("C2", "9555500033");
        int winId = createOpenWindow("C1");

        long app1 = ApplicationService.submit(v1, winId, 1, List.of(new Choice(6, Shift.MORNING))).appId();
        long app2 = ApplicationService.submit(v2, winId, 1, List.of(new Choice(7, Shift.MORNING))).appId();

        authenticateAs(adminId, Role.ADMIN);
        adminAllocationService.runDraw(winId, adminId, 99L);

        // 1. Concurrent Approve vs Reject on app1
        CyclicBarrier b1 = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<String> approveTask = () -> {
            authenticateAs(adminId, Role.ADMIN);
            b1.await(5, TimeUnit.SECONDS);
            try {
                adminAllocationService.approveSelectedApplication(app1, adminId, "Concurrent approve");
                return "APPROVED";
            } catch (BusinessRuleException ex) {
                return "REJECTED_BY_LOCK";
            }
        };
        Callable<String> rejectTask = () -> {
            authenticateAs(adminId, Role.ADMIN);
            b1.await(5, TimeUnit.SECONDS);
            try {
                adminAllocationService.rejectSelectedApplication(app1, adminId, "Concurrent reject");
                return "REJECTED";
            } catch (BusinessRuleException ex) {
                return "REJECTED_BY_LOCK";
            }
        };
        Future<String> r1 = pool.submit(approveTask);
        Future<String> r2 = pool.submit(rejectTask);
        List<String> outcomes = List.of(r1.get(10, TimeUnit.SECONDS), r2.get(10, TimeUnit.SECONDS));
        assertThat(outcomes).contains("REJECTED_BY_LOCK");
        assertThat(outcomes.stream().filter(s -> !s.equals("REJECTED_BY_LOCK")).count()).isEqualTo(1);

        // 2. Concurrent Double Approve on app2
        CyclicBarrier b2 = new CyclicBarrier(2);
        Callable<String> doubleApprove = () -> {
            authenticateAs(adminId, Role.ADMIN);
            b2.await(5, TimeUnit.SECONDS);
            try {
                adminAllocationService.approveSelectedApplication(app2, adminId, "Double approve");
                return "OK";
            } catch (BusinessRuleException ex) {
                return "FAIL";
            }
        };
        Future<String> d1 = pool.submit(doubleApprove);
        Future<String> d2 = pool.submit(doubleApprove);
        List<String> dOutcomes = List.of(d1.get(10, TimeUnit.SECONDS), d2.get(10, TimeUnit.SECONDS));
        pool.shutdown();

        assertThat(dOutcomes).containsExactlyInAnyOrder("OK", "FAIL");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, app2))
                .isEqualTo("APPROVED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE app_id = ?", String.class, app2))
                .isEqualTo("ACTIVE");
    }
}
