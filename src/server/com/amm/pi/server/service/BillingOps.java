package com.amm.pi.server.service;

import com.amm.pi.server.db.Faults;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.ServiceException;

import java.sql.Connection;
import java.sql.Date;
import java.sql.SQLException;
import java.util.List;

/** Billing operations that run inside a caller-supplied transaction (shared by the service and batch jobs). */
public final class BillingOps {
    public static final long DEFAULT_REFUND_APPROVAL_CENTS = 50000L;

    private BillingOps() {
    }

    /** Net money received for a policy: payments less refunds. */
    public static long netPaid(Connection c, long policyId) throws SQLException {
        return Jdbc.num(c, "SELECT COALESCE(SUM(amount),0) FROM payment WHERE policy_id = ? AND kind = 'PAYMENT'", Long.valueOf(policyId))
            - Jdbc.num(c, "SELECT COALESCE(SUM(amount),0) FROM payment WHERE policy_id = ? AND kind = 'REFUND'", Long.valueOf(policyId));
    }

    /** What may be refunded now: net paid less what the policy is entitled to keep (earned premium once cancelled, else the total). */
    public static long refundable(Connection c, long policyId) throws SQLException, ServiceException {
        List<String[]> p = Jdbc.rows(c, "SELECT status, total_premium, earned_premium FROM policy WHERE policy_id = ?", Long.valueOf(policyId));
        if (p.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Policy was not found");
        }
        long keep = "CANCELLED".equals(p.get(0)[0]) ? Long.parseLong(p.get(0)[2]) : Long.parseLong(p.get(0)[1]);
        long r = netPaid(c, policyId) - keep;
        return r < 0 ? 0 : r;
    }

    /** Records a payment against an invoice. Returns the payment id. */
    public static long pay(Connection c, String user, long invoiceId, long amount, String method, String reference, String note)
        throws SQLException, ServiceException {
        List<String[]> inv = Jdbc.rows(c, "SELECT i.policy_id, i.amount, i.paid_amount, i.status, p.status FROM invoice i "
            + "JOIN policy p ON p.policy_id = i.policy_id WHERE i.invoice_id = ?", Long.valueOf(invoiceId));
        if (inv.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Invoice was not found");
        }
        String[] x = inv.get(0);
        if (!"OPEN".equals(x[3]) && !"OVERDUE".equals(x[3])) {
            throw new ServiceException("NOT_PAYABLE", "The invoice is " + x[3] + " and cannot take a payment");
        }
        if (!"ACTIVE".equals(x[4])) {
            throw new ServiceException("NOT_PAYABLE", "Payments can only be taken on active policies");
        }
        long balance = Long.parseLong(x[1]) - Long.parseLong(x[2]);
        if (amount > balance) {
            throw new ServiceException("OVERPAYMENT", "The payment exceeds the invoice balance (" + balance + " cents)");
        }
        long policyId = Long.parseLong(x[0]);
        long id = Jdbc.insert(c, "INSERT INTO payment(invoice_id, policy_id, kind, amount, method, reference, paid_at, username, note) "
            + "VALUES (?,?,'PAYMENT',?,?,?,?,?,?)", Long.valueOf(invoiceId), Long.valueOf(policyId), Long.valueOf(amount), method,
            PolicyOps.clip(reference, 40), Clock.now(), user, PolicyOps.clip(note, 120));
        Faults.hit("payment.afterInsert");
        long paid = Long.parseLong(x[2]) + amount;
        Jdbc.update(c, "UPDATE invoice SET paid_amount = ?, status = ? WHERE invoice_id = ?", Long.valueOf(paid),
            paid == Long.parseLong(x[1]) ? "PAID" : x[3], Long.valueOf(invoiceId));
        return id;
    }

    /** Refunds money previously paid on an invoice, bounded by what the policy no longer owes. */
    public static long refund(Connection c, String user, long invoiceId, long amount, String method, String reason)
        throws SQLException, ServiceException {
        List<String[]> inv = Jdbc.rows(c, "SELECT policy_id, amount, paid_amount, status FROM invoice WHERE invoice_id = ?", Long.valueOf(invoiceId));
        if (inv.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Invoice was not found");
        }
        String[] x = inv.get(0);
        long policyId = Long.parseLong(x[0]);
        long paid = Long.parseLong(x[2]);
        if (amount > paid) {
            throw new ServiceException("EXCEEDS_PAID", "The refund exceeds the amount paid on this invoice (" + paid + " cents)");
        }
        long allowed = refundable(c, policyId);
        if (amount > allowed) {
            throw new ServiceException("NOT_REFUNDABLE", "Only " + allowed + " cents of this policy is refundable");
        }
        long id = Jdbc.insert(c, "INSERT INTO payment(invoice_id, policy_id, kind, amount, method, reference, paid_at, username, note) "
            + "VALUES (?,?,'REFUND',?,?,?,?,?,?)", Long.valueOf(invoiceId), Long.valueOf(policyId), Long.valueOf(amount), method, "REFUND",
            Clock.now(), user, PolicyOps.clip(reason, 120));
        Faults.hit("refund.afterInsert");
        long invAmount = Long.parseLong(x[1]);
        long newPaid = paid - amount;
        String status = x[3];
        if ("PAID".equals(x[3]) && newPaid < invAmount) {
            String policyStatus = Jdbc.one(c, "SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(policyId));
            status = "ACTIVE".equals(policyStatus) ? "OPEN" : "PAID";
        }
        if ("PAID".equals(status) && newPaid < invAmount) {
            // A cancelled policy closes the invoice at what is still held.
            Jdbc.update(c, "UPDATE invoice SET amount = ?, paid_amount = ? WHERE invoice_id = ?", Long.valueOf(newPaid), Long.valueOf(newPaid),
                Long.valueOf(invoiceId));
        } else {
            Jdbc.update(c, "UPDATE invoice SET paid_amount = ?, status = ? WHERE invoice_id = ?", Long.valueOf(newPaid), status, Long.valueOf(invoiceId));
        }
        return id;
    }

    /** Re-splits the unpaid billing of an active policy into a new number of instalments. */
    public static int changePlan(Connection c, String user, long policyId, int installments) throws SQLException, ServiceException {
        if (installments != 1 && installments != 2 && installments != 4 && installments != 12) {
            throw new ServiceException("BAD_PLAN", "Installments must be 1, 2, 4 or 12");
        }
        List<String[]> p = Jdbc.rows(c, "SELECT status, policy_no FROM policy WHERE policy_id = ?", Long.valueOf(policyId));
        if (p.isEmpty()) {
            throw new ServiceException("NOT_FOUND", "Policy was not found");
        }
        if (!"ACTIVE".equals(p.get(0)[0])) {
            throw new ServiceException("BAD_STATE", "Only active policies can change their payment plan");
        }
        if (Jdbc.exists(c, "SELECT 1 FROM invoice WHERE policy_id = ? AND status IN ('OPEN','OVERDUE') AND paid_amount > 0", Long.valueOf(policyId))) {
            throw new ServiceException("PARTIAL_PAYMENT", "An invoice has a partial payment; settle it before changing the plan");
        }
        long remaining = Jdbc.num(c, "SELECT COALESCE(SUM(amount),0) FROM invoice WHERE policy_id = ? AND status IN ('OPEN','OVERDUE')", Long.valueOf(policyId));
        if (remaining <= 0) {
            throw new ServiceException("NOTHING_DUE", "There is no unpaid balance to re-plan");
        }
        Date first = Dates.parse("due", Jdbc.one(c, "SELECT MIN(due_date) FROM invoice WHERE policy_id = ? AND status IN ('OPEN','OVERDUE')", Long.valueOf(policyId)));
        if (Dates.daysBetween(Clock.today(), first) < 0) {
            first = Clock.today();
        }
        Jdbc.update(c, "UPDATE invoice SET status = 'VOID' WHERE policy_id = ? AND status IN ('OPEN','OVERDUE')", Long.valueOf(policyId));
        Faults.hit("plan.afterVoid");
        int seq = (int) Jdbc.num(c, "SELECT COALESCE(MAX(seq),0) FROM invoice WHERE policy_id = ?", Long.valueOf(policyId));
        long each = remaining / installments;
        long rem = remaining - each * installments;
        for (int i = 0; i < installments; i++) {
            long amt = each + (i == 0 ? rem : 0);
            Jdbc.insert(c, "INSERT INTO invoice(invoice_no, policy_id, seq, due_date, amount, paid_amount, status, description, created_at) "
                + "VALUES (?,?,?,?,?,0,'OPEN',?,?)", Jdbc.nextNumber(c, "INVOICE", "INV", 8), Long.valueOf(policyId), Integer.valueOf(seq + i + 1),
                Dates.addMonths(first, i), Long.valueOf(amt), "Plan " + (i + 1) + "/" + installments, Clock.now());
        }
        Jdbc.update(c, "UPDATE policy SET installments = ? WHERE policy_id = ?", Integer.valueOf(installments), Long.valueOf(policyId));
        PolicyOps.history(c, policyId, "PLAN", user, "Payment plan changed to " + installments + " installment(s)");
        return installments;
    }

    /** Marks open invoices past their due date plus grace as OVERDUE. Returns the number changed. */
    public static int markOverdue(Connection c, Date today, int graceDays) throws SQLException {
        return Jdbc.update(c, "UPDATE invoice SET status = 'OVERDUE' WHERE status = 'OPEN' AND due_date < ? AND paid_amount < amount",
            Dates.addDays(today, -graceDays));
    }
}
