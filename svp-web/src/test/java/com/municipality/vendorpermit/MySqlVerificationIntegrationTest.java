package com.municipality.vendorpermit;

import com.municipality.vendorpermit.config.VerificationProperties;
import com.municipality.vendorpermit.dto.VendorRegistrationDto;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.JdbcRegistrationService;
import com.municipality.vendorpermit.service.PeerVouchService;
import com.municipality.vendorpermit.service.VendorVerificationService;
import com.svp.model.EligibilityResult;
import com.svp.service.EligibilityService;
import com.svp.util.Db;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Types;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MySqlCiTestDatabaseGuard.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("mysql-test")
@EnabledIfEnvironmentVariable(named = "SVP_CI_DB_PASSWORD", matches = ".+")
class MySqlVerificationIntegrationTest {

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private JdbcRegistrationService registrationService;
    @Autowired private PeerVouchService peerVouchService;
    @Autowired private VendorVerificationService verificationService;
    @Autowired private VerificationProperties props;
    @Autowired private MockMvc mockMvc;

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        props.setAutoVerifyEnabled(true);
        props.setMinPeerVouches(2);
        props.setRequireIdNumber(true);
        props.setRequirePhoto(true);
        props.setRequireLocation(true);
        props.setAllowAssistedDirectVerify(false);

        jdbcTemplate.update("DELETE FROM audit_log WHERE entity_type IN ('VENDOR_REGISTRATION','VENDOR_VOUCH','VENDOR_VERIFICATION') AND entity_id > 7");
        jdbcTemplate.update("DELETE FROM users WHERE phone LIKE '977770%' OR email LIKE 'ver_test_%@svp.local'");
    }

    private long createVerifiedPeer(String suffix, String phone) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, 'hash', 'VENDOR', 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "Verified Peer " + suffix);
            ps.setString(2, "ver_test_peer_" + suffix + "@svp.local");
            ps.setString(3, phone);
            return ps;
        }, kh);
        long id = kh.getKey().longValue();
        jdbcTemplate.update(
                "INSERT INTO vendor_profile (vendor_id, vendor_code, phone, category, id_number, ward, photo_data, verification, review_state) VALUES (?, ?, ?, 'Food & beverages', ?, 'Ward 1', ?, 'VERIFIED', 'STAFF_VERIFIED')",
                id, "VND-PEER-" + suffix, phone, "ID-PEER-" + suffix, new byte[]{1, 2, 3});
        return id;
    }

    private long createStaffUser(String suffix, String phone, String authority) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, 'hash', 'ADMIN', 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, authority + " " + suffix);
            ps.setString(2, "ver_test_staff_" + suffix + "@svp.local");
            ps.setString(3, phone);
            return ps;
        }, kh);
        long id = kh.getKey().longValue();
        jdbcTemplate.update("INSERT INTO user_role_assignments (user_id, authority) VALUES (?, ?)", id, authority);
        return id;
    }

    private VendorRegistrationDto completeDto(String phone, String idNumber) {
        VendorRegistrationDto dto = new VendorRegistrationDto();
        dto.setName("Test Applicant");
        dto.setPhone(phone);
        dto.setPin("1234");
        dto.setConfirmPin("1234");
        dto.setCategory(VendorCategory.FOOD);
        dto.setIdNumber(idNumber);
        dto.setWard("Ward 1");
        dto.setPhotoData(new byte[]{10, 20, 30});
        dto.setPhotoContentType("image/jpeg");
        return dto;
    }

    private CustomUserDetails staffPrincipal(long id, Role role) {
        User u = new User("Staff", "ver_test_staff@svp.local", "9777700099", "hash", role);
        u.setId(id);
        return new CustomUserDetails(u, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())), role);
    }

    private void authenticateAs(long id, Role role) {
        CustomUserDetails principal = staffPrincipal(id, role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    // --- AUTOMATIC VERIFICATION & RISK FLAGS ---

    @Test
    void autoVerificationProgressionFromZeroToOneToTwoToThreeVouches() throws Exception {
        long peer1 = createVerifiedPeer("A1", "9777700001");
        long peer2 = createVerifiedPeer("A2", "9777700002");
        long peer3 = createVerifiedPeer("A3", "9777700003");

        Vendor applicant = registrationService.registerVendor(completeDto("9777700010", "GOV-AUTO-1"), null);
        long appId = applicant.getId();

        // 0 vouches -> PENDING / NEW
        var r0 = verificationService.evaluateVendor(appId, null, "TEST");
        assertThat(r0.verification()).isEqualTo("PENDING");
        assertThat(r0.reviewState()).isEqualTo("NEW");

        // P1 EligibilityService blocks PENDING vendor
        try (Connection c = Db.get()) {
            EligibilityResult elig = EligibilityService.check(c, (int) appId, 1);
            assertThat(elig.eligible()).isFalse();
            assertThat(elig.reasonCode()).isEqualTo("VENDOR_NOT_VERIFIED");
        }

        // 1 valid vouch -> still PENDING / NEW
        var r1 = peerVouchService.vouchForVendor(peer1, applicant.getVendorCode(), (int) peer1);
        assertThat(r1.validVouches()).isEqualTo(1);
        assertThat(r1.verification()).isEqualTo("PENDING");
        assertThat(r1.reviewState()).isEqualTo("NEW");

        // 2 valid vouches -> VERIFIED / AUTO_VERIFIED
        var r2 = peerVouchService.vouchForVendor(peer2, applicant.getVendorCode(), (int) peer2);
        assertThat(r2.validVouches()).isEqualTo(2);
        assertThat(r2.verification()).isEqualTo("VERIFIED");
        assertThat(r2.reviewState()).isEqualTo("AUTO_VERIFIED");

        // P1 EligibilityService now accepts VERIFIED vendor
        try (Connection c = Db.get()) {
            EligibilityResult elig = EligibilityService.check(c, (int) appId, 1);
            assertThat(elig.eligible()).isTrue();
        }

        // 3rd vouch preserves VERIFIED
        var r3 = peerVouchService.vouchForVendor(peer3, applicant.getVendorCode(), (int) peer3);
        assertThat(r3.verification()).isEqualTo("VERIFIED");
    }

    @Test
    void missingDocsDuplicateIdAndUnresolvedRiskFlagBlockAutoVerification() {
        long peer1 = createVerifiedPeer("B1", "9777700004");
        long peer2 = createVerifiedPeer("B2", "9777700005");

        // Missing ID, photo, location -> FLAGGED_FOR_REVIEW even after 2 vouches
        VendorRegistrationDto incomplete = new VendorRegistrationDto();
        incomplete.setName("Incomplete Vendor");
        incomplete.setPhone("9777700011");
        incomplete.setPin("1234");
        incomplete.setConfirmPin("1234");
        incomplete.setCategory(VendorCategory.FOOD);
        Vendor vInc = registrationService.registerVendor(incomplete, null);

        var res = peerVouchService.vouchForVendor(peer1, vInc.getVendorCode(), (int) peer1);
        res = peerVouchService.vouchForVendor(peer2, vInc.getVendorCode(), (int) peer2);
        assertThat(res.verification()).isEqualTo("PENDING");
        assertThat(res.reviewState()).isEqualTo("FLAGGED_FOR_REVIEW");
        assertThat(res.riskFlags()).contains("MISSING_ID_NUMBER", "MISSING_PHOTO", "MISSING_LOCATION");

        // Duplicate ID conflict -> FLAGGED_FOR_REVIEW even with complete docs and 2 vouches
        Vendor vDupId = registrationService.registerVendor(completeDto("9777700012", "ID-PEER-B1"), null);
        res = peerVouchService.vouchForVendor(peer1, vDupId.getVendorCode(), (int) peer1);
        res = peerVouchService.vouchForVendor(peer2, vDupId.getVendorCode(), (int) peer2);
        assertThat(res.verification()).isEqualTo("PENDING");
        assertThat(res.reviewState()).isEqualTo("FLAGGED_FOR_REVIEW");
        assertThat(res.riskFlags()).contains("DUPLICATE_ID_CONFLICT");

        // Unresolved manual risk flag blocks auto-verify
        Vendor vManualFlag = registrationService.registerVendor(completeDto("9777700013", "GOV-UNIQ-13"), null);
        jdbcTemplate.update("UPDATE vendor_profile SET risk_flags = 'MANUAL_INVESTIGATION', review_state = 'FLAGGED_FOR_REVIEW' WHERE vendor_id = ?", vManualFlag.getId());
        res = peerVouchService.vouchForVendor(peer1, vManualFlag.getVendorCode(), (int) peer1);
        res = peerVouchService.vouchForVendor(peer2, vManualFlag.getVendorCode(), (int) peer2);
        assertThat(res.verification()).isEqualTo("PENDING");
        assertThat(res.reviewState()).isEqualTo("FLAGGED_FOR_REVIEW");
        assertThat(res.riskFlags()).contains("MANUAL_INVESTIGATION");
    }

    @Test
    void autoVerifyDisabledAndRejectedVendorCannotBeAutoVerified() {
        long peer1 = createVerifiedPeer("C1", "9777700006");
        long peer2 = createVerifiedPeer("C2", "9777700007");
        long adminId = createStaffUser("C_ADM", "9777700008", "ADMIN");

        props.setAutoVerifyEnabled(false);
        Vendor v = registrationService.registerVendor(completeDto("9777700014", "GOV-DIS-14"), null);
        peerVouchService.vouchForVendor(peer1, v.getVendorCode(), (int) peer1);
        var res = peerVouchService.vouchForVendor(peer2, v.getVendorCode(), (int) peer2);
        assertThat(res.verification()).isEqualTo("PENDING");
        assertThat(res.reviewState()).isEqualTo("NEW");

        // Reject vendor, re-enable auto-verify, re-evaluate -> remains REJECTED
        authenticateAs(adminId, Role.ADMIN);
        verificationService.staffReject(v.getId(), adminId, "Fraudulent documentation");
        SecurityContextHolder.clearContext();
        props.setAutoVerifyEnabled(true);
        var afterReject = verificationService.evaluateVendor(v.getId(), null, "RECHECK");
        assertThat(afterReject.verification()).isEqualTo("REJECTED");
        assertThat(afterReject.reviewState()).isEqualTo("STAFF_REJECTED");
    }

    // --- PEER VOUCHING & CONCURRENCY ---

    @Test
    void peerVouchValidationAndConcurrentDuplicateProtection() throws Exception {
        long peer1 = createVerifiedPeer("D1", "9777700021");
        long peer2 = createVerifiedPeer("D2", "9777700022");
        long adminId = createStaffUser("D_ADM", "9777700023", "ADMIN");

        Vendor pendingVendor = registrationService.registerVendor(completeDto("9777700024", "GOV-D24"), null);
        Vendor target = registrationService.registerVendor(completeDto("9777700025", "GOV-D25"), null);
        Vendor rejectedVendor = registrationService.registerVendor(completeDto("9777700026", "GOV-D26"), null);
        authenticateAs(adminId, Role.ADMIN);
        verificationService.staffReject(rejectedVendor.getId(), adminId, "Invalid ID");
        SecurityContextHolder.clearContext();

        // Self-vouch rejected
        assertThatThrownBy(() -> peerVouchService.vouchForVendor(peer1, "VND-PEER-D1", (int) peer1))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("yourself");

        // Pending and Rejected vendors cannot vouch
        assertThatThrownBy(() -> peerVouchService.vouchForVendor(pendingVendor.getId(), target.getVendorCode(), pendingVendor.getId().intValue()))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("verified vendors");
        assertThatThrownBy(() -> peerVouchService.vouchForVendor(rejectedVendor.getId(), target.getVendorCode(), rejectedVendor.getId().intValue()))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("verified vendors");

        // Duplicate vouch rejected
        peerVouchService.vouchForVendor(peer1, target.getVendorCode(), (int) peer1);
        assertThatThrownBy(() -> peerVouchService.vouchForVendor(peer1, target.getVendorCode(), (int) peer1))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("already vouched");

        // Concurrent duplicate vouch from peer2 -> exactly 1 succeeds, 1 fails
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<String> task = () -> {
            barrier.await();
            try {
                peerVouchService.vouchForVendor(peer2, target.getVendorCode(), (int) peer2);
                return "OK";
            } catch (BusinessRuleException ex) {
                return "REJECTED";
            }
        };
        Future<String> f1 = pool.submit(task);
        Future<String> f2 = pool.submit(task);
        List<String> results = List.of(f1.get(), f2.get());
        pool.shutdown();

        assertThat(results).containsExactlyInAnyOrder("OK", "REJECTED");
        assertThat(verificationService.countValidVouches(target.getId())).isEqualTo(2);
    }

    @Test
    void concurrentMutualVouchBetweenVerifiedVendorsDoesNotDeadlock() throws Exception {
        long vendorA = createVerifiedPeer("MUT_A", "9777700041");
        long vendorB = createVerifiedPeer("MUT_B", "9777700042");

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<VendorVerificationService.VerificationOutcome> taskA = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return peerVouchService.vouchForVendor(vendorA, "VND-PEER-MUT_B", (int) vendorA);
        };
        Callable<VendorVerificationService.VerificationOutcome> taskB = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return peerVouchService.vouchForVendor(vendorB, "VND-PEER-MUT_A", (int) vendorB);
        };

        Future<VendorVerificationService.VerificationOutcome> fA = pool.submit(taskA);
        Future<VendorVerificationService.VerificationOutcome> fB = pool.submit(taskB);

        var outA = fA.get(10, TimeUnit.SECONDS);
        var outB = fB.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(outA.verification()).isEqualTo("VERIFIED");
        assertThat(outB.verification()).isEqualTo("VERIFIED");

        Integer vouchCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM vendor_vouches WHERE (voucher_vendor_id = ? AND target_vendor_id = ?) OR (voucher_vendor_id = ? AND target_vendor_id = ?)",
                Integer.class, vendorA, vendorB, vendorB, vendorA
        );
        assertThat(vouchCount).isEqualTo(2);

        Integer auditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'VENDOR_VOUCH' AND entity_id IN (?, ?)",
                Integer.class, vendorA, vendorB
        );
        assertThat(auditCount).isEqualTo(2);
    }

    @Test
    void adminCanApprovePendingVendorWithReasonAndAudit() throws Exception {
        long adminId = createStaffUser("ADM_APP", "9777700043", "ADMIN");
        Vendor pending = registrationService.registerVendor(completeDto("9777700044", "GOV-ADM-44"), null);

        mockMvc.perform(post("/admin/vendors/" + pending.getId() + "/verify")
                        .with(user(staffPrincipal(adminId, Role.ADMIN)))
                        .with(csrf())
                        .param("reason", "Admin verified complete stall documents"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/inspector/verification"))
                .andExpect(flash().attributeExists("successMessage"));

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT verification, review_state, verified_by_user_id, verification_notes FROM vendor_profile WHERE vendor_id = ?",
                pending.getId()
        );
        assertThat(row.get("verification")).isEqualTo("VERIFIED");
        assertThat(row.get("review_state")).isEqualTo("STAFF_VERIFIED");
        assertThat(((Number) row.get("verified_by_user_id")).longValue()).isEqualTo(adminId);
        assertThat(row.get("verification_notes")).isEqualTo("Admin verified complete stall documents");

        Map<String, Object> audit = jdbcTemplate.queryForMap(
                """
                SELECT old_status, new_status, actor_id, reason
                FROM audit_log
                WHERE entity_type = 'VENDOR_VERIFICATION' AND entity_id = ? AND new_status = 'VERIFIED'
                ORDER BY log_id DESC LIMIT 1
                """,
                pending.getId()
        );
        assertThat(audit.get("old_status")).isEqualTo("PENDING");
        assertThat(audit.get("new_status")).isEqualTo("VERIFIED");
        assertThat(((Number) audit.get("actor_id")).longValue()).isEqualTo(adminId);
        assertThat(audit.get("reason")).isEqualTo("Admin verified complete stall documents");
    }

    // --- STAFF REVIEW, VOLUNTEER RESTRICTION & AUDIT LOGGING ---

    @Test
    void staffReviewWorkflowAndVolunteerRestrictions() throws Exception {
        long adminId = createStaffUser("E_ADM", "9777700031", "ADMIN");
        long inspectorId = createStaffUser("E_INSP", "9777700032", "INSPECTOR");
        long volunteerId = createStaffUser("E_VOL", "9777700033", "VOLUNTEER");

        User volUser = new User("Vol", "ver_test_staff_E_VOL@svp.local", "9777700033", "hash", Role.VOLUNTEER);
        volUser.setId(volunteerId);

        // Assisted registration by VOLUNTEER records registered_by_user_id and stays PENDING
        Vendor v1 = registrationService.registerVendor(completeDto("9777700034", "GOV-E34"), volUser);
        Vendor v2 = registrationService.registerVendor(completeDto("9777700035", "GOV-E35"), volUser);
        Long regBy = jdbcTemplate.queryForObject(
                "SELECT registered_by_user_id FROM vendor_profile WHERE vendor_id = ?", Long.class, v1.getId());
        assertThat(regBy).isEqualTo(volunteerId);
        assertThat(jdbcTemplate.queryForObject("SELECT verification FROM vendor_profile WHERE vendor_id = ?", String.class, v1.getId()))
                .isEqualTo("PENDING");

        // Volunteer denied at HTTP layer (403) and service layer (AccessDeniedException)
        mockMvc.perform(post("/inspector/verification/" + v1.getId() + "/verify")
                        .with(user(staffPrincipal(volunteerId, Role.VOLUNTEER)))
                        .with(csrf())
                        .param("reason", "Attempted verify"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/admin/vendors/" + v1.getId() + "/reject")
                        .with(user(staffPrincipal(volunteerId, Role.VOLUNTEER)))
                        .with(csrf())
                        .param("reason", "Attempted reject"))
                .andExpect(status().isForbidden());

        authenticateAs(volunteerId, Role.VOLUNTEER);
        assertThatThrownBy(() -> verificationService.staffApprove(v1.getId(), volunteerId, "Note"))
                .isInstanceOf(AccessDeniedException.class);
        SecurityContextHolder.clearContext();

        // Missing reason rejected
        mockMvc.perform(post("/inspector/verification/" + v1.getId() + "/verify")
                        .with(user(staffPrincipal(inspectorId, Role.INSPECTOR)))
                        .with(csrf())
                        .param("reason", "   "))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));

        // Inspector approves v1 -> VERIFIED / STAFF_VERIFIED + audit_log
        mockMvc.perform(get("/inspector/verification")
                        .with(user(staffPrincipal(inspectorId, Role.INSPECTOR))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/inspector/verification/" + v1.getId() + "/verify")
                        .with(user(staffPrincipal(inspectorId, Role.INSPECTOR)))
                        .with(csrf())
                        .param("reason", "Field documents verified"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/inspector/verification"))
                .andExpect(flash().attributeExists("successMessage"));

        Map<String, Object> v1Row = jdbcTemplate.queryForMap(
                "SELECT verification, review_state, verified_by_user_id FROM vendor_profile WHERE vendor_id = ?", v1.getId());
        assertThat(v1Row.get("verification")).isEqualTo("VERIFIED");
        assertThat(v1Row.get("review_state")).isEqualTo("STAFF_VERIFIED");
        assertThat(((Number) v1Row.get("verified_by_user_id")).longValue()).isEqualTo(inspectorId);

        // Admin rejects v2 -> REJECTED / STAFF_REJECTED, then cannot approve v2 via ordinary endpoint
        mockMvc.perform(post("/admin/vendors/" + v2.getId() + "/reject")
                        .with(user(staffPrincipal(adminId, Role.ADMIN)))
                        .with(csrf())
                        .param("reason", "Invalid stall address"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        mockMvc.perform(post("/admin/vendors/" + v2.getId() + "/verify")
                        .with(user(staffPrincipal(adminId, Role.ADMIN)))
                        .with(csrf())
                        .param("reason", "Try override"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));

        Integer v1Audits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'VENDOR_VERIFICATION' AND entity_id = ? AND new_status = 'VERIFIED' AND actor_id = ?",
                Integer.class, v1.getId(), inspectorId);
        assertThat(v1Audits).isEqualTo(1);
    }
}
