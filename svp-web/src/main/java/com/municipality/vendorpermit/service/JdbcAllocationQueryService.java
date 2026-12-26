package com.municipality.vendorpermit.service;

import com.svp.dao.WindowDao;
import com.svp.dao.ZoneCategoryDao;
import com.svp.model.Shift;
import com.svp.model.SlotView;
import com.svp.model.Window;
import com.svp.service.SlotService;
import com.svp.util.Db;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Strictly read-only Spring JDBC query service for allocation windows, zones/slots,
 * vendor applications, admin review queues, permits, waitlists, audit logs, and draw logs.
 * Delegates slot availability and window/category lookups to {@code svp-core} where applicable.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class JdbcAllocationQueryService {

    private static final List<String> ADMIN_QUEUE_STATUSES = List.of(
            "SUBMITTED", "SELECTED", "WAITLISTED", "INELIGIBLE", "APPROVED", "REJECTED"
    );

    public record WindowSummary(int windowId, String name, String status, LocalDate permitStart, LocalDate permitEnd) {}

    public record ZoneSummary(
            int zoneId,
            String code,
            String name,
            String areaType,
            String area,
            String address,
            String landmark,
            Double latitude,
            Double longitude,
            boolean vendingAllowed,
            int totalSlots,
            int occupiedSlotShifts,
            Set<String> allowedCategories
    ) {}

    public record ChoiceSummary(int rankNo, int slotId, String slotNo, int zoneId, String zoneName, String shift) {}

    public record PermitSummary(
            long permitId,
            String permitNumber,
            int vendorId,
            String vendorCode,
            String vendorName,
            int slotId,
            String slotNo,
            int zoneId,
            String zoneName,
            String shift,
            LocalDate startDate,
            LocalDate endDate,
            String status,
            boolean holdsSlot,
            Long appId,
            Integer windowId,
            int renewalCount,
            LocalDateTime lastRenewedAt,
            String revocationReason,
            LocalDateTime createdAt
    ) {}

    public record ApplicationSummary(
            long appId,
            int vendorId,
            String vendorCode,
            String vendorName,
            String vendorCategory,
            String vendorVerification,
            int windowId,
            String windowName,
            Integer preferredZoneId,
            String preferredZoneName,
            String status,
            String reasonCode,
            String reasonText,
            String stallDetails,
            boolean hasDocument,
            String documentOriginalName,
            LocalDateTime createdAt,
            LocalDateTime reviewedAt,
            String adminRemarks,
            List<ChoiceSummary> choices,
            PermitSummary permit
    ) {}

    public record WaitlistSummary(
            long waitId,
            long appId,
            int windowId,
            String windowName,
            int zoneId,
            String zoneName,
            String shift,
            int position,
            String status,
            int vendorId,
            String vendorCode,
            String vendorName,
            String applicationStatus
    ) {}

    public record AuditSummary(
            long logId,
            String entityType,
            long entityId,
            String oldStatus,
            String newStatus,
            String oldDetail,
            String newDetail,
            Integer actorId,
            String actorName,
            String reason,
            LocalDateTime createdAt
    ) {}

    public record DrawSummary(
            long drawId,
            int windowId,
            String windowName,
            long seed,
            String orderCsv,
            Integer runBy,
            String runByName,
            LocalDateTime runAt
    ) {}

    public record PagedResult<T>(List<T> items, int page, int size, long totalElements) {
        public int totalPages() {
            return size <= 0 ? 0 : (int) Math.ceil((double) totalElements / size);
        }
    }

    // --- A. ALLOCATION WINDOWS ---

    public List<WindowSummary> listWindows() throws SQLException {
        String sql = "SELECT window_id, name, status, permit_start, permit_end FROM allocation_window ORDER BY window_id DESC";
        List<WindowSummary> out = new ArrayList<>();
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new WindowSummary(
                        rs.getInt("window_id"),
                        rs.getString("name"),
                        rs.getString("status"),
                        toLocalDate(rs.getDate("permit_start")),
                        toLocalDate(rs.getDate("permit_end"))
                ));
            }
        }
        return out;
    }

    public Optional<WindowSummary> findWindowById(int windowId) throws SQLException {
        try (Connection c = Db.get()) {
            Window w = WindowDao.get(c, windowId);
            if (w == null) {
                return Optional.empty();
            }
            return Optional.of(new WindowSummary(w.windowId(), w.name(), w.status(), w.permitStart(), w.permitEnd()));
        }
    }

    // --- B. SLOTS & ZONES ---

    public List<SlotView> listSlots(Integer zoneId, Shift shift) throws SQLException {
        return SlotService.listSlots(zoneId, shift);
    }

    /**
     * Lists slot numbers for a restricted ({@code vending_allowed = 0}) zone so the
     * map explorer can display configured slots as restricted without modifying P1 {@code SlotDao}.
     */
    public List<String> listRestrictedZoneSlotNos(int zoneId) throws SQLException {
        List<String> out = new ArrayList<>();
        String sql = "SELECT slot_no FROM slot WHERE zone_id = ? ORDER BY slot_no";
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, zoneId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString("slot_no"));
                }
            }
        }
        return out;
    }

    public Set<String> findAllowedCategories(int zoneId) throws SQLException {
        try (Connection c = Db.get()) {
            return Collections.unmodifiableSet(
                    new java.util.LinkedHashSet<>(ZoneCategoryDao.findAllowedCategories(c, zoneId)));
        }
    }

    public List<ZoneSummary> listZonesWithCategories() throws SQLException {
        Map<Integer, Set<String>> categoriesByZone = new LinkedHashMap<>();
        String catSql = "SELECT zone_id, category FROM zone_allowed_category ORDER BY zone_id, category";

        String zoneSql = """
                SELECT z.zone_id, z.code, z.name, z.area_type, z.area, z.address, z.landmark,
                       z.latitude, z.longitude, z.vending_allowed,
                       (SELECT COUNT(*) FROM slot s WHERE s.zone_id = z.zone_id) AS total_slots,
                       (SELECT COUNT(*)
                        FROM permit p
                        JOIN slot s ON s.slot_id = p.slot_id
                        WHERE s.zone_id = z.zone_id AND p.holds_slot = 1) AS occupied_slot_shifts
                FROM zone z
                ORDER BY z.zone_id ASC
                """;

        List<ZoneSummary> out = new ArrayList<>();
        try (Connection c = Db.get()) {
            try (PreparedStatement ps = c.prepareStatement(catSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    categoriesByZone
                            .computeIfAbsent(rs.getInt("zone_id"), k -> new java.util.LinkedHashSet<>())
                            .add(rs.getString("category"));
                }
            }
            try (PreparedStatement ps = c.prepareStatement(zoneSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int zid = rs.getInt("zone_id");
                    out.add(new ZoneSummary(
                            zid,
                            rs.getString("code"),
                            rs.getString("name"),
                            rs.getString("area_type"),
                            rs.getString("area"),
                            rs.getString("address"),
                            rs.getString("landmark"),
                            getNullableDouble(rs, "latitude"),
                            getNullableDouble(rs, "longitude"),
                            rs.getBoolean("vending_allowed"),
                            rs.getInt("total_slots"),
                            rs.getInt("occupied_slot_shifts"),
                            Collections.unmodifiableSet(categoriesByZone.getOrDefault(zid, Set.of()))
                    ));
                }
            }
        }
        return out;
    }

    // --- C. VENDOR APPLICATIONS ---

    public List<ApplicationSummary> listVendorApplications(int vendorId) throws SQLException {
        String sql = """
                SELECT a.app_id, a.vendor_id, vp.vendor_code, u.full_name AS vendor_name,
                       vp.category AS vendor_category, vp.verification AS vendor_verification,
                       a.window_id, w.name AS window_name,
                       a.preferred_zone_id, pz.name AS preferred_zone_name,
                       a.status, a.reason_code, a.reason_text, a.stall_details,
                       (a.document_data IS NOT NULL AND OCTET_LENGTH(a.document_data) > 0) AS has_document,
                       a.document_original_name, a.created_at, a.reviewed_at, a.admin_remarks
                FROM application a
                JOIN users u ON u.user_id = a.vendor_id
                LEFT JOIN vendor_profile vp ON vp.vendor_id = a.vendor_id
                JOIN allocation_window w ON w.window_id = a.window_id
                LEFT JOIN zone pz ON pz.zone_id = a.preferred_zone_id
                WHERE a.vendor_id = ?
                ORDER BY a.created_at DESC, a.app_id DESC
                """;
        try (Connection c = Db.get()) {
            return loadApplicationsWithDetails(c, sql, List.of(vendorId));
        }
    }

    // --- D. ADMIN ALLOCATION QUEUE ---

    public PagedResult<ApplicationSummary> listAdminApplications(Integer windowId, String statusFilter, int page, int size) throws SQLException {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        String cleanStatus = (statusFilter != null && !statusFilter.isBlank() && !"ALL".equalsIgnoreCase(statusFilter))
                ? statusFilter.trim().toUpperCase() : null;

        String where = " WHERE (? IS NULL OR a.window_id = ?) AND (? IS NULL OR a.status = ?) ";
        String countSql = "SELECT COUNT(*) FROM application a " + where;
        String dataSql = """
                SELECT a.app_id, a.vendor_id, vp.vendor_code, u.full_name AS vendor_name,
                       vp.category AS vendor_category, vp.verification AS vendor_verification,
                       a.window_id, w.name AS window_name,
                       a.preferred_zone_id, pz.name AS preferred_zone_name,
                       a.status, a.reason_code, a.reason_text, a.stall_details,
                       (a.document_data IS NOT NULL AND OCTET_LENGTH(a.document_data) > 0) AS has_document,
                       a.document_original_name, a.created_at, a.reviewed_at, a.admin_remarks
                FROM application a
                JOIN users u ON u.user_id = a.vendor_id
                LEFT JOIN vendor_profile vp ON vp.vendor_id = a.vendor_id
                JOIN allocation_window w ON w.window_id = a.window_id
                LEFT JOIN zone pz ON pz.zone_id = a.preferred_zone_id
                """ + where + " ORDER BY a.created_at DESC, a.app_id DESC LIMIT ? OFFSET ?";

        List<Object> filterParams = new ArrayList<>();
        filterParams.add(windowId);
        filterParams.add(windowId);
        filterParams.add(cleanStatus);
        filterParams.add(cleanStatus);

        List<Object> dataParams = new ArrayList<>(filterParams);
        dataParams.add(safeSize);
        dataParams.add(safePage * safeSize);

        try (Connection c = Db.get()) {
            long total = queryCount(c, countSql, filterParams);
            List<ApplicationSummary> items = loadApplicationsWithDetails(c, dataSql, dataParams);
            return new PagedResult<>(items, safePage, safeSize, total);
        }
    }

    public Map<String, List<ApplicationSummary>> getAdminQueueGroupedByStatus(Integer windowId) throws SQLException {
        Map<String, List<ApplicationSummary>> grouped = new LinkedHashMap<>();
        for (String status : ADMIN_QUEUE_STATUSES) {
            grouped.put(status, new ArrayList<>());
        }
        PagedResult<ApplicationSummary> all = listAdminApplications(windowId, null, 0, 100);
        for (ApplicationSummary app : all.items()) {
            grouped.computeIfAbsent(app.status(), k -> new ArrayList<>()).add(app);
        }
        return grouped;
    }

    // --- E. PERMITS ---

    public List<PermitSummary> listVendorPermits(int vendorId) throws SQLException {
        String sql = permitSelectBase() + " WHERE p.vendor_id = ? ORDER BY p.created_at DESC, p.permit_id DESC";
        try (Connection c = Db.get()) {
            return queryPermits(c, sql, List.of(vendorId));
        }
    }

    public PagedResult<PermitSummary> listAdminPermits(String statusFilter, int page, int size) throws SQLException {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        String cleanStatus = (statusFilter != null && !statusFilter.isBlank() && !"ALL".equalsIgnoreCase(statusFilter))
                ? statusFilter.trim().toUpperCase() : null;

        String where = " WHERE (? IS NULL OR p.status = ?) ";
        String countSql = "SELECT COUNT(*) FROM permit p " + where;
        String dataSql = permitSelectBase() + where + " ORDER BY p.created_at DESC, p.permit_id DESC LIMIT ? OFFSET ?";

        List<Object> filterParams = new ArrayList<>();
        filterParams.add(cleanStatus);
        filterParams.add(cleanStatus);

        List<Object> dataParams = new ArrayList<>(filterParams);
        dataParams.add(safeSize);
        dataParams.add(safePage * safeSize);

        try (Connection c = Db.get()) {
            long total = queryCount(c, countSql, filterParams);
            List<PermitSummary> items = queryPermits(c, dataSql, dataParams);
            return new PagedResult<>(items, safePage, safeSize, total);
        }
    }

    // --- F. WAITLIST ---

    public PagedResult<WaitlistSummary> listWaitlist(Integer windowId, int page, int size) throws SQLException {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));

        String where = " WHERE (? IS NULL OR wl.window_id = ?) ";
        String countSql = "SELECT COUNT(*) FROM waitlist wl " + where;
        String dataSql = """
                SELECT wl.wait_id, wl.app_id, wl.window_id, w.name AS window_name,
                       wl.zone_id, z.name AS zone_name, wl.shift, wl.position, wl.status,
                       a.vendor_id, vp.vendor_code, u.full_name AS vendor_name, a.status AS app_status
                FROM waitlist wl
                JOIN application a ON a.app_id = wl.app_id
                JOIN users u ON u.user_id = a.vendor_id
                LEFT JOIN vendor_profile vp ON vp.vendor_id = a.vendor_id
                JOIN allocation_window w ON w.window_id = wl.window_id
                JOIN zone z ON z.zone_id = wl.zone_id
                """ + where + " ORDER BY wl.window_id DESC, wl.position ASC, wl.wait_id ASC LIMIT ? OFFSET ?";

        List<Object> filterParams = new ArrayList<>();
        filterParams.add(windowId);
        filterParams.add(windowId);

        List<Object> dataParams = new ArrayList<>(filterParams);
        dataParams.add(safeSize);
        dataParams.add(safePage * safeSize);

        List<WaitlistSummary> items = new ArrayList<>();
        try (Connection c = Db.get()) {
            long total = queryCount(c, countSql, filterParams);
            try (PreparedStatement ps = c.prepareStatement(dataSql)) {
                bindParams(ps, dataParams);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        items.add(new WaitlistSummary(
                                rs.getLong("wait_id"),
                                rs.getLong("app_id"),
                                rs.getInt("window_id"),
                                rs.getString("window_name"),
                                rs.getInt("zone_id"),
                                rs.getString("zone_name"),
                                rs.getString("shift"),
                                rs.getInt("position"),
                                rs.getString("status"),
                                rs.getInt("vendor_id"),
                                rs.getString("vendor_code"),
                                rs.getString("vendor_name"),
                                rs.getString("app_status")
                        ));
                    }
                }
            }
            return new PagedResult<>(items, safePage, safeSize, total);
        }
    }

    // --- G. AUDIT & DRAW HISTORY ---

    public PagedResult<AuditSummary> listAuditHistory(String entityTypeFilter, int page, int size) throws SQLException {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        String cleanType = (entityTypeFilter != null && !entityTypeFilter.isBlank() && !"ALL".equalsIgnoreCase(entityTypeFilter))
                ? entityTypeFilter.trim().toUpperCase() : null;

        String where = " WHERE (? IS NULL OR al.entity_type = ?) ";
        String countSql = "SELECT COUNT(*) FROM audit_log al " + where;
        String dataSql = """
                SELECT al.log_id, al.entity_type, al.entity_id, al.old_status, al.new_status,
                       al.old_detail, al.new_detail, al.actor_id, u.full_name AS actor_name,
                       al.reason, al.created_at
                FROM audit_log al
                LEFT JOIN users u ON u.user_id = al.actor_id
                """ + where + " ORDER BY al.log_id DESC LIMIT ? OFFSET ?";

        List<Object> filterParams = new ArrayList<>();
        filterParams.add(cleanType);
        filterParams.add(cleanType);

        List<Object> dataParams = new ArrayList<>(filterParams);
        dataParams.add(safeSize);
        dataParams.add(safePage * safeSize);

        List<AuditSummary> items = new ArrayList<>();
        try (Connection c = Db.get()) {
            long total = queryCount(c, countSql, filterParams);
            try (PreparedStatement ps = c.prepareStatement(dataSql)) {
                bindParams(ps, dataParams);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        items.add(new AuditSummary(
                                rs.getLong("log_id"),
                                rs.getString("entity_type"),
                                rs.getLong("entity_id"),
                                rs.getString("old_status"),
                                rs.getString("new_status"),
                                rs.getString("old_detail"),
                                rs.getString("new_detail"),
                                getNullableInt(rs, "actor_id"),
                                rs.getString("actor_name"),
                                rs.getString("reason"),
                                toLocalDateTime(rs.getTimestamp("created_at"))
                        ));
                    }
                }
            }
            return new PagedResult<>(items, safePage, safeSize, total);
        }
    }

    public List<DrawSummary> listDrawHistory(Integer windowId) throws SQLException {
        String sql = """
                SELECT dl.draw_id, dl.window_id, w.name AS window_name, dl.seed,
                       dl.order_csv, dl.run_by, u.full_name AS run_by_name, dl.run_at
                FROM draw_log dl
                JOIN allocation_window w ON w.window_id = dl.window_id
                LEFT JOIN users u ON u.user_id = dl.run_by
                WHERE (? IS NULL OR dl.window_id = ?)
                ORDER BY dl.draw_id DESC
                """;
        List<DrawSummary> out = new ArrayList<>();
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(sql)) {
            bindParams(ps, java.util.Arrays.asList(windowId, windowId));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new DrawSummary(
                            rs.getLong("draw_id"),
                            rs.getInt("window_id"),
                            rs.getString("window_name"),
                            rs.getLong("seed"),
                            rs.getString("order_csv"),
                            getNullableInt(rs, "run_by"),
                            rs.getString("run_by_name"),
                            toLocalDateTime(rs.getTimestamp("run_at"))
                    ));
                }
            }
        }
        return out;
    }

    // --- INTERNAL BATCH HELPERS (NO N+1) ---

    private List<ApplicationSummary> loadApplicationsWithDetails(Connection c, String sql, List<Object> params) throws SQLException {
        List<ApplicationSummary> rawApps = new ArrayList<>();
        List<Long> appIds = new ArrayList<>();

        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bindParams(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long appId = rs.getLong("app_id");
                    appIds.add(appId);
                    rawApps.add(new ApplicationSummary(
                            appId,
                            rs.getInt("vendor_id"),
                            rs.getString("vendor_code"),
                            rs.getString("vendor_name"),
                            rs.getString("vendor_category"),
                            rs.getString("vendor_verification"),
                            rs.getInt("window_id"),
                            rs.getString("window_name"),
                            getNullableInt(rs, "preferred_zone_id"),
                            rs.getString("preferred_zone_name"),
                            rs.getString("status"),
                            rs.getString("reason_code"),
                            rs.getString("reason_text"),
                            rs.getString("stall_details"),
                            rs.getBoolean("has_document"),
                            rs.getString("document_original_name"),
                            toLocalDateTime(rs.getTimestamp("created_at")),
                            toLocalDateTime(rs.getTimestamp("reviewed_at")),
                            rs.getString("admin_remarks"),
                            List.of(),
                            null
                    ));
                }
            }
        }

        if (appIds.isEmpty()) {
            return rawApps;
        }

        Map<Long, List<ChoiceSummary>> choicesByApp = loadChoicesBatch(c, appIds);
        Map<Long, PermitSummary> permitsByApp = loadPermitsByAppBatch(c, appIds);

        List<ApplicationSummary> enriched = new ArrayList<>(rawApps.size());
        for (ApplicationSummary a : rawApps) {
            enriched.add(new ApplicationSummary(
                    a.appId(), a.vendorId(), a.vendorCode(), a.vendorName(),
                    a.vendorCategory(), a.vendorVerification(),
                    a.windowId(), a.windowName(), a.preferredZoneId(), a.preferredZoneName(),
                    a.status(), a.reasonCode(), a.reasonText(), a.stallDetails(),
                    a.hasDocument(), a.documentOriginalName(), a.createdAt(), a.reviewedAt(), a.adminRemarks(),
                    Collections.unmodifiableList(choicesByApp.getOrDefault(a.appId(), List.of())),
                    permitsByApp.get(a.appId())
            ));
        }
        return enriched;
    }

    private Map<Long, List<ChoiceSummary>> loadChoicesBatch(Connection c, List<Long> appIds) throws SQLException {
        String placeholders = String.join(",", Collections.nCopies(appIds.size(), "?"));
        String sql = """
                SELECT ac.app_id, ac.rank_no, ac.slot_id, s.slot_no, z.zone_id, z.name AS zone_name, ac.shift
                FROM application_choice ac
                JOIN slot s ON s.slot_id = ac.slot_id
                JOIN zone z ON z.zone_id = s.zone_id
                WHERE ac.app_id IN (%s)
                ORDER BY ac.app_id, ac.rank_no ASC
                """.formatted(placeholders);

        Map<Long, List<ChoiceSummary>> map = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int idx = 1;
            for (Long id : appIds) {
                ps.setLong(idx++, id);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long appId = rs.getLong("app_id");
                    map.computeIfAbsent(appId, k -> new ArrayList<>()).add(new ChoiceSummary(
                            rs.getInt("rank_no"),
                            rs.getInt("slot_id"),
                            rs.getString("slot_no"),
                            rs.getInt("zone_id"),
                            rs.getString("zone_name"),
                            rs.getString("shift")
                    ));
                }
            }
        }
        return map;
    }

    private Map<Long, PermitSummary> loadPermitsByAppBatch(Connection c, List<Long> appIds) throws SQLException {
        String placeholders = String.join(",", Collections.nCopies(appIds.size(), "?"));
        String sql = permitSelectBase() + " WHERE p.app_id IN (%s) ORDER BY p.permit_id DESC".formatted(placeholders);

        Map<Long, PermitSummary> map = new LinkedHashMap<>();
        List<Object> params = new ArrayList<>(appIds);
        for (PermitSummary p : queryPermits(c, sql, params)) {
            if (p.appId() != null) {
                map.putIfAbsent(p.appId(), p);
            }
        }
        return map;
    }

    private String permitSelectBase() {
        return """
                SELECT p.permit_id, p.permit_number, p.vendor_id, vp.vendor_code, u.full_name AS vendor_name,
                       p.slot_id, s.slot_no, z.zone_id, z.name AS zone_name, p.shift,
                       p.start_date, p.end_date, p.status, p.holds_slot, p.app_id, a.window_id,
                       p.renewal_count, p.last_renewed_at, p.revocation_reason, p.created_at
                FROM permit p
                JOIN users u ON u.user_id = p.vendor_id
                LEFT JOIN vendor_profile vp ON vp.vendor_id = p.vendor_id
                JOIN slot s ON s.slot_id = p.slot_id
                JOIN zone z ON z.zone_id = s.zone_id
                LEFT JOIN application a ON a.app_id = p.app_id
                """;
    }

    private List<PermitSummary> queryPermits(Connection c, String sql, List<Object> params) throws SQLException {
        List<PermitSummary> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bindParams(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new PermitSummary(
                            rs.getLong("permit_id"),
                            rs.getString("permit_number"),
                            rs.getInt("vendor_id"),
                            rs.getString("vendor_code"),
                            rs.getString("vendor_name"),
                            rs.getInt("slot_id"),
                            rs.getString("slot_no"),
                            rs.getInt("zone_id"),
                            rs.getString("zone_name"),
                            rs.getString("shift"),
                            toLocalDate(rs.getDate("start_date")),
                            toLocalDate(rs.getDate("end_date")),
                            rs.getString("status"),
                            getNullableInt(rs, "holds_slot") != null,
                            getNullableLong(rs, "app_id"),
                            getNullableInt(rs, "window_id"),
                            rs.getInt("renewal_count"),
                            toLocalDateTime(rs.getTimestamp("last_renewed_at")),
                            rs.getString("revocation_reason"),
                            toLocalDateTime(rs.getTimestamp("created_at"))
                    ));
                }
            }
        }
        return out;
    }

    private long queryCount(Connection c, String sql, List<Object> params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bindParams(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    private static void bindParams(PreparedStatement ps, List<Object> params) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            Object val = params.get(i);
            int idx = i + 1;
            if (val == null) {
                ps.setObject(idx, null);
            } else if (val instanceof Integer iv) {
                ps.setInt(idx, iv);
            } else if (val instanceof Long lv) {
                ps.setLong(idx, lv);
            } else {
                ps.setString(idx, val.toString());
            }
        }
    }

    private static Integer getNullableInt(ResultSet rs, String col) throws SQLException {
        int val = rs.getInt(col);
        return rs.wasNull() ? null : val;
    }

    private static Long getNullableLong(ResultSet rs, String col) throws SQLException {
        long val = rs.getLong(col);
        return rs.wasNull() ? null : val;
    }

    private static Double getNullableDouble(ResultSet rs, String col) throws SQLException {
        double val = rs.getDouble(col);
        return rs.wasNull() ? null : val;
    }

    private static LocalDate toLocalDate(Date d) {
        return d != null ? d.toLocalDate() : null;
    }

    private static LocalDateTime toLocalDateTime(Timestamp ts) {
        return ts != null ? ts.toLocalDateTime() : null;
    }
}
