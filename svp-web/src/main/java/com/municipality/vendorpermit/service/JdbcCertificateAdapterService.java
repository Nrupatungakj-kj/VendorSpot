package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.PermitStatus;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.VerificationStatus;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.svp.util.Db;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/**
 * Read-only JDBC adapter for public verification, vendor photo streaming,
 * application document downloads, and {@link PdfCertificateService} POJO adaptation
 * under {@code mysql-test} / {@code mysql} profiles.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class JdbcCertificateAdapterService {

    public record DocumentPayload(long appId, long vendorId, String fileName, String contentType, byte[] data) {}

    public record PhotoPayload(String vendorCode, String contentType, byte[] data) {}

    public record VerifyViewData(
            Vendor vendor,
            Permit activePermit,
            Permit latestPermit,
            String verificationBadge,
            int vouchCount
    ) {}

    public Vendor loadVendorByUserId(long userId) throws SQLException {
        String sql = """
                SELECT u.user_id, u.full_name, u.email, u.phone, u.enabled,
                       vp.vendor_code, vp.business_name, vp.category, vp.ward, vp.landmark,
                       vp.residential_address, vp.verification
                FROM users u
                JOIN vendor_profile vp ON vp.vendor_id = u.user_id
                WHERE u.user_id = ?
                """;
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new ResourceNotFoundException("Vendor profile not found.");
                }
                return mapVendor(rs, false);
            }
        }
    }

    public Vendor loadVendorByCode(String vendorCode, boolean includePhoto) throws SQLException {
        String photoCols = includePhoto ? ", vp.photo_data, vp.photo_content_type" : "";
        String sql = """
                SELECT u.user_id, u.full_name, u.email, u.phone, u.enabled,
                       vp.vendor_code, vp.business_name, vp.category, vp.ward, vp.landmark,
                       vp.residential_address, vp.verification
                """ + photoCols + "\n" + """
                FROM vendor_profile vp
                JOIN users u ON u.user_id = vp.vendor_id
                WHERE LOWER(vp.vendor_code) = LOWER(?)
                """;
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, vendorCode.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new ResourceNotFoundException("Vendor not found: " + vendorCode);
                }
                return mapVendor(rs, includePhoto);
            }
        }
    }

    public Optional<Permit> findActivePermitForVendor(long vendorId, Vendor vendor) throws SQLException {
        String sql = """
                SELECT p.permit_id, p.permit_number, p.slot_id, p.shift, p.start_date, p.end_date, p.status,
                       p.renewal_count, s.slot_no, z.zone_id, z.code AS zone_code, z.name AS zone_name,
                       z.area, z.address, z.landmark, z.latitude, z.longitude
                FROM permit p
                JOIN slot s ON s.slot_id = p.slot_id
                JOIN zone z ON z.zone_id = s.zone_id
                WHERE p.vendor_id = ? AND p.status = 'ACTIVE'
                ORDER BY p.permit_id DESC
                LIMIT 1
                """;
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, vendorId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapPermit(rs, vendor));
            }
        }
    }

    public Optional<Permit> findLatestPermitForVendor(long vendorId, Vendor vendor) throws SQLException {
        String sql = """
                SELECT p.permit_id, p.permit_number, p.slot_id, p.shift, p.start_date, p.end_date, p.status,
                       p.renewal_count, s.slot_no, z.zone_id, z.code AS zone_code, z.name AS zone_name,
                       z.area, z.address, z.landmark, z.latitude, z.longitude
                FROM permit p
                JOIN slot s ON s.slot_id = p.slot_id
                JOIN zone z ON z.zone_id = s.zone_id
                WHERE p.vendor_id = ?
                ORDER BY p.permit_id DESC
                LIMIT 1
                """;
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, vendorId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapPermit(rs, vendor));
            }
        }
    }

    public VerifyViewData loadVerifyViewByToken(String rawToken, PermitTokenService tokenService) throws SQLException {
        if (!tokenService.isValidTokenFormat(rawToken)) {
            return new VerifyViewData(null, null, null, "INVALID_TOKEN", 0);
        }
        String tokenHash = tokenService.sha256Hex(rawToken);
        String sql = """
                SELECT u.user_id, u.full_name, u.enabled,
                       vp.vendor_code, vp.business_name, vp.category, vp.verification,
                       p.permit_id, p.permit_number, p.verification_token_hash, p.slot_id, p.shift,
                       p.start_date, p.end_date, p.status, p.renewal_count,
                       s.slot_no, z.zone_id, z.code AS zone_code, z.name AS zone_name,
                       z.area, z.address, z.landmark, z.latitude, z.longitude
                FROM permit p
                JOIN vendor_profile vp ON vp.vendor_id = p.vendor_id
                JOIN users u ON u.user_id = vp.vendor_id
                JOIN slot s ON s.slot_id = p.slot_id
                JOIN zone z ON z.zone_id = s.zone_id
                WHERE p.verification_token_hash = ?
                LIMIT 1
                """;
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, tokenHash);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new VerifyViewData(null, null, null, "INVALID_TOKEN", 0);
                }
                String storedHash = rs.getString("verification_token_hash");
                if (!tokenService.constantTimeEquals(tokenHash, storedHash)) {
                    return new VerifyViewData(null, null, null, "INVALID_TOKEN", 0);
                }

                User u = new User();
                u.setId(rs.getLong("user_id"));
                u.setName(rs.getString("full_name"));
                u.setEnabled(rs.getBoolean("enabled"));
                u.setRole(Role.VENDOR);

                Vendor vendor = new Vendor();
                vendor.setId(u.getId());
                vendor.setUser(u);
                vendor.setVendorCode(rs.getString("vendor_code"));
                vendor.setBusinessName(rs.getString("business_name"));
                vendor.setCategory(mapP1Category(rs.getString("category")));
                vendor.setVerificationStatus(mapP1Verification(rs.getString("verification")));

                Permit permit = mapPermit(rs, vendor);
                String rawStatus = permit.getRawStatus();
                String badge;
                if (!u.isEnabled()) {
                    badge = "SUSPENDED";
                } else if ("ACTIVE".equals(rawStatus) && permit.isCurrentlyValid()) {
                    badge = "VALID";
                } else if ("ACTIVE".equals(rawStatus) || "EXPIRED".equals(rawStatus)) {
                    badge = "EXPIRED";
                } else if ("CANCELLED".equalsIgnoreCase(rawStatus)) {
                    badge = "SURRENDERED";
                } else {
                    badge = "SUSPENDED";
                }

                int vouches = countVerifiedVouches(c, vendor.getId());
                return new VerifyViewData(vendor, "VALID".equals(badge) ? permit : null, permit, badge, vouches);
            }
        }
    }

    private int countVerifiedVouches(Connection c, long vendorId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                """
                SELECT COUNT(DISTINCT vv.voucher_vendor_id)
                FROM vendor_vouches vv
                JOIN vendor_profile vp ON vp.vendor_id = vv.voucher_vendor_id
                WHERE vv.target_vendor_id = ? AND vp.verification = 'VERIFIED'
                """)) {
            ps.setLong(1, vendorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public VerifyViewData loadVerifyView(String vendorCode) throws SQLException {
        Vendor vendor = loadVendorByCode(vendorCode, false);
        Permit activePermit = findActivePermitForVendor(vendor.getId(), vendor).orElse(null);
        Permit latestPermit = findLatestPermitForVendor(vendor.getId(), vendor).orElse(null);

        String badge;
        if (!vendor.getUser().isEnabled()) {
            badge = "SUSPENDED";
        } else if (activePermit != null && activePermit.isCurrentlyValid()) {
            badge = "VALID";
        } else if (latestPermit != null && "CANCELLED".equalsIgnoreCase(latestPermit.getRawStatus())) {
            badge = "SURRENDERED";
        } else if (latestPermit != null && latestPermit.getStatus() == PermitStatus.EXPIRED) {
            badge = "EXPIRED";
        } else if (latestPermit != null && latestPermit.getStatus() == PermitStatus.REVOKED) {
            badge = "SUSPENDED";
        } else {
            badge = "NO_PERMIT";
        }

        int vouches = 0;
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(
                     """
                     SELECT COUNT(DISTINCT vv.voucher_vendor_id)
                     FROM vendor_vouches vv
                     JOIN vendor_profile vp ON vp.vendor_id = vv.voucher_vendor_id
                     WHERE vv.target_vendor_id = ? AND vp.verification = 'VERIFIED'
                     """)) {
            ps.setLong(1, vendor.getId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) vouches = rs.getInt(1);
            }
        }
        return new VerifyViewData(vendor, activePermit, latestPermit, badge, vouches);
    }

    public PhotoPayload loadVendorPhoto(String vendorCode) throws SQLException {
        Vendor v = loadVendorByCode(vendorCode, true);
        if (!v.hasPhoto()) {
            return null;
        }
        return new PhotoPayload(v.getVendorCode(), v.getPhotoContentType(), v.getPhotoData());
    }

    public DocumentPayload loadApplicationDocument(long appId) throws SQLException {
        String sql = """
                SELECT app_id, vendor_id, document_original_name, document_content_type, document_data
                FROM application
                WHERE app_id = ?
                """;
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, appId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new ResourceNotFoundException("Application not found: " + appId);
                }
                byte[] data = rs.getBytes("document_data");
                if (data == null || data.length == 0) {
                    throw new ResourceNotFoundException("No supporting document was uploaded with this application.");
                }
                return new DocumentPayload(
                        rs.getLong("app_id"),
                        rs.getLong("vendor_id"),
                        rs.getString("document_original_name"),
                        rs.getString("document_content_type"),
                        data
                );
            }
        }
    }

    /**
     * Ensures only {@code ACTIVE} (non-expired) permits can be rendered as certificates;
     * {@code RESERVED}, {@code CANCELLED}, {@code EXPIRED}, and {@code REVOKED} are rejected.
     */
    public Permit requireActivePermitForCertificate(long vendorId, Vendor vendor) throws SQLException {
        Permit active = findActivePermitForVendor(vendorId, vendor).orElse(null);
        if (active == null || !active.isCurrentlyValid()) {
            throw new BusinessRuleException(
                    "Certificate PDF is only available for approved vendors with an ACTIVE, non-expired permit.");
        }
        return active;
    }

    private static Vendor mapVendor(ResultSet rs, boolean includePhoto) throws SQLException {
        User u = new User();
        u.setId(rs.getLong("user_id"));
        u.setName(rs.getString("full_name"));
        u.setEmail(rs.getString("email"));
        u.setPhone(rs.getString("phone"));
        u.setEnabled(rs.getBoolean("enabled"));
        u.setRole(Role.VENDOR);

        Vendor v = new Vendor();
        v.setId(u.getId());
        v.setUser(u);
        v.setVendorCode(rs.getString("vendor_code"));
        v.setBusinessName(rs.getString("business_name"));
        v.setCategory(mapP1Category(rs.getString("category")));
        v.setWard(rs.getString("ward"));
        v.setLandmark(rs.getString("landmark"));
        v.setResidentialAddress(rs.getString("residential_address"));
        v.setVerificationStatus(mapP1Verification(rs.getString("verification")));
        if (includePhoto) {
            v.setPhotoData(rs.getBytes("photo_data"));
            v.setPhotoContentType(rs.getString("photo_content_type"));
        }
        return v;
    }

    private static Permit mapPermit(ResultSet rs, Vendor vendor) throws SQLException {
        Microzone mz = new Microzone();
        mz.setId(rs.getLong("zone_id"));
        mz.setCode(rs.getString("zone_code") != null ? rs.getString("zone_code") : "Z-" + rs.getInt("zone_id"));
        mz.setName(rs.getString("zone_name"));
        mz.setArea(rs.getString("area") != null ? rs.getString("area") : rs.getString("zone_name"));
        mz.setAddress(rs.getString("address"));
        mz.setLandmark(rs.getString("landmark"));
        double lat = rs.getDouble("latitude");
        if (!rs.wasNull()) mz.setLatitude(lat);
        double lon = rs.getDouble("longitude");
        if (!rs.wasNull()) mz.setLongitude(lon);

        Permit p = new Permit();
        p.setId(rs.getLong("permit_id"));
        String pNum = rs.getString("permit_number");
        p.setPermitNumber(pNum != null ? pNum : "SVP-" + p.getId());
        p.setVendor(vendor);
        p.setMicrozone(mz);
        String slotNo = rs.getString("slot_no");
        String shift = rs.getString("shift");
        p.setRawSlotNo(slotNo);
        p.setShift(shift);
        p.setSpotNumber(slotNo + " (" + shift + ")");
        p.setSpotAddress(mz.getAddress());
        p.setSpotLandmark(mz.getLandmark());
        p.setSpotLatitude(mz.getLatitude());
        p.setSpotLongitude(mz.getLongitude());
        Date sd = rs.getDate("start_date");
        Date ed = rs.getDate("end_date");
        if (sd != null) p.setIssueDate(sd.toLocalDate());
        if (ed != null) p.setExpiryDate(ed.toLocalDate());
        p.setRenewalCount(rs.getInt("renewal_count"));

        String rawStatus = rs.getString("status");
        p.setRawStatus(rawStatus);
        if ("ACTIVE".equals(rawStatus)) {
            p.setStatus(PermitStatus.ACTIVE);
        } else if ("EXPIRED".equals(rawStatus)) {
            p.setStatus(PermitStatus.EXPIRED);
        } else {
            // RESERVED, CANCELLED, REVOKED are never treated as ACTIVE
            p.setStatus(PermitStatus.REVOKED);
        }
        return p;
    }

    private static VendorCategory mapP1Category(String cat) {
        if (cat == null) return VendorCategory.OTHER;
        String lower = cat.toLowerCase();
        if (lower.contains("vegetable")) return VendorCategory.VEGETABLES;
        if (lower.contains("fruit")) return VendorCategory.FRUITS;
        if (lower.contains("food") || lower.contains("beverage") || lower.contains("tea") || lower.contains("snack"))
            return VendorCategory.FOOD;
        if (lower.contains("cloth") || lower.contains("garment")) return VendorCategory.CLOTHING;
        if (lower.contains("flower")) return VendorCategory.FLOWERS;
        return VendorCategory.OTHER;
    }

    private static VerificationStatus mapP1Verification(String ver) {
        if ("VERIFIED".equals(ver)) return VerificationStatus.FIELD_VERIFIED;
        return VerificationStatus.UNVERIFIED;
    }
}
