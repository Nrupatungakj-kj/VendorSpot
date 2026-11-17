package com.svp.service;

import com.svp.dao.AuditDao;
import com.svp.util.Db;

import java.sql.Connection;
import java.sql.SQLException;

/** Other team members call this to record a status change in the history. */
public final class AuditService {
    private AuditService() { }

    public static void log(String entityType, long entityId, String oldStatus, String newStatus,
                           Integer actorId, String reason) throws SQLException {
        try (Connection c = Db.get()) {
            AuditDao.log(c, entityType, entityId, oldStatus, newStatus, actorId, reason);
        }
    }
}
