package com.municipality.vendorpermit;

import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.security.CustomUserDetails;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MySqlCiTestDatabaseGuard.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("mysql-test")
@EnabledIfEnvironmentVariable(named = "SVP_CI_DB_PASSWORD", matches = ".+")
class MySqlControllerIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM draw_log WHERE run_by IN (SELECT user_id FROM users WHERE phone LIKE '944440%')");
        jdbcTemplate.update("DELETE FROM audit_log WHERE actor_id IN (SELECT user_id FROM users WHERE phone LIKE '944440%')");
        jdbcTemplate.update("DELETE FROM users WHERE phone LIKE '944440%'");
        jdbcTemplate.update("DELETE FROM allocation_window WHERE name LIKE 'Ctrl Test Window%'");
    }

    private int createUser(String suffix, String phone, String role, String verification) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, 'hash', ?, 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "Ctrl " + role + " " + suffix);
            ps.setString(2, "ctrl_" + suffix + "@svp.local");
            ps.setString(3, phone);
            ps.setString(4, role);
            return ps;
        }, kh);
        int id = kh.getKey().intValue();
        if ("VENDOR".equals(role)) {
            jdbcTemplate.update(
                    "INSERT INTO vendor_profile (vendor_id, vendor_code, phone, category, verification, review_state) VALUES (?, ?, ?, 'Food & beverages', ?, 'STAFF_VERIFIED')",
                    id, "VND-C-" + suffix, phone, verification);
        }
        return id;
    }

    private int createWindow(String suffix) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO allocation_window (name, status, permit_start, permit_end) VALUES (?, 'OPEN', ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "Ctrl Test Window " + suffix);
            ps.setDate(2, Date.valueOf(LocalDate.now().plusDays(1)));
            ps.setDate(3, Date.valueOf(LocalDate.now().plusDays(180)));
            return ps;
        }, kh);
        return kh.getKey().intValue();
    }

    private CustomUserDetails principal(long id, Role role) {
        User u = new User("Ctrl User", "ctrl_" + id + "@svp.local", "9444400099", "hash", role);
        u.setId(id);
        return new CustomUserDetails(u, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())), role);
    }

    @Test
    void vendorApplicationSubmitAndOwnershipAndAdminDrawApproveCertificateFlow() throws Exception {
        int adminId = createUser("ADM", "9444400001", "ADMIN", null);
        int v1 = createUser("V1", "9444400002", "VENDOR", "VERIFIED");
        int v2 = createUser("V2", "9444400003", "VENDOR", "VERIFIED");
        int vPending = createUser("VP", "9444400004", "VENDOR", "PENDING");
        int winId = createWindow("1");

        // 1. Vendor views apply page
        mockMvc.perform(get("/vendor/apply").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk());

        // 2. Pending vendor rejected by P1 eligibility cleanly
        MockMultipartFile validPdf = new MockMultipartFile(
                "document", "stall.pdf", "application/pdf",
                "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n".getBytes(StandardCharsets.US_ASCII));

        mockMvc.perform(multipart("/vendor/apply")
                        .file(validPdf)
                        .with(user(principal(vPending, Role.VENDOR)))
                        .with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("preferredZoneId", "1")
                        .param("slotId", "1")
                        .param("shift", "MORNING")
                        .param("stallDetails", "Tea cart setup"))
                .andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM application WHERE vendor_id = ?", Integer.class, vPending))
                .isZero();

        // 3. Verified v1 submits atomically with ranked choices + stall_details + PDF
        mockMvc.perform(multipart("/vendor/apply")
                        .file(validPdf)
                        .with(user(principal(v1, Role.VENDOR)))
                        .with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("preferredZoneId", "1")
                        .param("slotId", "8")
                        .param("shift", "MORNING")
                        .param("slotId", "9")
                        .param("shift", "EVENING")
                        .param("stallDetails", "Fresh chai and snacks cart"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/vendor/applications"))
                .andExpect(flash().attributeExists("successMessage"));

        Long app1 = jdbcTemplate.queryForObject(
                "SELECT app_id FROM application WHERE vendor_id = ? AND window_id = ?", Long.class, v1, winId);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM application_choice WHERE app_id = ?", Integer.class, app1))
                .isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("SELECT stall_details FROM application WHERE app_id = ?", String.class, app1))
                .isEqualTo("Fresh chai and snacks cart");

        // 4. Cross-vendor file download & permit surrender denied
        mockMvc.perform(get("/files/applications/" + app1).with(user(principal(v2, Role.VENDOR))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/files/applications/" + app1).with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"));

        // 5. Vendor views applications & permit pages
        mockMvc.perform(get("/vendor/applications").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/vendor/permit").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk());

        // 6. Non-admin cannot execute draw or approve
        mockMvc.perform(post("/admin/draw").with(user(principal(v1, Role.VENDOR))).with(csrf())
                        .param("windowId", String.valueOf(winId)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/applications/" + app1 + "/approve").with(user(principal(v1, Role.INSPECTOR))).with(csrf())
                        .param("remarks", "No"))
                .andExpect(status().isForbidden());

        // 7. Admin views queue & runs P1 draw -> app1 becomes SELECTED + RESERVED
        mockMvc.perform(get("/admin/applications").param("windowId", String.valueOf(winId))
                        .with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/admin/draw").with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("seed", "123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/applications?windowId=" + winId))
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, app1))
                .isEqualTo("SELECTED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE app_id = ?", String.class, app1))
                .isEqualTo("RESERVED");

        // 8. RESERVED permit CANNOT download certificate
        mockMvc.perform(get("/permits/certificate/VND-C-V1").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isBadRequest());

        // 9. Admin approves app1 -> APPROVED + ACTIVE
        mockMvc.perform(post("/admin/applications/" + app1 + "/approve")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("remarks", "Verified and approved"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE app_id = ?", String.class, app1))
                .isEqualTo("ACTIVE");

        // 10. Cross-vendor certificate access denied
        mockMvc.perform(get("/permits/certificate/VND-C-V1").with(user(principal(v2, Role.VENDOR))))
                .andExpect(status().isForbidden());

        // 11. ACTIVE permit owner CAN download PDF certificate
        byte[] pdf = mockMvc.perform(get("/permits/certificate/VND-C-V1").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    void vendorSurrenderRulesAndWaitlistPromotion() throws Exception {
        int adminId = createUser("S_ADM", "9444400011", "ADMIN", null);
        int v1 = createUser("S_V1", "9444400012", "VENDOR", "VERIFIED");
        int v2 = createUser("S_V2", "9444400013", "VENDOR", "VERIFIED");
        int vWait = createUser("S_VW", "9444400014", "VENDOR", "VERIFIED");
        int winId = createWindow("Surrender");

        // Both v1 and vWait apply for the same slot 8 MORNING
        mockMvc.perform(multipart("/vendor/apply")
                        .with(user(principal(v1, Role.VENDOR))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("preferredZoneId", "1")
                        .param("slotId", "8")
                        .param("shift", "MORNING")
                        .param("stallDetails", "Cart A"))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(multipart("/vendor/apply")
                        .with(user(principal(vWait, Role.VENDOR))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("preferredZoneId", "1")
                        .param("slotId", "8")
                        .param("shift", "MORNING")
                        .param("stallDetails", "Cart B"))
                .andExpect(status().is3xxRedirection());

        // Admin executes draw -> one vendor gets SELECTED + RESERVED, the other WAITLISTED
        mockMvc.perform(post("/admin/draw").with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("seed", "42"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        Long holderAppId = jdbcTemplate.queryForObject(
                "SELECT app_id FROM application WHERE window_id = ? AND status = 'SELECTED'", Long.class, winId);
        int holderId = jdbcTemplate.queryForObject(
                "SELECT vendor_id FROM application WHERE app_id = ?", Integer.class, holderAppId);
        Long permitId = jdbcTemplate.queryForObject(
                "SELECT permit_id FROM permit WHERE app_id = ?", Long.class, holderAppId);

        Long waitAppId = jdbcTemplate.queryForObject(
                "SELECT app_id FROM application WHERE window_id = ? AND status = 'WAITLISTED'", Long.class, winId);
        int waiterId = jdbcTemplate.queryForObject(
                "SELECT vendor_id FROM application WHERE app_id = ?", Integer.class, waitAppId);

        // 1. Owner CANNOT surrender a RESERVED permit
        mockMvc.perform(post("/vendor/permit/" + permitId + "/surrender")
                        .with(user(principal(holderId, Role.VENDOR))).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/vendor/permit"))
                .andExpect(flash().attributeExists("errorMessage"));

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE permit_id = ?", String.class, permitId))
                .isEqualTo("RESERVED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, waitAppId))
                .isEqualTo("WAITLISTED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'PERMIT' AND entity_id = ? AND new_status = 'CANCELLED'",
                Integer.class, permitId)).isZero();

        // 2. Admin approves holderAppId -> permit becomes ACTIVE
        mockMvc.perform(post("/admin/applications/" + holderAppId + "/approve")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("remarks", "Approved for surrender test"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE permit_id = ?", String.class, permitId))
                .isEqualTo("ACTIVE");

        // 3. Another vendor (v2) CANNOT surrender holderId's ACTIVE permit
        mockMvc.perform(post("/vendor/permit/" + permitId + "/surrender")
                        .with(user(principal(v2, Role.VENDOR))).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE permit_id = ?", String.class, permitId))
                .isEqualTo("ACTIVE");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, waitAppId))
                .isEqualTo("WAITLISTED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'PERMIT' AND entity_id = ? AND new_status = 'CANCELLED'",
                Integer.class, permitId)).isZero();

        // 4. Owner CAN surrender their own ACTIVE permit -> CANCELLED + audit + promotes waiterId on slot 8 MORNING
        mockMvc.perform(post("/vendor/permit/" + permitId + "/surrender")
                        .with(user(principal(holderId, Role.VENDOR))).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/vendor/permit"))
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE permit_id = ?", String.class, permitId))
                .isEqualTo("CANCELLED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'PERMIT' AND entity_id = ? AND old_status = 'ACTIVE' AND new_status = 'CANCELLED' AND actor_id = ?",
                Integer.class, permitId, holderId)).isEqualTo(1);

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, waitAppId))
                .isEqualTo("SELECTED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM waitlist WHERE app_id = ?", String.class, waitAppId))
                .isEqualTo("PROMOTED");
        var promotedPermit = jdbcTemplate.queryForMap(
                "SELECT vendor_id, slot_id, shift, status FROM permit WHERE app_id = ?", waitAppId);
        assertThat(((Number) promotedPermit.get("vendor_id")).intValue()).isEqualTo(waiterId);
        assertThat(((Number) promotedPermit.get("slot_id")).intValue()).isEqualTo(8);
        assertThat(promotedPermit.get("shift")).isEqualTo("MORNING");
        assertThat(promotedPermit.get("status")).isEqualTo("RESERVED");

        // 5. Surrendering an already CANCELLED permit is rejected without additional audit entries
        mockMvc.perform(post("/vendor/permit/" + permitId + "/surrender")
                        .with(user(principal(holderId, Role.VENDOR))).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/vendor/permit"))
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'PERMIT' AND entity_id = ? AND new_status = 'CANCELLED'",
                Integer.class, permitId)).isEqualTo(1);
    }

    @Test
    void adminRejectOverrideRevokeDuplicateDrawAndCsrfFlow() throws Exception {
        int adminId = createUser("E2E_ADM", "9444400021", "ADMIN", null);
        int v1 = createUser("E2E_V1", "9444400022", "VENDOR", "VERIFIED");
        int v2 = createUser("E2E_V2", "9444400023", "VENDOR", "VERIFIED");
        int winId = createWindow("E2EAdmin");

        // 1. CSRF missing on POST -> 403 Forbidden
        mockMvc.perform(post("/admin/draw")
                        .with(user(principal(adminId, Role.ADMIN)))
                        .param("windowId", String.valueOf(winId)))
                .andExpect(status().isForbidden());

        // 2. Two vendors apply for slot 8 MORNING
        for (int vid : List.of(v1, v2)) {
            mockMvc.perform(multipart("/vendor/apply")
                            .with(user(principal(vid, Role.VENDOR))).with(csrf())
                            .param("windowId", String.valueOf(winId))
                            .param("preferredZoneId", "1")
                            .param("slotId", "8")
                            .param("shift", "MORNING")
                            .param("stallDetails", "E2E Cart"))
                    .andExpect(status().is3xxRedirection());
        }

        // 3. First draw succeeds; duplicate draw is rejected via flash errorMessage
        mockMvc.perform(post("/admin/draw")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("seed", "99"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        mockMvc.perform(post("/admin/draw")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("seed", "99"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));

        Long selectedAppId = jdbcTemplate.queryForObject(
                "SELECT app_id FROM application WHERE window_id = ? AND status = 'SELECTED'", Long.class, winId);
        Long waitlistedAppId = jdbcTemplate.queryForObject(
                "SELECT app_id FROM application WHERE window_id = ? AND status = 'WAITLISTED'", Long.class, winId);

        // 4. Manual override moves RESERVED permit to slot 9 EVENING, keeps SELECTED, writes audit
        mockMvc.perform(post("/admin/applications/" + selectedAppId + "/override")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("newSlotId", "9")
                        .param("newShift", "EVENING")
                        .param("reason", "Accessibility relocation"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, selectedAppId))
                .isEqualTo("SELECTED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT slot_id FROM permit WHERE app_id = ? AND status = 'RESERVED'", Integer.class, selectedAppId))
                .isEqualTo(9);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'ALLOCATION_OVERRIDE' AND entity_id = ? AND actor_id = ? AND reason LIKE '%Accessibility relocation%'",
                Integer.class, selectedAppId, adminId)).isEqualTo(1);

        // 5. Override back to slot 8 MORNING then reject -> cancels reserved permit & promotes waitlistedAppId
        mockMvc.perform(post("/admin/applications/" + selectedAppId + "/override")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("newSlotId", "8")
                        .param("newShift", "MORNING")
                        .param("reason", "Restore original slot"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        mockMvc.perform(post("/admin/applications/" + selectedAppId + "/reject")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("reason", "Incomplete compliance check"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, selectedAppId))
                .isEqualTo("REJECTED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM application WHERE app_id = ?", String.class, waitlistedAppId))
                .isEqualTo("SELECTED");

        // 6. Admin approves promoted application -> ACTIVE, views /admin/permits, then revokes via POST /admin/permits/{id}/revoke
        mockMvc.perform(post("/admin/applications/" + waitlistedAppId + "/approve")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("remarks", "Approved promoted vendor"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        Long activePermitId = jdbcTemplate.queryForObject(
                "SELECT permit_id FROM permit WHERE app_id = ?", Long.class, waitlistedAppId);

        mockMvc.perform(get("/admin/permits").with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk());

        // Non-admin cannot revoke permit
        mockMvc.perform(post("/admin/permits/" + activePermitId + "/revoke")
                        .with(user(principal(v1, Role.VENDOR))).with(csrf())
                        .param("reason", "Unauthorized"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/admin/permits/" + activePermitId + "/revoke")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("reason", "Inspection violation"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM permit WHERE permit_id = ?", String.class, activePermitId))
                .isEqualTo("REVOKED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'PERMIT' AND entity_id = ? AND old_status = 'ACTIVE' AND new_status = 'REVOKED' AND actor_id = ?",
                Integer.class, activePermitId, adminId)).isEqualTo(1);
    }

    @Test
    void applyLocalizationShiftAvailabilityAndOccupiedRejection() throws Exception {
        int adminId = createUser("L_ADM", "9444400081", "ADMIN", null);
        int v1 = createUser("L_V1", "9444400082", "VENDOR", "VERIFIED");
        int v2 = createUser("L_V2", "9444400083", "VENDOR", "VERIFIED");
        int winId = createWindow("LocApply");

        // Occupy slot 8 MORNING via an active permit for v1
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-LOC-8M', ?, 8, 'MORNING', ?, ?, 'ACTIVE')",
                v1, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(120)));

        // Kannada & Hindi /vendor/apply render localized labels while keeping canonical values
        String knApply = mockMvc.perform(get("/vendor/apply").param("lang", "kn")
                        .with(user(principal(v2, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(knApply).contains("ಬೀದಿ ವ್ಯಾಪಾರ ಪರವಾನಗಿಗೆ ಅರ್ಜಿ ಸಲ್ಲಿಸಿ");
        assertThat(knApply).contains("value=\"MORNING\"");
        assertThat(knApply).contains("value=\"EVENING\"");
        assertThat(knApply).contains("ಕೆ.ಆರ್. ಮಾರ್ಕೆಟ್");

        String hiApply = mockMvc.perform(get("/vendor/apply").param("lang", "hi")
                        .with(user(principal(v2, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(hiApply).contains("स्ट्रीट वेंडिंग परमिट के लिए आवेदन करें");
        assertThat(hiApply).contains("के.आर. मार्केट");

        // Submitting an already-occupied slot (8 MORNING) is rejected with errorMessage
        var occRes = mockMvc.perform(multipart("/vendor/apply")
                        .with(user(principal(v2, Role.VENDOR))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("preferredZoneId", "1")
                        .param("slotId", "8")
                        .param("shift", "MORNING")
                        .param("stallDetails", "Cart"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(occRes.getModelAndView().getModel().get("errorMessage")).isNotNull();

        // Submitting a restricted zone (zoneId=4) is rejected with errorMessage
        var resZoneRes = mockMvc.perform(multipart("/vendor/apply")
                        .with(user(principal(v2, Role.VENDOR))).with(csrf())
                        .param("windowId", String.valueOf(winId))
                        .param("preferredZoneId", "4")
                        .param("slotId", "8")
                        .param("shift", "EVENING")
                        .param("stallDetails", "Cart"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(resZoneRes.getModelAndView().getModel().get("errorMessage")).isNotNull();

        // Localized vendor & admin pages render cleanly without Thymeleaf errors
        mockMvc.perform(get("/vendor/applications").param("lang", "kn").with(user(principal(v2, Role.VENDOR))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/vendor/permit").param("lang", "hi").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/admin/applications").param("lang", "kn").with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/admin/permits").param("lang", "hi").with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk());

        String knComplaints = mockMvc.perform(get("/vendor/complaints").param("lang", "kn")
                        .with(user(principal(v2, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(knComplaints).contains("value=\"COMPLAINT\"");
        assertThat(knComplaints).contains("value=\"APPEAL\"");
        assertThat(knComplaints).contains("ದೂರು");
        assertThat(knComplaints).contains("ಪರವಾನಗಿ / ಉಲ್ಲಂಘನೆ ಮೇಲ್ಮನವಿ");

        String hiComplaints = mockMvc.perform(get("/vendor/complaints").param("lang", "hi")
                        .with(user(principal(v2, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(hiComplaints).contains("value=\"COMPLAINT\"");
        assertThat(hiComplaints).contains("value=\"APPEAL\"");
        assertThat(hiComplaints).contains("शिकायत");
        assertThat(hiComplaints).contains("परमिट / उल्लंघन अपील");
    }

    @Test
    void permitVerificationLifecycleShiftAndInspectorFallback() throws Exception {
        int adminId = createUser("PV_ADM", "9444400091", "ADMIN", null);
        int inspId = createUser("PV_INSP", "9444400092", "ADMIN", null);
        int vActive = createUser("PV_ACT", "9444400093", "VENDOR", "VERIFIED");
        int vExpired = createUser("PV_EXP", "9444400094", "VENDOR", "VERIFIED");
        int vSurr = createUser("PV_SUR", "9444400095", "VENDOR", "VERIFIED");

        // 1. Active permit -> staff /verify/{vendorCode} shows VALID + MORNING shift; PDF generates cleanly
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-PV-ACT', ?, 8, 'MORNING', ?, ?, 'ACTIVE')",
                vActive, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(120)));
        Long activePermitId = jdbcTemplate.queryForObject(
                "SELECT permit_id FROM permit WHERE permit_number = 'SVP-PV-ACT'", Long.class);

        // Unauthenticated public /verify/{vendorCode} must NOT leak vendor/permit info
        String unauthVendorVerify = mockMvc.perform(get("/verify/VND-C-PV_ACT"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(unauthVendorVerify).contains("INVALID OR UNKNOWN PERMIT TOKEN");
        assertThat(unauthVendorVerify).doesNotContain("SVP-PV-ACT");

        // Authenticated staff /verify/{vendorCode} still works
        String activeVerify = mockMvc.perform(get("/verify/VND-C-PV_ACT")
                        .with(user(principal(inspId, Role.INSPECTOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(activeVerify).contains("VALID PERMIT");
        assertThat(activeVerify).contains("MORNING");
        assertThat(activeVerify).contains("SVP-PV-ACT");

        byte[] pdf = mockMvc.perform(get("/permits/certificate/VND-C-PV_ACT")
                        .with(user(principal(vActive, Role.VENDOR))))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        // Cross-vendor certificate access denied
        mockMvc.perform(get("/permits/certificate/VND-C-PV_ACT")
                        .with(user(principal(vExpired, Role.VENDOR))))
                .andExpect(status().isForbidden());

        // 2. Inspector manual lookup fallback + camera scanner UI present
        String inspHtml = mockMvc.perform(get("/inspector/dashboard")
                        .param("permitNumber", "SVP-PV-ACT")
                        .param("zoneId", "1")
                        .with(user(principal(inspId, Role.INSPECTOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(inspHtml).contains("SVP-PV-ACT");
        assertThat(inspHtml).contains("startQrScanBtn");

        // 3. Revoking active permit immediately updates /verify to SUSPENDED
        mockMvc.perform(post("/admin/permits/" + activePermitId + "/revoke")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("reason", "Phase A revocation check"))
                .andExpect(status().is3xxRedirection());

        String revokedVerify = mockMvc.perform(get("/verify/VND-C-PV_ACT")
                        .with(user(principal(inspId, Role.INSPECTOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(revokedVerify).contains("SUSPENDED / REVOKED");

        // 4. Expired permit -> /verify shows EXPIRED
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-PV-EXP', ?, 9, 'EVENING', ?, ?, 'EXPIRED')",
                vExpired, Date.valueOf(LocalDate.now().minusYears(1)), Date.valueOf(LocalDate.now().minusDays(2)));
        String expiredVerify = mockMvc.perform(get("/verify/VND-C-PV_EXP")
                        .with(user(principal(inspId, Role.INSPECTOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(expiredVerify).contains("EXPIRED PERMIT");
        assertThat(expiredVerify).contains("EVENING");

        // 5. Surrendered permit -> /verify shows SURRENDERED
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-PV-SUR', ?, 10, 'MORNING', ?, ?, 'ACTIVE')",
                vSurr, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(100)));
        Long surrPermitId = jdbcTemplate.queryForObject(
                "SELECT permit_id FROM permit WHERE permit_number = 'SVP-PV-SUR'", Long.class);

        mockMvc.perform(post("/vendor/permit/" + surrPermitId + "/surrender")
                        .with(user(principal(vSurr, Role.VENDOR))).with(csrf()))
                .andExpect(status().is3xxRedirection());

        String surrVerify = mockMvc.perform(get("/verify/VND-C-PV_SUR")
                        .with(user(principal(inspId, Role.INSPECTOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(surrVerify).contains("SURRENDERED");
    }

    @Autowired
    private com.municipality.vendorpermit.service.PermitTokenService permitTokenService;

    @Test
    void securePermitTokenVerificationLifecycleAndIsolation() throws Exception {
        int adminId = createUser("TK_ADM", "9444400101", "ADMIN", null);
        int v1 = createUser("TK_V1", "9444400102", "VENDOR", "VERIFIED");
        int v2 = createUser("TK_V2", "9444400103", "VENDOR", "VERIFIED");

        // 1. Active permit 1 + repeated PDF downloads keep same token & store only SHA-256 hash
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-TK-1', ?, 8, 'MORNING', ?, ?, 'ACTIVE')",
                v1, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(120)));
        Long p1Id = jdbcTemplate.queryForObject("SELECT permit_id FROM permit WHERE permit_number = 'SVP-TK-1'", Long.class);

        mockMvc.perform(get("/permits/certificate/VND-C-TK_V1").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"));

        String hash1 = jdbcTemplate.queryForObject("SELECT verification_token_hash FROM permit WHERE permit_id = ?", String.class, p1Id);
        assertThat(hash1).hasSize(64).matches("^[0-9a-f]{64}$");

        String token1a = permitTokenService.ensureTokenForPermit(p1Id);
        mockMvc.perform(get("/permits/certificate/VND-C-TK_V1").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk());
        String token1b = permitTokenService.ensureTokenForPermit(p1Id);
        assertThat(token1a).isEqualTo(token1b);
        assertThat(token1a).isNotEqualTo(hash1);

        // 2. Public /verify/p/{token} succeeds for valid token without exposing phone
        String validHtml = mockMvc.perform(get("/verify/p/" + token1a))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(validHtml).contains("VALID PERMIT");
        assertThat(validHtml).contains("SVP-TK-1");
        assertThat(validHtml).contains("MORNING");
        assertThat(validHtml).doesNotContain("9444400102");

        // 3. Invalid & unknown tokens return safe INVALID_TOKEN view
        String invalidHtml = mockMvc.perform(get("/verify/p/bad-short"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(invalidHtml).contains("INVALID OR UNKNOWN PERMIT TOKEN");

        String unknownHtml = mockMvc.perform(get("/verify/p/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(unknownHtml).contains("INVALID OR UNKNOWN PERMIT TOKEN");

        // 4. Token belonging to a different permit (v2) resolves strictly to v2's permit
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-TK-2', ?, 9, 'EVENING', ?, ?, 'ACTIVE')",
                v2, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(120)));
        Long p2Id = jdbcTemplate.queryForObject("SELECT permit_id FROM permit WHERE permit_number = 'SVP-TK-2'", Long.class);
        String token2 = permitTokenService.ensureTokenForPermit(p2Id);
        assertThat(token2).isNotEqualTo(token1a);

        String p2Html = mockMvc.perform(get("/verify/p/" + token2))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(p2Html).contains("SVP-TK-2").doesNotContain("SVP-TK-1");

        // 5. Revoking p1 immediately invalidates token1a -> SUSPENDED / REVOKED, even if v1 is reissued a new permit p3
        mockMvc.perform(post("/admin/permits/" + p1Id + "/revoke")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf())
                        .param("reason", "Token revocation test"))
                .andExpect(status().is3xxRedirection());

        String revokedHtml = mockMvc.perform(get("/verify/p/" + token1a))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(revokedHtml).contains("SUSPENDED / REVOKED");

        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-TK-3', ?, 10, 'MORNING', ?, ?, 'ACTIVE')",
                v1, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(180)));
        Long p3Id = jdbcTemplate.queryForObject("SELECT permit_id FROM permit WHERE permit_number = 'SVP-TK-3'", Long.class);
        String token3 = permitTokenService.ensureTokenForPermit(p3Id);
        assertThat(token3).isNotEqualTo(token1a);

        // Old token1a STILL reports SUSPENDED / REVOKED; new token3 reports VALID
        assertThat(mockMvc.perform(get("/verify/p/" + token1a)).andReturn().getResponse().getContentAsString())
                .contains("SUSPENDED / REVOKED");
        assertThat(mockMvc.perform(get("/verify/p/" + token3)).andReturn().getResponse().getContentAsString())
                .contains("VALID PERMIT").contains("SVP-TK-3");

        // 6. Surrendering p3 immediately updates token3 -> SURRENDERED
        mockMvc.perform(post("/vendor/permit/" + p3Id + "/surrender")
                        .with(user(principal(v1, Role.VENDOR))).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(mockMvc.perform(get("/verify/p/" + token3)).andReturn().getResponse().getContentAsString())
                .contains("SURRENDERED");

        // 7. Expired permit token -> EXPIRED PERMIT
        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-TK-EXP', ?, 11, 'MORNING', ?, ?, 'EXPIRED')",
                v1, Date.valueOf(LocalDate.now().minusYears(1)), Date.valueOf(LocalDate.now().minusDays(1)));
        Long pExpId = jdbcTemplate.queryForObject("SELECT permit_id FROM permit WHERE permit_number = 'SVP-TK-EXP'", Long.class);
        String tokenExp = permitTokenService.ensureTokenForPermit(pExpId);
        assertThat(mockMvc.perform(get("/verify/p/" + tokenExp)).andReturn().getResponse().getContentAsString())
                .contains("EXPIRED PERMIT");
    }
}
