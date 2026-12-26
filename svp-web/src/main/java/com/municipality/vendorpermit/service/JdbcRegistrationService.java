package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.dto.VendorRegistrationDto;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.VerificationStatus;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.security.JdbcUserDetailsService;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Spring JDBC registration service writing atomically to P1 {@code svp.users}
 * and {@code svp.vendor_profile}.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class JdbcRegistrationService {

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final VendorVerificationService verificationService;

    public JdbcRegistrationService(JdbcTemplate jdbcTemplate,
                                   PasswordEncoder passwordEncoder,
                                   VendorVerificationService verificationService) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.verificationService = verificationService;
    }

    @Transactional
    public Vendor registerVendor(VendorRegistrationDto dto, User assistedBy) {
        String name = dto.getName() != null ? dto.getName().trim() : "";
        String phone = JdbcUserDetailsService.normalizePhone(dto.getPhone());
        String email = (dto.getEmail() != null && !dto.getEmail().isBlank())
                ? dto.getEmail().trim().toLowerCase() : null;
        String idNumber = (dto.getIdNumber() != null && !dto.getIdNumber().isBlank())
                ? dto.getIdNumber().trim().toUpperCase() : null;

        if (name.length() < 2) {
            throw new BusinessRuleException("Please enter the vendor's full name.");
        }
        if (!phone.matches("^\\+?\\d{7,15}$")) {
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

        Integer phoneCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE phone = ?", Integer.class, phone);
        if (phoneCount != null && phoneCount > 0) {
            throw new BusinessRuleException("This mobile number is already registered.");
        }
        if (email != null) {
            Integer emailCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM users WHERE LOWER(email) = LOWER(?)", Integer.class, email);
            if (emailCount != null && emailCount > 0) {
                throw new BusinessRuleException("An account with this email address already exists.");
            }
        }

        String passwordHash = passwordEncoder.encode(dto.getPin());
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, ?, 'VENDOR', 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            if (email == null) ps.setNull(2, Types.VARCHAR); else ps.setString(2, email);
            ps.setString(3, phone);
            ps.setString(4, passwordHash);
            return ps;
        }, keyHolder);

        Number generatedId = keyHolder.getKey();
        if (generatedId == null) {
            throw new IllegalStateException("Failed to retrieve generated user_id.");
        }
        long userId = generatedId.longValue();
        String vendorCode = generateUniqueVendorCode();
        String categoryValue = mapCategoryToP1(dto.getCategory());
        LocalDateTime now = LocalDateTime.now();

        jdbcTemplate.update(
                """
                INSERT INTO vendor_profile (
                    vendor_id, vendor_code, phone, business_name, category, id_number,
                    ward, landmark, residential_address, latitude, longitude,
                    photo_data, photo_content_type, is_existing_vendor, verification,
                    registered_by_user_id, registered_at, review_state
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 'PENDING', ?, ?, 'NEW')
                """,
                userId,
                vendorCode,
                phone,
                blankToNull(dto.getBusinessName()),
                categoryValue,
                idNumber,
                blankToNull(dto.getWard()),
                blankToNull(dto.getLandmark()),
                blankToNull(dto.getResidentialAddress()),
                dto.getLatitude(),
                dto.getLongitude(),
                dto.hasPhoto() ? dto.getPhotoData() : null,
                dto.hasPhoto() ? (dto.getPhotoContentType() != null ? dto.getPhotoContentType() : "image/jpeg") : null,
                assistedBy != null ? assistedBy.getId() : null,
                Timestamp.valueOf(now)
        );

        Integer actorId = assistedBy != null && assistedBy.getId() != null
                ? assistedBy.getId().intValue() : (int) userId;
        verificationService.writeAudit(
                "VENDOR_REGISTRATION",
                userId,
                null,
                "PENDING",
                actorId,
                assistedBy != null
                        ? "Assisted vendor registration recorded by user #" + actorId
                        : "Self-registration submitted",
                null,
                "review=NEW"
        );
        var outcome = verificationService.evaluateVendor(userId, actorId, "REGISTRATION");

        User createdUser = new User(name, email, phone, passwordHash, Role.VENDOR);
        createdUser.setId(userId);
        Vendor vendor = new Vendor();
        vendor.setId(userId);
        vendor.setUser(createdUser);
        vendor.setVendorCode(vendorCode);
        vendor.setIdNumber(idNumber);
        vendor.setCategory(dto.getCategory());
        vendor.setBusinessName(blankToNull(dto.getBusinessName()));
        vendor.setVerificationStatus("VERIFIED".equals(outcome.verification())
                ? VerificationStatus.FIELD_VERIFIED
                : VerificationStatus.UNVERIFIED);
        return vendor;
    }

    private String generateUniqueVendorCode() {
        String year = String.valueOf(LocalDate.now().getYear());
        String code;
        Integer count;
        do {
            String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 5).toUpperCase();
            code = "VND-" + year + "-" + suffix;
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM vendor_profile WHERE vendor_code = ?", Integer.class, code);
        } while (count != null && count > 0);
        return code;
    }

    private static String mapCategoryToP1(VendorCategory category) {
        return switch (category) {
            case VEGETABLES, FRUITS -> "Fruits & vegetables";
            case FOOD -> "Food & beverages";
            case CLOTHING -> "Clothing";
            case FLOWERS -> "Flowers";
            case OTHER -> "Other";
        };
    }

    private static String blankToNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }
}
