package com.amm.pi.server.support;

import com.amm.pi.server.batch.JobRunner;
import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Faults;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.db.SchemaTool;
import com.amm.pi.server.security.Authenticator;
import com.amm.pi.server.security.PasswordHasher;
import com.amm.pi.server.security.Sessions;
import com.amm.pi.server.tools.ReferenceData;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Config;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.web.Dispatcher;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;
import java.io.File;
import java.sql.Connection;
import java.util.HashMap;
import java.util.Map;
import junit.framework.TestCase;

/**
 * Base class for tests that need the real stack: a throw-away HSQLDB file database in a fresh temporary directory, the
 * production schema and reference data, one user per role with a random password, and the real Dispatcher.
 */
public abstract class IntegrationCase extends TestCase {
    public static final String[][] USERS = {
        {"t_agent", "AGENT"}, {"t_uw", "UNDERWRITER"}, {"t_adj", "ADJUSTER"}, {"t_cmgr", "CLAIMS_MGR"},
        {"t_bill", "BILLING"}, {"t_bmgr", "BILLING_MGR"}, {"t_audit", "AUDITOR"}, {"t_admin", "ADMIN"},
    };

    private static int sequence = 0;

    protected File dir;
    protected Database db;
    protected Config config;
    protected Sessions sessions;
    protected JobRunner jobs;
    protected Dispatcher dispatcher;
    protected final Map<String, String> passwords = new HashMap<String, String>();
    private final Map<String, String> tokens = new HashMap<String, String>();

    protected void setUp() throws Exception {
        Faults.clear();
        Clock.unfix();
        dir = newTempDir();
        db = new Database("jdbc:hsqldb:file:" + new File(dir, "db/pi").getPath().replace('\\', '/'), "SA", "");
        SchemaTool.create(db, new File("database/01-schema.sql"));
        db.tx(new Database.Work<Object>() {
            public Object run(Connection c) throws Exception {
                ReferenceData.load(c);
                for (int i = 0; i < USERS.length; i++) {
                    String pw = PasswordHasher.randomPassword();
                    passwords.put(USERS[i][0], pw);
                    Authenticator.createUser(c, USERS[i][0], "Test " + USERS[i][1], USERS[i][1], pw, false);
                }
                return null;
            }
        });
        buildServices();
    }

    protected void buildServices() throws Exception {
        config = Config.defaults(dir).set("documents.dir", new File(dir, "documents").getPath())
            .set("batch.payments.inbox", new File(dir, "inbox").getPath())
            .set("batch.payments.processed", new File(dir, "processed").getPath());
        Database.ErrorSink.bind(db);
        sessions = new Sessions(20L * 60L * 1000L);
        jobs = new JobRunner(db, config);
        dispatcher = new Dispatcher(db, config, sessions, jobs);
        tokens.clear();
    }

    protected void tearDown() throws Exception {
        Faults.clear();
        Clock.unfix();
        if (db != null) {
            db.shutdown();
        }
    }

    protected static synchronized File newTempDir() throws Exception {
        File root = new File(System.getProperty("pi.test.tmp", "build/testdata")).getAbsoluteFile();
        File d = new File(root, "t" + System.currentTimeMillis() + "_" + (++sequence));
        if (!d.mkdirs()) {
            throw new IllegalStateException("cannot create " + d);
        }
        return d;
    }

    // ---- calling the service ----

    protected Response raw(String token, String op, String... kv) {
        Request r = new Request(op);
        if (token != null) {
            r.setToken(token);
        }
        for (int i = 0; i + 1 < kv.length; i += 2) {
            r.put(kv[i], kv[i + 1]);
        }
        return dispatcher.dispatch(r);
    }

    protected String token(String user) {
        String t = tokens.get(user);
        if (t == null) {
            Response r = raw(null, "auth.login", "username", user, "password", passwords.get(user));
            assertTrue("login " + user + ": " + r.getMessage(), r.isOk());
            t = r.get("token");
            tokens.put(user, t);
        }
        return t;
    }

    /** Calls an operation as the user and requires success. */
    protected Response ok(String user, String op, String... kv) {
        Response r = raw(token(user), op, kv);
        assertTrue(op + " as " + user + " failed: " + r.getCode() + " " + r.getMessage(), r.isOk());
        return r;
    }

    /** Calls an operation as the user and requires the given error code. */
    protected Response fails(String user, String code, String op, String... kv) {
        Response r = raw(token(user), op, kv);
        assertFalse(op + " as " + user + " unexpectedly succeeded", r.isOk());
        assertEquals(op + " as " + user + ": " + r.getMessage(), code, r.getCode());
        return r;
    }

    // ---- database peeking ----

    protected long count(final String sql, final Object... args) throws Exception {
        return db.read(new Database.Work<Long>() {
            public Long run(Connection c) throws Exception {
                return Long.valueOf(Jdbc.num(c, sql, args));
            }
        }).longValue();
    }

    protected String text(final String sql, final Object... args) throws Exception {
        return db.read(new Database.Work<String>() {
            public String run(Connection c) throws Exception {
                return Jdbc.one(c, sql, args);
            }
        });
    }

    // ---- business fixtures ----

    protected static String ymd(int offsetDays) {
        return Dates.format(Dates.addDays(Clock.today(), offsetDays));
    }

    protected long newCustomer() {
        int n;
        synchronized (IntegrationCase.class) {
            n = ++sequence;
        }
        Response r = ok("t_agent", "customer.create", "first", "Pat" + n, "last", "Tester" + n, "dob", "1980-04-12",
            "email", "pat" + n + "@example.test", "phone", "555-010-" + (1000 + n % 9000), "address", n + " Elm Street",
            "city", "Austin", "state", "TX", "zip", "78701");
        return Long.parseLong(r.get("id"));
    }

    protected long newProperty(long customerId) {
        int n;
        synchronized (IntegrationCase.class) {
            n = ++sequence;
        }
        Response r = ok("t_agent", "property.create", "customerId", String.valueOf(customerId), "address", n + " Oak Lane",
            "city", "Austin", "state", "TX", "zip", "78702", "construction", "BRICK", "yearBuilt", "2005",
            "squareFeet", "2000", "roof", "SHINGLE", "occupancy", "OWNER", "protectionClass", "4", "alarm", "Y",
            "floodZone", "X", "value", "35000000");
        return Long.parseLong(r.get("id"));
    }

    protected long quote(long customerId, long propertyId, int installments) {
        Response r = ok("t_agent", "policy.quote", "customerId", String.valueOf(customerId), "propertyId",
            String.valueOf(propertyId), "effective", ymd(-5), "termMonths", "12", "deductible", "100000",
            "dwellingLimit", "30000000", "installments", String.valueOf(installments));
        assertEquals("QUOTE", r.get("status"));
        return Long.parseLong(r.get("id"));
    }

    /** Customer, property, quote and bind; returns the active policy id. */
    protected long activePolicy(int installments) {
        long c = newCustomer();
        long p = newProperty(c);
        long q = quote(c, p, installments);
        Response b = ok("t_agent", "policy.bind", "id", String.valueOf(q));
        assertEquals("ACTIVE", b.get("status"));
        return q;
    }

    /** Opens a claim on a freshly bound policy; the loss date is yesterday. */
    protected long newClaim(long policyId, String estimate) {
        Response r = ok("t_adj", "claim.fnol", "policyId", String.valueOf(policyId), "lossDate", ymd(-1),
            "lossType", "WATER", "description", "Burst pipe in kitchen", "estimate", estimate);
        return Long.parseLong(r.get("id"));
    }

    /** A claim that is under investigation with an indemnity reserve, ready for payments. */
    protected long investigatedClaim(long policyId, String reserve) {
        long claim = newClaim(policyId, "500000");
        ok("t_adj", "claim.status", "id", String.valueOf(claim), "status", "INVESTIGATING", "note", "Adjuster assigned");
        ok("t_adj", "claim.reserve", "id", String.valueOf(claim), "category", "INDEMNITY", "change", reserve,
            "reason", "Initial reserve");
        return claim;
    }

    protected long firstInvoice(long policyId) throws Exception {
        return Long.parseLong(text("SELECT invoice_id FROM invoice WHERE policy_id = ? ORDER BY seq", Long.valueOf(policyId)));
    }

    protected boolean succeeds(String user, String op, String... kv) {
        return raw(token(user), op, kv).isOk();
    }

    /**
     * A policy that was paid in full and then cancelled part-way through its term, so that part of the premium is
     * refundable. Returns {policyId, invoiceId}.
     */
    protected long[] paidAndCancelledPolicy() throws Exception {
        long p = activePolicy(1);
        long inv = firstInvoice(p);
        String amount = text("SELECT amount FROM invoice WHERE invoice_id = ?", Long.valueOf(inv));
        ok("t_bill", "billing.pay", "invoiceId", String.valueOf(inv), "amount", amount, "method", "CARD", "reference", "FULL-1");
        ok("t_uw", "policy.cancel", "id", String.valueOf(p), "date", ymd(60), "reason", "Insured request");
        return new long[] {p, inv};
    }
}
