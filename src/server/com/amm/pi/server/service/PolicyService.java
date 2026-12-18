package com.amm.pi.server.service;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.rules.Premium;
import com.amm.pi.server.security.Audit;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.server.util.Validation;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.sql.Connection;
import java.util.List;

/** Policy quoting, binding and lifecycle changes. The rules live in {@link PolicyOps}. */
public final class PolicyService extends ServiceBase {
    private static final String[] STATUSES = {"QUOTE", "REFERRED", "DECLINED", "ACTIVE", "CANCELLED", "EXPIRED"};

    public PolicyService(Database db) {
        super(db);
    }

    public String[] ops() {
        return new String[] {"policy.search", "policy.get", "policy.worksheet", "policy.quote", "policy.bind", "policy.endorse",
            "policy.cancel", "policy.reinstate", "policy.renew"};
    }

    public Response handle(Session s, Request r) throws ServiceException {
        if (is(r, "policy.search")) {
            need(s, "POLICY_VIEW");
            return search(r);
        } else if (is(r, "policy.get")) {
            need(s, "POLICY_VIEW");
            return getPolicy(r);
        } else if (is(r, "policy.worksheet")) {
            need(s, "POLICY_QUOTE");
            return worksheet(r);
        } else if (is(r, "policy.quote")) {
            need(s, "POLICY_QUOTE");
            return quote(s, r);
        } else if (is(r, "policy.bind")) {
            need(s, "POLICY_BIND");
            return bind(s, r);
        } else if (is(r, "policy.endorse")) {
            need(s, "POLICY_ENDORSE");
            return endorse(s, r);
        } else if (is(r, "policy.cancel")) {
            need(s, "POLICY_CANCEL");
            return cancel(s, r);
        } else if (is(r, "policy.reinstate")) {
            need(s, "POLICY_CANCEL");
            return reinstate(s, r);
        } else if (is(r, "policy.renew")) {
            need(s, "POLICY_BIND");
            return renew(s, r);
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    private Response search(final Request r) throws ServiceException {
        final String status = r.get("status") == null || r.get("status").length() == 0 ? "" : Validation.oneOf("Status", r.get("status"), STATUSES);
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                String q = get(r, "q").trim();
                int limit = searchLimit(c, r);
                String like = Validation.likeTerm(q);
                List<String[]> rows = Jdbc.rows(c, limit, "SELECT p.policy_id, p.policy_no, cu.last_name, cu.first_name, p.status, "
                    + "p.effective_date, p.expiry_date, p.total_premium FROM policy p JOIN customer cu ON cu.customer_id = p.customer_id "
                    + "WHERE (? = '' OR p.status = ?) AND (UPPER(p.policy_no) LIKE ? ESCAPE '!' OR UPPER(cu.last_name) LIKE ? ESCAPE '!' "
                    + "OR UPPER(cu.customer_no) LIKE ? ESCAPE '!') ORDER BY p.policy_id DESC", status, status, like, like, like);
                Response out = rowsResponse("policies", rows);
                out.put("limit", limit);
                out.put("truncated", rows.size() >= limit ? "Y" : "N");
                return out;
            }
        });
    }

    private Response getPolicy(final Request r) throws ServiceException {
        final long id = Validation.id("policy id", r.get("id"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> rows = Jdbc.rows(c, "SELECT p.policy_id, p.policy_no, p.status, p.effective_date, p.expiry_date, "
                    + "p.term_months, p.deductible, p.total_premium, p.earned_premium, p.installments, p.cancel_date, p.cancel_reason, "
                    + "p.customer_id, cu.first_name, cu.last_name, p.property_id, pr.address, pr.city, pr.state, pr.zip, p.prior_policy_id "
                    + "FROM policy p JOIN customer cu ON cu.customer_id = p.customer_id JOIN property pr ON pr.property_id = p.property_id "
                    + "WHERE p.policy_id = ?", Long.valueOf(id));
                if (rows.isEmpty()) {
                    throw notFound("Policy");
                }
                Response out = Response.ok();
                fields(out, new String[] {"id", "no", "status", "effective", "expiry", "termMonths", "deductible", "premium", "earned",
                    "installments", "cancelDate", "cancelReason", "customerId", "first", "last", "propertyId", "address", "city", "state",
                    "zip", "priorPolicyId"}, rows.get(0));
                addRows(out, "coverages", Jdbc.rows(c, "SELECT cov_code, cov_limit, premium FROM coverage WHERE policy_id = ? ORDER BY coverage_id",
                    Long.valueOf(id)));
                addRows(out, "endorsements", Jdbc.rows(c, "SELECT seq, effective_date, description, premium_change FROM endorsement "
                    + "WHERE policy_id = ? ORDER BY seq", Long.valueOf(id)));
                addRows(out, "invoices", Jdbc.rows(c, "SELECT invoice_id, invoice_no, due_date, amount, paid_amount, status FROM invoice "
                    + "WHERE policy_id = ? ORDER BY seq, invoice_id", Long.valueOf(id)));
                addRows(out, "history", Jdbc.rows(c, "SELECT ts, event, username, detail FROM policy_history WHERE policy_id = ? "
                    + "ORDER BY history_id DESC", Long.valueOf(id)));
                addRows(out, "claims", Jdbc.rows(c, "SELECT claim_id, claim_no, loss_date, status FROM claim WHERE policy_id = ? "
                    + "ORDER BY claim_id DESC", Long.valueOf(id)));
                return out;
            }
        });
    }

    private static PolicyOps.QuoteInput input(Request r) throws ServiceException {
        PolicyOps.QuoteInput in = new PolicyOps.QuoteInput();
        in.customerId = Validation.id("customer id", r.get("customerId"));
        in.propertyId = Validation.id("property id", r.get("propertyId"));
        in.effective = Dates.parse("Effective date", r.get("effective"));
        in.termMonths = Integer.parseInt(Validation.oneOf("Term", r.get("termMonths") == null ? "12" : r.get("termMonths"),
            new String[] {"6", "12"}));
        in.deductible = Validation.positiveCents("Deductible", r.get("deductible"), 1000000);
        boolean ok = false;
        for (int i = 0; i < com.amm.pi.server.rules.RatingEngine.DEDUCTIBLES.length; i++) {
            ok |= com.amm.pi.server.rules.RatingEngine.DEDUCTIBLES[i] == in.deductible;
        }
        if (!ok) {
            throw new ServiceException("BAD_DEDUCTIBLE", "Deductible must be 500.00, 1,000.00, 2,500.00 or 5,000.00");
        }
        in.dwellingLimit = Validation.positiveCents("Dwelling limit", r.get("dwellingLimit"), 5000000000L);
        in.installments = Validation.intRange("Installments", r.get("installments") == null ? "1" : r.get("installments"), 1, 12);
        return in;
    }

    private static void putSheet(Response out, PolicyOps.Worksheet w) {
        Premium p = w.premium;
        for (int i = 0; i < p.coverages.size(); i++) {
            out.addRow("coverages", new String[] {p.coverages.get(i), String.valueOf(p.limits.get(i)), String.valueOf(p.premiums.get(i))});
        }
        for (int i = 0; i < w.decision.reasons.size(); i++) {
            out.addRow("reasons", new String[] {w.decision.reasons.get(i)});
        }
        out.put("subtotal", p.subtotal).put("fee", p.fee).put("tax", p.tax).put("premium", p.total).put("decision", w.decision.outcome);
        out.put("factorBp", p.combinedFactorBp);
    }

    private Response worksheet(final Request r) throws ServiceException {
        final PolicyOps.QuoteInput in = input(r);
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = Response.ok();
                putSheet(out, PolicyOps.worksheet(c, in));
                return out;
            }
        });
    }

    private Response quote(final Session s, final Request r) throws ServiceException {
        final PolicyOps.QuoteInput in = input(r);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                PolicyOps.QuoteResult q = PolicyOps.quote(c, s.getUsername(), in);
                Audit.ok(c, s, "POLICY_QUOTE", "POLICY", Long.valueOf(q.policyId), q.policyNo + " " + q.status);
                Response out = Response.ok().put("id", q.policyId).put("no", q.policyNo).put("status", q.status);
                putSheet(out, q.sheet);
                return out;
            }
        });
    }

    private Response bind(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("policy id", r.get("id"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                PolicyOps.bind(c, s.getUsername(), id);
                Audit.ok(c, s, "POLICY_BIND", "POLICY", Long.valueOf(id), "bound");
                return Response.ok().put("id", id).put("status", "ACTIVE");
            }
        });
    }

    private Response endorse(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("policy id", r.get("id"));
        final java.sql.Date eff = Dates.parse("Effective date", r.get("effective"));
        final long dwelling = Validation.positiveCents("Dwelling limit", r.get("dwellingLimit"), 5000000000L);
        final String desc = Validation.required("Description", r.get("description"), 100);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long change = PolicyOps.endorse(c, s.getUsername(), id, eff, dwelling, desc);
                Audit.ok(c, s, "POLICY_ENDORSE", "POLICY", Long.valueOf(id), "premium change " + change);
                return Response.ok().put("id", id).put("premiumChange", change);
            }
        });
    }

    private Response cancel(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("policy id", r.get("id"));
        final java.sql.Date when = Dates.parse("Cancellation date", r.get("date"));
        final String reason = Validation.required("Reason", r.get("reason"), 100);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long earned = PolicyOps.cancel(c, s.getUsername(), id, when, reason);
                Audit.ok(c, s, "POLICY_CANCEL", "POLICY", Long.valueOf(id), reason);
                return Response.ok().put("id", id).put("status", "CANCELLED").put("earned", earned);
            }
        });
    }

    private Response reinstate(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("policy id", r.get("id"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                PolicyOps.reinstate(c, s.getUsername(), id);
                Audit.ok(c, s, "POLICY_REINSTATE", "POLICY", Long.valueOf(id), "reinstated");
                return Response.ok().put("id", id).put("status", "ACTIVE");
            }
        });
    }

    private Response renew(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("policy id", r.get("id"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                PolicyOps.QuoteResult q = PolicyOps.renewalQuote(c, s.getUsername(), id);
                Audit.ok(c, s, "POLICY_RENEW", "POLICY", Long.valueOf(id), "renewal " + q.policyNo);
                Response out = Response.ok().put("id", q.policyId).put("no", q.policyNo).put("status", q.status);
                putSheet(out, q.sheet);
                return out;
            }
        });
    }
}
