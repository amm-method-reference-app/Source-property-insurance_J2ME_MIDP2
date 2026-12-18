package com.amm.pi.server.db;

import com.amm.pi.server.util.Dates;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/** Small parameterised-JDBC helper. Every statement is a PreparedStatement; values are never concatenated. */
public final class Jdbc {
    private Jdbc() {
    }

    private static void bind(PreparedStatement ps, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a == null) {
                ps.setNull(i + 1, Types.VARCHAR);
            } else if (a instanceof String) {
                ps.setString(i + 1, (String) a);
            } else if (a instanceof Long) {
                ps.setLong(i + 1, ((Long) a).longValue());
            } else if (a instanceof Integer) {
                ps.setInt(i + 1, ((Integer) a).intValue());
            } else if (a instanceof java.sql.Date) {
                ps.setDate(i + 1, (java.sql.Date) a);
            } else if (a instanceof Timestamp) {
                ps.setTimestamp(i + 1, (Timestamp) a);
            } else {
                throw new SQLException("unsupported parameter type " + a.getClass().getName());
            }
        }
    }

    /** All rows, every column rendered as text (dates yyyy-mm-dd, timestamps yyyy-mm-dd hh:mm). */
    public static List<String[]> rows(Connection c, String sql, Object... args) throws SQLException {
        return rows(c, 0, sql, args);
    }

    public static List<String[]> rows(Connection c, int maxRows, String sql, Object... args) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        try {
            if (maxRows > 0) {
                ps.setMaxRows(maxRows);
            }
            bind(ps, args);
            ResultSet rs = ps.executeQuery();
            try {
                ResultSetMetaData md = rs.getMetaData();
                int n = md.getColumnCount();
                List<String[]> out = new ArrayList<String[]>();
                while (rs.next()) {
                    String[] row = new String[n];
                    for (int i = 0; i < n; i++) {
                        Object o = rs.getObject(i + 1);
                        if (o == null) {
                            row[i] = "";
                        } else if (o instanceof Timestamp) {
                            row[i] = Dates.formatTs((Timestamp) o);
                        } else if (o instanceof java.util.Date) {
                            row[i] = Dates.format((java.util.Date) o);
                        } else {
                            row[i] = o.toString();
                        }
                    }
                    out.add(row);
                }
                return out;
            } finally {
                rs.close();
            }
        } finally {
            ps.close();
        }
    }

    /** First column of the first row, or null when there is no row. */
    public static String one(Connection c, String sql, Object... args) throws SQLException {
        // No setMaxRows here: HSQLDB 1.8 applies the limit before aggregation, so COUNT/SUM would see one row only.
        List<String[]> r = rows(c, 0, sql, args);
        return r.isEmpty() ? null : r.get(0)[0];
    }

    public static long num(Connection c, String sql, Object... args) throws SQLException {
        String s = one(c, sql, args);
        return s == null || s.length() == 0 ? 0L : Long.parseLong(s);
    }

    public static boolean exists(Connection c, String sql, Object... args) throws SQLException {
        return one(c, sql, args) != null;
    }

    public static int update(Connection c, String sql, Object... args) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        try {
            bind(ps, args);
            return ps.executeUpdate();
        } finally {
            ps.close();
        }
    }

    /** Executes an INSERT and returns the identity value generated on this connection. */
    public static long insert(Connection c, String sql, Object... args) throws SQLException {
        update(c, sql, args);
        Statement st = c.createStatement();
        try {
            ResultSet rs = st.executeQuery("CALL IDENTITY()");
            rs.next();
            return rs.getLong(1);
        } finally {
            st.close();
        }
    }

    /** Next number from the counter table, e.g. next(c, "POLICY", "HO", 8) -> HO00000042. */
    public static String nextNumber(Connection c, String counter, String prefix, int width) throws SQLException {
        int n = update(c, "UPDATE counter SET last_value = last_value + 1 WHERE name = ?", counter);
        if (n == 0) {
            update(c, "INSERT INTO counter(name, last_value) VALUES (?, 1)", counter);
        }
        long v = num(c, "SELECT last_value FROM counter WHERE name = ?", counter);
        StringBuffer sb = new StringBuffer(Long.toString(v));
        while (sb.length() < width) {
            sb.insert(0, '0');
        }
        return prefix + sb.toString();
    }
}
