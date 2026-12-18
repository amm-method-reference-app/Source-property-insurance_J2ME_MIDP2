package com.amm.pi.server.service;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.security.Sessions;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.wire.Money;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.sql.Connection;

/** Dashboard and system information. Counts are read live from the database, so they always match the stored data. */
public final class SystemService extends ServiceBase {
    private final Sessions sessions;
    private final long startedMillis;

    public SystemService(Database db, Sessions sessions) {
        super(db);
        this.sessions = sessions;
        this.startedMillis = Clock.nowMillis();
    }

    public String[] ops() {
        return new String[] {"system.dashboard", "system.info", "system.ping"};
    }

    public Response handle(Session s, Request r) throws ServiceException {
        if (is(r, "system.ping")) {
            Response out = Response.ok();
            out.put("serverTime", Dates.formatTs(Clock.now()));
            return out;
        }
        need(s, "SYS_VIEW");
        if (is(r, "system.dashboard")) {
            return dashboard(s);
        } else if (is(r, "system.info")) {
            return info();
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    private Response dashboard(final Session s) throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = Response.ok();
                out.put("today", Dates.format(Clock.today()));
                out.put("customers", Jdbc.num(c, "SELECT COUNT(*) FROM customer WHERE status = 'ACTIVE'"));
                out.put("activePolicies", Jdbc.num(c, "SELECT COUNT(*) FROM policy WHERE status = 'ACTIVE'"));
                out.put("inForcePremium", Money.format(Jdbc.num(c, "SELECT COALESCE(SUM(total_premium), 0) FROM policy WHERE status = 'ACTIVE'")));
                out.put("pendingReferrals", Jdbc.num(c, "SELECT COUNT(*) FROM uw_referral WHERE status = 'PENDING'"));
                out.put("openClaims", Jdbc.num(c, "SELECT COUNT(*) FROM claim WHERE status IN ('OPEN','INVESTIGATING','APPROVED','REOPENED')"));
                out.put("fraudFlags", Jdbc.num(c, "SELECT COUNT(*) FROM claim WHERE fraud_status IN ('REVIEW','SIU')"));
                out.put("pendingPayments", Jdbc.num(c, "SELECT COUNT(*) FROM claim_payment WHERE status = 'PENDING'"));
                out.put("overdueInvoices", Jdbc.num(c, "SELECT COUNT(*) FROM invoice WHERE status = 'OVERDUE'"));
                out.put("receivable", Money.format(Jdbc.num(c, "SELECT COALESCE(SUM(amount - paid_amount), 0) FROM invoice WHERE status IN ('OPEN','OVERDUE')")));
                out.put("myOpenTasks", Jdbc.num(c, "SELECT COUNT(*) FROM task WHERE assignee = ? AND status = 'OPEN'", s.getUsername()));
                out.put("myUnread", Jdbc.num(c, "SELECT COUNT(*) FROM notification WHERE username = ? AND read_flag = 'N'", s.getUsername()));
                out.put("failedJobs", Jdbc.num(c, "SELECT COUNT(*) FROM job_run WHERE status = 'FAILED' AND started_at >= ?",
                    new java.sql.Timestamp(Clock.nowMillis() - 7L * 24 * 3600 * 1000)));
                return out;
            }
        });
    }

    private Response info() throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = Response.ok();
                out.put("application", "Property Insurance Training System (synthetic, non-production)");
                out.put("javaVersion", System.getProperty("java.version"));
                out.put("database", "HSQLDB file mode, connected");
                out.put("marker", Jdbc.one(c, "SELECT marker_title FROM app_marker"));
                out.put("sessions", sessions.count());
                out.put("uptimeSeconds", (Clock.nowMillis() - startedMillis) / 1000);
                out.put("serverTime", Dates.formatTs(Clock.now()));
                out.put("errorsLogged", Jdbc.num(c, "SELECT COUNT(*) FROM error_log"));
                return out;
            }
        });
    }
}
