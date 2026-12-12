package com.svp.service;

import com.svp.dao.SlotDao;
import com.svp.model.Shift;
import com.svp.model.SlotView;
import com.svp.util.Db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/** P2's "Find a Spot" page calls this. */
public final class SlotService {
    private SlotService() { }

    public static List<SlotView> listSlots(Integer zoneId, Shift shift) throws SQLException {
        try (Connection c = Db.get()) {
            return SlotDao.listSlots(c, zoneId, shift);
        }
    }
}
