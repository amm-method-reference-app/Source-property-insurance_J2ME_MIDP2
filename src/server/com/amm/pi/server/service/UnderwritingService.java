package com.amm.pi.server.service;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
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

/** Referral queue, moratoriums, rating tables and reinsurance information for underwriting. */
public final class UnderwritingService extends ServiceBase {
    public UnderwritingService(Database db) {
        super(db);
    }

    public String[] ops() {
        return new String[] {"uw.queue", "uw.decide", "uw.moratoria", "uw.moratorium.save", "uw.rating", "uw.rating.base",
            "uw.rating.factor", "uw.reinsurance"};
    }

    public Response handle(Session s, Request r) throws ServiceException {
        if (is(r, "uw.queue")) {
            need(s, "UW_REVIEW");
            return queue(r);
        } else if (is(r, "uw.decide")) {
            need(s, "UW_REVIEW");
            return decide(s, r);
        } else if (is(r, "uw.moratoria")) {
            need(s, "POLICY_VIEW");
            return moratoria();
        } else if (is(r, "uw.moratorium.save")) {
            need(s, "UW_ADMIN");
            return saveMoratorium(s, r);
        } else if (is(r, "uw.rating")) {
            need(s, "POLICY_VIEW");
            return rating();
        } else if (is(r, "uw.rating.base")) {
            need(s, "UW_ADMIN");
            return setBase(s, r);
        } else if (is(r, "uw.rating.factor")) {
            need(s, "UW_ADMIN");
            return setFactor(s, r);
        } else if (is(r, "uw.reinsurance")) {
            need(s, "REINS_VIEW");
            return reinsurance(r);
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    private Response queue(final Request r) throws ServiceException {
        final String status = r.get("status") == null || r.get("status").length() == 0 ? "PENDING"
            : Validation.oneOf("Status", r.get("status"), new String[] {"PENDING", "APPROVED", "REJECTED"});
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                return rowsResponse("referrals", Jdbc.rows(c, searchLimit(c, r), "SELECT f.referral_id, p.policy_id, p.policy_no, "
                    + "cu.last_name, f.reason, f.status, f.requested_by, f.requested_at, p.total_premium FROM uw_referral f "
                    + "JOIN policy p ON p.policy_id = f.policy_id JOIN customer cu ON cu.customer_id = p.customer_id "
                    + "WHERE f.status = ? ORDER BY f.referral_id", status));
            }
        });
    }

    private Response decide(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("referral id", r.get("id"));
        final String decision = Validation.oneOf("Decision", r.get("decision"), new String[] {"APPROVED", "REJECTED"});
        final String note = Validation.required("Note", r.get("note"), 150);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> f = Jdbc.rows(c, "SELECT policy_id, status, requested_by FROM uw_referral WHERE referral_id = ?", Long.valueOf(id));
                if (f.isEmpty()) {
                    throw notFound("Referral");
                }
                if (!"PENDING".equals(f.get(0)[1])) {
                    throw new ServiceException("ALREADY_DECIDED", "The referral has already been decided");
                }
                if (f.get(0)[2].equals(s.getUsername())) {
                    throw new ServiceException("SELF_APPROVAL", "A referral cannot be decided by the person who requested it");
                }
                long policyId = Long.parseLong(f.get(0)[0]);
                String to = "APPROVED".equals(decision) ? "QUOTE" : "DECLINED";
                if (!com.amm.pi.server.rules.PolicyStates.canMove("REFERRED", to)) {
                    throw new ServiceException("BAD_TRANSITION", "Policy is not awaiting a decision");
                }
                if (Jdbc.update(c, "UPDATE policy SET status = ? WHERE policy_id = ? AND status = 'REFERRED'", to, Long.valueOf(policyId)) != 1) {
                    throw new ServiceException("BAD_TRANSITION", "Policy is not awaiting a decision");
                }
                Jdbc.update(c, "UPDATE uw_referral SET status = ?, decided_by = ?, decided_at = ?, note = ? WHERE referral_id = ?", decision,
                    s.getUsername(), Clock.now(), note, Long.valueOf(id));
                PolicyOps.history(c, policyId, "UW_" + decision, s.getUsername(), note);
                Audit.ok(c, s, "UW_DECIDE", "REFERRAL", Long.valueOf(id), decision);
                return Response.ok().put("id", id).put("policyStatus", to);
            }
        });
    }

    private Response moratoria() throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                return rowsResponse("moratoria", Jdbc.rows(c, "SELECT moratorium_id, state, zip_prefix, from_date, to_date, reason, active "
                    + "FROM moratorium ORDER BY moratorium_id DESC"));
            }
        });
    }

    private Response saveMoratorium(final Session s, final Request r) throws ServiceException {
        final String state = Validation.state("State", r.get("state"));
        final String prefix = Validation.required("ZIP prefix", r.get("zipPrefix"), 5);
        if (!Validation.allDigits(prefix)) {
            throw new ServiceException("INVALID", "ZIP prefix must be digits");
        }
        final java.sql.Date from = Dates.parse("From date", r.get("from"));
        final java.sql.Date to = Dates.parse("To date", r.get("to"));
        if (Dates.daysBetween(from, to) < 0) {
            throw new ServiceException("INVALID", "To date cannot be before From date");
        }
        final String reason = Validation.required("Reason", r.get("reason"), 100);
        final String active = Validation.oneOf("Active", r.get("active") == null ? "Y" : r.get("active"), Names.YN);
        final String idText = r.get("id");
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                long id;
                if (idText == null || idText.length() == 0) {
                    id = Jdbc.insert(c, "INSERT INTO moratorium(state, zip_prefix, from_date, to_date, reason, active) VALUES (?,?,?,?,?,?)",
                        state, prefix, from, to, reason, active);
                } else {
                    id = Validation.id("moratorium id", idText);
                    if (Jdbc.update(c, "UPDATE moratorium SET state=?, zip_prefix=?, from_date=?, to_date=?, reason=?, active=? "
                        + "WHERE moratorium_id=?", state, prefix, from, to, reason, active, Long.valueOf(id)) != 1) {
                        throw notFound("Moratorium");
                    }
                }
                Audit.ok(c, s, "MORATORIUM_SAVE", "MORATORIUM", Long.valueOf(id), state + prefix + " " + active);
                return Response.ok().put("id", id);
            }
        });
    }

    private Response rating() throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = Response.ok();
                addRows(out, "base", Jdbc.rows(c, "SELECT cov_code, rate_per_1000, description FROM rating_base ORDER BY cov_code"));
                addRows(out, "factors", Jdbc.rows(c, "SELECT factor_type, factor_key, factor_bp FROM rating_factor ORDER BY factor_type, factor_key"));
                return out;
            }
        });
    }

    private Response setBase(final Session s, final Request r) throws ServiceException {
        final String code = Validation.oneOf("Coverage", r.get("code"), com.amm.pi.server.rules.RatingEngine.COVERAGES);
        final long rate = Validation.intRange("Rate per 1000", r.get("rate"), 1, 100000);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (Jdbc.update(c, "UPDATE rating_base SET rate_per_1000 = ? WHERE cov_code = ?", Long.valueOf(rate), code) != 1) {
                    throw notFound("Coverage rate");
                }
                Audit.ok(c, s, "RATING_BASE", "RATING", code, "rate " + rate);
                return Response.ok().put("code", code);
            }
        });
    }

    private Response setFactor(final Session s, final Request r) throws ServiceException {
        final String type = Validation.required("Factor type", r.get("type"), 16);
        final String key = Validation.required("Factor key", r.get("key"), 16);
        final int bp = Validation.intRange("Factor (basis points)", r.get("bp"), 1000, 50000);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (Jdbc.update(c, "UPDATE rating_factor SET factor_bp = ? WHERE factor_type = ? AND factor_key = ?", Integer.valueOf(bp), type,
                    key) != 1) {
                    throw notFound("Rating factor");
                }
                Audit.ok(c, s, "RATING_FACTOR", "RATING", type + ":" + key, "bp " + bp);
                return Response.ok().put("type", type).put("key", key);
            }
        });
    }

    /** Active treaties and, when a policy is named, the cessions already booked against it. */
    private Response reinsurance(final Request r) throws ServiceException {
        final String policy = r.get("policyId");
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = Response.ok();
                addRows(out, "treaties", Jdbc.rows(c, "SELECT treaty_id, code, name, treaty_type, cession_bp, retention, treaty_limit, "
                    + "from_date, to_date, status FROM treaty ORDER BY code"));
                if (policy != null && policy.length() > 0) {
                    addRows(out, "cessions", Jdbc.rows(c, "SELECT t.code, e.ceded_premium, e.ceded_limit, e.status FROM cession e "
                        + "JOIN treaty t ON t.treaty_id = e.treaty_id WHERE e.policy_id = ? ORDER BY e.cession_id",
                        Long.valueOf(Validation.id("policy id", policy))));
                }
                return out;
            }
        });
    }
}
