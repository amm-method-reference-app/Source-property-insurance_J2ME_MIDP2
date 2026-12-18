package com.amm.pi.server.db;

import com.amm.pi.server.util.Clock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Creates, checks and resets the isolated demo database. Every destructive or
 * seeding entry point refuses any datastore that is not a local HSQLDB file
 * database carrying the demo marker.
 */
public final class SchemaTool {
    public static final String MARKER = "PI-TRAINING-DEMO-DB";
    public static final String RESET_PHRASE = "DELETE DEMO DATA";

    private SchemaTool() {
    }

    /** Splits a script into statements; a statement ends with a semicolon at the end of a line. */
    public static List<String> statements(File script) throws IOException {
        List<String> out = new ArrayList<String>();
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(script), "UTF-8"));
        try {
            StringBuffer cur = new StringBuffer();
            String line;
            while ((line = r.readLine()) != null) {
                String t = line.trim();
                if (t.startsWith("--") || t.length() == 0) {
                    continue;
                }
                cur.append(line).append('\n');
                if (t.endsWith(";")) {
                    String s = cur.toString().trim();
                    out.add(s.substring(0, s.length() - 1));
                    cur.setLength(0);
                }
            }
            if (cur.toString().trim().length() > 0) {
                throw new IOException("unterminated statement at end of " + script.getName());
            }
        } finally {
            r.close();
        }
        return out;
    }

    public static boolean isLocalFileUrl(String url) {
        return url != null && url.startsWith("jdbc:hsqldb:file:");
    }

    public static boolean hasMarker(Connection c) {
        try {
            return Jdbc.exists(c, "SELECT 1 FROM app_marker WHERE marker_title = ?", MARKER);
        } catch (SQLException e) {
            return false;
        }
    }

    /** True when the PUBLIC schema holds any table at all, ours or not. */
    public static boolean tablesExist(Connection c) {
        try {
            return Jdbc.num(c, "SELECT COUNT(*) FROM INFORMATION_SCHEMA.SYSTEM_TABLES "
                + "WHERE TABLE_TYPE = 'TABLE' AND TABLE_SCHEM = 'PUBLIC'") > 0;
        } catch (SQLException e) {
            return false;
        }
    }

    /** Creates the schema in an empty database and stamps the demo marker. */
    public static void create(Database db, File schemaScript) throws Exception {
        if (!isLocalFileUrl(db.getUrl())) {
            throw new IllegalStateException("Refusing: only a local jdbc:hsqldb:file: database may be initialised");
        }
        Connection c = db.open();
        try {
            if (tablesExist(c)) {
                throw new IllegalStateException("Refusing: the database already contains tables; reset it first");
            }
            Statement st = c.createStatement();
            try {
                List<String> sql = statements(schemaScript);
                for (int i = 0; i < sql.size(); i++) {
                    st.execute(sql.get(i));
                }
            } finally {
                st.close();
            }
            Jdbc.update(c, "INSERT INTO app_marker(marker_title, created_at) VALUES (?, ?)", MARKER, Clock.now());
            c.commit();
        } finally {
            c.close();
        }
    }

    /** Throws unless the database is the labelled, local demo store. */
    public static void requireDemo(Database db) throws Exception {
        if (!isLocalFileUrl(db.getUrl())) {
            throw new IllegalStateException("Refusing: datastore is not a local HSQLDB file database");
        }
        Connection c = db.open();
        try {
            if (!hasMarker(c)) {
                throw new IllegalStateException("Refusing: demo marker '" + MARKER + "' not found");
            }
        } finally {
            c.close();
        }
    }

    /** Seeding is allowed only on a demo database whose business tables are empty. */
    public static void requireEmptyForSeed(Database db) throws Exception {
        requireDemo(db);
        Connection c = db.open();
        try {
            if (Jdbc.num(c, "SELECT COUNT(*) FROM customer") > 0 || Jdbc.num(c, "SELECT COUNT(*) FROM app_user") > 0) {
                throw new IllegalStateException("Refusing: database already holds data; reset it first");
            }
        } finally {
            c.close();
        }
    }

    /** Drops every table; the caller must have typed the exact phrase. */
    public static void reset(Database db, String typedPhrase) throws Exception {
        if (!RESET_PHRASE.equals(typedPhrase)) {
            throw new IllegalStateException("Refusing: type exactly '" + RESET_PHRASE + "' to confirm");
        }
        requireDemo(db);
        Connection c = db.open();
        try {
            c.createStatement().execute("DROP SCHEMA PUBLIC CASCADE");
            c.commit();
        } finally {
            c.close();
        }
    }
}
