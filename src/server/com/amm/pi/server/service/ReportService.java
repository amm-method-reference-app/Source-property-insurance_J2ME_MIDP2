package com.amm.pi.server.service;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.security.Audit;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Csv;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.server.util.Validation;
import com.amm.pi.wire.Money;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.sql.Connection;
import java.sql.Date;
import java.util.List;

/**
 * Filtered operational reports. Each report has fixed columns, an optional date range and status filter, a generated
 * timestamp, a total over the money column, and an optional CSV rendering (formula-prefix safe, see {@link Csv}).
 */
public final class ReportService extends ServiceBase {
    private static final String[] REPORTS = {"POLICIES", "CLAIMS", "AGING", "PRODUCTION", "LOSSRATIO"};
    private static final Date EARLY = Date.valueOf("1900-01-01");
    private static final Date LATE = Date.valueOf("2999-12-31");

    public ReportService(Database db) {
        super(db);
    }

    public String[] ops() {
        return new String[] {"report.list", "report.run"};
    }

    public Response handle(Session s, Request r) throws ServiceException {
        need(s, "REPORT_VIEW");
        if (is(r, "report.list")) {
            Response out = Response.ok();
            for (int i = 0; i < REPORTS.length; i++) {
                out.addRow("reports", new String[] {REPORTS[i], title(REPORTS[i])});
            }
            return out;
        } else if (is(r, "report.run")) {
            return run(s, r);
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    private static String title(String code) {
        if ("POLICIES".equals(code)) {
            return "Policy listing";
        } else if ("CLAIMS".equals(code)) {
            return "Claims listing";
        } else if ("AGING".equals(code)) {
            return "Receivables aging";
        } else if ("PRODUCTION".equals(code)) {
            return "Production by producer";
        }
        return "Loss ratio by state";
    }

    private static Date range(String field, String v, Date def) throws ServiceException {
        return v == null || v.trim().length() == 0 ? def : Dates.parse(field, v);
    }

    private Response run(final Session s, final Request r) throws ServiceException {
        final String code = Validation.oneOf("Report", r.get("report"), REPORTS);
        final Date from = range("From date", r.get("from"), EARLY);
        final Date to = range("To date", r.get("to"), LATE);
        if (to.before(from)) {
            throw new ServiceException("BAD_RANGE", "The end date is before the start date");
        }
        final String status = get(r, "status").trim().toUpperCase();
        if (status.length() > 12) {
            throw new ServiceException("BAD_STATUS", "Invalid status filter");
        }
        for (int i = 0; i < status.length(); i++) {
            char ch = status.charAt(i);
            if (!(ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9' || ch == '_' || ch == '-' || ch == '+')) {
                throw new ServiceException("BAD_STATUS", "Invalid status filter");
            }
        }
        final boolean csv = "CSV".equals(get(r, "format"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                int limit = (int) setting(c, "report.max.rows", 500);
                String[] head;
                int moneyCol;
                List<String[]> rows;
                if ("POLICIES".equals(code)) {
                    head = new String[] {"Policy", "Customer", "State", "Status", "Effective", "Expiry", "Premium"};
                    moneyCol = 6;
                    rows = Jdbc.rows(c, limit, "SELECT p.policy_no, cu.last_name || ', ' || cu.first_name, pr.state, p.status, p.effective_date, "
                        + "p.expiry_date, p.total_premium FROM policy p JOIN customer cu ON cu.customer_id = p.customer_id "
                        + "JOIN property pr ON pr.property_id = p.property_id WHERE (? = '' OR p.status = ?) AND p.effective_date >= ? "
                        + "AND p.effective_date <= ? ORDER BY p.policy_no", status, status, from, to);
                } else if ("CLAIMS".equals(code)) {
                    head = new String[] {"Claim", "Policy", "Loss type", "Status", "Loss date", "Reserve", "Paid"};
                    moneyCol = 6;
                    rows = Jdbc.rows(c, limit, "SELECT cl.claim_no, p.policy_no, cl.loss_type, cl.status, cl.loss_date, cl.reserve_total, "
                        + "cl.paid_total FROM claim cl JOIN policy p ON p.policy_id = cl.policy_id WHERE (? = '' OR cl.status = ?) "
                        + "AND cl.loss_date >= ? AND cl.loss_date <= ? ORDER BY cl.claim_no", status, status, from, to);
                } else if ("AGING".equals(code)) {
                    Date asOf = to.equals(LATE) ? Clock.today() : to;
                    head = new String[] {"Invoice", "Policy", "Due", "Days past due", "Bucket", "Balance"};
                    moneyCol = 5;
                    List<String[]> raw = Jdbc.rows(c, limit, "SELECT i.invoice_no, p.policy_no, i.due_date, i.amount - i.paid_amount FROM invoice i "
                        + "JOIN policy p ON p.policy_id = i.policy_id WHERE i.status IN ('OPEN','OVERDUE') AND i.amount > i.paid_amount "
                        + "AND i.due_date >= ? ORDER BY i.due_date, i.invoice_no", from);
                    rows = new java.util.ArrayList<String[]>();
                    for (int i = 0; i < raw.size(); i++) {
                        String[] x = raw.get(i);
                        int late = Dates.daysBetween(Date.valueOf(x[2]), asOf);
                        String bucket = late <= 0 ? "Current" : late <= 30 ? "1-30" : late <= 60 ? "31-60" : "61+";
                        if (status.length() == 0 || status.equals(bucket)) {
                            rows.add(new String[] {x[0], x[1], x[2], String.valueOf(Math.max(late, 0)), bucket, x[3]});
                        }
                    }
                } else if ("PRODUCTION".equals(code)) {
                    head = new String[] {"Producer", "Policies", "Premium"};
                    moneyCol = 2;
                    rows = Jdbc.rows(c, limit, "SELECT p.created_by, COUNT(*), SUM(p.total_premium) FROM policy p WHERE p.status IN ('ACTIVE','EXPIRED','CANCELLED') "
                        + "AND p.effective_date >= ? AND p.effective_date <= ? GROUP BY p.created_by ORDER BY 3 DESC", from, to);
                } else {
                    head = new String[] {"State", "Policies", "Premium", "Incurred", "Loss ratio %"};
                    moneyCol = 2;
                    List<String[]> prem = Jdbc.rows(c, limit, "SELECT pr.state, COUNT(*), SUM(p.total_premium) FROM policy p JOIN property pr "
                        + "ON pr.property_id = p.property_id WHERE p.status IN ('ACTIVE','EXPIRED','CANCELLED') AND p.effective_date >= ? "
                        + "AND p.effective_date <= ? GROUP BY pr.state ORDER BY pr.state", from, to);
                    rows = new java.util.ArrayList<String[]>();
                    for (int i = 0; i < prem.size(); i++) {
                        String[] x = prem.get(i);
                        long incurred = Jdbc.num(c, "SELECT COALESCE(SUM(cl.paid_total + cl.reserve_total - cl.recovered_total), 0) FROM claim cl "
                            + "JOIN policy p ON p.policy_id = cl.policy_id JOIN property pr ON pr.property_id = p.property_id WHERE pr.state = ? "
                            + "AND p.effective_date >= ? AND p.effective_date <= ?", x[0], from, to);
                        long premium = Long.parseLong(x[2]);
                        long ratio = premium == 0 ? 0 : incurred * 100 / premium;
                        rows.add(new String[] {x[0], x[1], x[2], String.valueOf(incurred), String.valueOf(ratio)});
                    }
                }
                long total = 0;
                for (int i = 0; i < rows.size(); i++) {
                    String v = rows.get(i)[moneyCol];
                    total += v.length() == 0 ? 0 : Long.parseLong(v);
                }
                Audit.ok(c, s, csv ? "REPORT_EXPORT" : "REPORT_RUN", "REPORT", code, rows.size() + " rows");
                Response out = Response.ok();
                out.put("title", title(code));
                out.put("generated", Dates.formatTs(Clock.now()));
                out.put("columns", Validation.join(head));
                out.put("count", rows.size());
                out.put("total", total);
                out.put("totalText", Money.format(total));
                out.put("truncated", rows.size() >= limit ? "Y" : "N");
                out.put("empty", rows.isEmpty() ? "Y" : "N");
                for (int i = 0; i < rows.size(); i++) {
                    out.addRow("rows", rows.get(i));
                }
                if (csv) {
                    out.put("csv", Csv.table(head, rows));
                }
                return out;
            }
        });
    }
}
