package com.municipality.vendorpermit;

import com.municipality.vendorpermit.dto.InspectionLookupResult;
import com.municipality.vendorpermit.dto.VendorRegistrationDto;
import com.municipality.vendorpermit.dto.ViolationFormDto;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.PermitApplication;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.ApplicationStatus;
import com.municipality.vendorpermit.entity.enums.PermitStatus;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.VerificationStatus;
import com.municipality.vendorpermit.entity.enums.ViolationType;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.repository.MicrozoneRepository;
import com.municipality.vendorpermit.repository.PermitRepository;
import com.municipality.vendorpermit.repository.UserRepository;
import com.municipality.vendorpermit.service.AuthService;
import com.municipality.vendorpermit.service.InspectionService;
import com.municipality.vendorpermit.service.PdfCertificateService;
import com.municipality.vendorpermit.service.PermitService;
import com.municipality.vendorpermit.util.MapLinkParser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class VendorPermitSystemTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthService authService;

    @Autowired
    private PermitService permitService;

    @Autowired
    private InspectionService inspectionService;

    @Autowired
    private PdfCertificateService pdfCertificateService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private MicrozoneRepository microzoneRepository;

    @Autowired
    private PermitRepository permitRepository;

    @Test
    void publicPagesAndVerifyAndMapRenderWithoutErrors() throws Exception {
        mockMvc.perform(get("/")).andExpect(status().isOk());
        mockMvc.perform(get("/zones")).andExpect(status().isOk());
        mockMvc.perform(get("/zones/map")).andExpect(status().isOk());
        mockMvc.perform(get("/login")).andExpect(status().isOk());
        mockMvc.perform(get("/register/step/1")).andExpect(status().isOk());
        mockMvc.perform(get("/register/step/5")).andExpect(status().isOk());
        mockMvc.perform(get("/verify/VND-2026-10001")).andExpect(status().isOk());
        mockMvc.perform(get("/verify/VND-2026-10001/photo")).andExpect(status().isOk());
    }

    @Test
    @WithUserDetails("9811100011")
    void vendorCanLoginByMobileAndAccessCertificatePdf() throws Exception {
        mockMvc.perform(get("/vendor/dashboard")).andExpect(status().isOk());
        mockMvc.perform(get("/vendor/permit")).andExpect(status().isOk());
        mockMvc.perform(get("/permits/certificate/VND-2026-10001")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/dashboard")).andExpect(status().isForbidden());
        mockMvc.perform(get("/inspector/dashboard")).andExpect(status().isForbidden());
    }

    @Test
    @WithUserDetails("admin@municipality.gov")
    void adminCanAccessDashboardUsersAndReports() throws Exception {
        mockMvc.perform(get("/admin/dashboard")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/users")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/reports")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/applications")).andExpect(status().isOk());
    }

    @Test
    @WithUserDetails("inspector@municipality.gov")
    void inspectorCanVerifyPermitAndAccessAssistedRegistration() throws Exception {
        mockMvc.perform(get("/inspector/dashboard").param("permitNumber", "SVP-2026-100001"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/assisted/step/1")).andExpect(status().isOk());
    }

    @Test
    void registrationWithoutIdOrDocumentAndOptionalVouchingWork() {
        VendorRegistrationDto reg = new VendorRegistrationDto();
        reg.setName("Lakshmi Devi");
        reg.setPhone("9876500011");
        reg.setPin("4321");
        reg.setConfirmPin("4321");
        reg.setCategory(VendorCategory.FLOWERS);
        reg.setWard("Ward 3 - Civic Park & Green Market");
        reg.setLandmark("Municipal Park Gate");

        Vendor lakshmi = authService.registerVendor(reg, null);
        assertThat(lakshmi.getVendorCode()).startsWith("VND-");
        assertThat(lakshmi.getIdNumber()).isNull();
        assertThat(lakshmi.getVerificationStatus()).isEqualTo(VerificationStatus.UNVERIFIED);

        // Two registered vendors vouch -> upgrades to VOUCHED
        Vendor ravi = authService.getVendorByCode("VND-2026-10001");
        Vendor fatima = authService.getVendorByCode("VND-2026-10004");
        authService.vouchForVendor(ravi, lakshmi.getVendorCode());
        assertThat(authService.getVendorByCode(lakshmi.getVendorCode()).getVerificationStatus())
                .isEqualTo(VerificationStatus.UNVERIFIED);

        authService.vouchForVendor(fatima, lakshmi.getVendorCode());
        assertThat(authService.getVendorByCode(lakshmi.getVendorCode()).getVerificationStatus())
                .isEqualTo(VerificationStatus.VOUCHED);

        // Assisted registration by Volunteer marks FIELD_VERIFIED
        User volunteer = userRepository.findByEmailIgnoreCase("volunteer@municipality.gov").orElseThrow();
        VendorRegistrationDto reg2 = new VendorRegistrationDto();
        reg2.setName("Gopal Naik");
        reg2.setPhone("9876500022");
        reg2.setPin("5678");
        reg2.setConfirmPin("5678");
        reg2.setCategory(VendorCategory.VEGETABLES);
        Vendor gopal = authService.registerVendor(reg2, volunteer);
        assertThat(gopal.getVerificationStatus()).isEqualTo(VerificationStatus.FIELD_VERIFIED);
    }

    @Test
    void zoneCapacityFullAutoWaitlistsAndAutoPromotesWhenSpotFrees() {
        Microzone zoneA = microzoneRepository.findAll().stream()
                .filter(z -> "MZ-A".equals(z.getCode()))
                .findFirst().orElseThrow();
        User admin = userRepository.findByEmailIgnoreCase("admin@municipality.gov").orElseThrow();

        VendorRegistrationDto reg = new VendorRegistrationDto();
        reg.setName("Suresh Kumar");
        reg.setPhone("9876500099");
        reg.setPin("1234");
        reg.setConfirmPin("1234");
        reg.setCategory(VendorCategory.FOOD);
        Vendor suresh = authService.registerVendor(reg, null);

        // Submit WITHOUT document upload (optional)
        PermitApplication sureshApp = permitService.submitApplication(
                suresh, zoneA.getId(), "Mobile juice cart with eco cups", null);

        String outcome = permitService.approveApplication(sureshApp.getId(), admin, "Reviewed");
        assertThat(outcome).contains("waiting list");

        PermitApplication reloaded = permitService.getApplicationById(sureshApp.getId());
        assertThat(reloaded.getStatus()).isEqualTo(ApplicationStatus.WAITLISTED);
        assertThat(reloaded.getWaitlistPosition()).isEqualTo(2);

        Permit raviPermit = permitRepository.findByPermitNumberIgnoreCase("SVP-2026-100001").orElseThrow();
        int promoted = permitService.revokePermit(raviPermit.getId(), "Spot vacated for testing");
        assertThat(promoted).isEqualTo(1);

        Vendor arjun = authService.getVendorByCode("VND-2026-10003");
        assertThat(permitService.getActivePermitForVendor(arjun.getId())).isPresent();
        assertThat(permitService.getApplicationById(sureshApp.getId()).getWaitlistPosition()).isEqualTo(1);
    }

    @Test
    void vendorCannotHoldMoreThanOneActivePermit() {
        Vendor ravi = authService.getVendorByCode("VND-2026-10001");
        Microzone zoneD = microzoneRepository.findAll().stream()
                .filter(z -> "MZ-D".equals(z.getCode()))
                .findFirst().orElseThrow();

        assertThatThrownBy(() -> permitService.submitApplication(ravi, zoneD.getId(), "Second stall cart", null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("only one active permit");
    }

    @Test
    void expiringSoonDetectionAndRenewalExtendByOneYear() {
        Permit meenaPermit = permitRepository.findByPermitNumberIgnoreCase("SVP-2026-100002").orElseThrow();
        assertThat(meenaPermit.isExpiringSoon()).isTrue();
        LocalDate oldExpiry = meenaPermit.getExpiryDate();

        Permit renewed = permitService.renewPermit(meenaPermit.getId(), meenaPermit.getVendor());
        assertThat(renewed.getExpiryDate()).isEqualTo(oldExpiry.plusYears(1));
        assertThat(renewed.getRenewalCount()).isEqualTo(1);
        assertThat(renewed.isExpiringSoon()).isFalse();
    }

    @Test
    void googleMapsLinkParserSupportsAllFormats() {
        double[] atCoords = MapLinkParser.parseCoordinates("https://www.google.com/maps/place/Plaza/@12.9716,77.5946,17z");
        assertThat(atCoords).containsExactly(12.9716, 77.5946);

        double[] qCoords = MapLinkParser.parseCoordinates("https://maps.google.com/?q=12.9767,77.5713");
        assertThat(qCoords).containsExactly(12.9767, 77.5713);

        double[] bangCoords = MapLinkParser.parseCoordinates("https://www.google.com/maps/place/Test/data=!3d12.9610!4d77.5840");
        assertThat(bangCoords).containsExactly(12.9610, 77.5840);

        double[] plain = MapLinkParser.parseCoordinates("12.9815, 77.6050");
        assertThat(plain).containsExactly(12.9815, 77.6050);
    }

    @Test
    void bilingualPdfCertificateWithQrGeneratesValidPdf() {
        Vendor ravi = authService.getVendorByCode("VND-2026-10001");
        Permit raviPermit = permitService.getActivePermitForVendor(ravi.getId()).orElseThrow();

        byte[] pdf = pdfCertificateService.generateCertificatePdf(
                ravi, raviPermit, "https://example.onrender.com/verify/" + ravi.getVendorCode());

        assertThat(pdf).isNotEmpty();
        String header = new String(pdf, 0, 5, StandardCharsets.US_ASCII);
        assertThat(header).isEqualTo("%PDF-");
    }

    @Test
    void adminCannotDemoteSelfAsLastAdminAndCanPromoteUser() {
        User admin = userRepository.findByEmailIgnoreCase("admin@municipality.gov").orElseThrow();
        assertThatThrownBy(() -> authService.changeUserRole(admin.getId(), Role.VENDOR, admin.getId()))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("last active administrator");

        User volunteer = userRepository.findByEmailIgnoreCase("volunteer@municipality.gov").orElseThrow();
        User promoted = authService.changeUserRole(volunteer.getId(), Role.INSPECTOR, admin.getId());
        assertThat(promoted.getRole()).isEqualTo(Role.INSPECTOR);
    }

    @Test
    void inspectorLookupDetectsZoneMismatchAndRecordsViolation() {
        Microzone zoneB = microzoneRepository.findAll().stream()
                .filter(z -> "MZ-B".equals(z.getCode()))
                .findFirst().orElseThrow();
        User inspector = userRepository.findByEmailIgnoreCase("inspector@municipality.gov").orElseThrow();

        InspectionLookupResult result = inspectionService.verifyPermit("SVP-2026-100001", zoneB.getId());
        assertThat(result.isFound()).isTrue();
        assertThat(result.isValidPermit()).isTrue();
        assertThat(result.isZoneMatches()).isFalse();

        ViolationFormDto form = new ViolationFormDto();
        form.setPermitNumber("SVP-2026-100001");
        form.setInspectedZoneId(zoneB.getId());
        form.setViolationType(ViolationType.UNAUTHORIZED_ZONE);
        form.setFineAmount(new BigDecimal("50.00"));
        form.setRemarks("Operating outside allotted Zone A.");

        var saved = inspectionService.recordViolation(form, inspector);
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getPermit().getStatus()).isEqualTo(PermitStatus.ACTIVE);
    }
}
