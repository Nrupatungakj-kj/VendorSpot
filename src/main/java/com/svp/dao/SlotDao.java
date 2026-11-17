
package com.svp.dao;

import com.svp.model.Shift;
import com.svp.model.SlotView;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class SlotDao {

    private SlotDao() { }

    public static List<SlotView> listSlots(
            Connection c, Integer zoneId, Shift shift) throws SQLException {

        String sql = """
            SELECT
                s.slot_id,
                z.zone_id,
                z.name AS zone_name,
                s.slot_no,
                EXISTS (
                    SELECT 1
                    FROM permit p
                    WHERE p.slot_id = s.slot_id
                      AND p.shift = ?
                      AND p.holds_slot = 1
                ) AS taken,
                COALESCE(sd.demand_level, 'UNKNOWN') AS demand_level
            FROM slot s
            JOIN zone z ON z.zone_id = s.zone_id
            LEFT JOIN slot_demand sd
                ON sd.slot_id = s.slot_id AND sd.shift = ?
            WHERE z.vending_allowed = 1
              AND (? IS NULL OR z.zone_id = ?)
            ORDER BY z.name, s.slot_no
            """;

        List<SlotView> slots = new ArrayList<>();

        try (PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setString(1, shift.name());
            ps.setString(2, shift.name());

            if (zoneId == null) {
                ps.setNull(3, java.sql.Types.INTEGER);
                ps.setNull(4, java.sql.Types.INTEGER);
            } else {
                ps.setInt(3, zoneId);
                ps.setInt(4, zoneId);
            }

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(new SlotView(
                        rs.getInt("slot_id"),
                        rs.getInt("zone_id"),
                        rs.getString("zone_name"),
                        rs.getString("slot_no"),
                        shift,
                        rs.getBoolean("taken"),
                        rs.getString("demand_level")
                    ));
                }
            }
        }

        return slots;
    }

    public static int zoneIdOf(Connection c, int slotId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT zone_id FROM slot WHERE slot_id = ?")) {
            ps.setInt(1, slotId);

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalArgumentException("Unknown slot id " + slotId);
                }
                return rs.getInt(1);
            }
        }
    }
}
