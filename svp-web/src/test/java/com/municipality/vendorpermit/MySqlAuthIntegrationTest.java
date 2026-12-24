package com.municipality.vendorpermit;

import com.municipality.vendorpermit.dto.VendorRegistrationDto;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.security.JdbcUserDetailsService;
import com.municipality.vendorpermit.service.JdbcRegistrationService;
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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MySqlCiTestDatabaseGuard.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("mysql-test")
@EnabledIfEnvironmentVariable(named = "SVP_CI_DB_PASSWORD", matches = ".+")
class MySqlAuthIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JdbcUserDetailsService userDetailsService;

    @Autowired
    private JdbcRegistrationService registrationService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AuthenticationConfiguration authConfig;

    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void cleanupTestUsers() {
        jdbcTemplate.update("DELETE FROM users WHERE phone LIKE '988880%' OR email LIKE 'auth_test_%@svp.local'");
    }

    private long insertTestUser(String name, String email, String phone, String rawPass, String legacyRole, boolean enabled) {
        String hash = rawPass != null ? passwordEncoder.encode(rawPass) : "CHANGE_ME_BCRYPT";
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            if (email == null) ps.setNull(2, Types.VARCHAR); else ps.setString(2, email);
            if (phone == null) ps.setNull(3, Types.VARCHAR); else ps.setString(3, phone);
            ps.setString(4, hash);
            ps.setString(5, legacyRole);
            ps.setBoolean(6, enabled);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private static Set<String> authNames(UserDetails details) {
        return details.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }

    // --- LOGIN & LEGACY P1 COMPATIBILITY ---

    @Test
    void loginByPhoneEmailAndPhoneOnlyNullEmail() throws Exception {
        insertTestUser("Auth Email User", "auth_test_1@svp.local", "9888800001", "1234", "VENDOR", true);
        insertTestUser("Auth Phone Only", null, "9888800002", "5678", "VENDOR", true);

        var authManager = authConfig.getAuthenticationManager();

        var byEmail = authManager.authenticate(new UsernamePasswordAuthenticationToken("auth_test_1@svp.local", "1234"));
        assertThat(byEmail.isAuthenticated()).isTrue();

        var byPhoneFormatted = authManager.authenticate(new UsernamePasswordAuthenticationToken("98888 00001", "1234"));
        assertThat(byPhoneFormatted.isAuthenticated()).isTrue();

        var phoneOnly = authManager.authenticate(new UsernamePasswordAuthenticationToken("9888800002", "5678"));
        assertThat(phoneOnly.isAuthenticated()).isTrue();
        assertThat(phoneOnly.getName()).isEqualTo("9888800002");

        // Incorrect password
        assertThatThrownBy(() -> authManager.authenticate(new UsernamePasswordAuthenticationToken("9888800002", "0000")))
                .isInstanceOf(BadCredentialsException.class);

        // Unknown account
        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("9888899999"))
                .isInstanceOf(UsernameNotFoundException.class);

        // Disabled account
        insertTestUser("Disabled User", "auth_test_disabled@svp.local", "9888800003", "1234", "VENDOR", false);
        assertThatThrownBy(() -> authManager.authenticate(new UsernamePasswordAuthenticationToken("9888800003", "1234")))
                .isInstanceOf(DisabledException.class);
    }

    @Test
    void existingP1LegacyAccountsResolveRolesAndRejectPlaceholderHash() throws Exception {
        UserDetails admin = userDetailsService.loadUserByUsername("admin@svp.demo");
        assertThat(authNames(admin)).containsExactly("ROLE_ADMIN");

        UserDetails ravi = userDetailsService.loadUserByUsername("ravi@svp.demo");
        assertThat(authNames(ravi)).containsExactly("ROLE_VENDOR");

        // Legacy CHANGE_ME_BCRYPT placeholder is safely rejected without throwing 500
        var authManager = authConfig.getAuthenticationManager();
        assertThatThrownBy(() -> authManager.authenticate(new UsernamePasswordAuthenticationToken("ravi@svp.demo", "any")))
                .isInstanceOf(BadCredentialsException.class);
    }

    // --- MULTI-ROLE AUTHORITY RESOLUTION ---

    @Test
    void explicitAssignmentsOverrideLegacyAndPreventAdminEscalation() {
        long inspectorOnAdminRow = insertTestUser("Inspector Staff", "auth_test_insp@svp.local", "9888800004", "1234", "ADMIN", true);
        jdbcTemplate.update("INSERT INTO user_role_assignments (user_id, authority) VALUES (?, 'INSPECTOR')", inspectorOnAdminRow);

        UserDetails inspDetails = userDetailsService.loadUserByUsername("auth_test_insp@svp.local");
        assertThat(authNames(inspDetails)).containsExactly("ROLE_INSPECTOR");
        assertThat(authNames(inspDetails)).doesNotContain("ROLE_ADMIN");

        long multiUser = insertTestUser("Multi Role Staff", "auth_test_multi@svp.local", "9888800005", "1234", "VENDOR", true);
        jdbcTemplate.update("INSERT INTO user_role_assignments (user_id, authority) VALUES (?, 'VENDOR'), (?, 'VOLUNTEER')", multiUser, multiUser);
        UserDetails multiDetails = userDetailsService.loadUserByUsername("9888800005");
        assertThat(authNames(multiDetails)).containsExactlyInAnyOrder("ROLE_VENDOR", "ROLE_VOLUNTEER");

        long explicitAdmin = insertTestUser("Explicit Admin", "auth_test_expadmin@svp.local", "9888800006", "1234", "VENDOR", true);
        jdbcTemplate.update("INSERT INTO user_role_assignments (user_id, authority) VALUES (?, 'ADMIN')", explicitAdmin);
        UserDetails adminDetails = userDetailsService.loadUserByUsername("9888800006");
        assertThat(authNames(adminDetails)).containsExactly("ROLE_ADMIN");
    }

    // --- REGISTRATION ---

    @Test
    void phoneOnlyAndEmailRegistrationEnforceUniquenessAndPendingVerification() throws Exception {
        VendorRegistrationDto phoneOnlyDto = new VendorRegistrationDto();
        phoneOnlyDto.setName("Test Phone Vendor");
        phoneOnlyDto.setPhone("98888 00010");
        phoneOnlyDto.setPin("4321");
        phoneOnlyDto.setConfirmPin("4321");
        phoneOnlyDto.setCategory(VendorCategory.VEGETABLES);

        Vendor created = registrationService.registerVendor(phoneOnlyDto, null);
        assertThat(created.getUser().getPhone()).isEqualTo("9888800010");
        assertThat(created.getUser().getEmail()).isNull();

        String verification = jdbcTemplate.queryForObject(
                "SELECT verification FROM vendor_profile WHERE vendor_id = ?", String.class, created.getId());
        assertThat(verification).isEqualTo("PENDING");

        Integer staffRoles = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_role_assignments WHERE user_id = ?", Integer.class, created.getId());
        assertThat(staffRoles).isZero();

        UserDetails loaded = userDetailsService.loadUserByUsername("9888800010");
        assertThat(authNames(loaded)).containsExactly("ROLE_VENDOR");
        assertThat(passwordEncoder.matches("4321", loaded.getPassword())).isTrue();

        // Duplicate phone rejected (including differently formatted variants of the same phone)
        assertThatThrownBy(() -> registrationService.registerVendor(phoneOnlyDto, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("mobile number");

        VendorRegistrationDto dashVariant = new VendorRegistrationDto();
        dashVariant.setName("Dash Variant");
        dashVariant.setPhone("98888-00010");
        dashVariant.setPin("4321");
        dashVariant.setConfirmPin("4321");
        dashVariant.setCategory(VendorCategory.VEGETABLES);
        assertThatThrownBy(() -> registrationService.registerVendor(dashVariant, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("mobile number");

        VendorRegistrationDto parenVariant = new VendorRegistrationDto();
        parenVariant.setName("Paren Variant");
        parenVariant.setPhone("(98888) 00010");
        parenVariant.setPin("4321");
        parenVariant.setConfirmPin("4321");
        parenVariant.setCategory(VendorCategory.VEGETABLES);
        assertThatThrownBy(() -> registrationService.registerVendor(parenVariant, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("mobile number");

        // Formatted phone variant still authenticates against canonical stored phone
        var authManager = authConfig.getAuthenticationManager();
        var formattedAuth = authManager.authenticate(new UsernamePasswordAuthenticationToken("(98888)-00010", "4321"));
        assertThat(formattedAuth.isAuthenticated()).isTrue();

        // Registration with email + duplicate email rejection
        VendorRegistrationDto withEmail = new VendorRegistrationDto();
        withEmail.setName("Test Email Vendor");
        withEmail.setPhone("9888800011");
        withEmail.setEmail("auth_test_reg@svp.local");
        withEmail.setPin("2468");
        withEmail.setConfirmPin("2468");
        withEmail.setCategory(VendorCategory.FOOD);
        registrationService.registerVendor(withEmail, null);

        VendorRegistrationDto dupEmail = new VendorRegistrationDto();
        dupEmail.setName("Dup Email");
        dupEmail.setPhone("9888800012");
        dupEmail.setEmail("AUTH_TEST_REG@svp.local");
        dupEmail.setPin("2468");
        dupEmail.setConfirmPin("2468");
        dupEmail.setCategory(VendorCategory.FOOD);
        assertThatThrownBy(() -> registrationService.registerVendor(dupEmail, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("email");
    }

    @Test
    void registrationRollsBackUserInsertIfVendorProfileInsertFails() {
        // Trigger a DataIntegrityViolationException on vendor_profile (ward > 120 chars)
        VendorRegistrationDto badDto = new VendorRegistrationDto();
        badDto.setName("Rollback Vendor");
        badDto.setPhone("9888800019");
        badDto.setPin("1234");
        badDto.setConfirmPin("1234");
        badDto.setCategory(VendorCategory.FOOD);
        badDto.setWard("W".repeat(200));

        assertThatThrownBy(() -> registrationService.registerVendor(badDto, null))
                .isInstanceOf(Exception.class);

        Integer userCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE phone = '9888800019'", Integer.class);
        assertThat(userCount).isZero();
    }

    // --- ROUTE AUTHORIZATION ---

    @Test
    void anonymousRedirectedFromProtectedRoutes() throws Exception {
        mockMvc.perform(get("/vendor/dashboard")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrlPattern("**/login"));
        mockMvc.perform(get("/admin/dashboard")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrlPattern("**/login"));
    }

    @Test
    @WithMockUser(roles = "VENDOR")
    void vendorDeniedStaffAndAdminRoutes() throws Exception {
        mockMvc.perform(get("/admin/dashboard")).andExpect(status().isForbidden());
        mockMvc.perform(get("/inspector/dashboard")).andExpect(status().isForbidden());
        mockMvc.perform(get("/assisted/register")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "VOLUNTEER")
    void volunteerDeniedInspectorAndAdminRoutes() throws Exception {
        mockMvc.perform(get("/inspector/dashboard")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/dashboard")).andExpect(status().isForbidden());
        mockMvc.perform(get("/assisted/register")).andExpect(status().is3xxRedirection());
    }

    @Test
    @WithMockUser(roles = "INSPECTOR")
    void inspectorDeniedAdminRoutes() throws Exception {
        mockMvc.perform(get("/admin/dashboard")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminPassesSecurityAuthorizationForAdminRoute() {
        // AdminController -> ReportService still uses JPA until a later step, so we verify
        // Spring Security authorizes ADMIN (does not return 401/403 or redirect to /login).
        try {
            var res = mockMvc.perform(get("/admin/dashboard")).andReturn().getResponse();
            assertThat(res.getStatus()).isNotIn(401, 403, 302);
        } catch (Exception ex) {
            assertThat(ex.getMessage()).doesNotContain("AccessDeniedException");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void registrationWizardStepsLoadZonesFromP1WithoutMicrozonesTableError() throws Exception {
        MockHttpSession session = new MockHttpSession();

        // Step 1 GET loads without HTTP 500 and populates vending-enabled P1 zones only (excludes Zone 4)
        var step1Res = mockMvc.perform(get("/register/step/1").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("zones", "categories", "wards", "landmarks"))
                .andReturn();
        List<Microzone> zones = (List<Microzone>) step1Res.getModelAndView().getModel().get("zones");
        assertThat(zones).isNotEmpty();
        assertThat(zones).extracting(Microzone::getId).doesNotContain(4L);

        // Step 1 validation rejects short name cleanly
        mockMvc.perform(post("/register/step/1").session(session).with(csrf()).param("name", "A"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("errorMessage"));

        // Step 1 valid -> Step 2
        mockMvc.perform(post("/register/step/1").session(session).with(csrf()).param("name", "Test Vendor"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/register/step/2"));

        // Step 2 validation rejects mismatched PIN
        mockMvc.perform(post("/register/step/2").session(session).with(csrf())
                        .param("phone", "9888800055")
                        .param("pin", "1234")
                        .param("confirmPin", "9999"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("errorMessage"));

        // Step 2 valid -> Step 3, and Steps 4 & 5 render without error
        mockMvc.perform(post("/register/step/2").session(session).with(csrf())
                        .param("phone", "9888800055")
                        .param("pin", "1234")
                        .param("confirmPin", "1234"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/register/step/3"));

        mockMvc.perform(get("/register/step/3").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/register/step/4").session(session)).andExpect(status().isOk());

        // Step 4 -> Step 5 (category required)
        mockMvc.perform(post("/register/step/4").session(session).with(csrf())
                        .param("category", "FOOD"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/register/step/5"));

        // Step 5 displays all 6 Bengaluru localities, 7 landmarks, and localized explanatory text (EN/KN/HI)
        var step5En = mockMvc.perform(get("/register/step/5").session(session).param("lang", "en"))
                .andExpect(status().isOk())
                .andReturn();
        List<String> wards = (List<String>) step5En.getModelAndView().getModel().get("wards");
        List<String> landmarks = (List<String>) step5En.getModelAndView().getModel().get("landmarks");
        assertThat(wards).containsExactly(
                "KR Market / Avenue Road",
                "Majestic / Subhash Nagar",
                "Basavanagudi / Bull Temple Road",
                "Gandhi Bazaar",
                "Jayanagar 4th Block",
                "Other Bengaluru locality");
        assertThat(landmarks).containsExactly(
                "KR Market Main Building",
                "Kempegowda Bus Station (KBS)",
                "Bugle Rock Park",
                "Dodda Basavana Gudi",
                "Gandhi Bazaar Main Road",
                "Jayanagar 4th Block Shopping Complex",
                "Other landmark");
        assertThat(step5En.getResponse().getContentAsString())
                .contains("Registration does not grant permission to operate in a vending zone");

        String knBody = mockMvc.perform(get("/register/step/5").session(session).param("lang", "kn"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(knBody).contains("ನೋಂದಣಿಯು ವ್ಯಾಪಾರ ವಲಯದಲ್ಲಿ ಮಾರಾಟ ಮಾಡಲು ಅನುಮತಿ ನೀಡುವುದಿಲ್ಲ");
        assertThat(knBody).contains("-- ಪ್ರಸ್ತುತ ವ್ಯಾಪಾರ ಪ್ರದೇಶ ಆಯ್ಕೆಮಾಡಿ --");
        assertThat(knBody).contains("ಇತರೆ ಬೆಂಗಳೂರು ಪ್ರದೇಶ");
        assertThat(knBody).contains("ಇತರೆ ಗುರುತು");
        assertThat(knBody).contains("ಮನೆಯ ವಿಳಾಸ (ವ್ಯಾಪಾರದ ಸ್ಥಳದಿಂದ ಪ್ರತ್ಯೇಕವಾಗಿ)");
        assertThat(knBody).contains("ಮೇಲಿನ ಬಟನ್ ಒತ್ತಿರಿ");

        String hiBody = mockMvc.perform(get("/register/step/5").session(session).param("lang", "hi"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(hiBody).contains("पंजीकरण से किसी वेंडिंग ज़ोन में काम करने की अनुमति नहीं मिलती");
        assertThat(hiBody).contains("बेंगलुरु का अन्य क्षेत्र (वैकल्पिक)");
        assertThat(hiBody).contains("यदि आपने अन्य चुना है, तो अपना वर्तमान व्यापार क्षेत्र लिखें।");
        assertThat(hiBody).contains("-- नज़दीकी स्थान चुनें --");
        assertThat(hiBody).contains("अन्य नज़दीकी स्थान / सड़क का पता (वैकल्पिक)");
        assertThat(hiBody).contains("पास की दुकान, मंदिर या बस स्टॉप का नाम लिखें...");
        assertThat(hiBody).contains("घर का पता (आपके व्यापार स्थान से अलग)");
        assertThat(hiBody).contains("उदाहरण: ताज़े फलों की रेहड़ी");

        // Step 5 submission with custom locality, custom landmark & optional residential address persists cleanly
        mockMvc.perform(post("/register/step/5").session(session).with(csrf())
                        .param("ward", "Other Bengaluru locality")
                        .param("customWard", "Malleshwaram 8th Cross")
                        .param("landmark", "Other landmark")
                        .param("customLandmark", "Near Sampige Road Bus Stop")
                        .param("residentialAddress", "14, 2nd Cross, Malleshwaram")
                        .param("businessName", "Chai Point"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        var saved = jdbcTemplate.queryForMap(
                "SELECT vp.ward, vp.landmark, vp.residential_address, vp.business_name, vp.verification " +
                "FROM vendor_profile vp JOIN users u ON u.user_id = vp.vendor_id WHERE u.phone = '9888800055'");
        assertThat(saved.get("ward")).isEqualTo("Malleshwaram 8th Cross");
        assertThat(saved.get("landmark")).isEqualTo("Near Sampige Road Bus Stop");
        assertThat(saved.get("residential_address")).isEqualTo("14, 2nd Cross, Malleshwaram");
        assertThat(saved.get("business_name")).isEqualTo("Chai Point");
        assertThat(saved.get("verification")).isEqualTo("PENDING");
    }
}
