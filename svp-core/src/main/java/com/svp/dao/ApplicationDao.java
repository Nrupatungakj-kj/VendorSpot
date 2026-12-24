
package com.svp.dao;

import com.svp.model.Choice;
import com.svp.model.DrawApp;
import com.svp.model.Shift;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

public final class ApplicationDao {
    private ApplicationDao() { }

    /** Backward-compatible method for applications without a preferred zone. */
    public static long create(
            Connection c, int vendorId, int windowId,
            List<Choice> choices) throws SQLException {

        return create(c, vendorId, windowId, null, choices);
    }

    /** Saves a SUBMITTED application with its preferred zone and ranked choices. */
    public static long create(
            Connection c, int vendorId, int windowId,
            Integer preferredZoneId, List<Choice> choices) throws SQLException {

        long appId;

        String sql = """
                INSERT INTO application
                    (vendor_id, window_id, preferred_zone_id, status)
                VALUES (?, ?, ?, 'SUBMITTED')
                """;

        try (PreparedStatement ps =
                     c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setInt(1, vendorId);
            ps.setInt(2, windowId);

            if (preferredZoneId == null) {
                ps.setNull(3, java.sql.Types.INTEGER);
            } else {
                ps.setInt(3, preferredZoneId);
            }

            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("Creating application failed: no ID returned.");
                }
                appId = keys.getLong(1);
            }
        }

        String csql = """
                INSERT INTO application_choice
                    (app_id, rank_no, slot_id, shift)
                VALUES (?, ?, ?, ?)
                """;

        try (PreparedStatement ps = c.prepareStatement(csql)) {
            int rank = 1;

            for (Choice ch : choices) {
                ps.setLong(1, appId);
                ps.setInt(2, rank++);
                ps.setInt(3, ch.slotId());
                ps.setString(4, ch.shift().name());
                ps.addBatch();
            }

            ps.executeBatch();
        }

        return appId;
    }

    /**
     * Loads SUBMITTED applications from VERIFIED vendors.
     * Results have a stable initial order by app_id.
     */
    public static List<DrawApp> findForDraw(
            Connection c, int windowId) throws SQLException {

        String sql = """
                SELECT
                    a.app_id,
                    a.vendor_id,
                    vp.category,
                    a.preferred_zone_id,
                    a.created_at
                FROM application a
                JOIN vendor_profile vp
                    ON vp.vendor_id = a.vendor_id
                WHERE a.window_id = ?
                  AND a.status = 'SUBMITTED'
                  AND vp.verification = 'VERIFIED'
                ORDER BY a.created_at ASC, a.app_id ASC
                """;

        List<DrawApp> result = new ArrayList<>();

        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, windowId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long appId = rs.getLong("app_id");

                    int preferredZoneValue =
                            rs.getInt("preferred_zone_id");

                    Integer preferredZoneId =
                            rs.wasNull() ? null : preferredZoneValue;

                    Timestamp createdTimestamp =
                            rs.getTimestamp("created_at");

                    result.add(new DrawApp(
                            appId,
                            rs.getInt("vendor_id"),
                            rs.getString("category"),
                            preferredZoneId,
                            createdTimestamp.toLocalDateTime(),
                            choicesOf(c, appId)
                    ));
                }
            }
        }

        return result;
    }

    private static List<Choice> choicesOf(
            Connection c, long appId) throws SQLException {

        List<Choice> list = new ArrayList<>();

        String sql = """
                SELECT slot_id, shift
                FROM application_choice
                WHERE app_id = ?
                ORDER BY rank_no
                """;

        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, appId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new Choice(
                            rs.getInt("slot_id"),
                            Shift.valueOf(rs.getString("shift"))
                    ));
                }
            }
        }

        return list;
    }

    public static void setStatus(
            Connection c, long appId, String status,
            String reasonCode, String reasonText) throws SQLException {

        String sql = """
                UPDATE application
                SET status = ?, reason_code = ?, reason_text = ?
                WHERE app_id = ?
                """;

        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setString(2, reasonCode);
            ps.setString(3, reasonText);
            ps.setLong(4, appId);
            ps.executeUpdate();
        }
    }

    public static String getStatus(
            Connection c, long appId) throws SQLException {

        try (PreparedStatement ps = c.prepareStatement(
                "SELECT status FROM application WHERE app_id = ?")) {

            ps.setLong(1, appId);

            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }
    /** Updates optional web submission metadata on an existing application row. */
    public static void updateSubmissionDetails(
            Connection c,
            long appId,
            String stallDetails,
            String docName,
            String docContentType,
            byte[] docData) throws SQLException {

        String sql = """
                UPDATE application
                SET stall_details = ?,
                    document_original_name = ?,
                    document_content_type = ?,
                    document_data = ?
                WHERE app_id = ?
                """;

        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (stallDetails == null) {
                ps.setNull(1, java.sql.Types.VARCHAR);
            } else {
                ps.setString(1, stallDetails);
            }
            if (docName == null) {
                ps.setNull(2, java.sql.Types.VARCHAR);
            } else {
                ps.setString(2, docName);
            }
            if (docContentType == null) {
                ps.setNull(3, java.sql.Types.VARCHAR);
            } else {
                ps.setString(3, docContentType);
            }
            if (docData == null || docData.length == 0) {
                ps.setNull(4, java.sql.Types.LONGVARBINARY);
            } else {
                ps.setBytes(4, docData);
            }
            ps.setLong(5, appId);

            int updated = ps.executeUpdate();
            if (updated != 1) {
                throw new SQLException("Application not found for submission details update: " + appId);
            }
        }
    }

    public static boolean hasApplication(
        Connection c, int vendorId, int windowId)
        throws SQLException {

    String sql = """
            SELECT 1
            FROM application
            WHERE vendor_id = ? AND window_id = ?
            LIMIT 1
            """;

    try (PreparedStatement ps = c.prepareStatement(sql)) {
        ps.setInt(1, vendorId);
        ps.setInt(2, windowId);

        try (ResultSet rs = ps.executeQuery()) {
            return rs.next();
        }
    }
}
}
