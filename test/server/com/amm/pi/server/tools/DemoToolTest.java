package com.amm.pi.server.tools;

import com.amm.pi.server.db.Connect;
import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.db.SchemaTool;
import com.amm.pi.server.util.Config;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Properties;
import junit.framework.TestCase;

/**
 * Drives the real init / seed / reset command line against a throw-away project directory, and proves that every tool
 * refuses a datastore that is not the labelled local demo database.
 */
public class DemoToolTest extends TestCase {
    private File base;

    protected void setUp() throws Exception {
        File root = new File(System.getProperty("pi.test.tmp", "build/testdata")).getAbsoluteFile();
        base = new File(root, "tool" + System.currentTimeMillis());
        new File(base, "config").mkdirs();
        new File(base, "database").mkdirs();
        copy(new File("database/01-schema.sql"), new File(base, "database/01-schema.sql"));
        copy(new File("config/server.properties"), new File(base, "config/server.properties"));
    }

    private static void copy(File from, File to) throws Exception {
        InputStream in = new FileInputStream(from);
        OutputStream out = new FileOutputStream(to);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        } finally {
            in.close();
            out.close();
        }
    }

    private int run(String... args) throws Exception {
        return DemoTool.run(args);
    }

    private Database open() throws Exception {
        return Connect.open(Connect.loadConfig(base));
    }

    private long count(Database db, final String sql) throws Exception {
        return db.read(new Database.Work<Long>() {
            public Long run(Connection c) throws Exception {
                return Long.valueOf(Jdbc.num(c, sql));
            }
        }).longValue();
    }

    private String refusal(String... args) throws Exception {
        try {
            run(args);
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
        return null;
    }

    public void testInitSeedResetLifecycle() throws Exception {
        assertEquals(0, run("init", base.getPath()));
        File local = new File(base, "config/db.local.properties");
        assertTrue("generated credentials file", local.exists());
        Properties p = new Properties();
        InputStream in = new FileInputStream(local);
        p.load(in);
        in.close();
        assertEquals("SA", p.getProperty("db.user"));
        assertTrue(p.getProperty("db.password").length() >= 20);

        String again = refusal("init", base.getPath());
        assertNotNull("second init must refuse", again);
        assertTrue(again, again.indexOf("already contains tables") >= 0);

        Database db = open();
        try {
            assertTrue(count(db, "SELECT COUNT(*) FROM app_permission") >= 30);
            assertEquals(0L, count(db, "SELECT COUNT(*) FROM customer"));
            assertEquals(0L, count(db, "SELECT COUNT(*) FROM app_user"));
        } finally {
            db.shutdown();
        }

        assertEquals(0, run("seed", base.getPath()));
        db = open();
        try {
            assertTrue(count(db, "SELECT COUNT(*) FROM customer") >= 100);
            assertTrue(count(db, "SELECT COUNT(*) FROM policy") >= 150);
            assertTrue(count(db, "SELECT COUNT(*) FROM app_user") >= 10);
            assertTrue(count(db, "SELECT COUNT(*) FROM invoice") + count(db, "SELECT COUNT(*) FROM payment")
                + count(db, "SELECT COUNT(*) FROM claim") + count(db, "SELECT COUNT(*) FROM audit_log") >= 500);
            assertEquals(0L, count(db, "SELECT COUNT(*) FROM error_log"));
            assertEquals(0L, count(db, "SELECT COUNT(*) FROM job_run WHERE status = 'FAILED'"));
        } finally {
            db.shutdown();
        }

        File creds = new File(base, "data/demo-credentials.txt");
        assertTrue(creds.exists());
        BufferedReader r = new BufferedReader(new FileReader(creds));
        int lines = 0;
        try {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.length() > 0 && !line.startsWith("#")) {
                    assertEquals(line, 3, line.split("\t").length);
                    lines++;
                }
            }
        } finally {
            r.close();
        }
        assertTrue(lines >= 10);
        assertTrue(new File(base, "data/seed-summary.txt").length() > 0);

        String seedTwice = refusal("seed", base.getPath());
        assertNotNull("seeding a populated database must refuse", seedTwice);
        assertTrue(seedTwice, seedTwice.indexOf("already holds data") >= 0);

        String wrong = refusal("reset", base.getPath(), "--phrase", "delete demo data");
        assertNotNull("wrong phrase must refuse", wrong);
        assertTrue(wrong, wrong.indexOf("DELETE DEMO DATA") >= 0);
        db = open();
        try {
            assertTrue("data survived the refused reset", count(db, "SELECT COUNT(*) FROM customer") >= 100);
        } finally {
            db.shutdown();
        }

        assertEquals(0, run("reset", base.getPath(), "--phrase", SchemaTool.RESET_PHRASE));
        db = open();
        try {
            Connection c = db.open();
            try {
                assertFalse(SchemaTool.tablesExist(c));
            } finally {
                c.close();
            }
        } finally {
            db.shutdown();
        }
    }

    public void testUsageAndUnknownCommands() throws Exception {
        assertEquals(2, run(new String[0]));
        assertEquals(2, run("explode", base.getPath()));
    }

    public void testNonDemoDatabaseIsRefused() throws Exception {
        Database plain = new Database("jdbc:hsqldb:file:" + new File(base, "other/db").getPath().replace('\\', '/'), "SA", "");
        try {
            Connection c = plain.open();
            try {
                Statement st = c.createStatement();
                st.execute("CREATE TABLE customer (customer_id INTEGER)");
                st.close();
            } finally {
                c.close();
            }
            try {
                SchemaTool.requireDemo(plain);
                fail("unmarked database accepted");
            } catch (IllegalStateException e) {
                assertTrue(e.getMessage(), e.getMessage().indexOf("marker") >= 0);
            }
            try {
                SchemaTool.reset(plain, SchemaTool.RESET_PHRASE + " ");
                fail("reset with a near-miss phrase accepted");
            } catch (IllegalStateException e) {
                assertTrue(e.getMessage().indexOf("Refusing") >= 0);
            }
            Connection c2 = plain.open();
            try {
                assertTrue("table untouched", SchemaTool.tablesExist(c2));
            } finally {
                c2.close();
            }
            try {
                SchemaTool.create(plain, new File(base, "database/01-schema.sql"));
                fail("schema created over existing tables");
            } catch (IllegalStateException e) {
                assertTrue(e.getMessage(), e.getMessage().indexOf("already contains tables") >= 0);
            }
        } finally {
            plain.shutdown();
        }
    }

    public void testNonFileUrlsAreRefused() throws Exception {
        String[] urls = {"jdbc:hsqldb:mem:demo", "jdbc:hsqldb:hsql://dbhost/pi", "jdbc:oracle:thin:@prod:1521:x", ""};
        for (int i = 0; i < urls.length; i++) {
            assertFalse(urls[i], SchemaTool.isLocalFileUrl(urls[i]));
        }
        assertTrue(SchemaTool.isLocalFileUrl("jdbc:hsqldb:file:data/db/pi"));
        Database mem = new Database("jdbc:hsqldb:mem:refuse", "SA", "");
        try {
            try {
                SchemaTool.create(mem, new File(base, "database/01-schema.sql"));
                fail("in-memory database initialised");
            } catch (IllegalStateException e) {
                assertTrue(e.getMessage(), e.getMessage().indexOf("local jdbc:hsqldb:file:") >= 0);
            }
            try {
                SchemaTool.requireDemo(mem);
                fail("in-memory database accepted as demo");
            } catch (IllegalStateException e) {
                assertTrue(e.getMessage(), e.getMessage().indexOf("not a local HSQLDB file database") >= 0);
            }
        } finally {
            mem.shutdown();
        }
    }

    public void testStatementSplitterReadsTheRealSchema() throws Exception {
        java.util.List<String> st = SchemaTool.statements(new File(base, "database/01-schema.sql"));
        assertTrue("statements: " + st.size(), st.size() > 60);
        for (int i = 0; i < st.size(); i++) {
            assertFalse(st.get(i).trim().endsWith(";"));
        }
    }

    public void testGeneratedCredentialsFileIsNotTheExampleOne() throws Exception {
        assertEquals(0, run("init", base.getPath()));
        Properties generated = new Properties();
        InputStream in = new FileInputStream(new File(base, "config/db.local.properties"));
        generated.load(in);
        in.close();
        File example = new File("config/db.local.properties.example");
        if (example.exists()) {
            Properties ex = new Properties();
            in = new FileInputStream(example);
            ex.load(in);
            in.close();
            assertFalse(generated.getProperty("db.password").equals(ex.getProperty("db.password")));
        }
        Config cfg = Connect.loadConfig(base);
        Database db = Connect.open(cfg);
        try {
            assertEquals(0L, count(db, "SELECT COUNT(*) FROM customer"));
        } finally {
            db.shutdown();
        }
        try {
            Database wrong = new Database(db.getUrl(), "SA", "not-the-generated-password");
            wrong.open().close();
            fail("database opened without the generated password");
        } catch (java.sql.SQLException expected) {
            // ok: the demo database is protected by the generated password
        }
    }
}
