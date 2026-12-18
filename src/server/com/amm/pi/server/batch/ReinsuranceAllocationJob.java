package com.amm.pi.server.batch;

import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.service.PolicyOps;
import com.amm.pi.server.util.Dates;

import java.sql.Connection;

/** Cedes active policies that have no active cession although an active treaty covers their effective date. */
public final class ReinsuranceAllocationJob extends Job {
    public String name() {
        return "REINS_ALLOCATION";
    }

    public String description() {
        return "Allocate uncovered active policies to the active reinsurance treaties";
    }

    public Result run(final Context ctx) throws Exception {
        Result res = new Result();
        each(ctx, res, ids(ctx.db, "SELECT policy_id FROM policy p WHERE status = 'ACTIVE' "
            + "AND NOT EXISTS (SELECT 1 FROM cession x WHERE x.policy_id = p.policy_id AND x.status = 'ACTIVE') "
            + "AND EXISTS (SELECT 1 FROM treaty t WHERE t.status = 'ACTIVE' AND t.from_date <= p.effective_date AND t.to_date >= p.effective_date) "
            + "ORDER BY policy_id"), new ItemWork() {
            public void run(Connection c, long id) throws Exception {
                String[] p = Jdbc.rows(c, "SELECT effective_date, total_premium FROM policy WHERE policy_id = ?", Long.valueOf(id)).get(0);
                PolicyOps.cede(c, id, Dates.parse("effective", p[0]), Long.parseLong(p[1]));
                PolicyOps.history(c, id, "CEDE", ctx.user, "Allocated by the reinsurance batch");
            }
        });
        return res;
    }
}
