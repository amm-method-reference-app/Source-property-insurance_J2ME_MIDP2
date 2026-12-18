package com.amm.pi.server.batch;

import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.service.ClaimOps;

import java.sql.Connection;

/**
 * Keeps claim reserve figures honest: re-derives the stored totals from the reserve and payment ledgers, and gives
 * any open claim that has an estimate but no indemnity reserve an initial reserve (capped at the policy limits).
 */
public final class ReserveRecalcJob extends Job {
    public String name() {
        return "RESERVE_RECALC";
    }

    public String description() {
        return "Re-derive claim reserve and paid totals from the ledgers; set initial reserves";
    }

    public Result run(final Context ctx) throws Exception {
        Result res = new Result();
        each(ctx, res, ids(ctx.db, "SELECT claim_id FROM claim c WHERE reserve_total <> "
            + "(SELECT COALESCE(SUM(change_amount),0) FROM claim_reserve r WHERE r.claim_id = c.claim_id) OR paid_total <> "
            + "(SELECT COALESCE(SUM(amount),0) FROM claim_payment p WHERE p.claim_id = c.claim_id AND p.status = 'PAID') ORDER BY claim_id"),
            new ItemWork() {
                public void run(Connection c, long id) throws Exception {
                    Jdbc.update(c, "UPDATE claim SET reserve_total = (SELECT COALESCE(SUM(change_amount),0) FROM claim_reserve WHERE claim_id = ?), "
                        + "paid_total = (SELECT COALESCE(SUM(amount),0) FROM claim_payment WHERE claim_id = ? AND status = 'PAID') WHERE claim_id = ?",
                        Long.valueOf(id), Long.valueOf(id), Long.valueOf(id));
                    ClaimOps.activity(c, id, ctx.user, "RESERVE", "Totals re-derived from the ledgers");
                }
            });
        each(ctx, res, ids(ctx.db, "SELECT claim_id FROM claim c WHERE status IN ('OPEN','INVESTIGATING','APPROVED','REOPENED') AND estimate > 0 "
            + "AND NOT EXISTS (SELECT 1 FROM claim_reserve r WHERE r.claim_id = c.claim_id AND r.category = 'INDEMNITY') ORDER BY claim_id"),
            new ItemWork() {
                public void run(Connection c, long id) throws Exception {
                    String[] cl = ClaimOps.load(c, id);
                    long cap = Jdbc.num(c, "SELECT COALESCE(SUM(cov_limit),0) FROM coverage WHERE policy_id = ?", Long.valueOf(Long.parseLong(cl[2])));
                    long amount = Math.min(Long.parseLong(cl[7]), cap);
                    if (amount > 0) {
                        ClaimOps.reserve(c, ctx.user, id, "INDEMNITY", amount, "Initial reserve from estimate");
                    }
                }
            });
        return res;
    }
}
