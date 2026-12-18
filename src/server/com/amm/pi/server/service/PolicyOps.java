package com.amm.pi.server.service;

import com.amm.pi.server.db.Faults;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.rules.CessionCalculator;
import com.amm.pi.server.rules.PolicyStates;
import com.amm.pi.server.rules.Premium;
import com.amm.pi.server.rules.RatingEngine;
import com.amm.pi.server.rules.RatingTables;
import com.amm.pi.server.rules.UwRules;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.ServiceException;

import java.sql.Connection;
import java.sql.Date;
import java.sql.SQLException;
import java.util.List;

/**
 * Policy lifecycle operations that run inside a caller-supplied transaction, so interactive
 * requests and batch jobs share exactly the same rules and the same atomicity.
 */
public final class PolicyOps {
    private PolicyOps() {
    }

    /** Input for quoting; limits default from the dwelling limit when {@code limits} is null. */
    public static final class QuoteInput {
        public long customerId;
        public long propertyId;
        public Date effective;
        public int termMonths = 12;
        public long deductible = 100000;
        public long dwellingLimit;
        public int installments = 1;
        public long priorPolicyId;
    }

    public static final class Worksheet {
        public Premium premium;
        public UwRules.Decision decision;
        public long[] limits;
    }

    public static final class QuoteResult {
        public long policyId;
        public String policyNo;
        public String status;
        public Worksheet sheet;
    }

    static RatingEngine.Risk riskOf(Connection c, long propertyId) throws SQLException, ServiceException {
        List<String[]> p = Jdbc.rows(c, "SELECT construction, roof_type, year_built, protection_class, alarm, flood_zone, occupancy, "
            + "replacement_value, state, zip FROM property WHERE property_id = ? AND status = 'ACTIVE'", Long.valueOf(propertyId));
        if (p.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Active property was not found");
        }
        String[] r = p.get(0);
        RatingEngine.Risk risk = new RatingEngine.Risk();
        risk.construction = r[0];
        risk.roof = r[1];
        risk.yearBuilt = Integer.parseInt(r[2]);
        risk.protectionClass = Integer.parseInt(r[3]);
        risk.alarm = "Y".equals(r[4]);
        risk.floodZone = r[5];
        risk.occupancy = r[6];
        return risk;
    }

    /** Computes rating and the underwriting decision without writing anything. */
    public static Worksheet worksheet(Connection c, QuoteInput in) throws SQLException, ServiceException {
        List<String[]> pr0 = Jdbc.rows(c, "SELECT replacement_value, state, zip, year_built, flood_zone, protection_class, occupancy, roof_type "
            + "FROM property WHERE property_id = ? AND status = 'ACTIVE'", Long.valueOf(in.propertyId));
        String[] prop = pr0.isEmpty() ? null : pr0.get(0);
        if (prop == null) {
            throw new ServiceException("NOT_FOUND", "Active property was not found");
        }
        long value = Long.parseLong(prop[0]);
        RatingEngine.checkInsuranceToValue(in.dwellingLimit, value);
        RatingTables tables = RatingStore.load(c);
        RatingEngine.Risk risk = riskOf(c, in.propertyId);
        long[] limits = RatingEngine.defaultLimits(in.dwellingLimit);
        Worksheet w = new Worksheet();
        w.limits = limits;
        w.premium = RatingEngine.rate(tables, risk, limits, in.deductible, in.termMonths, Dates.year(in.effective));
        UwRules.Profile pr = new UwRules.Profile();
        pr.replacementValue = value;
        pr.yearBuilt = Integer.parseInt(prop[3]);
        pr.floodZone = prop[4];
        pr.protectionClass = Integer.parseInt(prop[5]);
        pr.occupancy = prop[6];
        pr.roof = prop[7];
        Date since = Dates.addMonths(Clock.today(), -36);
        pr.claimsLast3y = (int) Jdbc.num(c, "SELECT COUNT(*) FROM claim cl JOIN policy p ON p.policy_id = cl.policy_id "
            + "WHERE p.property_id = ? AND cl.loss_date >= ?", Long.valueOf(in.propertyId), since);
        List<String[]> mor = Jdbc.rows(c, "SELECT reason FROM moratorium WHERE active = 'Y' AND state = ? AND ? LIKE (zip_prefix || '%') "
            + "AND from_date <= ? AND to_date >= ?", prop[1], prop[2], in.effective, in.effective);
        if (!mor.isEmpty()) {
            pr.moratorium = true;
            pr.moratoriumReason = mor.get(0)[0];
        }
        w.decision = UwRules.evaluate(pr, RatingStore.thresholds(c));
        return w;
    }

    private static void checkInput(Connection c, QuoteInput in) throws SQLException, ServiceException {
        if (!Jdbc.exists(c, "SELECT 1 FROM customer WHERE customer_id = ? AND status = 'ACTIVE'", Long.valueOf(in.customerId))) {
            throw new ServiceException("NOT_FOUND", "Active customer was not found");
        }
        if (!Jdbc.exists(c, "SELECT 1 FROM property WHERE property_id = ? AND customer_id = ?", Long.valueOf(in.propertyId),
            Long.valueOf(in.customerId))) {
            throw new ServiceException("MISMATCH", "The property does not belong to this customer");
        }
        if (in.installments != 1 && in.installments != 2 && in.installments != 4 && in.installments != 12) {
            throw new ServiceException("BAD_PLAN", "Installments must be 1, 2, 4 or 12");
        }
        Date today = Clock.today();
        if (Dates.daysBetween(today, in.effective) < -30) {
            throw new ServiceException("BAD_EFFECTIVE", "Effective date cannot be more than 30 days in the past");
        }
        if (Dates.daysBetween(today, in.effective) > 120) {
            throw new ServiceException("BAD_EFFECTIVE", "Effective date cannot be more than 120 days ahead");
        }
        if (Jdbc.exists(c, "SELECT 1 FROM policy WHERE property_id = ? AND status IN ('ACTIVE','QUOTE','REFERRED') AND effective_date < ? "
            + "AND expiry_date > ? AND policy_id <> ?", Long.valueOf(in.propertyId), Dates.addMonths(in.effective, in.termMonths), in.effective,
            Long.valueOf(in.priorPolicyId))) {
            throw new ServiceException("OVERLAP", "The property already has a policy or quote for that period");
        }
    }

    public static QuoteResult quote(Connection c, String user, QuoteInput in) throws SQLException, ServiceException {
        checkInput(c, in);
        Worksheet w = worksheet(c, in);
        QuoteResult res = new QuoteResult();
        res.sheet = w;
        String status = UwRules.DECLINE.equals(w.decision.outcome) ? "DECLINED"
            : UwRules.REFER.equals(w.decision.outcome) ? "REFERRED" : "QUOTE";
        res.status = status;
        res.policyNo = Jdbc.nextNumber(c, "POLICY", "HO", 8);
        res.policyId = Jdbc.insert(c, "INSERT INTO policy(policy_no, customer_id, property_id, status, effective_date, expiry_date, term_months, "
            + "deductible, total_premium, prior_policy_id, installments, created_by, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
            res.policyNo, Long.valueOf(in.customerId), Long.valueOf(in.propertyId), status, in.effective,
            Dates.addMonths(in.effective, in.termMonths), Integer.valueOf(in.termMonths), Long.valueOf(in.deductible),
            Long.valueOf(w.premium.total), in.priorPolicyId > 0 ? (Object) Long.valueOf(in.priorPolicyId) : null,
            Integer.valueOf(in.installments), user, Clock.now());
        for (int i = 0; i < w.premium.coverages.size(); i++) {
            Jdbc.update(c, "INSERT INTO coverage(policy_id, cov_code, cov_limit, premium) VALUES (?,?,?,?)", Long.valueOf(res.policyId),
                w.premium.coverages.get(i), w.premium.limits.get(i), w.premium.premiums.get(i));
        }
        history(c, res.policyId, status, user, "Quote " + res.policyNo + " premium " + w.premium.total + " cents; " + w.decision.outcome);
        if ("REFERRED".equals(status)) {
            Jdbc.update(c, "INSERT INTO uw_referral(policy_id, reason, status, requested_by, requested_at) VALUES (?,?,'PENDING',?,?)",
                Long.valueOf(res.policyId), clip(w.decision.joined(), 200), user, Clock.now());
        }
        return res;
    }

    static String clip(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    public static void history(Connection c, long policyId, String event, String user, String detail) throws SQLException {
        Jdbc.update(c, "INSERT INTO policy_history(policy_id, ts, event, username, detail) VALUES (?,?,?,?,?)", Long.valueOf(policyId),
            Clock.now(), event, user, clip(detail, 200));
    }

    private static String[] load(Connection c, long policyId) throws SQLException, ServiceException {
        List<String[]> r = Jdbc.rows(c, "SELECT policy_id, status, effective_date, expiry_date, total_premium, installments, term_months, "
            + "created_by, property_id, customer_id, policy_no, deductible FROM policy WHERE policy_id = ?", Long.valueOf(policyId));
        if (r.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Policy was not found");
        }
        return r.get(0);
    }

    private static void move(Connection c, long policyId, String from, String to) throws SQLException, ServiceException {
        if (!PolicyStates.canMove(from, to)) {
            throw new ServiceException("BAD_TRANSITION", "A policy cannot move from " + from + " to " + to);
        }
        Jdbc.update(c, "UPDATE policy SET status = ? WHERE policy_id = ?", to, Long.valueOf(policyId));
    }

    /** Binds a quote: activates it and creates the billing schedule, commission accrual and cessions atomically. */
    public static void bind(Connection c, String user, long policyId) throws SQLException, ServiceException {
        String[] p = load(c, policyId);
        if ("REFERRED".equals(p[1])) {
            throw new ServiceException("REFERRAL_PENDING", "The quote is awaiting underwriting approval");
        }
        if (!"QUOTE".equals(p[1])) {
            throw new ServiceException("BAD_TRANSITION", "Only a quote can be bound (status is " + p[1] + ")");
        }
        Date today = Clock.today();
        Date effective = Dates.parse("effective", p[2]);
        if (Dates.daysBetween(today, effective) < -30) {
            throw new ServiceException("STALE_QUOTE", "The quote effective date is too old to bind; requote");
        }
        if (!Jdbc.exists(c, "SELECT 1 FROM customer WHERE customer_id = ? AND status = 'ACTIVE'", Long.valueOf(Long.parseLong(p[9])))) {
            throw new ServiceException("CUSTOMER_INACTIVE", "The customer is not active");
        }
        long total = Long.parseLong(p[4]);
        move(c, policyId, "QUOTE", "ACTIVE");
        createInvoices(c, policyId, p[10], effective, Integer.parseInt(p[6]), Integer.parseInt(p[5]), total, "Premium");
        Faults.hit("bind.afterInvoices");
        long rate = ServiceBase.setting(c, "commission.rate.bp", 1200);
        Jdbc.update(c, "INSERT INTO commission(policy_id, agent, rate_bp, basis_amount, amount, status, created_at) VALUES (?,?,?,?,?,'ACCRUED',?)",
            Long.valueOf(policyId), p[7], Long.valueOf(rate), Long.valueOf(total), Long.valueOf(RatingEngine.mulBp(total, (int) rate)), Clock.now());
        Faults.hit("bind.afterCommission");
        cede(c, policyId, effective, total);
        Jdbc.update(c, "UPDATE policy SET earned_premium = 0 WHERE policy_id = ?", Long.valueOf(policyId));
        history(c, policyId, "BIND", user, "Bound; premium " + total + " cents in " + p[5] + " installment(s)");
    }

    static void createInvoices(Connection c, long policyId, String policyNo, Date first, int termMonths, int installments, long total,
                               String label) throws SQLException {
        long each = total / installments;
        long rem = total - each * installments;
        int step = termMonths / installments;
        for (int i = 0; i < installments; i++) {
            long amt = each + (i == 0 ? rem : 0);
            String no = Jdbc.nextNumber(c, "INVOICE", "INV", 8);
            Jdbc.insert(c, "INSERT INTO invoice(invoice_no, policy_id, seq, due_date, amount, paid_amount, status, description, created_at) "
                + "VALUES (?,?,?,?,?,0,?,?,?)", no, Long.valueOf(policyId), Integer.valueOf(i + 1), Dates.addMonths(first, i * step),
                Long.valueOf(amt), amt == 0 ? "PAID" : "OPEN", label + " " + (i + 1) + "/" + installments, Clock.now());
        }
    }

    public static void cede(Connection c, long policyId, Date effective, long premium) throws SQLException {
        long dwelling = Jdbc.num(c, "SELECT cov_limit FROM coverage WHERE policy_id = ? AND cov_code = 'DWELLING'", Long.valueOf(policyId));
        List<String[]> treaties = Jdbc.rows(c, "SELECT treaty_id, treaty_type, cession_bp, retention, treaty_limit FROM treaty "
            + "WHERE status = 'ACTIVE' AND from_date <= ? AND to_date >= ?", effective, effective);
        for (int i = 0; i < treaties.size(); i++) {
            String[] t = treaties.get(i);
            CessionCalculator.Cession ce = CessionCalculator.compute(t[1], Integer.parseInt(t[2]), Long.parseLong(t[3]), Long.parseLong(t[4]),
                dwelling, premium);
            if (ce.cededLimit > 0) {
                Jdbc.update(c, "INSERT INTO cession(treaty_id, policy_id, ceded_premium, ceded_limit, status, created_at) VALUES (?,?,?,?,'ACTIVE',?)",
                    Long.valueOf(Long.parseLong(t[0])), Long.valueOf(policyId), Long.valueOf(ce.cededPremium), Long.valueOf(ce.cededLimit), Clock.now());
            }
        }
    }

    /** Endorses the dwelling limit; additional premium is pro-rated and billed, a credit lowers unpaid invoices. */
    public static long endorse(Connection c, String user, long policyId, Date effective, long newDwelling, String description)
        throws SQLException, ServiceException {
        String[] p = load(c, policyId);
        if (!"ACTIVE".equals(p[1])) {
            throw new ServiceException("BAD_STATE", "Only active policies can be endorsed");
        }
        Date from = Dates.parse("effective", p[2]);
        Date to = Dates.parse("expiry", p[3]);
        if (Dates.daysBetween(from, effective) < 0 || Dates.daysBetween(effective, to) <= 0) {
            throw new ServiceException("BAD_EFFECTIVE", "Endorsement date must fall within the policy term");
        }
        long value = Jdbc.num(c, "SELECT replacement_value FROM property WHERE property_id = ?", Long.valueOf(Long.parseLong(p[8])));
        RatingEngine.checkInsuranceToValue(newDwelling, value);
        long oldDwelling = Jdbc.num(c, "SELECT cov_limit FROM coverage WHERE policy_id = ? AND cov_code = 'DWELLING'", Long.valueOf(policyId));
        if (newDwelling == oldDwelling) {
            throw new ServiceException("NO_CHANGE", "The dwelling limit is unchanged");
        }
        QuoteInput in = new QuoteInput();
        in.propertyId = Long.parseLong(p[8]);
        in.effective = from;
        in.termMonths = Integer.parseInt(p[6]);
        in.deductible = Long.parseLong(p[11]);
        in.dwellingLimit = newDwelling;
        RatingTables tables = RatingStore.load(c);
        long[] limits = RatingEngine.defaultLimits(newDwelling);
        Premium np = RatingEngine.rate(tables, riskOf(c, in.propertyId), limits, in.deductible, in.termMonths,
            Dates.year(from));
        long oldTotal = Long.parseLong(p[4]);
        long fullDiff = np.total - oldTotal;
        int termDays = Dates.daysBetween(from, to);
        int remaining = Dates.daysBetween(effective, to);
        long change = fullDiff * remaining / termDays;
        for (int i = 0; i < np.coverages.size(); i++) {
            Jdbc.update(c, "UPDATE coverage SET cov_limit = ?, premium = ? WHERE policy_id = ? AND cov_code = ?", np.limits.get(i),
                np.premiums.get(i), Long.valueOf(policyId), np.coverages.get(i));
        }
        int seq = (int) Jdbc.num(c, "SELECT COALESCE(MAX(seq),0) + 1 FROM endorsement WHERE policy_id = ?", Long.valueOf(policyId));
        Jdbc.update(c, "INSERT INTO endorsement(policy_id, seq, effective_date, description, premium_change, created_by, created_at) "
            + "VALUES (?,?,?,?,?,?,?)", Long.valueOf(policyId), Integer.valueOf(seq), effective, description, Long.valueOf(change), user, Clock.now());
        Jdbc.update(c, "UPDATE policy SET total_premium = ? WHERE policy_id = ?", Long.valueOf(oldTotal + change), Long.valueOf(policyId));
        Faults.hit("endorse.afterPolicy");
        if (change > 0) {
            String no = Jdbc.nextNumber(c, "INVOICE", "INV", 8);
            int nextSeq = (int) Jdbc.num(c, "SELECT COALESCE(MAX(seq),0) + 1 FROM invoice WHERE policy_id = ?", Long.valueOf(policyId));
            Jdbc.update(c, "INSERT INTO invoice(invoice_no, policy_id, seq, due_date, amount, paid_amount, status, description, created_at) "
                + "VALUES (?,?,?,?,?,0,'OPEN',?,?)", no, Long.valueOf(policyId), Integer.valueOf(nextSeq), Dates.addDays(Clock.today(), 14),
                Long.valueOf(change), "Endorsement " + seq, Clock.now());
        } else if (change < 0) {
            lowerUnpaid(c, policyId, -change);
        }
        history(c, policyId, "ENDORSE", user, "Endorsement " + seq + ": dwelling " + oldDwelling + " -> " + newDwelling + ", premium change " + change);
        return change;
    }

    /** Reduces unpaid invoice balances, newest first. Any credit beyond unpaid balances is left for a refund. */
    static void lowerUnpaid(Connection c, long policyId, long credit) throws SQLException {
        List<String[]> inv = Jdbc.rows(c, "SELECT invoice_id, amount, paid_amount FROM invoice WHERE policy_id = ? AND status IN ('OPEN','OVERDUE') "
            + "ORDER BY due_date DESC, invoice_id DESC", Long.valueOf(policyId));
        long left = credit;
        for (int i = 0; i < inv.size() && left > 0; i++) {
            long amt = Long.parseLong(inv.get(i)[1]);
            long paid = Long.parseLong(inv.get(i)[2]);
            long take = Math.min(left, amt - paid);
            if (take <= 0) {
                continue;
            }
            long na = amt - take;
            Jdbc.update(c, "UPDATE invoice SET amount = ?, status = ? WHERE invoice_id = ?", Long.valueOf(na), na == paid ? "PAID" : "OPEN",
                Long.valueOf(Long.parseLong(inv.get(i)[0])));
            left -= take;
        }
    }

    /** Cancels, computes earned premium pro rata by day and neutralises unpaid billing, commission and cessions. */
    public static long cancel(Connection c, String user, long policyId, Date cancelDate, String reason) throws SQLException, ServiceException {
        String[] p = load(c, policyId);
        move(c, policyId, p[1], "CANCELLED");
        Date from = Dates.parse("effective", p[2]);
        Date to = Dates.parse("expiry", p[3]);
        if (Dates.daysBetween(from, cancelDate) < 0 || Dates.daysBetween(cancelDate, to) < 0) {
            throw new ServiceException("BAD_EFFECTIVE", "Cancellation date must fall within the policy term");
        }
        long total = Long.parseLong(p[4]);
        long earned = total * Dates.daysBetween(from, cancelDate) / Dates.daysBetween(from, to);
        Jdbc.update(c, "UPDATE policy SET cancel_date = ?, cancel_reason = ?, earned_premium = ? WHERE policy_id = ?", cancelDate, reason,
            Long.valueOf(earned), Long.valueOf(policyId));
        List<String[]> inv = Jdbc.rows(c, "SELECT invoice_id, paid_amount FROM invoice WHERE policy_id = ? AND status IN ('OPEN','OVERDUE')",
            Long.valueOf(policyId));
        for (int i = 0; i < inv.size(); i++) {
            long paid = Long.parseLong(inv.get(i)[1]);
            Long id = Long.valueOf(Long.parseLong(inv.get(i)[0]));
            if (paid == 0) {
                Jdbc.update(c, "UPDATE invoice SET status = 'VOID' WHERE invoice_id = ?", id);
            } else {
                Jdbc.update(c, "UPDATE invoice SET amount = paid_amount, status = 'PAID' WHERE invoice_id = ?", id);
            }
        }
        Faults.hit("cancel.afterInvoices");
        Jdbc.update(c, "UPDATE commission SET status = 'REVERSED' WHERE policy_id = ? AND status = 'ACCRUED'", Long.valueOf(policyId));
        Jdbc.update(c, "UPDATE cession SET status = 'REVERSED' WHERE policy_id = ? AND status = 'ACTIVE'", Long.valueOf(policyId));
        history(c, policyId, "CANCEL", user, "Cancelled effective " + Dates.format(cancelDate) + ": " + reason);
        return earned;
    }

    /** Reinstates within 30 days of cancellation when the term has not ended; bills the remaining unpaid premium. */
    public static void reinstate(Connection c, String user, long policyId) throws SQLException, ServiceException {
        String[] p = load(c, policyId);
        if (!"CANCELLED".equals(p[1])) {
            throw new ServiceException("BAD_TRANSITION", "Only a cancelled policy can be reinstated");
        }
        Date cancelDate = cancelDate(c, policyId);
        Date today = Clock.today();
        if (Dates.daysBetween(cancelDate, today) > 30) {
            throw new ServiceException("TOO_LATE", "Reinstatement is only allowed within 30 days of cancellation");
        }
        if (Dates.daysBetween(today, Dates.parse("expiry", p[3])) <= 0) {
            throw new ServiceException("TOO_LATE", "The policy term has already ended");
        }
        move(c, policyId, "CANCELLED", "ACTIVE");
        long paid = Jdbc.num(c, "SELECT COALESCE(SUM(amount),0) FROM payment WHERE policy_id = ? AND kind = 'PAYMENT'", Long.valueOf(policyId))
            - Jdbc.num(c, "SELECT COALESCE(SUM(amount),0) FROM payment WHERE policy_id = ? AND kind = 'REFUND'", Long.valueOf(policyId));
        long due = Long.parseLong(p[4]) - paid;
        if (due > 0) {
            String no = Jdbc.nextNumber(c, "INVOICE", "INV", 8);
            int seq = (int) Jdbc.num(c, "SELECT COALESCE(MAX(seq),0) + 1 FROM invoice WHERE policy_id = ?", Long.valueOf(policyId));
            Jdbc.update(c, "INSERT INTO invoice(invoice_no, policy_id, seq, due_date, amount, paid_amount, status, description, created_at) "
                + "VALUES (?,?,?,?,?,0,'OPEN','Reinstatement balance',?)", no, Long.valueOf(policyId), Integer.valueOf(seq),
                Dates.addDays(today, 7), Long.valueOf(due), Clock.now());
        }
        Jdbc.update(c, "UPDATE policy SET cancel_date = NULL, cancel_reason = NULL, earned_premium = 0 WHERE policy_id = ?", Long.valueOf(policyId));
        Jdbc.update(c, "UPDATE commission SET status = 'ACCRUED' WHERE policy_id = ? AND status = 'REVERSED'", Long.valueOf(policyId));
        Jdbc.update(c, "UPDATE cession SET status = 'ACTIVE' WHERE policy_id = ? AND status = 'REVERSED'", Long.valueOf(policyId));
        history(c, policyId, "REINSTATE", user, "Reinstated; balance billed " + Math.max(due, 0));
    }

    private static Date cancelDate(Connection c, long policyId) throws SQLException {
        java.sql.PreparedStatement ps = c.prepareStatement("SELECT cancel_date FROM policy WHERE policy_id = ?");
        try {
            ps.setLong(1, policyId);
            java.sql.ResultSet rs = ps.executeQuery();
            try {
                rs.next();
                return rs.getDate(1);
            } finally {
                rs.close();
            }
        } finally {
            ps.close();
        }
    }

    /** Creates a renewal quote for a policy expiring within the renewal window. Returns the new quote or null if one exists. */
    public static QuoteResult renewalQuote(Connection c, String user, long policyId) throws SQLException, ServiceException {
        String[] p = load(c, policyId);
        if (!"ACTIVE".equals(p[1]) && !"EXPIRED".equals(p[1])) {
            throw new ServiceException("BAD_STATE", "Only active or expired policies can be renewed");
        }
        if (Jdbc.exists(c, "SELECT 1 FROM policy WHERE prior_policy_id = ?", Long.valueOf(policyId))) {
            throw new ServiceException("ALREADY_RENEWED", "A renewal already exists for this policy");
        }
        long window = ServiceBase.setting(c, "renewal.window.days", 60);
        Date expiry = Dates.parse("expiry", p[3]);
        if (Dates.daysBetween(Clock.today(), expiry) > window) {
            throw new ServiceException("TOO_EARLY", "Renewal is only offered within " + window + " days of expiry");
        }
        QuoteInput in = new QuoteInput();
        in.customerId = Long.parseLong(p[9]);
        in.propertyId = Long.parseLong(p[8]);
        in.effective = expiry;
        in.termMonths = Integer.parseInt(p[6]);
        in.deductible = Long.parseLong(p[11]);
        in.installments = Integer.parseInt(p[5]);
        in.priorPolicyId = policyId;
        long dwelling = Jdbc.num(c, "SELECT cov_limit FROM coverage WHERE policy_id = ? AND cov_code = 'DWELLING'", Long.valueOf(policyId));
        long value = Jdbc.num(c, "SELECT replacement_value FROM property WHERE property_id = ?", Long.valueOf(in.propertyId));
        in.dwellingLimit = Math.max(Math.min(dwelling, value * 150 / 100), value * 80 / 100);
        QuoteResult q = quote(c, user, in);
        history(c, policyId, "RENEWAL_OFFER", user, "Renewal quote " + q.policyNo);
        return q;
    }

    /** Expires an ACTIVE policy whose term has ended. */
    public static void expire(Connection c, String user, long policyId) throws SQLException, ServiceException {
        String[] p = load(c, policyId);
        move(c, policyId, p[1], "EXPIRED");
        Jdbc.update(c, "UPDATE policy SET earned_premium = total_premium WHERE policy_id = ?", Long.valueOf(policyId));
        history(c, policyId, "EXPIRE", user, "Term ended " + p[3]);
    }
}
