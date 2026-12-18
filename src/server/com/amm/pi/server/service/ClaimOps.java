package com.amm.pi.server.service;

import com.amm.pi.server.db.Faults;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.rules.ClaimRules;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.ServiceException;

import java.sql.Connection;
import java.sql.Date;
import java.sql.SQLException;
import java.util.List;

/** Claim operations that run inside a caller-supplied transaction (shared by the service and batch jobs). */
public final class ClaimOps {
    private ClaimOps() {
    }

    public static final long DEFAULT_APPROVAL_CENTS = 1000000L;
    public static final int DEFAULT_FRAUD_REVIEW = 50;

    public static void activity(Connection c, long claimId, String user, String kind, String note) throws SQLException {
        Jdbc.update(c, "INSERT INTO claim_activity(claim_id, ts, username, kind, note) VALUES (?,?,?,?,?)", Long.valueOf(claimId), Clock.now(),
            user, kind, PolicyOps.clip(note, 300));
        Jdbc.update(c, "UPDATE claim SET last_activity = ? WHERE claim_id = ?", Clock.now(), Long.valueOf(claimId));
    }

    /**
     * Loads one claim row. Index: 0 id, 1 status, 2 policy id, 3 fraud status, 4 reserve total, 5 paid total, 6 claim no,
     * 7 estimate, 8 adjuster, 9 recovered total, 10 loss type.
     */
    public static String[] load(Connection c, long claimId) throws SQLException, ServiceException {
        List<String[]> r = Jdbc.rows(c, "SELECT claim_id, status, policy_id, fraud_status, reserve_total, paid_total, claim_no, estimate, "
            + "adjuster, recovered_total, loss_type FROM claim WHERE claim_id = ?", Long.valueOf(claimId));
        if (r.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Claim was not found");
        }
        return r.get(0);
    }

    private static boolean onHold(String fraudStatus) {
        return "REVIEW".equals(fraudStatus) || "SIU".equals(fraudStatus) || "CONFIRMED".equals(fraudStatus);
    }

    public static int fraudScoreFor(Connection c, long claimId) throws SQLException, ServiceException {
        List<String[]> r = Jdbc.rows(c, "SELECT cl.loss_date, cl.reported_date, cl.estimate, cl.loss_type, p.effective_date, p.property_id, "
            + "pr.occupancy, cl.policy_id FROM claim cl JOIN policy p ON p.policy_id = cl.policy_id "
            + "JOIN property pr ON pr.property_id = p.property_id WHERE cl.claim_id = ?", Long.valueOf(claimId));
        if (r.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Claim was not found");
        }
        String[] x = r.get(0);
        Date loss = Dates.parse("loss", x[0]);
        ClaimRules.FraudInput in = new ClaimRules.FraudInput();
        in.daysFromPolicyStartToLoss = Dates.daysBetween(Dates.parse("eff", x[4]), loss);
        in.daysFromLossToReport = Dates.daysBetween(loss, Dates.parse("rep", x[1]));
        in.estimate = Long.parseLong(x[2]);
        in.lossType = x[3];
        in.occupancy = x[6];
        in.dwellingLimit = Jdbc.num(c, "SELECT cov_limit FROM coverage WHERE policy_id = ? AND cov_code = 'DWELLING'", Long.valueOf(Long.parseLong(x[7])));
        in.priorClaims12m = (int) Jdbc.num(c, "SELECT COUNT(*) FROM claim c2 JOIN policy p2 ON p2.policy_id = c2.policy_id "
            + "WHERE p2.property_id = ? AND c2.claim_id <> ? AND c2.loss_date >= ? AND c2.loss_date <= ?", Long.valueOf(Long.parseLong(x[5])),
            Long.valueOf(claimId), Dates.addMonths(loss, -12), loss);
        return ClaimRules.fraudScore(in);
    }

    /** Recomputes and stores the fraud score; sets REVIEW when it reaches the threshold. Returns the new score. */
    public static int score(Connection c, String user, long claimId) throws SQLException, ServiceException {
        String[] cl = load(c, claimId);
        int score = fraudScoreFor(c, claimId);
        long threshold = ServiceBase.setting(c, "fraud.review.score", DEFAULT_FRAUD_REVIEW);
        String fs = cl[3];
        if ("NONE".equals(fs) && score >= threshold) {
            fs = "REVIEW";
            activity(c, claimId, user, "FRAUD", "Flagged for fraud review, score " + score);
        }
        Jdbc.update(c, "UPDATE claim SET fraud_score = ?, fraud_status = ? WHERE claim_id = ?", Integer.valueOf(score), fs, Long.valueOf(claimId));
        return score;
    }

    public static long fnol(Connection c, String user, long policyId, Date loss, String type, String description, long estimate)
        throws SQLException, ServiceException {
        List<String[]> p = Jdbc.rows(c, "SELECT status, effective_date, expiry_date, cancel_date FROM policy WHERE policy_id = ?", Long.valueOf(policyId));
        if (p.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Policy was not found");
        }
        String st = p.get(0)[0];
        Date from = Dates.parse("eff", p.get(0)[1]);
        Date to = Dates.parse("exp", p.get(0)[2]);
        if (p.get(0)[3] != null && "CANCELLED".equals(st)) {
            to = Dates.parse("cancel", p.get(0)[3]);
        } else if (!"ACTIVE".equals(st) && !"EXPIRED".equals(st)) {
            throw new ServiceException("NOT_COVERED", "Claims can only be filed against active, expired or cancelled policies");
        }
        Date today = Clock.today();
        if (Dates.daysBetween(today, loss) > 0) {
            throw new ServiceException("BAD_LOSS_DATE", "Loss date cannot be in the future");
        }
        if (Dates.daysBetween(from, loss) < 0 || Dates.daysBetween(loss, to) < 0) {
            throw new ServiceException("NOT_COVERED", "The loss date is outside the policy period");
        }
        if (Jdbc.exists(c, "SELECT 1 FROM claim WHERE policy_id = ? AND loss_date = ? AND loss_type = ? AND status <> 'DENIED'",
            Long.valueOf(policyId), loss, type)) {
            throw new ServiceException("DUPLICATE_CLAIM", "A claim of that type already exists for this policy and loss date");
        }
        String no = Jdbc.nextNumber(c, "CLAIM", "CL", 8);
        long id = Jdbc.insert(c, "INSERT INTO claim(claim_no, policy_id, loss_date, reported_date, loss_type, description, status, estimate, "
            + "last_activity, created_by) VALUES (?,?,?,?,?,?,'OPEN',?,?,?)", no, Long.valueOf(policyId), loss, today, type, description,
            Long.valueOf(estimate), Clock.now(), user);
        activity(c, id, user, "FNOL", "First notice of loss: " + type);
        Faults.hit("fnol.afterInsert");
        score(c, user, id);
        return id;
    }

    private static long catReserve(Connection c, long claimId, String cat) throws SQLException {
        return Jdbc.num(c, "SELECT COALESCE(SUM(change_amount),0) FROM claim_reserve WHERE claim_id = ? AND category = ?", Long.valueOf(claimId), cat);
    }

    private static long catPaid(Connection c, long claimId, String cat) throws SQLException {
        return Jdbc.num(c, "SELECT COALESCE(SUM(amount),0) FROM claim_payment WHERE claim_id = ? AND category = ? AND status = 'PAID'",
            Long.valueOf(claimId), cat);
    }

    private static void refreshReserveTotal(Connection c, long claimId) throws SQLException {
        Jdbc.update(c, "UPDATE claim SET reserve_total = ? WHERE claim_id = ?",
            Long.valueOf(catReserve(c, claimId, "INDEMNITY") + catReserve(c, claimId, "EXPENSE")), Long.valueOf(claimId));
    }

    /** Applies a signed reserve change to one category. Returns the new category balance. */
    public static long reserve(Connection c, String user, long claimId, String cat, long change, String reason)
        throws SQLException, ServiceException {
        String[] cl = load(c, claimId);
        if ("CLOSED".equals(cl[1]) || "DENIED".equals(cl[1])) {
            throw new ServiceException("BAD_STATE", "Reserves cannot be changed on a " + cl[1] + " claim");
        }
        if (change == 0) {
            throw new ServiceException("INVALID", "Reserve change cannot be zero");
        }
        long after = catReserve(c, claimId, cat) + change;
        if (after < catPaid(c, claimId, cat)) {
            throw new ServiceException("RESERVE_BELOW_PAID", "The reserve cannot be lower than the amount already paid");
        }
        if ("INDEMNITY".equals(cat)) {
            long cap = Jdbc.num(c, "SELECT COALESCE(SUM(cov_limit),0) FROM coverage WHERE policy_id = ?", Long.valueOf(Long.parseLong(cl[2])));
            if (after > cap) {
                throw new ServiceException("OVER_LIMIT", "The indemnity reserve cannot exceed the total policy limits");
            }
        }
        Jdbc.update(c, "INSERT INTO claim_reserve(claim_id, ts, username, category, change_amount, balance_after, reason) VALUES (?,?,?,?,?,?,?)",
            Long.valueOf(claimId), Clock.now(), user, cat, Long.valueOf(change), Long.valueOf(after), PolicyOps.clip(reason, 120));
        Faults.hit("reserve.afterRow");
        refreshReserveTotal(c, claimId);
        activity(c, claimId, user, "RESERVE", cat + " reserve " + (change > 0 ? "+" : "") + change + " -> " + after + ": " + reason);
        return after;
    }

    /**
     * Requests a payment. At or below the approval threshold it is paid at once, otherwise it waits as PENDING for a second person.
     * Returns the payment id; the status can be read back from the table.
     */
    public static long pay(Connection c, String user, long claimId, String payee, String cat, long amount, String memo)
        throws SQLException, ServiceException {
        String[] cl = load(c, claimId);
        if (!ClaimRules.isPayable(cl[1])) {
            throw new ServiceException("NOT_PAYABLE", "Payments are not allowed while the claim is " + cl[1]);
        }
        if (onHold(cl[3])) {
            throw new ServiceException("FRAUD_HOLD", "Payments are held while the fraud status is " + cl[3]);
        }
        long pending = Jdbc.num(c, "SELECT COALESCE(SUM(amount),0) FROM claim_payment WHERE claim_id = ? AND category = ? AND status = 'PENDING'",
            Long.valueOf(claimId), cat);
        long available = catReserve(c, claimId, cat) - catPaid(c, claimId, cat) - pending;
        if (amount > available) {
            throw new ServiceException("EXCEEDS_RESERVE", "The payment exceeds the unpaid " + cat.toLowerCase() + " reserve (" + available + " cents)");
        }
        long threshold = ServiceBase.setting(c, "claim.approval.cents", DEFAULT_APPROVAL_CENTS);
        boolean needsApproval = amount > threshold;
        long id = Jdbc.insert(c, "INSERT INTO claim_payment(claim_id, ts, payee, category, amount, status, memo, requested_by, approved_by) "
            + "VALUES (?,?,?,?,?,?,?,?,?)", Long.valueOf(claimId), Clock.now(), payee, cat, Long.valueOf(amount), needsApproval ? "PENDING" : "PAID",
            PolicyOps.clip(memo, 120), user, needsApproval ? null : (Object) "AUTO");
        Faults.hit("pay.afterInsert");
        if (!needsApproval) {
            Jdbc.update(c, "UPDATE claim SET paid_total = paid_total + ? WHERE claim_id = ?", Long.valueOf(amount), Long.valueOf(claimId));
        }
        activity(c, claimId, user, "PAYMENT", (needsApproval ? "Payment awaiting approval " : "Payment issued ") + amount + " to " + payee);
        return id;
    }

    /** Approves or rejects a pending payment. The approver must differ from the requester. */
    public static void decidePayment(Connection c, String user, long paymentId, boolean approve) throws SQLException, ServiceException {
        List<String[]> p = Jdbc.rows(c, "SELECT claim_id, status, amount, requested_by FROM claim_payment WHERE payment_id = ?", Long.valueOf(paymentId));
        if (p.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Payment was not found");
        }
        String[] x = p.get(0);
        long claimId = Long.parseLong(x[0]);
        if (!"PENDING".equals(x[1])) {
            throw new ServiceException("ALREADY_DECIDED", "The payment has already been decided");
        }
        if (x[3].equals(user)) {
            throw new ServiceException("SELF_APPROVAL", "A payment cannot be approved by the person who requested it");
        }
        long amount = Long.parseLong(x[2]);
        if (approve) {
            String[] cl = load(c, claimId);
            if (!ClaimRules.isPayable(cl[1])) {
                throw new ServiceException("NOT_PAYABLE", "Payments are not allowed while the claim is " + cl[1]);
            }
            if (onHold(cl[3])) {
                throw new ServiceException("FRAUD_HOLD", "Payments are held while the fraud status is " + cl[3]);
            }
            Jdbc.update(c, "UPDATE claim_payment SET status = 'PAID', approved_by = ?, ts = ? WHERE payment_id = ?", user, Clock.now(), Long.valueOf(paymentId));
            Faults.hit("approve.afterPayment");
            Jdbc.update(c, "UPDATE claim SET paid_total = paid_total + ? WHERE claim_id = ?", Long.valueOf(amount), Long.valueOf(claimId));
        } else {
            Jdbc.update(c, "UPDATE claim_payment SET status = 'REJECTED', approved_by = ? WHERE payment_id = ?", user, Long.valueOf(paymentId));
        }
        activity(c, claimId, user, "PAYMENT", (approve ? "Approved " : "Rejected ") + "payment " + paymentId + " of " + amount);
    }

    /** Moves a claim to a new status, enforcing transitions and the closing rules. */
    public static void move(Connection c, String user, long claimId, String to, String note) throws SQLException, ServiceException {
        String[] cl = load(c, claimId);
        if (!ClaimRules.canMove(cl[1], to)) {
            throw new ServiceException("BAD_TRANSITION", "A claim cannot move from " + cl[1] + " to " + to);
        }
        boolean pending = Jdbc.exists(c, "SELECT 1 FROM claim_payment WHERE claim_id = ? AND status = 'PENDING'", Long.valueOf(claimId));
        if ("APPROVED".equals(to) && onHold(cl[3])) {
            throw new ServiceException("FRAUD_HOLD", "The claim cannot be approved while the fraud status is " + cl[3]);
        }
        if (("SETTLED".equals(to) || "CLOSED".equals(to)) && pending) {
            throw new ServiceException("PENDING_PAYMENT", "Resolve pending payments first");
        }
        if ("DENIED".equals(to)) {
            if (Long.parseLong(cl[5]) > 0) {
                throw new ServiceException("HAS_PAYMENTS", "A claim with payments cannot be denied");
            }
            Jdbc.update(c, "UPDATE claim_payment SET status = 'REJECTED', approved_by = ? WHERE claim_id = ? AND status = 'PENDING'", user, Long.valueOf(claimId));
        }
        Jdbc.update(c, "UPDATE claim SET status = ? WHERE claim_id = ?", to, Long.valueOf(claimId));
        if ("CLOSED".equals(to) || "DENIED".equals(to)) {
            releaseReserves(c, user, claimId);
            Jdbc.update(c, "UPDATE claim SET closed_date = ? WHERE claim_id = ?", Clock.today(), Long.valueOf(claimId));
        } else if ("REOPENED".equals(to)) {
            Jdbc.update(c, "UPDATE claim SET closed_date = NULL WHERE claim_id = ?", Long.valueOf(claimId));
        }
        activity(c, claimId, user, "STATUS", cl[1] + " -> " + to + ": " + note);
    }

    private static void releaseReserves(Connection c, String user, long claimId) throws SQLException {
        String[] cats = {"INDEMNITY", "EXPENSE"};
        for (int i = 0; i < cats.length; i++) {
            long outstanding = catReserve(c, claimId, cats[i]) - catPaid(c, claimId, cats[i]);
            if (outstanding > 0) {
                Jdbc.update(c, "INSERT INTO claim_reserve(claim_id, ts, username, category, change_amount, balance_after, reason) VALUES (?,?,?,?,?,?,?)",
                    Long.valueOf(claimId), Clock.now(), user, cats[i], Long.valueOf(-outstanding),
                    Long.valueOf(catReserve(c, claimId, cats[i]) - outstanding), "Released at closure");
            }
        }
        refreshReserveTotal(c, claimId);
    }

    public static void fraudDecision(Connection c, String user, long claimId, String decision, String note) throws SQLException, ServiceException {
        String[] cl = load(c, claimId);
        if ("NONE".equals(cl[3])) {
            throw new ServiceException("NOT_FLAGGED", "The claim has not been flagged for fraud review");
        }
        Jdbc.update(c, "UPDATE claim SET fraud_status = ? WHERE claim_id = ?", decision, Long.valueOf(claimId));
        activity(c, claimId, user, "FRAUD", "Fraud review " + decision + ": " + note);
    }

    public static long openSubrogation(Connection c, String user, long claimId, String party, long demand) throws SQLException, ServiceException {
        String[] cl = load(c, claimId);
        long paid = Long.parseLong(cl[5]);
        if (paid <= 0) {
            throw new ServiceException("NOTHING_PAID", "Subrogation requires a paid claim");
        }
        long already = Jdbc.num(c, "SELECT COALESCE(SUM(demand_amount),0) FROM subrogation WHERE claim_id = ?", Long.valueOf(claimId));
        if (already + demand > paid) {
            throw new ServiceException("OVER_DEMAND", "Total demands cannot exceed the amount paid (" + paid + " cents)");
        }
        long id = Jdbc.insert(c, "INSERT INTO subrogation(claim_id, target_party, demand_amount, status, opened_at) VALUES (?,?,?,'OPEN',?)",
            Long.valueOf(claimId), party, Long.valueOf(demand), Clock.now());
        activity(c, claimId, user, "SUBRO", "Subrogation opened against " + party + " for " + demand);
        return id;
    }

    public static void recover(Connection c, String user, long subroId, long amount) throws SQLException, ServiceException {
        List<String[]> s = Jdbc.rows(c, "SELECT claim_id, demand_amount, recovered_amount FROM subrogation WHERE subro_id = ?", Long.valueOf(subroId));
        if (s.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Subrogation file was not found");
        }
        long claimId = Long.parseLong(s.get(0)[0]);
        long demand = Long.parseLong(s.get(0)[1]);
        long got = Long.parseLong(s.get(0)[2]);
        if (got + amount > demand) {
            throw new ServiceException("OVER_RECOVERY", "Recoveries cannot exceed the demand (" + (demand - got) + " cents remaining)");
        }
        long now = got + amount;
        Jdbc.update(c, "UPDATE subrogation SET recovered_amount = ?, status = ? WHERE subro_id = ?", Long.valueOf(now),
            now == demand ? "RECOVERED" : "PARTIAL", Long.valueOf(subroId));
        Faults.hit("recover.afterSubro");
        Jdbc.update(c, "UPDATE claim SET recovered_total = recovered_total + ? WHERE claim_id = ?", Long.valueOf(amount), Long.valueOf(claimId));
        activity(c, claimId, user, "SUBRO", "Recovered " + amount + " on subrogation " + subroId);
    }
}
