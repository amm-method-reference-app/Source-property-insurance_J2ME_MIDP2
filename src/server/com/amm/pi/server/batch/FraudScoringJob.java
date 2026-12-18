package com.amm.pi.server.batch;

import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.service.ClaimOps;
import com.amm.pi.server.util.Clock;

import java.sql.Connection;

/** Re-scores open, unflagged claims; claims reaching the threshold go to fraud review and their adjuster is notified. */
public final class FraudScoringJob extends Job {
    public String name() {
        return "FRAUD_SCORING";
    }

    public String description() {
        return "Score open claims for fraud indicators and flag those over the threshold";
    }

    public Result run(final Context ctx) throws Exception {
        Result res = new Result();
        each(ctx, res, ids(ctx.db, "SELECT claim_id FROM claim WHERE status IN ('OPEN','INVESTIGATING','REOPENED') AND fraud_status = 'NONE' "
            + "ORDER BY claim_id"), new ItemWork() {
            public void run(Connection c, long id) throws Exception {
                int score = ClaimOps.score(c, ctx.user, id);
                String[] cl = ClaimOps.load(c, id);
                if ("REVIEW".equals(cl[3]) && cl[8].length() > 0) {
                    Jdbc.update(c, "INSERT INTO notification(username, created_at, message, read_flag) VALUES (?,?,?,'N')", cl[8], Clock.now(),
                        "Claim " + cl[6] + " was flagged for fraud review (score " + score + ")");
                }
            }
        });
        return res;
    }
}
