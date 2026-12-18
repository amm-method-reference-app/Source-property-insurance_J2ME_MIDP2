package com.amm.pi.server.service;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.rules.ClaimRules;
import com.amm.pi.server.security.Audit;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.server.util.Validation;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.sql.Connection;
import java.util.List;

/** Claims: first notice of loss through settlement, fraud review and subrogation. */
public final class ClaimService extends ServiceBase {
    private static final String[] STATUSES = {"OPEN", "INVESTIGATING", "APPROVED", "DENIED", "SETTLED", "CLOSED", "REOPENED"};
    private static final String[] CATS = {"INDEMNITY", "EXPENSE"};

    public ClaimService(Database db) {
        super(db);
    }

    public String[] ops() {
        return new String[] {"claim.search", "claim.get", "claim.fnol", "claim.assign", "claim.note", "claim.reserve", "claim.pay",
            "claim.payments", "claim.payment.decide", "claim.status", "claim.fraud.score", "claim.fraud.decide", "claim.subro.open",
            "claim.subro.recover"};
    }

    public Response handle(Session s, Request r) throws ServiceException {
        String op = r.getOp();
        if (op.equals("claim.search")) {
            need(s, "CLAIM_VIEW");
            return search(s, r);
        } else if (op.equals("claim.get")) {
            need(s, "CLAIM_VIEW");
            return getClaim(r);
        } else if (op.equals("claim.fnol")) {
            need(s, "CLAIM_EDIT");
            return fnol(s, r);
        } else if (op.equals("claim.assign")) {
            need(s, "CLAIM_EDIT");
            return assign(s, r);
        } else if (op.equals("claim.note")) {
            need(s, "CLAIM_EDIT");
            return note(s, r);
        } else if (op.equals("claim.reserve")) {
            need(s, "CLAIM_RESERVE");
            return reserve(s, r);
        } else if (op.equals("claim.pay")) {
            need(s, "CLAIM_PAY");
            return pay(s, r);
        } else if (op.equals("claim.payments")) {
            need(s, "CLAIM_APPROVE");
            return pendingPayments();
        } else if (op.equals("claim.payment.decide")) {
            need(s, "CLAIM_APPROVE");
            return decidePayment(s, r);
        } else if (op.equals("claim.status")) {
            return status(s, r);
        } else if (op.equals("claim.fraud.score")) {
            need(s, "FRAUD_REVIEW");
            return score(s, r);
        } else if (op.equals("claim.fraud.decide")) {
            need(s, "FRAUD_REVIEW");
            return fraudDecide(s, r);
        } else if (op.equals("claim.subro.open")) {
            need(s, "SUBRO_MANAGE");
            return openSubro(s, r);
        } else if (op.equals("claim.subro.recover")) {
            need(s, "SUBRO_MANAGE");
            return recover(s, r);
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    private Response search(final Session s, final Request r) throws ServiceException {
        final String status = get(r, "status").length() == 0 ? "" : Validation.oneOf("Status", r.get("status"), STATUSES);
        final String mine = "Y".equals(r.get("mine")) ? "Y" : "N";
        final String flagged = "Y".equals(r.get("flagged")) ? "Y" : "N";
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                String like = Validation.likeTerm(get(r, "q").trim());
                int limit = searchLimit(c, r);
                List<String[]> rows = Jdbc.rows(c, limit, "SELECT cl.claim_id, cl.claim_no, p.policy_no, cu.last_name, cl.loss_type, cl.status, "
                    + "cl.estimate, cl.paid_total, cl.fraud_status, cl.adjuster FROM claim cl JOIN policy p ON p.policy_id = cl.policy_id "
                    + "JOIN customer cu ON cu.customer_id = p.customer_id WHERE (? = '' OR cl.status = ?) "
                    + "AND (UPPER(cl.claim_no) LIKE ? ESCAPE '!' OR UPPER(p.policy_no) LIKE ? ESCAPE '!' OR UPPER(cu.last_name) LIKE ? ESCAPE '!') "
                    + "AND (? = 'N' OR cl.adjuster = ?) AND (? = 'N' OR cl.fraud_status IN ('REVIEW','SIU')) ORDER BY cl.claim_id DESC",
                    status, status, like, like, like, mine, s.getUsername(), flagged);
                Response out = rowsResponse("claims", rows);
                out.put("truncated", rows.size() >= limit ? "Y" : "N");
                return out;
            }
        });
    }

    private Response getClaim(final Request r) throws ServiceException {
        final long id = Validation.id("claim id", r.get("id"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> rows = Jdbc.rows(c, "SELECT cl.claim_id, cl.claim_no, cl.policy_id, p.policy_no, cl.loss_date, cl.reported_date, "
                    + "cl.loss_type, cl.description, cl.status, cl.adjuster, cl.estimate, cl.reserve_total, cl.paid_total, cl.recovered_total, "
                    + "cl.fraud_score, cl.fraud_status, cl.closed_date, cu.first_name, cu.last_name FROM claim cl "
                    + "JOIN policy p ON p.policy_id = cl.policy_id JOIN customer cu ON cu.customer_id = p.customer_id WHERE cl.claim_id = ?",
                    Long.valueOf(id));
                if (rows.isEmpty()) {
                    throw notFound("Claim");
                }
                Response out = Response.ok();
                fields(out, new String[] {"id", "no", "policyId", "policyNo", "lossDate", "reportedDate", "lossType", "description", "status",
                    "adjuster", "estimate", "reserve", "paid", "recovered", "fraudScore", "fraudStatus", "closedDate", "first", "last"}, rows.get(0));
                addRows(out, "activity", Jdbc.rows(c, "SELECT ts, username, kind, note FROM claim_activity WHERE claim_id = ? ORDER BY activity_id DESC",
                    Long.valueOf(id)));
                addRows(out, "reserves", Jdbc.rows(c, "SELECT ts, username, category, change_amount, balance_after, reason FROM claim_reserve "
                    + "WHERE claim_id = ? ORDER BY reserve_id DESC", Long.valueOf(id)));
                addRows(out, "payments", Jdbc.rows(c, "SELECT payment_id, ts, payee, category, amount, status, requested_by, approved_by FROM claim_payment "
                    + "WHERE claim_id = ? ORDER BY payment_id DESC", Long.valueOf(id)));
                addRows(out, "subrogation", Jdbc.rows(c, "SELECT subro_id, target_party, demand_amount, recovered_amount, status FROM subrogation "
                    + "WHERE claim_id = ? ORDER BY subro_id", Long.valueOf(id)));
                return out;
            }
        });
    }

    private Response fnol(final Session s, final Request r) throws ServiceException {
        final long policy = Validation.id("policy id", r.get("policyId"));
        final java.sql.Date loss = Dates.parse("Loss date", r.get("lossDate"));
        final String type = Validation.oneOf("Loss type", r.get("lossType"), ClaimRules.LOSS_TYPES);
        final String desc = Validation.required("Description", r.get("description"), 300);
        final long estimate = Validation.positiveCents("Estimate", r.get("estimate"), 5000000000L);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long id = ClaimOps.fnol(c, s.getUsername(), policy, loss, type, desc, estimate);
                String[] cl = ClaimOps.load(c, id);
                Audit.ok(c, s, "CLAIM_FNOL", "CLAIM", Long.valueOf(id), cl[6]);
                return Response.ok().put("id", id).put("no", cl[6]).put("fraudStatus", cl[3]).put("status", cl[1]);
            }
        });
    }

    private Response assign(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("claim id", r.get("id"));
        final String adjuster = Validation.required("Adjuster", r.get("adjuster"), 30);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                String[] cl = ClaimOps.load(c, id);
                if ("CLOSED".equals(cl[1]) || "DENIED".equals(cl[1])) {
                    throw new ServiceException("BAD_STATE", "A " + cl[1] + " claim cannot be reassigned");
                }
                if (!Jdbc.exists(c, "SELECT 1 FROM app_user WHERE username = ? AND status = 'ACTIVE' AND role_code IN ('ADJUSTER','CLAIMS_MGR')",
                    adjuster)) {
                    throw new ServiceException("BAD_ADJUSTER", "The adjuster must be an active adjuster or claims manager");
                }
                Jdbc.update(c, "UPDATE claim SET adjuster = ? WHERE claim_id = ?", adjuster, Long.valueOf(id));
                ClaimOps.activity(c, id, s.getUsername(), "ASSIGN", "Assigned to " + adjuster);
                Jdbc.update(c, "INSERT INTO notification(username, created_at, message, read_flag) VALUES (?,?,?,'N')", adjuster, Clock.now(),
                    "Claim " + cl[6] + " was assigned to you");
                Audit.ok(c, s, "CLAIM_ASSIGN", "CLAIM", Long.valueOf(id), adjuster);
                return Response.ok().put("id", id);
            }
        });
    }

    private Response note(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("claim id", r.get("id"));
        final String note = Validation.required("Note", r.get("note"), 280);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                ClaimOps.load(c, id);
                ClaimOps.activity(c, id, s.getUsername(), "NOTE", note);
                return Response.ok().put("id", id);
            }
        });
    }

    private Response reserve(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("claim id", r.get("id"));
        final String cat = Validation.oneOf("Category", r.get("category"), CATS);
        final long change = Validation.cents("Reserve change", r.get("change"));
        final String reason = Validation.required("Reason", r.get("reason"), 100);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long bal = ClaimOps.reserve(c, s.getUsername(), id, cat, change, reason);
                Audit.ok(c, s, "CLAIM_RESERVE", "CLAIM", Long.valueOf(id), cat + " " + change);
                return Response.ok().put("id", id).put("balance", bal);
            }
        });
    }

    private Response pay(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("claim id", r.get("id"));
        final String cat = Validation.oneOf("Category", r.get("category"), CATS);
        final String payee = Validation.required("Payee", r.get("payee"), 80);
        final long amount = Validation.positiveCents("Amount", r.get("amount"), 5000000000L);
        final String memo = Validation.required("Memo", r.get("memo"), 100);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long pid = ClaimOps.pay(c, s.getUsername(), id, payee, cat, amount, memo);
                String st = Jdbc.one(c, "SELECT status FROM claim_payment WHERE payment_id = ?", Long.valueOf(pid));
                Audit.ok(c, s, "CLAIM_PAY", "CLAIM", Long.valueOf(id), st + " " + amount);
                return Response.ok().put("paymentId", pid).put("status", st);
            }
        });
    }

    private Response pendingPayments() throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                return rowsResponse("payments", Jdbc.rows(c, "SELECT x.payment_id, cl.claim_no, x.payee, x.category, x.amount, x.requested_by, x.ts "
                    + "FROM claim_payment x JOIN claim cl ON cl.claim_id = x.claim_id WHERE x.status = 'PENDING' ORDER BY x.payment_id"));
            }
        });
    }

    private Response decidePayment(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("payment id", r.get("id"));
        final String d = Validation.oneOf("Decision", r.get("decision"), new String[] {"APPROVE", "REJECT"});
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                ClaimOps.decidePayment(c, s.getUsername(), id, "APPROVE".equals(d));
                Audit.ok(c, s, "CLAIM_PAY_DECIDE", "PAYMENT", Long.valueOf(id), d);
                return Response.ok().put("id", id);
            }
        });
    }

    private Response status(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("claim id", r.get("id"));
        final String to = Validation.oneOf("Status", r.get("status"), STATUSES);
        if ("SETTLED".equals(to) || "CLOSED".equals(to) || "REOPENED".equals(to)) {
            need(s, "CLAIM_CLOSE");
        } else {
            need(s, "CLAIM_EDIT");
        }
        final String note = Validation.required("Note", r.get("note"), 200);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                ClaimOps.move(c, s.getUsername(), id, to, note);
                Audit.ok(c, s, "CLAIM_STATUS", "CLAIM", Long.valueOf(id), to);
                return Response.ok().put("id", id).put("status", to);
            }
        });
    }

    private Response score(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("claim id", r.get("id"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                int sc = ClaimOps.score(c, s.getUsername(), id);
                Audit.ok(c, s, "CLAIM_FRAUD_SCORE", "CLAIM", Long.valueOf(id), "score " + sc);
                return Response.ok().put("id", id).put("score", sc).put("fraudStatus", ClaimOps.load(c, id)[3]);
            }
        });
    }

    private Response fraudDecide(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("claim id", r.get("id"));
        final String d = Validation.oneOf("Decision", r.get("decision"), new String[] {"CLEARED", "CONFIRMED", "SIU"});
        final String note = Validation.required("Note", r.get("note"), 200);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                ClaimOps.fraudDecision(c, s.getUsername(), id, d, note);
                Audit.ok(c, s, "CLAIM_FRAUD_DECIDE", "CLAIM", Long.valueOf(id), d);
                return Response.ok().put("id", id).put("fraudStatus", d);
            }
        });
    }

    private Response openSubro(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("claim id", r.get("id"));
        final String party = Validation.required("Target party", r.get("party"), 80);
        final long demand = Validation.positiveCents("Demand", r.get("demand"), 5000000000L);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long sid = ClaimOps.openSubrogation(c, s.getUsername(), id, party, demand);
                Audit.ok(c, s, "SUBRO_OPEN", "CLAIM", Long.valueOf(id), party);
                return Response.ok().put("subroId", sid);
            }
        });
    }

    private Response recover(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("subrogation id", r.get("id"));
        final long amount = Validation.positiveCents("Recovery", r.get("amount"), 5000000000L);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                ClaimOps.recover(c, s.getUsername(), id, amount);
                Audit.ok(c, s, "SUBRO_RECOVER", "SUBRO", Long.valueOf(id), String.valueOf(amount));
                return Response.ok().put("id", id);
            }
        });
    }
}
