package com.svp.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;

/** Writes the append-only history. Never update or delete audit rows. */
public final class AuditDao {
    private AuditDao() { }

    public static void log(Connection c, String entityType, long entityId,
                           String oldStatus, String newStatus, Integer actorId, String reason) throws SQLException {
        String sql = "INSERT INTO audit_log(entity_type, entity_id, old_status, new_status, actor_id, reason) "
                   + "VALUES (?,?,?,?,?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, entityType);
            ps.setLong(2, entityId);
            ps.setString(3, oldStatus);
            ps.setString(4, newStatus);
            if (actorId == null) ps.setNull(5, Types.INTEGER); else ps.setInt(5, actorId);
            ps.setString(6, reason);
            ps.executeUpdate();
        }
    }
}
