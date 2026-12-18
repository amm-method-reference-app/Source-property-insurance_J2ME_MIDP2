package com.amm.pi.server.batch;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.service.PolicyOps;
import com.amm.pi.server.service.ServiceBase;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;

import java.sql.Connection;
import java.util.List;

/** Offers a renewal quote for every active policy that is inside the renewal window and has none yet. */
public final class RenewalJob extends Job {
    public String name() {
        return "RENEWAL";
    }

    public String description() {
        return "Create renewal quotes for active policies expiring within the renewal window";
    }

    public Result run(final Context ctx) throws Exception {
        Result res = new Result();
        long window = ctx.db.read(new Database.Work<Long>() {
            public Long run(Connection c) throws Exception {
                return Long.valueOf(ServiceBase.setting(c, "renewal.window.days", 60));
            }
        }).longValue();
        List<Long> ids = ids(ctx.db, "SELECT policy_id FROM policy p WHERE status = 'ACTIVE' AND expiry_date <= ? AND expiry_date >= ? "
            + "AND NOT EXISTS (SELECT 1 FROM policy r WHERE r.prior_policy_id = p.policy_id) ORDER BY policy_id",
            Dates.addDays(Clock.today(), (int) window), Clock.today());
        each(ctx, res, ids, new ItemWork() {
            public void run(Connection c, long id) throws Exception {
                PolicyOps.QuoteResult q = PolicyOps.renewalQuote(c, ctx.user, id);
                String owner = Jdbc.one(c, "SELECT created_by FROM policy WHERE policy_id = ?", Long.valueOf(id));
                Jdbc.update(c, "INSERT INTO notification(username, created_at, message, read_flag) VALUES (?,?,?,'N')", owner, Clock.now(),
                    "Renewal quote " + q.policyNo + " is ready (" + q.status + ")");
            }
        });
        return res;
    }
}
