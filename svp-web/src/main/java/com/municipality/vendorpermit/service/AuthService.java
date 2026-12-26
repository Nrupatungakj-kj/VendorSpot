package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.dto.VendorRegistrationDto;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.VendorVouch;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.VerificationStatus;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.repository.UserRepository;
import com.municipality.vendorpermit.repository.VendorRepository;
import com.municipality.vendorpermit.repository.VendorVouchRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final VendorRepository vendorRepository;
    private final VendorVouchRepository vouchRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthService(UserRepository userRepository,
                       VendorRepository vendorRepository,
                       VendorVouchRepository vouchRepository,
                       PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.vendorRepository = vendorRepository;
        this.vouchRepository = vouchRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public Vendor registerVendor(VendorRegistrationDto dto, User assistedBy) {
        String name = dto.getName() != null ? dto.getName().trim() : "";
        String phone = normalizePhone(dto.getPhone());
        String email = (dto.getEmail() != null && !dto.getEmail().isBlank())
                ? dto.getEmail().trim().toLowerCase() : null;
        String idNumber = (dto.getIdNumber() != null && !dto.getIdNumber().isBlank())
                ? dto.getIdNumber().trim().toUpperCase() : null;

        if (name.length() < 2) {
            throw new BusinessRuleException("Please enter the vendor's full name.");
        }
        if (phone.length() < 7) {
            throw new BusinessRuleException("Please enter a valid mobile number.");
        }
        if (dto.getPin() == null || !dto.getPin().matches("^\\d{4}$")) {
            throw new BusinessRuleException("Please enter a 4-digit numeric PIN.");
        }
        if (!dto.getPin().equals(dto.getConfirmPin())) {
            throw new BusinessRuleException("4-digit PIN and confirmation PIN do not match.");
        }
        if (dto.getCategory() == null) {
            throw new BusinessRuleException("Please choose what the vendor sells.");
        }
        if (userRepository.existsByPhone(phone)) {
            throw new BusinessRuleException("This mobile number is already registered.");
        }
        if (email != null && userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessRuleException("An account with this email address already exists.");
        }
        if (idNumber != null && vendorRepository.existsByIdNumberIgnoreCase(idNumber)) {
            throw new BusinessRuleException("A vendor with this government ID number is already registered.");
        }

        User user = new User(
                name,
                email,
                phone,
                passwordEncoder.encode(dto.getPin()),
                Role.VENDOR
        );
        user = userRepository.save(user);

        Vendor vendor = new Vendor();
        vendor.setUser(user);
        vendor.setVendorCode(generateVendorCode());
        vendor.setIdNumber(idNumber);
        vendor.setCategory(dto.getCategory());
        vendor.setBusinessName(blankToNull(dto.getBusinessName()));
        vendor.setWard(blankToNull(dto.getWard()));
        vendor.setLandmark(blankToNull(dto.getLandmark()));
        vendor.setResidentialAddress(blankToNull(dto.getResidentialAddress()));
        vendor.setLatitude(dto.getLatitude());
        vendor.setLongitude(dto.getLongitude());
        if (dto.hasPhoto()) {
            vendor.setPhotoData(dto.getPhotoData());
            vendor.setPhotoContentType(dto.getPhotoContentType() != null ? dto.getPhotoContentType() : "image/jpeg");
        }

        if (assistedBy != null && (assistedBy.getRole() == Role.INSPECTOR
                || assistedBy.getRole() == Role.VOLUNTEER
                || assistedBy.getRole() == Role.ADMIN)) {
            vendor.setVerificationStatus(VerificationStatus.FIELD_VERIFIED);
            vendor.setRegisteredByUser(assistedBy);
        } else {
            vendor.setVerificationStatus(VerificationStatus.UNVERIFIED);
        }

        return vendorRepository.save(vendor);
    }

    @Transactional
    public Vendor vouchForVendor(Vendor voucher, String targetVendorCode) {
        if (targetVendorCode == null || targetVendorCode.isBlank()) {
            throw new BusinessRuleException("Enter a Vendor ID to vouch for.");
        }
        Vendor target = vendorRepository.findByVendorCodeIgnoreCase(targetVendorCode.trim())
                .orElseThrow(() -> new ResourceNotFoundException("No vendor found with Vendor ID: " + targetVendorCode.trim()));

        if (target.getId().equals(voucher.getId())) {
            throw new BusinessRuleException("You cannot vouch for yourself.");
        }
        if (vouchRepository.existsByVoucherVendorIdAndTargetVendorId(voucher.getId(), target.getId())) {
            throw new BusinessRuleException("You have already vouched for " + target.getUser().getName() + ".");
        }

        vouchRepository.save(new VendorVouch(voucher, target));
        long totalVouches = vouchRepository.countByTargetVendorId(target.getId());
        if (totalVouches >= 2 && target.getVerificationStatus() == VerificationStatus.UNVERIFIED) {
            target.setVerificationStatus(VerificationStatus.VOUCHED);
            vendorRepository.save(target);
        }
        return target;
    }

    public long getVouchCount(Long vendorId) {
        return vouchRepository.countByTargetVendorId(vendorId);
    }

    public Vendor getVendorByUserId(Long userId) {
        return vendorRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor profile not found for user."));
    }

    public Vendor getVendorByCode(String vendorCode) {
        return vendorRepository.findByVendorCodeIgnoreCase(vendorCode.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Vendor not found: " + vendorCode));
    }

    public User getUserById(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));
    }

    public List<User> searchUsers(String query) {
        List<User> all = userRepository.findAllByOrderByCreatedAtDesc();
        if (query == null || query.isBlank()) {
            return all;
        }
        String q = query.trim().toLowerCase();
        return all.stream()
                .filter(u -> u.getName().toLowerCase().contains(q)
                        || u.getPhone().toLowerCase().contains(q)
                        || (u.getEmail() != null && u.getEmail().toLowerCase().contains(q)))
                .toList();
    }

    @Transactional
    public User changeUserRole(Long targetUserId, Role newRole, Long currentAdminUserId) {
        User target = getUserById(targetUserId);
        if (target.getRole() == newRole) {
            return target;
        }
        if (target.getRole() == Role.ADMIN && newRole != Role.ADMIN) {
            long activeAdmins = userRepository.countByRoleAndEnabledTrue(Role.ADMIN);
            if (activeAdmins <= 1) {
                throw new BusinessRuleException("Cannot demote the last active administrator.");
            }
            if (target.getId().equals(currentAdminUserId) && activeAdmins <= 1) {
                throw new BusinessRuleException("You cannot demote yourself as the last administrator.");
            }
        }

        target.setRole(newRole);
        target = userRepository.save(target);

        if (newRole == Role.VENDOR && vendorRepository.findByUserId(target.getId()).isEmpty()) {
            Vendor profile = new Vendor();
            profile.setUser(target);
            profile.setVendorCode(generateVendorCode());
            profile.setCategory(VendorCategory.OTHER);
            profile.setVerificationStatus(VerificationStatus.UNVERIFIED);
            vendorRepository.save(profile);
        }
        return target;
    }

    @Transactional
    public void toggleUserStatus(Long userId, Long currentAdminUserId) {
        User user = getUserById(userId);
        if (user.getRole() == Role.ADMIN && user.isEnabled()) {
            long activeAdmins = userRepository.countByRoleAndEnabledTrue(Role.ADMIN);
            if (activeAdmins <= 1 || user.getId().equals(currentAdminUserId)) {
                throw new BusinessRuleException("Cannot disable your own or the last active administrator account.");
            }
        }
        user.setEnabled(!user.isEnabled());
        userRepository.save(user);
    }

    public String generateVendorCode() {
        String year = String.valueOf(LocalDate.now().getYear());
        String code;
        do {
            String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 5).toUpperCase();
            code = "VND-" + year + "-" + suffix;
        } while (vendorRepository.existsByVendorCodeIgnoreCase(code));
        return code;
    }

    private String normalizePhone(String phone) {
        if (phone == null) {
            return "";
        }
        return phone.trim().replaceAll("[\\s\\-]", "");
    }

    private String blankToNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }
}
