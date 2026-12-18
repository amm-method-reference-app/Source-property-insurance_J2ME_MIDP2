package com.amm.pi.server.batch;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.service.ServiceBase;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;

import java.sql.Connection;
import java.sql.Timestamp;

/** Creates one diary entry for each open claim that has had no activity for claims.stale.days. */
public final class ClaimsAgingJob extends Job {
    public String name() {
        return "CLAIMS_AGING";
    }

    public String description() {
        return "Diary open claims that have had no activity for the stale period";
    }

    public Result run(final Context ctx) throws Exception {
        Result res = new Result();
        long stale = ctx.db.read(new Database.Work<Long>() {
            public Long run(Connection c) throws Exception {
                return Long.valueOf(ServiceBase.setting(c, "claims.stale.days", 30));
            }
        }).longValue();
        Timestamp cutoff = new Timestamp(Clock.nowMillis() - stale * 86400000L);
        each(ctx, res, ids(ctx.db, "SELECT claim_id FROM claim c WHERE status IN ('OPEN','INVESTIGATING','APPROVED','REOPENED') AND last_activity < ? "
            + "AND NOT EXISTS (SELECT 1 FROM task t WHERE t.entity_type = 'CLAIM' AND t.entity_id = c.claim_id AND t.title = 'Stale claim' "
            + "AND t.status = 'OPEN') ORDER BY claim_id", cutoff), new ItemWork() {
            public void run(Connection c, long id) throws Exception {
                String[] cl = Jdbc.rows(c, "SELECT claim_no, adjuster, created_by FROM claim WHERE claim_id = ?", Long.valueOf(id)).get(0);
                String who = cl[1].length() > 0 ? cl[1] : cl[2];
                Jdbc.update(c, "INSERT INTO task(kind, title, description, assignee, due_date, status, entity_type, entity_id, created_by, created_at) "
                    + "VALUES ('DIARY','Stale claim',?,?,?,'OPEN','CLAIM',?,?,?)", "Claim " + cl[0] + " has had no activity; review and update",
                    who, Dates.addDays(Clock.today(), 3), Long.valueOf(id), ctx.user, Clock.now());
            }
        });
        return res;
    }
}
