package com.amm.pi.server.batch;

import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.rules.PolicyStates;
import com.amm.pi.server.service.PolicyOps;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;

import java.sql.Connection;

/** Expires active policies past their term and lapses stale quotes and unanswered referrals. */
public final class ExpirationJob extends Job {
    public String name() {
        return "EXPIRATION";
    }

    public String description() {
        return "Expire ended policies and stale quotes; void their unpaid invoices";
    }

    public Result run(final Context ctx) throws Exception {
        Result res = new Result();
        each(ctx, res, ids(ctx.db, "SELECT policy_id FROM policy WHERE status = 'ACTIVE' AND expiry_date < ? ORDER BY policy_id", Clock.today()),
            new ItemWork() {
                public void run(Connection c, long id) throws Exception {
                    PolicyOps.expire(c, ctx.user, id);
                    Jdbc.update(c, "UPDATE invoice SET status = 'VOID' WHERE policy_id = ? AND status IN ('OPEN','OVERDUE') AND paid_amount = 0",
                        Long.valueOf(id));
                }
            });
        each(ctx, res, ids(ctx.db, "SELECT policy_id FROM policy WHERE status IN ('QUOTE','REFERRED') AND effective_date < ? ORDER BY policy_id",
            Dates.addDays(Clock.today(), -30)), new ItemWork() {
            public void run(Connection c, long id) throws Exception {
                String from = Jdbc.one(c, "SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(id));
                if (PolicyStates.canMove(from, "EXPIRED")) {
                    Jdbc.update(c, "UPDATE policy SET status = 'EXPIRED' WHERE policy_id = ?", Long.valueOf(id));
                    Jdbc.update(c, "UPDATE uw_referral SET status = 'REJECTED', decided_by = ?, decided_at = ?, note = 'Quote lapsed' "
                        + "WHERE policy_id = ? AND status = 'PENDING'", ctx.user, Clock.now(), Long.valueOf(id));
                    PolicyOps.history(c, id, "LAPSE", ctx.user, "Quote lapsed without being bound");
                }
            }
        });
        return res;
    }
}
