package com.amm.pi.server.batch;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.service.ServiceBase;
import com.amm.pi.server.util.Clock;

import java.sql.Connection;
import java.sql.Timestamp;

/** Housekeeping: removes old read notifications and old finished job history. The audit log is never purged. */
public final class PurgeJob extends Job {
    public String name() {
        return "PURGE";
    }

    public String description() {
        return "Delete old read notifications and old job history (audit is kept)";
    }

    public Result run(final Context ctx) throws Exception {
        final Result res = new Result();
        ctx.db.tx(new Database.Work<Object>() {
            public Object run(Connection c) throws Exception {
                long noteDays = ServiceBase.setting(c, "purge.notification.days", 90);
                long jobDays = ServiceBase.setting(c, "purge.jobrun.days", 365);
                Timestamp noteCut = new Timestamp(Clock.nowMillis() - noteDays * 86400000L);
                Timestamp jobCut = new Timestamp(Clock.nowMillis() - jobDays * 86400000L);
                res.processed += Jdbc.update(c, "DELETE FROM notification WHERE read_flag = 'Y' AND created_at < ?", noteCut);
                res.processed += Jdbc.update(c, "DELETE FROM job_run WHERE status <> 'RUNNING' AND started_at < ?", jobCut);
                return null;
            }
        });
        return res;
    }
}
