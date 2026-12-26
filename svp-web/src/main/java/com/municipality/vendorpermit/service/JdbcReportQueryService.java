package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.dto.CategoryReportRow;
import com.municipality.vendorpermit.dto.ZoneReportRow;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.ZoneStatus;
import com.svp.util.Db;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Strictly read-only JDBC query service for public microzone pages,
 * vendor/admin dashboards, and municipal analytics/reports under
 * {@code mysql-test} and {@code mysql} profiles.
 * <p>
 * Never mutates database state (never calls {@code refreshExpiredPermits()})
 * and avoids N+1 queries and BLOB loading.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class JdbcReportQueryService {

    public record VendorDashboardData(
            Vendor vendor,
            Permit activePermit,
            int vouchCount,
            List<JdbcAllocationQueryService.ApplicationSummary> applications,
            int violationCount,
            int complaintCount
    ) {}

    private final JdbcCertificateAdapterService certAdapter;
    private final JdbcAllocationQueryService allocationQueryService;

    public JdbcReportQueryService(JdbcCertificateAdapterService certAdapter,
                                  JdbcAllocationQueryService allocationQueryService) {
        this.certAdapter = certAdapter;
        this.allocationQueryService = allocationQueryService;
    }

    public List<Microzone> findAllZones() throws SQLException {
        return loadZones(false);
    }

    public List<Microzone> findAllActiveZones() throws SQLException {
        return loadZones(true);
    }

    public Map<Long, Long> getOccupancyMap() throws SQLException {
        Map<Long, Long> map = new HashMap<>();
        String sql = """
                SELECT s.zone_id, COUNT(p.permit_id) AS active_count
                FROM slot s
                LEFT JOIN permit p ON p.slot_id = s.slot_id AND p.status = 'ACTIVE'
                GROUP BY s.zone_id
                """;
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                map.put(rs.getLong("zone_id"), rs.getLong("active_count"));
            }
        }
        return map;
    }

    public VendorDashboardData loadVendorDashboard(long userId) throws SQLException {
        Vendor vendor = certAdapter.loadVendorByUserId(userId);
        Permit activePermit = certAdapter.findActivePermitForVendor(userId, vendor).orElse(null);
        var applications = allocationQueryService.listVendorApplications((int) userId);

        int vouchCount = 0;
        int violationCount = 0;
        int complaintCount = 0;

        try (Connection c = Db.get()) {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COUNT(DISTINCT vv.voucher_vendor_id)
                    FROM vendor_vouches vv
                    JOIN vendor_profile vp ON vp.vendor_id = vv.voucher_vendor_id
                    WHERE vv.target_vendor_id = ? AND vp.verification = 'VERIFIED'
                    """)) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) vouchCount = rs.getInt(1);
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM violations WHERE vendor_id = ?")) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) violationCount = rs.getInt(1);
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM complaints WHERE vendor_id = ?")) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) complaintCount = rs.getInt(1);
                }
            }
        }

        return new VendorDashboardData(vendor, activePermit, vouchCount, applications, violationCount, complaintCount);
    }

    public Map<String, Object> getAdminDashboardStats() throws SQLException {
        Map<String, Object> stats = new HashMap<>();
        try (Connection c = Db.get()) {
            long totalVendors = queryCount(c, "SELECT COUNT(*) FROM vendor_profile");
            long totalCapacity = queryCount(c, "SELECT COUNT(*) * 2 FROM slot");

            long submittedApps = 0;
            long selectedApps = 0;
            long waitlistedApps = 0;
            long approvedApps = 0;
            long rejectedApps = 0;
            long ineligibleApps = 0;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT status, COUNT(*) AS cnt FROM application GROUP BY status");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String st = rs.getString("status");
                    long cnt = rs.getLong("cnt");
                    switch (st) {
                        case "SUBMITTED" -> submittedApps = cnt;
                        case "SELECTED" -> selectedApps = cnt;
                        case "WAITLISTED" -> waitlistedApps = cnt;
                        case "APPROVED" -> approvedApps = cnt;
                        case "REJECTED" -> rejectedApps = cnt;
                        case "INELIGIBLE" -> ineligibleApps = cnt;
                        default -> { }
                    }
                }
            }

            long reservedPermits = 0;
            long activePermits = 0;
            long expiredPermits = 0;
            long revokedPermits = 0;
            long cancelledPermits = 0;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT status, COUNT(*) AS cnt FROM permit GROUP BY status");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String st = rs.getString("status");
                    long cnt = rs.getLong("cnt");
                    switch (st) {
                        case "RESERVED" -> reservedPermits = cnt;
                        case "ACTIVE" -> activePermits = cnt;
                        case "EXPIRED" -> expiredPermits = cnt;
                        case "REVOKED" -> revokedPermits = cnt;
                        case "CANCELLED" -> cancelledPermits = cnt;
                        default -> { }
                    }
                }
            }

            long totalViolations = 0;
            long unpaidFines = 0;
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COUNT(*) AS total_cnt,
                           COALESCE(SUM(CASE WHEN fine_status = 'UNPAID' THEN 1 ELSE 0 END), 0) AS unpaid_cnt
                    FROM violations
                    """);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    totalViolations = rs.getLong("total_cnt");
                    unpaidFines = rs.getLong("unpaid_cnt");
                }
            }

            long openComplaints = queryCount(c,
                    "SELECT COUNT(*) FROM complaints WHERE status IN ('OPEN', 'IN_REVIEW')");

            int occupancyPercent = totalCapacity > 0
                    ? (int) Math.min(100, Math.round((activePermits * 100.0) / totalCapacity))
                    : 0;

            long pendingApps = submittedApps + selectedApps;
            stats.put("totalVendors", totalVendors);
            stats.put("pendingApps", pendingApps);
            stats.put("submittedApps", submittedApps);
            stats.put("selectedApps", selectedApps);
            stats.put("approvedApps", approvedApps);
            stats.put("waitlistedApps", waitlistedApps);
            stats.put("rejectedApps", rejectedApps);
            stats.put("ineligibleApps", ineligibleApps);
            stats.put("reservedPermits", reservedPermits);
            stats.put("activePermits", activePermits);
            stats.put("expiredPermits", expiredPermits);
            stats.put("revokedPermits", revokedPermits);
            stats.put("cancelledPermits", cancelledPermits);
            stats.put("totalCapacity", totalCapacity);
            stats.put("occupancyPercent", occupancyPercent);
            stats.put("totalViolations", totalViolations);
            stats.put("unpaidFines", unpaidFines);
            stats.put("openComplaints", openComplaints);
        }
        return stats;
    }

    public List<ZoneReportRow> getZoneReportRows() throws SQLException {
        List<Microzone> zones = loadZones(false);
        Map<Long, Long> activeByZone = new HashMap<>();
        Map<Long, Long> waitlistedByZone = new HashMap<>();
        Map<Long, Long> violationsByZone = new HashMap<>();
        Map<Long, BigDecimal> finesByZone = new HashMap<>();

        try (Connection c = Db.get()) {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT s.zone_id, COUNT(p.permit_id) AS active_cnt
                    FROM slot s
                    LEFT JOIN permit p ON p.slot_id = s.slot_id AND p.status = 'ACTIVE'
                    GROUP BY s.zone_id
                    """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    activeByZone.put(rs.getLong("zone_id"), rs.getLong("active_cnt"));
                }
            }

            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT zone_id, COUNT(*) AS wait_cnt
                    FROM waitlist
                    WHERE status = 'WAITING'
                    GROUP BY zone_id
                    """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    waitlistedByZone.put(rs.getLong("zone_id"), rs.getLong("wait_cnt"));
                }
            }

            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT inspected_zone_id, COUNT(*) AS v_cnt, COALESCE(SUM(fine_amount), 0) AS total_fines
                    FROM violations
                    WHERE inspected_zone_id IS NOT NULL
                    GROUP BY inspected_zone_id
                    """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long zid = rs.getLong("inspected_zone_id");
                    violationsByZone.put(zid, rs.getLong("v_cnt"));
                    finesByZone.put(zid, rs.getBigDecimal("total_fines"));
                }
            }
        }

        List<ZoneReportRow> rows = new ArrayList<>();
        for (Microzone z : zones) {
            long active = activeByZone.getOrDefault(z.getId(), 0L);
            int pct = z.getCapacity() > 0
                    ? (int) Math.min(100, Math.round((active * 100.0) / z.getCapacity()))
                    : 0;
            rows.add(new ZoneReportRow(
                    z,
                    active,
                    pct,
                    waitlistedByZone.getOrDefault(z.getId(), 0L),
                    violationsByZone.getOrDefault(z.getId(), 0L),
                    finesByZone.getOrDefault(z.getId(), BigDecimal.ZERO)
            ));
        }
        return rows;
    }

    public List<CategoryReportRow> getCategoryReportRows() throws SQLException {
        Map<VendorCategory, Long> vendorCounts = new EnumMap<>(VendorCategory.class);
        Map<VendorCategory, Long> activePermitCounts = new EnumMap<>(VendorCategory.class);
        Map<VendorCategory, Long> pendingAppCounts = new EnumMap<>(VendorCategory.class);
        Map<VendorCategory, Long> violationCounts = new EnumMap<>(VendorCategory.class);
        Map<VendorCategory, BigDecimal> fineTotals = new EnumMap<>(VendorCategory.class);

        try (Connection c = Db.get()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT category, COUNT(*) AS cnt FROM vendor_profile GROUP BY category");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    VendorCategory cat = mapP1Category(rs.getString("category"));
                    vendorCounts.merge(cat, rs.getLong("cnt"), Long::sum);
                }
            }

            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT vp.category, COUNT(*) AS cnt
                    FROM permit p
                    JOIN vendor_profile vp ON vp.vendor_id = p.vendor_id
                    WHERE p.status = 'ACTIVE'
                    GROUP BY vp.category
                    """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    VendorCategory cat = mapP1Category(rs.getString("category"));
                    activePermitCounts.merge(cat, rs.getLong("cnt"), Long::sum);
                }
            }

            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT vp.category, COUNT(*) AS cnt
                    FROM application a
                    JOIN vendor_profile vp ON vp.vendor_id = a.vendor_id
                    WHERE a.status IN ('SUBMITTED', 'SELECTED', 'WAITLISTED')
                    GROUP BY vp.category
                    """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    VendorCategory cat = mapP1Category(rs.getString("category"));
                    pendingAppCounts.merge(cat, rs.getLong("cnt"), Long::sum);
                }
            }

            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT vp.category, COUNT(*) AS cnt, COALESCE(SUM(v.fine_amount), 0) AS fines
                    FROM violations v
                    JOIN vendor_profile vp ON vp.vendor_id = v.vendor_id
                    GROUP BY vp.category
                    """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    VendorCategory cat = mapP1Category(rs.getString("category"));
                    violationCounts.merge(cat, rs.getLong("cnt"), Long::sum);
                    fineTotals.merge(cat, rs.getBigDecimal("fines"), BigDecimal::add);
                }
            }
        }

        List<CategoryReportRow> rows = new ArrayList<>();
        for (VendorCategory cat : VendorCategory.values()) {
            rows.add(new CategoryReportRow(
                    cat,
                    vendorCounts.getOrDefault(cat, 0L),
                    activePermitCounts.getOrDefault(cat, 0L),
                    pendingAppCounts.getOrDefault(cat, 0L),
                    violationCounts.getOrDefault(cat, 0L),
                    fineTotals.getOrDefault(cat, BigDecimal.ZERO)
            ));
        }
        return rows;
    }

    private List<Microzone> loadZones(boolean activeOnly) throws SQLException {
        String filter = activeOnly ? "WHERE z.vending_allowed = 1 " : "";
        String sql = """
                SELECT z.zone_id, z.code, z.name, z.area, z.address, z.landmark,
                       z.latitude, z.longitude, z.vending_allowed, z.description,
                       COUNT(DISTINCT s.slot_id) AS slot_count
                FROM zone z
                LEFT JOIN slot s ON s.zone_id = z.zone_id
                """ + filter + """
                GROUP BY z.zone_id, z.code, z.name, z.area, z.address, z.landmark,
                         z.latitude, z.longitude, z.vending_allowed, z.description
                ORDER BY z.name ASC
                """;

        Map<Long, Set<VendorCategory>> categoriesByZone = new HashMap<>();
        List<Microzone> zones = new ArrayList<>();

        try (Connection c = Db.get()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT zone_id, category FROM zone_allowed_category");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    categoriesByZone
                            .computeIfAbsent(rs.getLong("zone_id"), k -> new LinkedHashSet<>())
                            .add(mapP1Category(rs.getString("category")));
                }
            }

            try (PreparedStatement ps = c.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong("zone_id");
                    String name = rs.getString("name");
                    Microzone mz = new Microzone();
                    mz.setId(id);
                    mz.setCode(rs.getString("code") != null ? rs.getString("code") : "Z-" + id);
                    mz.setName(name);
                    mz.setArea(rs.getString("area") != null ? rs.getString("area") : name);
                    mz.setAddress(rs.getString("address"));
                    mz.setLandmark(rs.getString("landmark"));
                    double lat = rs.getDouble("latitude");
                    if (!rs.wasNull()) mz.setLatitude(lat);
                    double lon = rs.getDouble("longitude");
                    if (!rs.wasNull()) mz.setLongitude(lon);
                    mz.setCapacity(rs.getInt("slot_count") * 2);
                    mz.setAllowedCategories(categoriesByZone.getOrDefault(id, Set.of()));
                    mz.setStatus(rs.getBoolean("vending_allowed") ? ZoneStatus.ACTIVE : ZoneStatus.INACTIVE);
                    mz.setDescription(rs.getString("description"));
                    zones.add(mz);
                }
            }
        }
        return zones;
    }

    private static long queryCount(Connection c, String sql) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static VendorCategory mapP1Category(String cat) {
        if (cat == null) return VendorCategory.OTHER;
        String lower = cat.toLowerCase();
        if (lower.contains("vegetable")) return VendorCategory.VEGETABLES;
        if (lower.contains("fruit")) return VendorCategory.FRUITS;
        if (lower.contains("food") || lower.contains("beverage") || lower.contains("tea") || lower.contains("snack")) {
            return VendorCategory.FOOD;
        }
        if (lower.contains("cloth") || lower.contains("garment")) return VendorCategory.CLOTHING;
        if (lower.contains("flower")) return VendorCategory.FLOWERS;
        return VendorCategory.OTHER;
    }
}
