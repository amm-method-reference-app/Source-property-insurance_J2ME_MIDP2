package com.amm.pi.server.service;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/** Shared plumbing for domain services: permission checks, settings and row packaging. */
public abstract class ServiceBase {
    protected final Database db;

    protected ServiceBase(Database db) {
        this.db = db;
    }

    /** Operation names this service answers. */
    public abstract String[] ops();

    /** Handles one authorised-session request. Never receives login. */
    public abstract Response handle(Session s, Request r) throws ServiceException;

    protected static void need(Session s, String perm) throws ServiceException {
        if (!s.has(perm)) {
            throw new ServiceException("DENIED", "You do not have permission for this operation");
        }
    }

    protected static boolean is(Request r, String op) {
        return r.getOp().equals(op);
    }

    public static long setting(Connection c, String key, long def) throws SQLException {
        String v = Jdbc.one(c, "SELECT cfg_value FROM config WHERE cfg_key = ?", key);
        if (v == null) {
            return def;
        }
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    protected static int searchLimit(Connection c, Request r) throws SQLException {
        long max = setting(c, "search.max.rows", 50);
        long asked = 0;
        try {
            asked = Long.parseLong(r.get("limit") == null ? "0" : r.get("limit"));
        } catch (NumberFormatException e) {
            asked = 0;
        }
        return (int) (asked > 0 && asked < max ? asked : max);
    }

    protected static Response rowsResponse(String set, List<String[]> rows) {
        Response out = Response.ok();
        for (int i = 0; i < rows.size(); i++) {
            out.addRow(set, rows.get(i));
        }
        out.put("count", rows.size());
        return out;
    }

    protected static String get(Request r, String key) {
        String v = r.get(key);
        return v == null ? "" : v;
    }

    protected static ServiceException notFound(String what) {
        return new ServiceException("NOT_FOUND", what + " was not found");
    }

    /** Copies a row into named response fields. */
    protected static void fields(Response out, String[] names, String[] row) {
        for (int i = 0; i < names.length; i++) {
            out.put(names[i], row[i]);
        }
    }

    protected static void addRows(Response out, String set, List<String[]> rows) {
        for (int i = 0; i < rows.size(); i++) {
            out.addRow(set, rows.get(i));
        }
    }
}
