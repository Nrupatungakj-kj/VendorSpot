package com.municipality.vendorpermit.controller;

import com.municipality.vendorpermit.dto.VendorRegistrationDto;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.AuthService;
import com.municipality.vendorpermit.service.FileStorageService;
import com.municipality.vendorpermit.service.JdbcRegistrationService;
import com.municipality.vendorpermit.service.JdbcReportQueryService;
import com.municipality.vendorpermit.service.MicrozoneService;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.sql.SQLException;
import java.util.List;

@Controller
public class RegistrationWizardController {

    private static final String SELF_WIZARD_ATTR = "selfRegistrationWizard";
    private static final String ASSISTED_WIZARD_ATTR = "assistedRegistrationWizard";

    public record OptionItem(String value, String labelKey) {}

    private static final List<OptionItem> WARD_OPTIONS = List.of(
            new OptionItem("KR Market / Avenue Road", "reg.locality.krm"),
            new OptionItem("Majestic / Subhash Nagar", "reg.locality.maj"),
            new OptionItem("Basavanagudi / Bull Temple Road", "reg.locality.bsv"),
            new OptionItem("Gandhi Bazaar", "reg.locality.gnb"),
            new OptionItem("Jayanagar 4th Block", "reg.locality.jyn"),
            new OptionItem("Other Bengaluru locality", "reg.locality.other")
    );

    private static final List<OptionItem> LANDMARK_OPTIONS = List.of(
            new OptionItem("KR Market Main Building", "reg.landmark.krm"),
            new OptionItem("Kempegowda Bus Station (KBS)", "reg.landmark.kbs"),
            new OptionItem("Bugle Rock Park", "reg.landmark.bugle"),
            new OptionItem("Dodda Basavana Gudi", "reg.landmark.bull"),
            new OptionItem("Gandhi Bazaar Main Road", "reg.landmark.gnb"),
            new OptionItem("Jayanagar 4th Block Shopping Complex", "reg.landmark.jyn"),
            new OptionItem("Other landmark", "reg.landmark.other")
    );

    private static final List<String> DEFAULT_WARDS = WARD_OPTIONS.stream().map(OptionItem::value).toList();

    private static final List<String> DEFAULT_LANDMARKS = LANDMARK_OPTIONS.stream().map(OptionItem::value).toList();

    private final AuthService authService;
    private final ObjectProvider<JdbcRegistrationService> jdbcRegistrationServiceProvider;
    private final FileStorageService fileStorageService;
    private final MicrozoneService microzoneService;
    private final ObjectProvider<JdbcReportQueryService> reportQueryProvider;

    public RegistrationWizardController(AuthService authService,
                                        ObjectProvider<JdbcRegistrationService> jdbcRegistrationServiceProvider,
                                        FileStorageService fileStorageService,
                                        MicrozoneService microzoneService,
                                        ObjectProvider<JdbcReportQueryService> reportQueryProvider) {
        this.authService = authService;
        this.jdbcRegistrationServiceProvider = jdbcRegistrationServiceProvider;
        this.fileStorageService = fileStorageService;
        this.microzoneService = microzoneService;
        this.reportQueryProvider = reportQueryProvider;
    }

    @GetMapping("/register")
    public String startSelfRegister(@RequestParam(value = "reset", required = false) Boolean reset,
                                    HttpSession session) {
        if (Boolean.TRUE.equals(reset) || session.getAttribute(SELF_WIZARD_ATTR) == null) {
            session.setAttribute(SELF_WIZARD_ATTR, new VendorRegistrationDto());
        }
        return "redirect:/register/step/1";
    }

    @GetMapping("/register/step/{step}")
    public String showSelfStep(@PathVariable int step, HttpSession session, Model model) {
        return renderStep(step, false, SELF_WIZARD_ATTR, session, model);
    }

    @PostMapping("/register/step/{step}")
    public String handleSelfStep(@PathVariable int step,
                                 @RequestParam(value = "name", required = false) String name,
                                 @RequestParam(value = "idNumber", required = false) String idNumber,
                                 @RequestParam(value = "phone", required = false) String phone,
                                 @RequestParam(value = "pin", required = false) String pin,
                                 @RequestParam(value = "confirmPin", required = false) String confirmPin,
                                 @RequestParam(value = "email", required = false) String email,
                                 @RequestParam(value = "photo", required = false) MultipartFile photo,
                                 @RequestParam(value = "category", required = false) VendorCategory category,
                                 @RequestParam(value = "latitude", required = false) Double latitude,
                                 @RequestParam(value = "longitude", required = false) Double longitude,
                                 @RequestParam(value = "ward", required = false) String ward,
                                 @RequestParam(value = "customWard", required = false) String customWard,
                                 @RequestParam(value = "landmark", required = false) String landmark,
                                 @RequestParam(value = "customLandmark", required = false) String customLandmark,
                                 @RequestParam(value = "residentialAddress", required = false) String residentialAddress,
                                 @RequestParam(value = "businessName", required = false) String businessName,
                                 HttpSession session,
                                 Model model,
                                 RedirectAttributes redirectAttributes) {
        return processStep(step, false, SELF_WIZARD_ATTR, null,
                name, idNumber, phone, pin, confirmPin, email, photo, category,
                latitude, longitude, ward, customWard, landmark, customLandmark, residentialAddress, businessName,
                session, model, redirectAttributes);
    }

    @GetMapping("/assisted/register")
    public String startAssistedRegister(@RequestParam(value = "reset", required = false) Boolean reset,
                                        HttpSession session) {
        if (Boolean.TRUE.equals(reset) || session.getAttribute(ASSISTED_WIZARD_ATTR) == null) {
            session.setAttribute(ASSISTED_WIZARD_ATTR, new VendorRegistrationDto());
        }
        return "redirect:/assisted/step/1";
    }

    @GetMapping("/assisted/step/{step}")
    public String showAssistedStep(@PathVariable int step, HttpSession session, Model model) {
        return renderStep(step, true, ASSISTED_WIZARD_ATTR, session, model);
    }

    @PostMapping("/assisted/step/{step}")
    public String handleAssistedStep(@PathVariable int step,
                                     @AuthenticationPrincipal CustomUserDetails staffUser,
                                     @RequestParam(value = "name", required = false) String name,
                                     @RequestParam(value = "idNumber", required = false) String idNumber,
                                     @RequestParam(value = "phone", required = false) String phone,
                                     @RequestParam(value = "pin", required = false) String pin,
                                     @RequestParam(value = "confirmPin", required = false) String confirmPin,
                                     @RequestParam(value = "email", required = false) String email,
                                     @RequestParam(value = "photo", required = false) MultipartFile photo,
                                     @RequestParam(value = "category", required = false) VendorCategory category,
                                     @RequestParam(value = "latitude", required = false) Double latitude,
                                     @RequestParam(value = "longitude", required = false) Double longitude,
                                     @RequestParam(value = "ward", required = false) String ward,
                                     @RequestParam(value = "customWard", required = false) String customWard,
                                     @RequestParam(value = "landmark", required = false) String landmark,
                                     @RequestParam(value = "customLandmark", required = false) String customLandmark,
                                     @RequestParam(value = "residentialAddress", required = false) String residentialAddress,
                                     @RequestParam(value = "businessName", required = false) String businessName,
                                     HttpSession session,
                                     Model model,
                                     RedirectAttributes redirectAttributes) {
        return processStep(step, true, ASSISTED_WIZARD_ATTR, staffUser,
                name, idNumber, phone, pin, confirmPin, email, photo, category,
                latitude, longitude, ward, customWard, landmark, customLandmark, residentialAddress, businessName,
                session, model, redirectAttributes);
    }

    private String renderStep(int step, boolean assistedMode, String attr, HttpSession session, Model model) {
        int clampedStep = Math.max(1, Math.min(5, step));
        VendorRegistrationDto dto = getOrCreateWizard(session, attr);
        populateStepModel(clampedStep, assistedMode, dto, model);
        return "auth/register-step";
    }

    private String processStep(int step, boolean assistedMode, String attr, CustomUserDetails staffUser,
                               String name, String idNumber, String phone, String pin, String confirmPin,
                               String email, MultipartFile photo, VendorCategory category,
                               Double latitude, Double longitude, String ward, String customWard, String landmark,
                               String customLandmark, String residentialAddress, String businessName,
                               HttpSession session, Model model, RedirectAttributes redirectAttributes) {
        String basePrefix = assistedMode ? "/assisted" : "/register";
        VendorRegistrationDto dto = getOrCreateWizard(session, attr);

        try {
            switch (step) {
                case 1 -> {
                    String cleanName = name != null ? name.trim() : "";
                    if (cleanName.length() < 2) {
                        throw new BusinessRuleException("Please enter the full name (at least 2 characters).");
                    }
                    dto.setName(cleanName);
                    dto.setIdNumber(idNumber != null && !idNumber.isBlank() ? idNumber.trim().toUpperCase() : null);
                    session.setAttribute(attr, dto);
                    return "redirect:" + basePrefix + "/step/2";
                }
                case 2 -> {
                    String cleanPhone = phone != null ? phone.trim().replaceAll("[\\s\\-]", "") : "";
                    if (!cleanPhone.matches("^[0-9+]{7,20}$")) {
                        throw new BusinessRuleException("Please enter a valid mobile number (digits only).");
                    }
                    if (pin == null || !pin.matches("^\\d{4}$")) {
                        throw new BusinessRuleException("Please choose a 4-digit numeric PIN (e.g. 1234).");
                    }
                    if (!pin.equals(confirmPin)) {
                        throw new BusinessRuleException("The two 4-digit PINs do not match.");
                    }
                    dto.setPhone(cleanPhone);
                    dto.setPin(pin);
                    dto.setConfirmPin(confirmPin);
                    dto.setEmail(email != null && !email.isBlank() ? email.trim().toLowerCase() : null);
                    session.setAttribute(attr, dto);
                    return "redirect:" + basePrefix + "/step/3";
                }
                case 3 -> {
                    if (photo != null && !photo.isEmpty()) {
                        dto.setPhotoData(fileStorageService.readPhotoBytes(photo));
                        dto.setPhotoContentType(fileStorageService.extractContentType(photo, "image/jpeg"));
                        dto.setPhotoOriginalName(photo.getOriginalFilename());
                    }
                    session.setAttribute(attr, dto);
                    return "redirect:" + basePrefix + "/step/4";
                }
                case 4 -> {
                    if (category == null) {
                        throw new BusinessRuleException("Please tap one of the category picture buttons.");
                    }
                    dto.setCategory(category);
                    session.setAttribute(attr, dto);
                    return "redirect:" + basePrefix + "/step/5";
                }
                case 5 -> {
                    dto.setLatitude(latitude);
                    dto.setLongitude(longitude);
                    String chosenWard = (customWard != null && !customWard.isBlank())
                            ? customWard.trim()
                            : (ward != null && !ward.isBlank() && !"Other Bengaluru locality".equals(ward.trim())
                                    ? ward.trim() : null);
                    dto.setWard(chosenWard);
                    String chosenLandmark = (customLandmark != null && !customLandmark.isBlank())
                            ? customLandmark.trim()
                            : (landmark != null && !landmark.isBlank() && !"Other landmark".equals(landmark.trim())
                                    ? landmark.trim() : null);
                    dto.setLandmark(chosenLandmark);
                    dto.setResidentialAddress(residentialAddress != null && !residentialAddress.isBlank()
                            ? residentialAddress.trim() : null);
                    dto.setBusinessName(businessName != null && !businessName.isBlank()
                            ? businessName.trim() : null);

                    User actor = assistedMode && staffUser != null ? staffUser.getUser() : null;
                    JdbcRegistrationService jdbcReg = jdbcRegistrationServiceProvider.getIfAvailable();
                    Vendor created = (jdbcReg != null)
                            ? jdbcReg.registerVendor(dto, actor)
                            : authService.registerVendor(dto, actor);
                    session.removeAttribute(attr);

                    if (assistedMode) {
                        redirectAttributes.addFlashAttribute("successMessage",
                                "Field-verified vendor registered! Name: " + created.getUser().getName()
                                        + " | Vendor ID: " + created.getVendorCode()
                                        + " | Status: " + created.getVerificationStatus().getDisplayName()
                                        + ". They can sign in with Mobile " + created.getUser().getPhone() + " and their 4-digit PIN.");
                        return "redirect:/assisted/register?reset=true";
                    }

                    redirectAttributes.addFlashAttribute("successMessage",
                            "Registration complete! Your Vendor ID is " + created.getVendorCode()
                                    + ". Sign in below with Mobile Number " + created.getUser().getPhone()
                                    + " and your 4-digit PIN.");
                    return "redirect:/login";
                }
                default -> {
                    return "redirect:" + basePrefix + "/step/1";
                }
            }
        } catch (BusinessRuleException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            populateStepModel(step, assistedMode, dto, model);
            return "auth/register-step";
        }
    }

    private VendorRegistrationDto getOrCreateWizard(HttpSession session, String attr) {
        Object obj = session.getAttribute(attr);
        if (obj instanceof VendorRegistrationDto dto) {
            return dto;
        }
        VendorRegistrationDto fresh = new VendorRegistrationDto();
        session.setAttribute(attr, fresh);
        return fresh;
    }

    private void populateStepModel(int step, boolean assistedMode, VendorRegistrationDto dto, Model model) {
        model.addAttribute("step", step);
        model.addAttribute("assistedMode", assistedMode);
        model.addAttribute("basePrefix", assistedMode ? "/assisted" : "/register");
        model.addAttribute("wizard", dto);
        model.addAttribute("categories", VendorCategory.values());
        model.addAttribute("wards", DEFAULT_WARDS);
        model.addAttribute("landmarks", DEFAULT_LANDMARKS);
        model.addAttribute("wardOptions", WARD_OPTIONS);
        model.addAttribute("landmarkOptions", LANDMARK_OPTIONS);
        JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
        if (rqs != null) {
            try {
                model.addAttribute("zones", rqs.findAllActiveZones());
            } catch (SQLException ex) {
                model.addAttribute("zones", List.of());
            }
        } else {
            model.addAttribute("zones", microzoneService.findAllActive());
        }
    }
}
