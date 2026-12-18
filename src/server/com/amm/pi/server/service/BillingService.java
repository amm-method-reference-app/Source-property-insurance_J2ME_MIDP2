package com.amm.pi.server.service;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.security.Audit;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.server.util.Validation;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.sql.Connection;
import java.util.List;

/** Invoices, payments, refunds, payment plans, commissions and reinsurance maintenance. */
public final class BillingService extends ServiceBase {
    public BillingService(Database db) {
        super(db);
    }

    public String[] ops() {
        return new String[] {"billing.account", "billing.invoices", "billing.pay", "billing.refund", "billing.plan", "billing.commissions",
            "billing.commission.pay", "reins.treaties", "reins.treaty.save", "reins.summary"};
    }

    public Response handle(Session s, Request r) throws ServiceException {
        String op = r.getOp();
        if (op.equals("billing.account")) {
            need(s, "BILLING_VIEW");
            return account(r);
        } else if (op.equals("billing.invoices")) {
            need(s, "BILLING_VIEW");
            return invoices(r);
        } else if (op.equals("billing.pay")) {
            need(s, "BILLING_PAY");
            return pay(s, r);
        } else if (op.equals("billing.refund")) {
            need(s, "BILLING_REFUND");
            return refund(s, r);
        } else if (op.equals("billing.plan")) {
            need(s, "BILLING_PAY");
            return plan(s, r);
        } else if (op.equals("billing.commissions")) {
            need(s, "BILLING_VIEW");
            return commissions(r);
        } else if (op.equals("billing.commission.pay")) {
            need(s, "BILLING_APPROVE");
            return payCommission(s, r);
        } else if (op.equals("reins.treaties")) {
            need(s, "REINS_VIEW");
            return treaties();
        } else if (op.equals("reins.treaty.save")) {
            need(s, "REINS_ADMIN");
            return saveTreaty(s, r);
        } else if (op.equals("reins.summary")) {
            need(s, "REINS_VIEW");
            return reinsSummary();
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    private Response account(final Request r) throws ServiceException {
        final long policy = Validation.id("policy id", r.get("policyId"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> p = Jdbc.rows(c, "SELECT policy_no, status, total_premium, earned_premium, installments FROM policy WHERE policy_id = ?",
                    Long.valueOf(policy));
                if (p.isEmpty()) {
                    throw notFound("Policy");
                }
                Response out = Response.ok();
                fields(out, new String[] {"policyNo", "status", "premium", "earned", "installments"}, p.get(0));
                out.put("netPaid", BillingOps.netPaid(c, policy));
                out.put("refundable", BillingOps.refundable(c, policy));
                out.put("balanceDue", Jdbc.num(c, "SELECT COALESCE(SUM(amount - paid_amount),0) FROM invoice WHERE policy_id = ? "
                    + "AND status IN ('OPEN','OVERDUE')", Long.valueOf(policy)));
                addRows(out, "invoices", Jdbc.rows(c, "SELECT invoice_id, invoice_no, due_date, amount, paid_amount, status, description FROM invoice "
                    + "WHERE policy_id = ? ORDER BY seq, invoice_id", Long.valueOf(policy)));
                addRows(out, "payments", Jdbc.rows(c, "SELECT payment_id, paid_at, kind, amount, method, reference, username FROM payment "
                    + "WHERE policy_id = ? ORDER BY payment_id DESC", Long.valueOf(policy)));
                return out;
            }
        });
    }

    private Response invoices(final Request r) throws ServiceException {
        final String status = get(r, "status").length() == 0 ? "OVERDUE"
            : Validation.oneOf("Status", r.get("status"), new String[] {"OPEN", "PAID", "OVERDUE", "VOID"});
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                int limit = searchLimit(c, r);
                List<String[]> rows = Jdbc.rows(c, limit, "SELECT i.invoice_id, i.invoice_no, p.policy_no, cu.last_name, i.due_date, i.amount, "
                    + "i.paid_amount, i.status FROM invoice i JOIN policy p ON p.policy_id = i.policy_id "
                    + "JOIN customer cu ON cu.customer_id = p.customer_id WHERE i.status = ? ORDER BY i.due_date, i.invoice_id", status);
                Response out = rowsResponse("invoices", rows);
                out.put("truncated", rows.size() >= limit ? "Y" : "N");
                return out;
            }
        });
    }

    private Response pay(final Session s, final Request r) throws ServiceException {
        final long invoice = Validation.id("invoice id", r.get("invoiceId"));
        final long amount = Validation.positiveCents("Amount", r.get("amount"), 5000000000L);
        final String method = Validation.oneOf("Method", r.get("method"), Names.PAY_METHOD);
        final String ref = Validation.required("Reference", r.get("reference"), 40);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long id = BillingOps.pay(c, s.getUsername(), invoice, amount, method, ref, "");
                Audit.ok(c, s, "BILLING_PAY", "INVOICE", Long.valueOf(invoice), String.valueOf(amount));
                return Response.ok().put("paymentId", id).put("invoiceStatus", Jdbc.one(c, "SELECT status FROM invoice WHERE invoice_id = ?",
                    Long.valueOf(invoice)));
            }
        });
    }

    private Response refund(final Session s, final Request r) throws ServiceException {
        final long invoice = Validation.id("invoice id", r.get("invoiceId"));
        final long amount = Validation.positiveCents("Amount", r.get("amount"), 5000000000L);
        final String method = Validation.oneOf("Method", r.get("method"), Names.PAY_METHOD);
        final String reason = Validation.required("Reason", r.get("reason"), 100);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long threshold = setting(c, "billing.refund.approval.cents", BillingOps.DEFAULT_REFUND_APPROVAL_CENTS);
                if (amount > threshold && !s.has("BILLING_APPROVE")) {
                    Audit.log(c, s.getUsername(), "BILLING_REFUND", "INVOICE", String.valueOf(invoice), "DENIED", "needs approval " + amount);
                    c.commit();
                    throw new ServiceException("APPROVAL_REQUIRED", "Refunds above " + threshold + " cents need a billing manager");
                }
                long id = BillingOps.refund(c, s.getUsername(), invoice, amount, method, reason);
                Audit.ok(c, s, "BILLING_REFUND", "INVOICE", Long.valueOf(invoice), String.valueOf(amount));
                return Response.ok().put("paymentId", id);
            }
        });
    }

    private Response plan(final Session s, final Request r) throws ServiceException {
        final long policy = Validation.id("policy id", r.get("policyId"));
        final int n = Validation.intRange("Installments", r.get("installments"), 1, 12);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                BillingOps.changePlan(c, s.getUsername(), policy, n);
                Audit.ok(c, s, "BILLING_PLAN", "POLICY", Long.valueOf(policy), n + " installments");
                return Response.ok().put("installments", n);
            }
        });
    }

    private Response commissions(final Request r) throws ServiceException {
        final String status = get(r, "status").length() == 0 ? "ACCRUED"
            : Validation.oneOf("Status", r.get("status"), new String[] {"ACCRUED", "PAID", "REVERSED"});
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = rowsResponse("commissions", Jdbc.rows(c, searchLimit(c, r), "SELECT m.commission_id, p.policy_no, m.agent, m.rate_bp, "
                    + "m.basis_amount, m.amount, m.status FROM commission m JOIN policy p ON p.policy_id = m.policy_id WHERE m.status = ? "
                    + "ORDER BY m.commission_id", status));
                out.put("total", Jdbc.num(c, "SELECT COALESCE(SUM(amount),0) FROM commission WHERE status = ?", status));
                return out;
            }
        });
    }

    private Response payCommission(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("commission id", r.get("id"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> m = Jdbc.rows(c, "SELECT policy_id, status FROM commission WHERE commission_id = ?", Long.valueOf(id));
                if (m.isEmpty()) {
                    throw notFound("Commission");
                }
                if (!"ACCRUED".equals(m.get(0)[1])) {
                    throw new ServiceException("BAD_STATE", "Only an accrued commission can be paid");
                }
                if (!Jdbc.exists(c, "SELECT 1 FROM payment WHERE policy_id = ? AND kind = 'PAYMENT'", Long.valueOf(Long.parseLong(m.get(0)[0])))) {
                    throw new ServiceException("NOT_EARNED", "Commission is payable once the policy has received a payment");
                }
                Jdbc.update(c, "UPDATE commission SET status = 'PAID' WHERE commission_id = ?", Long.valueOf(id));
                Audit.ok(c, s, "COMMISSION_PAY", "COMMISSION", Long.valueOf(id), "paid");
                return Response.ok().put("id", id);
            }
        });
    }

    private Response treaties() throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                return rowsResponse("treaties", Jdbc.rows(c, "SELECT treaty_id, code, name, treaty_type, cession_bp, retention, treaty_limit, "
                    + "from_date, to_date, status FROM treaty ORDER BY code"));
            }
        });
    }

    private Response saveTreaty(final Session s, final Request r) throws ServiceException {
        final String code = Validation.required("Code", r.get("code"), 12).toUpperCase();
        final String name = Validation.required("Name", r.get("name"), 60);
        final String type = Validation.oneOf("Type", r.get("type"), new String[] {"QUOTA_SHARE", "SURPLUS"});
        final int bp = Validation.intRange("Cession (basis points)", r.get("cessionBp"), 0, 10000);
        final long retention = Validation.positiveCents("Retention", r.get("retention"), 50000000000L);
        final long limit = Validation.positiveCents("Limit", r.get("limit"), 500000000000L);
        final java.sql.Date from = com.amm.pi.server.util.Dates.parse("From date", r.get("from"));
        final java.sql.Date to = com.amm.pi.server.util.Dates.parse("To date", r.get("to"));
        if (com.amm.pi.server.util.Dates.daysBetween(from, to) <= 0) {
            throw new ServiceException("INVALID", "To date must be after From date");
        }
        final String status = Validation.oneOf("Status", r.get("status") == null ? "ACTIVE" : r.get("status"), new String[] {"ACTIVE", "INACTIVE"});
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long id;
                if (Jdbc.exists(c, "SELECT 1 FROM treaty WHERE code = ?", code)) {
                    Jdbc.update(c, "UPDATE treaty SET name=?, treaty_type=?, cession_bp=?, retention=?, treaty_limit=?, from_date=?, to_date=?, "
                        + "status=? WHERE code=?", name, type, Integer.valueOf(bp), Long.valueOf(retention), Long.valueOf(limit), from, to, status, code);
                    id = Jdbc.num(c, "SELECT treaty_id FROM treaty WHERE code = ?", code);
                } else {
                    id = Jdbc.insert(c, "INSERT INTO treaty(code, name, treaty_type, cession_bp, retention, treaty_limit, from_date, to_date, status) "
                        + "VALUES (?,?,?,?,?,?,?,?,?)", code, name, type, Integer.valueOf(bp), Long.valueOf(retention), Long.valueOf(limit), from, to, status);
                }
                Audit.ok(c, s, "TREATY_SAVE", "TREATY", code, type + " " + bp + "bp " + status);
                return Response.ok().put("id", id);
            }
        });
    }

    private Response reinsSummary() throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = rowsResponse("summary", Jdbc.rows(c, "SELECT t.code, t.name, COUNT(e.cession_id), COALESCE(SUM(e.ceded_premium),0), "
                    + "COALESCE(SUM(e.ceded_limit),0) FROM treaty t LEFT JOIN cession e ON e.treaty_id = t.treaty_id AND e.status = 'ACTIVE' "
                    + "GROUP BY t.code, t.name ORDER BY t.code"));
                out.put("generated", Clock.now().toString());
                return out;
            }
        });
    }
}
