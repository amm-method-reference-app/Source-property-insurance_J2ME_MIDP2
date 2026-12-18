package com.amm.pi.server.batch;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.service.PolicyOps;
import com.amm.pi.server.service.ServiceBase;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;

import java.sql.Connection;
import java.sql.Date;

/**
 * Non-payment handling. A policy with an invoice overdue for billing.notice.days gets one task for its agent;
 * once an invoice is overdue for billing.autocancel.days the policy is cancelled for non-payment.
 */
public final class CancellationNoticeJob extends Job {
    public String name() {
        return "CANCEL_NOTICE";
    }

    public String description() {
        return "Task agents about long-overdue invoices and cancel policies for non-payment";
    }

    public Result run(final Context ctx) throws Exception {
        Result res = new Result();
        long[] days = ctx.db.read(new Database.Work<long[]>() {
            public long[] run(Connection c) throws Exception {
                return new long[] {ServiceBase.setting(c, "billing.notice.days", 30), ServiceBase.setting(c, "billing.autocancel.days", 60)};
            }
        });
        Date today = Clock.today();
        each(ctx, res, ids(ctx.db, "SELECT DISTINCT p.policy_id FROM policy p JOIN invoice i ON i.policy_id = p.policy_id "
            + "WHERE p.status = 'ACTIVE' AND i.status = 'OVERDUE' AND i.due_date <= ? ORDER BY p.policy_id", Dates.addDays(today, -(int) days[1])),
            new ItemWork() {
                public void run(Connection c, long id) throws Exception {
                    PolicyOps.cancel(c, ctx.user, id, Clock.today(), "Non-payment");
                }
            });
        each(ctx, res, ids(ctx.db, "SELECT DISTINCT p.policy_id FROM policy p JOIN invoice i ON i.policy_id = p.policy_id "
            + "WHERE p.status = 'ACTIVE' AND i.status = 'OVERDUE' AND i.due_date <= ? AND NOT EXISTS (SELECT 1 FROM task t "
            + "WHERE t.entity_type = 'POLICY' AND t.entity_id = p.policy_id AND t.title = 'Cancellation notice' AND t.status = 'OPEN') "
            + "ORDER BY p.policy_id", Dates.addDays(today, -(int) days[0])), new ItemWork() {
            public void run(Connection c, long id) throws Exception {
                String[] p = Jdbc.rows(c, "SELECT created_by, policy_no FROM policy WHERE policy_id = ?", Long.valueOf(id)).get(0);
                Jdbc.update(c, "INSERT INTO task(kind, title, description, assignee, due_date, status, entity_type, entity_id, created_by, created_at) "
                    + "VALUES ('TASK','Cancellation notice',?,?,?,'OPEN','POLICY',?,?,?)", "Policy " + p[1] + " has an overdue invoice; contact the insured",
                    p[0], Dates.addDays(Clock.today(), 7), Long.valueOf(id), ctx.user, Clock.now());
                Jdbc.update(c, "INSERT INTO notification(username, created_at, message, read_flag) VALUES (?,?,?,'N')", p[0], Clock.now(),
                    "Overdue premium on policy " + p[1] + "; cancellation notice task created");
            }
        });
        return res;
    }
}
