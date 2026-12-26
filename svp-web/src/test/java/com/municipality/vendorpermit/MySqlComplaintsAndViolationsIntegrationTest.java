package com.municipality.vendorpermit;

import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Violation;
import com.municipality.vendorpermit.entity.enums.ComplaintStatus;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.security.CustomUserDetails;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MySqlCiTestDatabaseGuard.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("mysql-test")
@EnabledIfEnvironmentVariable(named = "SVP_CI_DB_PASSWORD", matches = ".+")
class MySqlComplaintsAndViolationsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM violations WHERE recorded_by_user_id IN (SELECT user_id FROM users WHERE phone LIKE '977770%')");
        jdbcTemplate.update("DELETE FROM audit_log WHERE actor_id IN (SELECT user_id FROM users WHERE phone LIKE '977770%')");
        jdbcTemplate.update("DELETE FROM users WHERE phone LIKE '977770%'");
    }

    private int createUser(String suffix, String phone, String role) {
        String baseRole = "ADMIN".equals(role) ? "ADMIN" : "VENDOR";
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, 'hash', ?, 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "CV " + role + " " + suffix);
            ps.setString(2, "cv_" + suffix + "@svp.local");
            ps.setString(3, phone);
            ps.setString(4, baseRole);
            return ps;
        }, kh);
        int id = kh.getKey().intValue();
        if ("VENDOR".equals(role)) {
            jdbcTemplate.update(
                    "INSERT INTO vendor_profile (vendor_id, vendor_code, phone, category, verification, review_state) VALUES (?, ?, ?, 'Food & beverages', 'VERIFIED', 'STAFF_VERIFIED')",
                    id, "VND-CV-" + suffix, phone);
        } else if ("INSPECTOR".equals(role) || "VOLUNTEER".equals(role)) {
            jdbcTemplate.update(
                    "INSERT INTO user_role_assignments (user_id, authority) VALUES (?, ?)",
                    id, role);
        }
        return id;
    }

    private CustomUserDetails principal(long id, Role role) {
        User u = new User("CV User", "cv_" + id + "@svp.local", "9777700099", "hash", role);
        u.setId(id);
        return new CustomUserDetails(u, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())), role);
    }

    @Test
    @SuppressWarnings("unchecked")
    void complaintsEndToEndOwnershipAdminResolutionAndAudit() throws Exception {
        int adminId = createUser("CADM", "9777700001", "ADMIN");
        int v1 = createUser("CV1", "9777700002", "VENDOR");
        int v2 = createUser("CV2", "9777700003", "VENDOR");

        // 1. Vendor v1 submits complaint -> initial status OPEN + audit log
        mockMvc.perform(post("/vendor/complaints")
                        .with(user(principal(v1, Role.VENDOR))).with(csrf())
                        .param("type", "COMPLAINT")
                        .param("subject", "Unauthorized fee demand")
                        .param("description", "Reported near Market Road entrance"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/vendor/complaints"))
                .andExpect(flash().attributeExists("successMessage"));

        Long cid = jdbcTemplate.queryForObject(
                "SELECT complaint_id FROM complaints WHERE vendor_id = ?", Long.class, v1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM complaints WHERE complaint_id = ?", String.class, cid))
                .isEqualTo("OPEN");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'COMPLAINT' AND entity_id = ? AND new_status = 'OPEN' AND actor_id = ?",
                Integer.class, cid, v1)).isEqualTo(1);

        // 2. Ownership: v1 sees complaint, v2 does NOT see v1's complaint
        var v1View = mockMvc.perform(get("/vendor/complaints").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn();
        List<?> v1List = (List<?>) v1View.getModelAndView().getModel().get("complaints");
        assertThat(v1List).hasSize(1);

        var v2View = mockMvc.perform(get("/vendor/complaints").with(user(principal(v2, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn();
        List<?> v2List = (List<?>) v2View.getModelAndView().getModel().get("complaints");
        assertThat(v2List).isEmpty();

        // 3. Non-admin cannot access /admin/complaints
        mockMvc.perform(get("/admin/complaints").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/complaints/" + cid + "/update")
                        .with(user(principal(v1, Role.VENDOR))).with(csrf())
                        .param("status", "RESOLVED"))
                .andExpect(status().isForbidden());

        // 4. Admin lists complaints & resolves with response -> RESOLVED + audit
        mockMvc.perform(get("/admin/complaints").with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true));

        mockMvc.perform(post("/admin/complaints/" + cid + "/update")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("status", "RESOLVED")
                        .param("adminResponse", "Investigated and resolved with ward officer."))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/complaints"))
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM complaints WHERE complaint_id = ?", String.class, cid))
                .isEqualTo("RESOLVED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT admin_response FROM complaints WHERE complaint_id = ?", String.class, cid))
                .isEqualTo("Investigated and resolved with ward officer.");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'COMPLAINT' AND entity_id = ? AND old_status = 'OPEN' AND new_status = 'RESOLVED' AND actor_id = ?",
                Integer.class, cid, adminId)).isEqualTo(1);

        // 5. Invalid transition (reopening RESOLVED -> OPEN) is rejected
        mockMvc.perform(post("/admin/complaints/" + cid + "/update")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("status", "OPEN"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM complaints WHERE complaint_id = ?", String.class, cid))
                .isEqualTo("RESOLVED");

        // 6. Invalid status rejected cleanly with errorMessage, leaving status RESOLVED
        mockMvc.perform(post("/admin/complaints/" + cid + "/update")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("status", "BOGUS_STATUS"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/complaints"))
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM complaints WHERE complaint_id = ?", String.class, cid))
                .isEqualTo("RESOLVED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void violationsEndToEndInspectorVendorAdminSecurityRollbackAndAudit() throws Exception {
        int adminId = createUser("VADM", "9777700011", "ADMIN");
        int inspectorId = createUser("VINS", "9777700012", "INSPECTOR");
        int volunteerId = createUser("VVOL", "9777700013", "VOLUNTEER");
        int v1 = createUser("VV1", "9777700014", "VENDOR");
        int v2 = createUser("VV2", "9777700015", "VENDOR");

        // Active valid permit for v1 on slot 8 MORNING (zone 1)
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-CV-ACT-1', ?, 8, 'MORNING', ?, ?, 'ACTIVE')",
                v1, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(180)));

        // Expired permit for v2 on slot 9 EVENING
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-CV-EXP-2', ?, 9, 'EVENING', ?, ?, 'EXPIRED')",
                v2, Date.valueOf(LocalDate.now().minusYears(1)), Date.valueOf(LocalDate.now().minusDays(2)));

        // 1. Volunteer CANNOT access inspector dashboard or record violations
        mockMvc.perform(get("/inspector/dashboard").with(user(principal(volunteerId, Role.VOLUNTEER))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/inspector/violations")
                        .with(user(principal(volunteerId, Role.VOLUNTEER))).with(csrf())
                        .param("permitNumber", "SVP-CV-ACT-1")
                        .param("inspectedZoneId", "1")
                        .param("violationType", "ENCROACHMENT")
                        .param("fineAmount", "50.00")
                        .param("remarks", "Unauthorized"))
                .andExpect(status().isForbidden());

        // 2. Inspector cannot access admin-only violation fine-status routes
        mockMvc.perform(get("/admin/violations").with(user(principal(inspectorId, Role.INSPECTOR))))
                .andExpect(status().isForbidden());

        // 3. Inspector lookup of valid permit works
        mockMvc.perform(get("/inspector/dashboard")
                        .param("permitNumber", "SVP-CV-ACT-1")
                        .param("zoneId", "1")
                        .with(user(principal(inspectorId, Role.INSPECTOR))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true))
                .andExpect(model().attributeExists("lookupResult"));

        // 4. Expired or non-existent permit rejected cleanly without inserting violation or audit
        mockMvc.perform(post("/inspector/violations")
                        .with(user(principal(inspectorId, Role.INSPECTOR))).with(csrf())
                        .param("permitNumber", "SVP-CV-EXP-2")
                        .param("inspectedZoneId", "1")
                        .param("violationType", "ENCROACHMENT")
                        .param("fineAmount", "50.00")
                        .param("remarks", "Expired permit"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("errorMessage"));

        mockMvc.perform(post("/inspector/violations")
                        .with(user(principal(inspectorId, Role.INSPECTOR))).with(csrf())
                        .param("permitNumber", "SVP-CV-ACT-1")
                        .param("inspectedZoneId", "999999")
                        .param("violationType", "ENCROACHMENT")
                        .param("fineAmount", "50.00")
                        .param("remarks", "Invalid zone"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("errorMessage"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM violations WHERE vendor_id IN (?, ?)", Integer.class, v1, v2)).isZero();

        // 5. Inspector records violation against ACTIVE permit -> UNPAID + audit
        mockMvc.perform(post("/inspector/violations")
                        .with(user(principal(inspectorId, Role.INSPECTOR))).with(csrf())
                        .param("permitNumber", "SVP-CV-ACT-1")
                        .param("inspectedZoneId", "1")
                        .param("violationType", "ENCROACHMENT")
                        .param("fineAmount", "75.00")
                        .param("remarks", "Extended beyond marked stall boundary"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/inspector/dashboard*"))
                .andExpect(flash().attributeExists("successMessage"));

        Long vid = jdbcTemplate.queryForObject(
                "SELECT violation_id FROM violations WHERE vendor_id = ?", Long.class, v1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT fine_status FROM violations WHERE violation_id = ?", String.class, vid))
                .isEqualTo("UNPAID");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'VIOLATION' AND entity_id = ? AND new_status = 'UNPAID' AND actor_id = ?",
                Integer.class, vid, inspectorId)).isEqualTo(1);

        // 6. Vendor ownership: v1 sees violation, v2 sees empty list
        var v1ViolView = mockMvc.perform(get("/vendor/violations").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn();
        List<Violation> v1Viols = (List<Violation>) v1ViolView.getModelAndView().getModel().get("violations");
        assertThat(v1Viols).hasSize(1);

        var v2ViolView = mockMvc.perform(get("/vendor/violations").with(user(principal(v2, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn();
        List<Violation> v2Viols = (List<Violation>) v2ViolView.getModelAndView().getModel().get("violations");
        assertThat(v2Viols).isEmpty();

        // 7. Admin views /admin/violations & updates fine status to PAID -> settled_at set + audit
        mockMvc.perform(get("/admin/violations").with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true));

        mockMvc.perform(post("/admin/violations/" + vid + "/fine-status")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("fineStatus", "PAID"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/violations"))
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT fine_status FROM violations WHERE violation_id = ?", String.class, vid))
                .isEqualTo("PAID");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT settled_at FROM violations WHERE violation_id = ?", Object.class, vid))
                .isNotNull();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'VIOLATION' AND entity_id = ? AND old_status = 'UNPAID' AND new_status = 'PAID' AND actor_id = ?",
                Integer.class, vid, adminId)).isEqualTo(1);
    }
}
