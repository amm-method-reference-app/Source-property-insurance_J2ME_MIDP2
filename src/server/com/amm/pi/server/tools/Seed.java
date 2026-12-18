package com.amm.pi.server.tools;

import com.amm.pi.server.batch.JobRunner;
import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.db.SchemaTool;
import com.amm.pi.server.security.PasswordHasher;
import com.amm.pi.server.security.Authenticator;
import com.amm.pi.server.security.Sessions;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Config;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.Log;
import com.amm.pi.server.web.Dispatcher;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.sql.Connection;
import java.sql.Date;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Builds the synthetic demo history. It does not insert business rows directly: it signs in as the demo users and
 * drives the same dispatcher, services and batch jobs the handset uses, one simulated week at a time, with the clock
 * pinned to each week. Every figure it produces is therefore the product of the real rules (rating, underwriting,
 * approval limits, billing, reinsurance, job runs) rather than of hand-written rows.
 */
public final class Seed {
    public static final int CUSTOMERS = 125;
    private static final int NEW_WEEKS = 60;
    private static final int TOTAL_WEEKS = 71;

    private static final String[][] USERS = {
        {"admin1", "Avery Admin", "ADMIN"}, {"agent1", "Alex Agent", "AGENT"}, {"agent2", "Bailey Agent", "AGENT"},
        {"agent3", "Casey Agent", "AGENT"}, {"uw1", "Drew Underwriter", "UNDERWRITER"}, {"uw2", "Emery Underwriter", "UNDERWRITER"},
        {"adj1", "Finley Adjuster", "ADJUSTER"}, {"adj2", "Gray Adjuster", "ADJUSTER"}, {"cmgr1", "Harper ClaimsManager", "CLAIMS_MGR"},
        {"bill1", "Indigo Billing", "BILLING"}, {"bmgr1", "Jules BillingManager", "BILLING_MGR"}, {"audit1", "Kai Auditor", "AUDITOR"}
    };
    private static final String[] AGENTS = {"agent1", "agent2", "agent3"};
    private static final String[] ADJUSTERS = {"adj1", "adj2"};
    private static final String[] UWS = {"uw1", "uw2"};

    private static final String[] FIRST = {"Ada", "Ben", "Cora", "Dev", "Elena", "Femi", "Gus", "Hana", "Ivan", "June", "Kofi", "Lena", "Mateo",
        "Nina", "Omar", "Priya", "Quinn", "Rosa", "Sam", "Tara", "Umar", "Vera", "Wes", "Ximena", "Yusuf", "Zoe", "Amir", "Bea", "Carl", "Dina"};
    private static final String[] LAST = {"Archer", "Bishop", "Castillo", "Dalton", "Eriksen", "Fontaine", "Garrison", "Hollis", "Iverson",
        "Jarrett", "Kimura", "Lockhart", "Morales", "Novak", "Okafor", "Pereira", "Quartermaine", "Rasmussen", "Sandoval", "Thorne",
        "Underhill", "Vasquez", "Whitfield", "Yamada", "Zielinski", "Abbott", "Brennan", "Calloway", "Delgado", "Ellison"};
    private static final String[] STREETS = {"Maple Ave", "Oak St", "Cedar Ln", "Pine Rd", "Elm Dr", "Birch Ct", "Willow Way", "Lakeview Blvd",
        "Ridge Rd", "Sunset Ave", "Harbor St", "Meadow Ln", "Hillcrest Dr", "Orchard St", "Park Pl"};
    private static final String[][] PLACES = {
        {"Columbus", "OH", "432"}, {"Cleveland", "OH", "441"}, {"Austin", "TX", "787"}, {"Dallas", "TX", "752"}, {"Tampa", "FL", "336"},
        {"Naples", "FL", "339"}, {"Denver", "CO", "802"}, {"Charlotte", "NC", "282"}, {"Atlanta", "GA", "303"}, {"Detroit", "MI", "482"},
        {"Seattle", "WA", "981"}, {"Raleigh", "NC", "276"}
    };
    private static final String[] ROOFS = {"SHINGLE", "SHINGLE", "SHINGLE", "TILE", "METAL", "WOOD"};
    private static final String[] CONSTRUCTIONS = {"FRAME", "FRAME", "MASONRY", "BRICK", "STEEL"};
    private static final long[] DEDUCTIBLES = {50000L, 100000L, 100000L, 250000L, 500000L};
    private static final String[] METHODS = {"CHECK", "CARD", "ACH", "CASH"};
    private static final String[] LOSS = {"WATER", "WATER", "WIND", "HAIL", "FIRE", "THEFT", "OTHER"};
    private static final String[] CANCEL_REASONS = {"Insured request", "Property sold", "Moved to another carrier"};

    private static final class Cust {
        int idx;
        long id;
        int week1;
        int week2;
        boolean created;
        boolean secondDone;
        String[] home;
    }

    private final Database db;
    private final Config config;
    private final JobRunner jobs;
    private final Dispatcher dispatcher;
    private final Random rnd = new Random(20260101L);
    private final Map<String, String> tokens = new LinkedHashMap<String, String>();
    private final Map<String, String> passwords = new LinkedHashMap<String, String>();
    private final Map<String, Integer> failureCodes = new TreeMap<String, Integer>();
    private final List<Cust> customers = new ArrayList<Cust>();
    private final Map<Long, Integer> termOf = new LinkedHashMap<Long, Integer>();
    private final List<Long> reinstateCandidates = new ArrayList<Long>();
    private int calls;
    private int jobRuns;
    private int jobFailures;
    private int agentTurn;
    private int adjusterTurn;
    private int uwTurn;

    public Seed(Database db, Config config) {
        this.db = db;
        this.config = config;
        Sessions sessions = new Sessions(Long.MAX_VALUE / 4);
        this.jobs = new JobRunner(db, config);
        this.dispatcher = new Dispatcher(db, config, sessions, jobs);
    }

    /** Runs the seed and returns a human-readable summary of what was recorded. */
    public String run(File credentialsFile) throws Exception {
        SchemaTool.requireEmptyForSeed(db);
        Date today = Clock.today();
        createUsers();
        writeCredentials(credentialsFile);
        signIn();
        deniedChecks();
        planCustomers();
        Date start = Dates.addDays(today, -7 * TOTAL_WEEKS);
        try {
            for (int w = 0; w <= TOTAL_WEEKS; w++) {
                Date t = Dates.addDays(start, 7 * w);
                Clock.fix(t);
                week(w, t);
                if (w % 10 == 0) {
                    Log.info("seed: simulated week " + w + " of " + TOTAL_WEEKS + " (" + Dates.format(t) + "), " + calls + " calls");
                }
            }
        } finally {
            Clock.unfix();
        }
        deniedChecks();
        return summary();
    }

    // ------------------------------------------------------------ users and sessions

    private void createUsers() throws Exception {
        db.tx(new Database.Work<Object>() {
            public Object run(Connection c) throws Exception {
                for (int i = 0; i < USERS.length; i++) {
                    String pw = PasswordHasher.randomPassword();
                    passwords.put(USERS[i][0], pw);
                    Authenticator.createUser(c, USERS[i][0], USERS[i][1], USERS[i][2], pw, false);
                }
                return null;
            }
        });
    }

    private void writeCredentials(File file) throws Exception {
        file.getParentFile().mkdirs();
        Writer w = new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
        try {
            w.write("# Synthetic demo sign-ins generated by the seed tool. Local file; never commit it.\n");
            for (int i = 0; i < USERS.length; i++) {
                w.write(USERS[i][0] + "\t" + USERS[i][2] + "\t" + passwords.get(USERS[i][0]) + "\n");
            }
        } finally {
            w.close();
        }
    }

    private void signIn() {
        for (int i = 0; i < USERS.length; i++) {
            String name = USERS[i][0];
            Response r = dispatcher.dispatch(new Request("auth.login").put("username", name).put("password", passwords.get(name)));
            if (!r.isOk()) {
                throw new IllegalStateException("seed could not sign in as " + name + ": " + r.getCode());
            }
            tokens.put(name, r.get("token"));
        }
    }

    /** Records a failed sign-in and checks that roles are enforced; the audit log keeps the evidence. */
    private void deniedChecks() {
        Response bad = dispatcher.dispatch(new Request("auth.login").put("username", "agent1").put("password", "wrong-password-1"));
        expectFailure(bad, "LOGIN_FAILED", "bad password");
        expectFailure(call("agent1", "user.list"), "DENIED", "agent listing users");
        expectFailure(call("audit1", "customer.create", "first", "No", "last", "Access"), "DENIED", "auditor editing a customer");
    }

    private void expectFailure(Response r, String code, String what) {
        if (r.isOk() || !code.equals(r.getCode())) {
            throw new IllegalStateException("expected " + code + " for " + what + " but got " + (r.isOk() ? "OK" : r.getCode()));
        }
    }

    // ------------------------------------------------------------ request helpers

    private Response call(String user, String op, String... kv) {
        Request r = new Request(op);
        r.setToken(tokens.get(user));
        for (int i = 0; i + 1 < kv.length; i += 2) {
            r.put(kv[i], kv[i + 1]);
        }
        Response out = dispatcher.dispatch(r);
        calls++;
        if (!out.isOk()) {
            String key = op + " " + out.getCode();
            Integer n = failureCodes.get(key);
            failureCodes.put(key, Integer.valueOf(n == null ? 1 : n.intValue() + 1));
        }
        return out;
    }

    private Response must(String user, String op, String... kv) {
        Response r = call(user, op, kv);
        if (!r.isOk()) {
            throw new IllegalStateException("seed step " + op + " failed: " + r.getCode() + " " + r.getMessage());
        }
        return r;
    }

    private static String s(long v) {
        return Long.toString(v);
    }

    private List<String[]> rows(final String sql, final Object... args) throws Exception {
        return db.read(new Database.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws Exception {
                return Jdbc.rows(c, sql, args);
            }
        });
    }

    private String nextAgent() {
        return AGENTS[agentTurn++ % AGENTS.length];
    }

    private String nextAdjuster() {
        return ADJUSTERS[adjusterTurn++ % ADJUSTERS.length];
    }

    private String nextUw() {
        return UWS[uwTurn++ % UWS.length];
    }

    // ------------------------------------------------------------ planning

    private void planCustomers() {
        for (int i = 0; i < CUSTOMERS; i++) {
            Cust c = new Cust();
            c.idx = i;
            c.week1 = i * NEW_WEEKS / CUSTOMERS;
            c.week2 = i % 6 == 0 ? c.week1 + 10 + i % 7 : -1;
            c.home = PLACES[i % PLACES.length];
            customers.add(c);
        }
    }

    private static String pad2(int n) {
        return n < 10 ? "0" + n : Integer.toString(n);
    }

    private String zipFor(String[] place) {
        return place[2] + pad2(10 + rnd.nextInt(80));
    }

    // ------------------------------------------------------------ one simulated week

    private void week(int w, Date t) throws Exception {
        if (w == 0) {
            must("bmgr1", "reins.treaty.save", "code", "QS30", "name", "Quota share 30 percent", "type", "QUOTA_SHARE", "cessionBp", "3000",
                "retention", "100", "limit", "100000000000", "from", Dates.format(Dates.addDays(t, -400)), "to", Dates.format(Dates.addDays(t, 900)));
            must("bmgr1", "reins.treaty.save", "code", "SURP1", "name", "First surplus", "type", "SURPLUS", "cessionBp", "10000",
                "retention", "50000000", "limit", "150000000", "from", Dates.format(Dates.addDays(t, -400)), "to", Dates.format(Dates.addDays(t, 900)));
        }
        if (w == 40) {
            must("uw1", "uw.moratorium.save", "state", "FL", "zipPrefix", "339", "from", Dates.format(t), "to", Dates.format(Dates.addDays(t, 150)),
                "reason", "Named-storm season binding suspension (synthetic)", "active", "Y");
        }
        newBusiness(w, t);
        referrals();
        bindRenewals();
        collectPayments(t);
        endorsements(t);
        cancellations(t);
        claimsIntake(t);
        claimsWork(t);
        commissions(t);
        workflow(t);
        runJobs();
    }

    // ------------------------------------------------------------ customers, properties, quotes

    private void newBusiness(int w, Date t) throws Exception {
        for (int i = 0; i < customers.size(); i++) {
            Cust c = customers.get(i);
            if (!c.created && c.week1 == w) {
                createCustomer(c);
                insureNewProperty(c, 0, t);
            } else if (c.created && !c.secondDone && c.week2 == w) {
                c.secondDone = true;
                insureNewProperty(c, 1, t);
            }
        }
    }

    private void createCustomer(Cust c) {
        int i = c.idx;
        String first = FIRST[(i * 7) % FIRST.length];
        String last = LAST[(i * 11 + i / FIRST.length) % LAST.length];
        int dobYear = 1945 + rnd.nextInt(54);
        String agent = AGENTS[i % AGENTS.length];
        Response r = must(agent, "customer.create", "first", first, "last", last + (i >= LAST.length ? " " + (char) ('A' + i / LAST.length) : ""),
            "dob", dobYear + "-" + pad2(1 + rnd.nextInt(12)) + "-" + pad2(1 + rnd.nextInt(28)),
            "email", first.toLowerCase() + "." + last.toLowerCase() + i + "@example.test",
            "phone", "21" + (i % 10) + "55501" + pad2(i % 100), "address", (100 + i * 3) + " " + STREETS[i % STREETS.length],
            "city", c.home[0], "state", c.home[1], "zip", zipFor(c.home));
        c.id = Long.parseLong(r.get("id"));
        c.created = true;
    }

    private void insureNewProperty(Cust c, int n, Date t) {
        String agent = AGENTS[c.idx % AGENTS.length];
        String[] place = n == 0 ? c.home : PLACES[(c.idx + 5) % PLACES.length];
        long valueDollars = rnd.nextInt(100) < 6 ? 760000 + rnd.nextInt(600000) : 140000 + rnd.nextInt(560000);
        long value = valueDollars * 100L;
        int pc = rnd.nextInt(100) < 8 ? 9 + rnd.nextInt(2) : 1 + rnd.nextInt(8);
        int occ = rnd.nextInt(100);
        int flood = rnd.nextInt(100);
        Response p = call(agent, "property.create", "customerId", s(c.id), "address", (100 + c.idx * 3 + n) + " " + STREETS[(c.idx + n) % STREETS.length],
            "city", place[0], "state", place[1], "zip", zipFor(place), "construction", CONSTRUCTIONS[rnd.nextInt(CONSTRUCTIONS.length)],
            "yearBuilt", s(1920 + rnd.nextInt(104)), "squareFeet", s(900 + rnd.nextInt(3800)), "roof", ROOFS[rnd.nextInt(ROOFS.length)],
            "occupancy", occ < 85 ? "OWNER" : occ < 95 ? "TENANT" : occ < 98 ? "VACANT" : "SEASONAL",
            "protectionClass", s(pc), "alarm", rnd.nextInt(100) < 35 ? "Y" : "N",
            "floodZone", flood < 85 ? "X" : flood < 93 ? "B" : flood < 98 ? "A" : "V", "value", s(value));
        if (!p.isOk()) {
            return;
        }
        long dwelling = value * (85 + rnd.nextInt(31)) / 100 / 100000L * 100000L;
        int term = rnd.nextInt(100) < 10 ? 6 : 12;
        int inst = term == 6 ? (rnd.nextBoolean() ? 1 : 2) : new int[] {1, 1, 2, 4, 4, 12}[rnd.nextInt(6)];
        Date eff = Dates.addDays(t, rnd.nextInt(11));
        Response q = call(agent, "policy.quote", "customerId", s(c.id), "propertyId", p.get("id"), "effective", Dates.format(eff),
            "termMonths", s(term), "deductible", s(DEDUCTIBLES[rnd.nextInt(DEDUCTIBLES.length)]), "dwellingLimit", s(dwelling),
            "installments", s(inst));
        if (q.isOk()) {
            long pid = Long.parseLong(q.get("id"));
            termOf.put(Long.valueOf(pid), Integer.valueOf(term));
            if ("QUOTE".equals(q.get("status"))) {
                bind(agent, pid, inst);
            }
        }
    }

    private void bind(String agent, long policyId, int installments) {
        Response b = call(agent, "policy.bind", "id", s(policyId));
        if (!b.isOk()) {
            return;
        }
        Integer term = termOf.get(Long.valueOf(policyId));
        if (policyId % 20 == 7 && installments == 1 && (term == null || term.intValue() == 12)) {
            call("bill1", "billing.plan", "policyId", s(policyId), "installments", "4");
        }
        if (policyId % 20 < 9) {
            call(agent, "corr.generate", "template", "WELCOME", "entityId", s(policyId));
        }
        if (policyId % 5 == 2) {
            call(agent, "doc.upload", "entityType", "POLICY", "entityId", s(policyId), "filename", "inspection-" + policyId + ".txt",
                "mime", "text/plain", "content", "Synthetic inspection note for policy " + policyId + ". Roof and wiring reviewed; no issues recorded.");
        }
    }

    private void referrals() throws Exception {
        List<String[]> pending = rows("SELECT referral_id, policy_id FROM uw_referral WHERE status = 'PENDING' ORDER BY referral_id");
        for (int i = 0; i < pending.size(); i++) {
            long policyId = Long.parseLong(pending.get(i)[1]);
            boolean approve = rnd.nextInt(100) < 85;
            Response d = call(nextUw(), "uw.decide", "id", pending.get(i)[0], "decision", approve ? "APPROVED" : "REJECTED",
                "note", approve ? "Acceptable after review of the risk profile" : "Risk outside appetite");
            if (d.isOk() && approve) {
                bind(nextAgent(), policyId, 1);
            }
        }
    }

    private void bindRenewals() throws Exception {
        List<String[]> offers = rows("SELECT policy_id, installments FROM policy WHERE status = 'QUOTE' AND prior_policy_id IS NOT NULL ORDER BY policy_id");
        for (int i = 0; i < offers.size(); i++) {
            if (rnd.nextInt(100) < 80) {
                bind(nextAgent(), Long.parseLong(offers.get(i)[0]), Integer.parseInt(offers.get(i)[1]));
            }
        }
    }

    // ------------------------------------------------------------ billing

    private void collectPayments(Date t) throws Exception {
        List<String[]> due = rows("SELECT i.invoice_id, i.policy_id, i.seq, i.amount - i.paid_amount, i.paid_amount, i.status, i.due_date "
            + "FROM invoice i JOIN policy p ON p.policy_id = i.policy_id WHERE i.status IN ('OPEN','OVERDUE') AND p.status = 'ACTIVE' "
            + "AND i.due_date <= ? ORDER BY i.invoice_id", t);
        for (int i = 0; i < due.size(); i++) {
            String[] x = due.get(i);
            long invoice = Long.parseLong(x[0]);
            long policy = Long.parseLong(x[1]);
            int seq = Integer.parseInt(x[2]);
            long balance = Long.parseLong(x[3]);
            long paid = Long.parseLong(x[4]);
            int lateDays = Dates.daysBetween(Date.valueOf(x[6]), t);
            if (policy % 25 == 0 && seq > 1) {
                continue;
            }
            if (policy % 25 == 1 && lateDays < 21) {
                continue;
            }
            long amount = balance;
            if (invoice % 20 == 3 && paid == 0 && balance > 1) {
                amount = balance / 2;
            }
            call("bill1", "billing.pay", "invoiceId", x[0], "amount", s(amount), "method", METHODS[(int) (invoice % METHODS.length)],
                "reference", "R" + invoice);
        }
    }

    private void commissions(Date t) throws Exception {
        List<String[]> accrued = rows("SELECT commission_id FROM commission WHERE status = 'ACCRUED' AND created_at < ? ORDER BY commission_id",
            new java.sql.Timestamp(Dates.addDays(t, -30).getTime()));
        for (int i = 0; i < accrued.size(); i++) {
            if (Long.parseLong(accrued.get(i)[0]) % 5 != 0) {
                call("bmgr1", "billing.commission.pay", "id", accrued.get(i)[0]);
            }
        }
    }

    private void endorsements(Date t) throws Exception {
        List<String[]> pols = rows("SELECT p.policy_id, c.cov_limit, pr.replacement_value FROM policy p JOIN coverage c ON c.policy_id = p.policy_id "
            + "AND c.cov_code = 'DWELLING' JOIN property pr ON pr.property_id = p.property_id WHERE p.status = 'ACTIVE' AND p.effective_date < ? "
            + "AND p.expiry_date > ? ORDER BY p.policy_id", Dates.addDays(t, -30), Dates.addDays(t, 30));
        if (!pols.isEmpty() && rnd.nextInt(100) < 55) {
            String[] x = pols.get(rnd.nextInt(pols.size()));
            long dwelling = Long.parseLong(x[1]);
            long value = Long.parseLong(x[2]);
            long add = rnd.nextBoolean() ? 2000000L : -1000000L;
            long target = dwelling + add;
            if (target * 100 >= value * 80 && target * 100 <= value * 150) {
                call(nextAgent(), "policy.endorse", "id", x[0], "effective", Dates.format(t), "dwellingLimit", s(target),
                    "description", add > 0 ? "Added renovation value" : "Removed detached structure value");
            }
        }
    }

    private void cancellations(Date t) throws Exception {
        for (int i = reinstateCandidates.size() - 1; i >= 0; i--) {
            call("bill1", "policy.reinstate", "id", s(reinstateCandidates.get(i).longValue()));
            reinstateCandidates.remove(i);
        }
        if (rnd.nextInt(100) >= 35) {
            return;
        }
        List<String[]> pols = rows("SELECT p.policy_id FROM policy p WHERE p.status = 'ACTIVE' AND p.effective_date < ? AND p.expiry_date > ? "
            + "AND EXISTS (SELECT 1 FROM invoice i WHERE i.policy_id = p.policy_id AND i.paid_amount > 0) AND NOT EXISTS "
            + "(SELECT 1 FROM claim cl WHERE cl.policy_id = p.policy_id) ORDER BY p.policy_id", Dates.addDays(t, -45), Dates.addDays(t, 20));
        if (pols.isEmpty()) {
            return;
        }
        String id = pols.get(rnd.nextInt(pols.size()))[0];
        Response c = call("bill1", "policy.cancel", "id", id, "date", Dates.format(t), "reason", CANCEL_REASONS[rnd.nextInt(CANCEL_REASONS.length)]);
        if (!c.isOk()) {
            return;
        }
        if (Long.parseLong(id) % 5 == 0) {
            reinstateCandidates.add(Long.valueOf(Long.parseLong(id)));
            return;
        }
        refundAfterCancel(id);
    }

    private void refundAfterCancel(String policyId) throws Exception {
        Response acct = call("bmgr1", "billing.account", "policyId", policyId);
        if (!acct.isOk() || acct.getLong("refundable") <= 0) {
            return;
        }
        long left = acct.getLong("refundable");
        List<String[]> inv = rows("SELECT invoice_id, paid_amount FROM invoice WHERE policy_id = ? AND paid_amount > 0 ORDER BY paid_amount DESC", Long.valueOf(Long.parseLong(policyId)));
        for (int i = 0; i < inv.size() && left > 0; i++) {
            long amount = Math.min(left, Long.parseLong(inv.get(i)[1]));
            Response r = call("bmgr1", "billing.refund", "invoiceId", inv.get(i)[0], "amount", s(amount), "method", "CHECK",
                "reason", "Return of unearned premium after cancellation");
            if (r.isOk()) {
                left -= amount;
            }
        }
    }

    // ------------------------------------------------------------ claims

    private void claimsIntake(Date t) throws Exception {
        int count = rnd.nextInt(100) < 70 ? 1 : 0;
        count += rnd.nextInt(100) < 15 ? 1 : 0;
        List<String[]> pols = rows("SELECT policy_id, effective_date FROM policy WHERE status = 'ACTIVE' AND effective_date <= ? AND expiry_date >= ? "
            + "ORDER BY policy_id", Dates.addDays(t, -3), t);
        for (int n = 0; n < count && !pols.isEmpty(); n++) {
            String[] x = pols.get(rnd.nextInt(pols.size()));
            Date eff = Date.valueOf(x[1]);
            Date loss = Dates.addDays(t, -(1 + rnd.nextInt(20)));
            if (Dates.daysBetween(eff, loss) < 0) {
                loss = eff;
            }
            long dollars = 1500 + rnd.nextInt(rnd.nextInt(100) < 30 ? 60000 : 9000);
            long estimate = dollars * 100L + 2500L;
            call(nextAdjuster(), "claim.fnol", "policyId", x[0], "lossDate", Dates.format(loss), "lossType", LOSS[rnd.nextInt(LOSS.length)],
                "description", "Synthetic loss report: damage to the insured dwelling", "estimate", s(estimate));
        }
    }

    private void claimsWork(Date t) throws Exception {
        List<String[]> cl = rows("SELECT c.claim_id, c.status, c.reported_date, c.fraud_status, c.paid_total, c.reserve_total, c.adjuster, "
            + "cu.first_name || ' ' || cu.last_name FROM claim c JOIN policy p ON p.policy_id = c.policy_id "
            + "JOIN customer cu ON cu.customer_id = p.customer_id ORDER BY c.claim_id");
        for (int i = 0; i < cl.size(); i++) {
            String[] x = cl.get(i);
            long id = Long.parseLong(x[0]);
            String st = x[1];
            int age = Dates.daysBetween(Date.valueOf(x[2]), t);
            String fraud = x[3];
            long paid = Long.parseLong(x[4]);
            long reserve = Long.parseLong(x[5]);
            String adjuster = x[6].length() == 0 ? ADJUSTERS[(int) (id % ADJUSTERS.length)] : x[6];
            if ("REVIEW".equals(fraud) && age >= 10) {
                int d = (int) (id % 5);
                call("cmgr1", "claim.fraud.decide", "id", x[0], "decision", d < 3 ? "CLEARED" : d == 3 ? "SIU" : "CONFIRMED",
                    "note", "Reviewed indicators against the file");
            }
            if ("OPEN".equals(st) && age >= 7) {
                if (x[6].length() == 0) {
                    call("cmgr1", "claim.assign", "id", x[0], "adjuster", adjuster);
                }
                call(adjuster, "claim.status", "id", x[0], "status", "INVESTIGATING", "note", "Inspection scheduled");
            } else if ("INVESTIGATING".equals(st) && age >= 14) {
                if ("CONFIRMED".equals(fraud) || id % 10 == 3) {
                    call(adjuster, "claim.status", "id", x[0], "status", "DENIED", "note", "Loss not covered under the policy terms");
                } else if (!"REVIEW".equals(fraud) && !"SIU".equals(fraud)) {
                    call(adjuster, "claim.status", "id", x[0], "status", "APPROVED", "note", "Coverage confirmed");
                }
            } else if ("APPROVED".equals(st) && paid == 0 && age >= 21 && reserve > 0) {
                call(adjuster, "claim.pay", "id", x[0], "category", "INDEMNITY", "payee", x[7], "amount", s(reserve), "memo", "Settlement payment");
            } else if ("APPROVED".equals(st) && paid > 0 && age >= 35) {
                if (!hasPending(id)) {
                    call("cmgr1", "claim.status", "id", x[0], "status", "SETTLED", "note", "Settlement agreed and paid");
                }
            } else if ("SETTLED".equals(st) && age >= 42) {
                call("cmgr1", "claim.status", "id", x[0], "status", "CLOSED", "note", "File closed");
                if (id % 9 == 4) {
                    openSubrogation(adjuster, id, paid);
                }
            } else if ("CLOSED".equals(st) && age >= 70 && id % 17 == 5) {
                call("cmgr1", "claim.status", "id", x[0], "status", "REOPENED", "note", "Supplementary damage reported");
            }
        }
        List<String[]> pending = rows("SELECT payment_id FROM claim_payment WHERE status = 'PENDING' AND ts < ? ORDER BY payment_id",
            new java.sql.Timestamp(Dates.addDays(t, -2).getTime()));
        for (int i = 0; i < pending.size(); i++) {
            boolean approve = Long.parseLong(pending.get(i)[0]) % 7 != 0;
            call("cmgr1", "claim.payment.decide", "id", pending.get(i)[0], "decision", approve ? "APPROVE" : "REJECT");
        }
        List<String[]> subro = rows("SELECT subro_id, demand_amount, recovered_amount FROM subrogation WHERE status <> 'RECOVERED' AND opened_at < ? "
            + "ORDER BY subro_id", new java.sql.Timestamp(Dates.addDays(t, -14).getTime()));
        for (int i = 0; i < subro.size(); i++) {
            long left = Long.parseLong(subro.get(i)[1]) - Long.parseLong(subro.get(i)[2]);
            if (left > 0) {
                call("adj1", "claim.subro.recover", "id", subro.get(i)[0], "amount", s(left / 2 > 0 ? left / 2 : left));
            }
        }
    }

    private boolean hasPending(long claimId) throws Exception {
        return !rows("SELECT 1 FROM claim_payment WHERE claim_id = ? AND status = 'PENDING'", Long.valueOf(claimId)).isEmpty();
    }

    private void openSubrogation(String adjuster, long claimId, long paid) {
        if (paid > 1) {
            call(adjuster, "claim.subro.open", "id", s(claimId), "party", "Contractor liable for the loss (synthetic)", "demand", s(paid / 2));
        }
    }

    // ------------------------------------------------------------ tasks, notifications, jobs

    private void workflow(Date t) throws Exception {
        List<String[]> pols = rows("SELECT policy_id FROM policy WHERE status = 'ACTIVE' ORDER BY policy_id");
        for (int n = 0; n < 2 && !pols.isEmpty(); n++) {
            String agent = nextAgent();
            call(agent, "task.create", "kind", n == 0 ? "TASK" : "DIARY", "title", n == 0 ? "Follow up with insured" : "Review renewal terms",
                "description", "Synthetic workflow item", "due", Dates.format(Dates.addDays(t, 7 + rnd.nextInt(21))),
                "assignee", agent, "entityType", "POLICY", "entityId", pols.get(rnd.nextInt(pols.size()))[0]);
        }
        List<String[]> old = rows("SELECT task_id, assignee FROM task WHERE status = 'OPEN' AND due_date < ? AND kind = 'TASK' ORDER BY task_id",
            Dates.addDays(t, -3));
        for (int i = 0; i < old.size(); i++) {
            if (Long.parseLong(old.get(i)[0]) % 5 < 3) {
                call(old.get(i)[1], "task.done", "id", old.get(i)[0]);
            }
        }
        if (rnd.nextBoolean()) {
            call(nextAgent(), "notify.read", "id", "ALL");
        }
    }

    private void runJobs() {
        List<String> names = jobs.names();
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            if ("PURGE".equals(n)) {
                continue;
            }
            try {
                String result = jobs.run(n, "scheduler");
                jobRuns++;
                if (!result.startsWith("SUCCESS")) {
                    jobFailures++;
                    Log.warn("seed: job " + n + " reported " + result);
                }
            } catch (Exception e) {
                jobFailures++;
                Log.warn("seed: job " + n + " could not run: " + e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------ summary

    private static final String[] COUNTED = {"app_user", "customer", "property", "policy", "coverage", "endorsement", "policy_history", "uw_referral",
        "invoice", "payment", "commission", "treaty", "cession", "claim", "claim_activity", "claim_reserve", "claim_payment", "subrogation",
        "document", "correspondence", "task", "notification", "audit_log", "job_run", "error_log"};

    private static final String[] OPERATIONAL = {"property", "policy", "endorsement", "uw_referral", "invoice", "payment", "commission", "cession",
        "claim", "claim_reserve", "claim_payment", "subrogation", "document", "correspondence", "task"};

    private String summary() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("Seed run summary (counts read back from the database)\n");
        sb.append("simulated weeks: ").append(TOTAL_WEEKS + 1).append(", dispatcher calls: ").append(calls).append(", job runs: ").append(jobRuns)
            .append(", job failures: ").append(jobFailures).append('\n');
        for (int i = 0; i < COUNTED.length; i++) {
            sb.append(COUNTED[i]).append(": ").append(count(COUNTED[i])).append('\n');
        }
        long op = 0;
        for (int i = 0; i < OPERATIONAL.length; i++) {
            op += Long.parseLong(count(OPERATIONAL[i]));
        }
        sb.append("related operational records (sum of property, policy, endorsement, uw_referral, invoice, payment, commission, cession, "
            + "claim, claim_reserve, claim_payment, subrogation, document, correspondence, task): ").append(op).append('\n');
        List<String[]> st = rows("SELECT status, COUNT(*) FROM policy GROUP BY status ORDER BY status");
        for (int i = 0; i < st.size(); i++) {
            sb.append("policy status ").append(st.get(i)[0]).append(": ").append(st.get(i)[1]).append('\n');
        }
        st = rows("SELECT status, COUNT(*) FROM claim GROUP BY status ORDER BY status");
        for (int i = 0; i < st.size(); i++) {
            sb.append("claim status ").append(st.get(i)[0]).append(": ").append(st.get(i)[1]).append('\n');
        }
        st = rows("SELECT status, COUNT(*) FROM invoice GROUP BY status ORDER BY status");
        for (int i = 0; i < st.size(); i++) {
            sb.append("invoice status ").append(st.get(i)[0]).append(": ").append(st.get(i)[1]).append('\n');
        }
        sb.append("rejected requests during the seed (operation and code, expected business refusals):\n");
        for (Map.Entry<String, Integer> e : failureCodes.entrySet()) {
            sb.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        return sb.toString();
    }

    private String count(final String table) throws Exception {
        return db.read(new Database.Work<String>() {
            public String run(Connection c) throws Exception {
                return Long.toString(Jdbc.num(c, "SELECT COUNT(*) FROM " + table));
            }
        });
    }
}
