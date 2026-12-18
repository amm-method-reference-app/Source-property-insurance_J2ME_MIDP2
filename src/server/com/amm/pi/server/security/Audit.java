package com.amm.pi.server.security;

import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.util.Clock;

import java.sql.Connection;
import java.sql.SQLException;

/** Writes audit rows. Never pass passwords, hashes or tokens as detail. */
public final class Audit {
    private Audit() {
    }

    public static void log(Connection c, String user, String action, String entity, String entityId, String outcome,
                           String detail) throws SQLException {
        Jdbc.update(c, "INSERT INTO audit_log(ts, username, action, entity, entity_id, outcome, detail) VALUES (?,?,?,?,?,?,?)",
            Clock.now(), clip(user, 30), clip(action, 40), clip(entity, 30), clip(entityId, 30), outcome, clip(detail, 300));
    }

    public static void ok(Connection c, Session s, String action, String entity, Object id, String detail) throws SQLException {
        log(c, s.getUsername(), action, entity, String.valueOf(id), "OK", detail);
    }

    private static String clip(String v, int max) {
        String t = v == null ? "" : v;
        return t.length() > max ? t.substring(0, max) : t;
    }
}
