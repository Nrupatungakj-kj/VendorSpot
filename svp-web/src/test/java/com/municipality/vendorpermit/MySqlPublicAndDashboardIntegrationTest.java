package com.municipality.vendorpermit;

import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.CategoryDemandReaderService;
import com.municipality.vendorpermit.service.JdbcAllocationQueryService;
import com.municipality.vendorpermit.service.MarketOpportunityService;
import com.svp.model.SlotView;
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
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MySqlCiTestDatabaseGuard.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("mysql-test")
@EnabledIfEnvironmentVariable(named = "SVP_CI_DB_PASSWORD", matches = ".+")
class MySqlPublicAndDashboardIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM audit_log WHERE actor_id IN (SELECT user_id FROM users WHERE phone LIKE '955550%')");
        jdbcTemplate.update("DELETE FROM users WHERE phone LIKE '955550%'");
        jdbcTemplate.update("DELETE FROM allocation_window WHERE name LIKE 'Dash Test Window%'");
    }

    private int createUser(String suffix, String phone, String role) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, 'hash', ?, 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "Dash " + role + " " + suffix);
            ps.setString(2, "dash_" + suffix + "@svp.local");
            ps.setString(3, phone);
            ps.setString(4, role);
            return ps;
        }, kh);
        int id = kh.getKey().intValue();
        if ("VENDOR".equals(role)) {
            jdbcTemplate.update(
                    "INSERT INTO vendor_profile (vendor_id, vendor_code, phone, category, verification, review_state) VALUES (?, ?, ?, 'Food & beverages', 'VERIFIED', 'STAFF_VERIFIED')",
                    id, "VND-D-" + suffix, phone);
        }
        return id;
    }

    private int createWindow(String suffix) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO allocation_window (name, status, permit_start, permit_end) VALUES (?, 'OPEN', ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "Dash Test Window " + suffix);
            ps.setDate(2, Date.valueOf(LocalDate.now().plusDays(1)));
            ps.setDate(3, Date.valueOf(LocalDate.now().plusDays(180)));
            return ps;
        }, kh);
        return kh.getKey().intValue();
    }

    private CustomUserDetails principal(long id, Role role) {
        User u = new User("Dash User", "dash_" + id + "@svp.local", "9555500099", "hash", role);
        u.setId(id);
        return new CustomUserDetails(u, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())), role);
    }

    @Test
    @SuppressWarnings("unchecked")
    void publicRoutesDashboardsReportsAndReadOnlyGuarantee() throws Exception {
        int adminId = createUser("ADM", "9555500001", "ADMIN");
        int v1 = createUser("V1", "9555500002", "VENDOR");
        int v2 = createUser("V2", "9555500003", "VENDOR");
        int winId = createWindow("1");

        // Create an application + past-due ACTIVE permit (must NOT be mutated by GET routes),
        // plus a RESERVED permit, EXPIRED permit, and REVOKED permit to test lifecycle breakdown.
        KeyHolder appKh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO application (vendor_id, window_id, preferred_zone_id, status) VALUES (?, ?, 1, 'APPROVED')",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setInt(1, v1);
            ps.setInt(2, winId);
            return ps;
        }, appKh);
        long app1 = appKh.getKey().longValue();

        KeyHolder permitKh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status, app_id) VALUES (?, ?, 10, 'MORNING', ?, ?, 'ACTIVE', ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "SVP-D-PAST-1");
            ps.setInt(2, v1);
            ps.setDate(3, Date.valueOf(LocalDate.now().minusYears(1)));
            ps.setDate(4, Date.valueOf(LocalDate.now().minusDays(1)));
            ps.setLong(5, app1);
            return ps;
        }, permitKh);
        long pastDueActivePermitId = permitKh.getKey().longValue();

        jdbcTemplate.update(
                "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-D-RES-2', ?, 9, 'EVENING', ?, ?, 'RESERVED')",
                v2, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(90)));

        jdbcTemplate.update(
                "INSERT INTO complaints (vendor_id, type, subject, description, status) VALUES (?, 'APPEAL', 'Test complaint', 'Details', 'OPEN')",
                v1);

        // 1. Public routes (GET /, /zones, /zones/map)
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true))
                .andExpect(model().attributeExists("stats", "zones", "occupancyMap"));

        mockMvc.perform(get("/zones"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true))
                .andExpect(model().attributeExists("zones", "occupancyMap"));

        mockMvc.perform(get("/zones/map").param("zoneId", "1"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true))
                .andExpect(model().attributeExists("zones", "occupancyMap"));

        // 2. Vendor dashboard: own data loaded, non-vendor forbidden
        mockMvc.perform(get("/vendor/dashboard").with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/vendor/dashboard").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true))
                .andExpect(model().attribute("complaintCount", 1))
                .andExpect(model().attribute("violationCount", 0))
                .andExpect(model().attributeExists("vendor", "activePermit", "applications"));

        // 3. Admin dashboard & reports: role-protected + accurate breakdown
        mockMvc.perform(get("/admin/dashboard").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/reports").with(user(principal(v1, Role.VENDOR))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/dashboard").with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true))
                .andExpect(model().attributeExists("stats", "zoneRows", "pendingApplications"));

        var reportResult = mockMvc.perform(get("/admin/reports").with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true))
                .andExpect(model().attributeExists("stats", "zoneRows", "categoryRows"))
                .andReturn();

        Map<String, Object> stats = (Map<String, Object>) reportResult.getModelAndView().getModel().get("stats");
        assertThat(((Number) stats.get("activePermits")).longValue()).isGreaterThanOrEqualTo(1L);
        assertThat(((Number) stats.get("reservedPermits")).longValue()).isGreaterThanOrEqualTo(1L);
        assertThat(((Number) stats.get("approvedApps")).longValue()).isGreaterThanOrEqualTo(1L);
        assertThat(((Number) stats.get("openComplaints")).longValue()).isGreaterThanOrEqualTo(1L);

        // 4. Verify NO read-time database mutations (pastDueActivePermitId is still ACTIVE)
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM permit WHERE permit_id = ?", String.class, pastDueActivePermitId))
                .isEqualTo("ACTIVE");

        // 5. Legacy manual waitlist endpoint is retired in MySQL mode
        mockMvc.perform(post("/admin/applications/" + app1 + "/waitlist")
                        .with(user(principal(adminId, Role.ADMIN))).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/applications"))
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM application WHERE app_id = ?", String.class, app1))
                .isEqualTo("APPROVED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void interactiveBengaluruMapAndShiftSlotExplorer() throws Exception {
        // Verify all 6 seeded zones, slot counts (10, 8, 6, 4, 6, 6), Zone 4 restriction,
        // and independent MORNING/EVENING slot lists from real permit.holds_slot data
        var res = mockMvc.perform(get("/zones/map").param("zoneId", "5").param("shift", "EVENING"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true))
                .andExpect(model().attribute("selectedShift", "EVENING"))
                .andExpect(model().attributeExists("zones", "selectedZone", "morningSlots", "eveningSlots", "restrictedSlotsByZone"))
                .andReturn();

        var model = res.getModelAndView().getModel();
        var zones = (List<JdbcAllocationQueryService.ZoneSummary>) model.get("zones");
        assertThat(zones).hasSize(6);
        assertThat(zones).extracting(JdbcAllocationQueryService.ZoneSummary::totalSlots)
                .containsExactly(10, 8, 6, 4, 6, 6);

        var selected = (JdbcAllocationQueryService.ZoneSummary) model.get("selectedZone");
        assertThat(selected.zoneId()).isEqualTo(5);
        assertThat(selected.code()).isEqualTo("BLR-JYN");
        assertThat(selected.vendingAllowed()).isTrue();

        var restrictedMap = (Map<Integer, List<String>>) model.get("restrictedSlotsByZone");
        assertThat(restrictedMap).containsKey(4);
        assertThat(restrictedMap.get(4)).containsExactly("S-01", "S-02", "S-03", "S-04");

        var morningSlots = (List<SlotView>) model.get("morningSlots");
        var eveningSlots = (List<SlotView>) model.get("eveningSlots");
        // Zones 1, 2, 3, 5, 6 = 10+8+6+6+6 = 36 vending-enabled slots per shift
        assertThat(morningSlots).hasSize(36);
        assertThat(eveningSlots).hasSize(36);

        // Verify Zone 4 restricted view and Kannada locale render cleanly
        mockMvc.perform(get("/zones/map").param("zoneId", "4").param("lang", "kn"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("mysqlMode", true));
    }

    @Test
    void localizationAcrossPublicAndAdminDashboardsInEnKnHi() throws Exception {
        int adminId = createUser("LOC_ADM", "9555500088", "ADMIN");

        String enHome = mockMvc.perform(get("/").param("lang", "en"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(enHome).contains("KR Market / Avenue Road");

        String knHome = mockMvc.perform(get("/").param("lang", "kn"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(knHome).contains("ಕೆ.ಆರ್. ಮಾರ್ಕೆಟ್");

        String hiHome = mockMvc.perform(get("/").param("lang", "hi"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(hiHome).contains("के.आर. मार्केट");

        String enZones = mockMvc.perform(get("/zones").param("lang", "en"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(enZones).contains("BLR-JYN");
        assertThat(enZones).contains("Simulated demonstration microzone");

        String knZones = mockMvc.perform(get("/zones").param("lang", "kn"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(knZones).contains("ನಿಗದಿತ ಸೂಕ್ಷ್ಮ-ವಲಯಗಳು");
        assertThat(knZones).contains("BLR-JYN");
        assertThat(knZones).contains("ಪ್ರಾಯೋಗಿಕ ಪ್ರದರ್ಶನ ಸೂಕ್ಷ್ಮ-ವಲಯ");
        assertThat(knZones).contains("ಕೆ.ಆರ್. ಮಾರ್ಕೆಟ್, ಅವೆನ್ಯೂ ರಸ್ತೆ");

        String hiZones = mockMvc.perform(get("/zones").param("lang", "hi"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(hiZones).contains("निर्धारित माइक्रो-ज़ोन");
        assertThat(hiZones).contains("BLR-JYN");
        assertThat(hiZones).contains("सिम्युलेटेड डेमो माइक्रो-ज़ोन");
        assertThat(hiZones).contains("के.आर. मार्केट, एवेन्यू रोड");

        int vDash = createUser("LOC_VD", "9555500089", "VENDOR");
        String knDash = mockMvc.perform(get("/vendor/dashboard").param("lang", "kn")
                        .with(user(principal(vDash, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(knDash).contains("ಇನ್ನೊಬ್ಬ ವ್ಯಾಪಾರಿಗೆ ಶಿಫಾರಸು ಮಾಡಿ");
        assertThat(knDash).contains("ಇತ್ತೀಚಿನ ಅರ್ಜಿಗಳು");
        assertThat(knDash).contains("ಎಲ್ಲವನ್ನೂ ನೋಡಿ");
        assertThat(knDash).contains("ಇನ್ನೂ ಯಾವುದೇ ಅರ್ಜಿಗಳನ್ನು ಸಲ್ಲಿಸಲಾಗಿಲ್ಲ.");

        String hiDash = mockMvc.perform(get("/vendor/dashboard").param("lang", "hi")
                        .with(user(principal(vDash, Role.VENDOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(hiDash).contains("किसी अन्य विक्रेता का अनुमोदन करें");
        assertThat(hiDash).contains("हालिया आवेदन");
        assertThat(hiDash).contains("सभी देखें");
        assertThat(hiDash).contains("अभी तक कोई आवेदन जमा नहीं किया गया है।");

        mockMvc.perform(get("/admin/dashboard").param("lang", "kn")
                        .with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/admin/reports").param("lang", "hi")
                        .with(user(principal(adminId, Role.ADMIN))))
                .andExpect(status().isOk());
    }

    @Test
    void pwaManifestIconsServiceWorkerAndOfflinePage() throws Exception {
        String manifest = mockMvc.perform(get("/manifest.webmanifest"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(manifest).contains("\"name\": \"VendorSpot\"");
        assertThat(manifest).contains("\"display\": \"standalone\"");
        assertThat(manifest).contains("192x192");
        assertThat(manifest).contains("512x512");
        assertThat(manifest).contains("maskable");

        mockMvc.perform(get("/icons/icon-192.png")).andExpect(status().isOk());
        mockMvc.perform(get("/icons/icon-512.png")).andExpect(status().isOk());
        mockMvc.perform(get("/icons/icon-512-maskable.png")).andExpect(status().isOk());
        mockMvc.perform(get("/icons/apple-touch-icon.png")).andExpect(status().isOk());

        String sw = mockMvc.perform(get("/sw.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(sw).contains("vendorspot-shell-v3")
                .contains("vendorspot-public-pages-v3")
                .contains("ALLOWED_PUBLIC_PATHS = ['/', '/zones', '/zones/map']")
                .contains("ALLOWED_PUBLIC_PARAMS")
                .contains("cachedPage || caches.match('/offline')")
                .contains("'/vendor'").contains("'/admin'").contains("'/inspector'")
                .contains("'/assisted'").contains("'/volunteer'")
                .contains("'/permits'").contains("'/files'").contains("'/verify'")
                .contains("'/login'").contains("'/logout'").contains("'/register'")
                .contains("'/dashboard'").contains("'/api/'")
                .contains("req.method !== 'GET'")
                .contains("'/health'")
                .contains("cache: 'no-store'");

        // Verify map offline notice renders cleanly in EN, KN, and HI
        assertThat(mockMvc.perform(get("/zones/map").param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).contains("live map tiles");
        assertThat(mockMvc.perform(get("/zones/map").param("lang", "kn")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).contains("ಆಫ್‌ಲೈನ್ ಸೂಚನೆ");
        assertThat(mockMvc.perform(get("/zones/map").param("lang", "hi")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).contains("ऑफ़लाइन सूचना");

        String pwaJs = mockMvc.perform(get("/js/pwa.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(pwaJs).contains("/health")
                .contains("AbortController")
                .contains("retryConnectionBtn")
                .contains("isSafePublicPath");

        var healthRes = mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(healthRes.getContentAsString()).contains("\"status\":\"ok\"");
        assertThat(healthRes.getHeader("Cache-Control")).contains("no-store");

        String home = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(home).contains("manifest.webmanifest")
                .contains("theme-color")
                .contains("apple-touch-icon")
                .contains("networkStatusPill");

        String offEn = mockMvc.perform(get("/offline").param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(offEn).contains("You Are Currently Offline")
                .contains("data-offline-page=\"true\"")
                .contains("retryConnectionBtn")
                .contains("Checking connection...")
                .doesNotContain("window.location.reload()");
        String offKn = mockMvc.perform(get("/offline").param("lang", "kn")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(offKn).contains("ನೀವು ಪ್ರಸ್ತುತ ಆಫ್‌ಲೈನ್‌ನಲ್ಲಿರುವಿರಿ")
                .contains("ಸಂಪರ್ಕವನ್ನು ಪರಿಶೀಲಿಸಲಾಗುತ್ತಿದೆ...");
        String offHi = mockMvc.perform(get("/offline").param("lang", "hi")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(offHi).contains("आप वर्तमान में ऑफ़लाइन हैं")
                .contains("कनेक्शन की जाँच की जा रही है...");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aiInsightsPanelAndLocalizedDisclosuresOnZonesMap() throws Exception {
        // 1. Zone 2 EVENING: verify zone-wide aggregate (61.75 MEDIUM) and category score (73.13 HIGH) are distinct
        var z2Res = mockMvc.perform(get("/zones/map").param("zoneId", "2").param("shift", "EVENING").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("opportunityByZoneShift", "selectedOpportunity",
                        "categoryDemandByZoneShift", "selectedCategoryDemands"))
                .andReturn();

        var z2Model = z2Res.getModelAndView().getModel();
        var z2Opp = (MarketOpportunityService.OpportunityAssessment) z2Model.get("selectedOpportunity");
        assertThat(z2Opp).isNotNull();
        assertThat(z2Opp.zoneId()).isEqualTo(2);
        assertThat(z2Opp.demandScore()).isEqualTo(61.75);
        assertThat(z2Opp.demandLevel()).isEqualTo("MEDIUM");

        var z2Cats = (List<CategoryDemandReaderService.CategoryDemandEntry>) z2Model.get("selectedCategoryDemands");
        assertThat(z2Cats).isNotEmpty();
        assertThat(z2Cats)
                .anySatisfy(c -> {
                    assertThat(c.category()).isEqualTo("Food & beverages");
                    assertThat(c.demandScore()).isEqualTo(73.13);
                    assertThat(c.demandLevel()).isEqualTo("HIGH");
                });

        String z2Html = z2Res.getResponse().getContentAsString();
        assertThat(z2Html)
                .contains("Demo AI Notice:")
                .contains("Market Insights (Synthetic Demo)")
                .contains("61.75 (MEDIUM)")
                .contains("73.13 (HIGH)")
                .contains("Food &amp; beverages")
                .contains("Est. Demand: MEDIUM")
                .doesNotContain("Demand (Placeholder):");

        // 2. Zone 4 (Restricted): panel hidden, restricted note visible, no misleading category entries
        var z4Res = mockMvc.perform(get("/zones/map").param("zoneId", "4").param("shift", "MORNING").param("lang", "en"))
                .andExpect(status().isOk())
                .andReturn();
        var z4Model = z4Res.getModelAndView().getModel();
        var z4Opp = (MarketOpportunityService.OpportunityAssessment) z4Model.get("selectedOpportunity");
        assertThat(z4Opp).isNotNull();
        assertThat(z4Opp.vendingAllowed()).isFalse();
        assertThat(z4Opp.opportunityLevel()).isEqualTo("RESTRICTED");
        var z4Cats = (List<CategoryDemandReaderService.CategoryDemandEntry>) z4Model.get("selectedCategoryDemands");
        assertThat(z4Cats).isEmpty();
        assertThat(z4Res.getResponse().getContentAsString())
                .contains("Restricted zone: vending and opportunity recommendations are disabled.")
                .doesNotContain("Demand (Placeholder):");

        // 3. Kannada and Hindi disclosure, localized levels, slot heading, and single restricted label
        String knMap = mockMvc.perform(get("/zones/map").param("zoneId", "2").param("shift", "EVENING").param("lang", "kn"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(knMap)
                .contains("ಪ್ರಾಯೋಗಿಕ AI ಸೂಚನೆ:")
                .contains("ಮಾರುಕಟ್ಟೆ ಒಳನೋಟಗಳು (ಕೃತಕ ಪ್ರದರ್ಶನ)")
                .contains("ವೈಯಕ್ತಿಕ ಸ್ಥಳ ಲಭ್ಯತೆ")
                .contains("ಸ್ವತಂತ್ರ ಬೆಳಿಗ್ಗೆ ಮತ್ತು ಸಂಜೆ ಪಾಳಿಗಳು")
                .contains("ಅಂದಾಜು ಬೇಡಿಕೆ: ಮಧ್ಯಮ")
                .contains("73.13 (ಹೆಚ್ಚು)")
                .doesNotContain("(ನಿರ್ಬಂಧಿತ) (ನಿರ್ಬಂಧಿತ)")
                .doesNotContain("Demand (Placeholder):");

        String hiMap = mockMvc.perform(get("/zones/map").param("zoneId", "2").param("shift", "EVENING").param("lang", "hi"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(hiMap)
                .contains("डेमो AI सूचना:")
                .contains("बाज़ार अंतर्दृष्टि (सिंथेटिक डेमो)")
                .contains("व्यक्तिगत स्लॉट उपलब्धता")
                .contains("स्वतंत्र सुबह और शाम की पाली")
                .contains("अनुमानित माँग: मध्यम")
                .contains("73.13 (उच्च)")
                .doesNotContain("(प्रतिबंधित) (प्रतिबंधित)")
                .doesNotContain("Demand (Placeholder):");

        // 4. Direct fallback shift links include selected zoneId
        assertThat(knMap)
                .contains("zoneId=2&amp;shift=MORNING")
                .contains("zoneId=2&amp;shift=EVENING");
        assertThat(hiMap)
                .contains("zoneId=2&amp;shift=MORNING")
                .contains("zoneId=2&amp;shift=EVENING");
    }
}
