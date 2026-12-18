package com.amm.pi.midlet;

import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** The signed-in user's dashboard counters. */
final class DashboardScreens {
    private DashboardScreens() {
    }

    static void show() {
        show(Ui.last);
    }

    /** Refresh passes the original Back target so that Back never returns to a stale copy of this page. */
    private static void show(final javax.microedition.lcdui.Displayable back) {
        Api.call(new Request("system.dashboard"), new Reply() {
            void ok(final Response r) {
                Page p = new Page("Dashboard", back);
                p.line("Date", r.get("today"));
                p.line("Customers", r.get("customers"));
                p.line("Active policies", r.get("activePolicies"));
                p.line("In-force premium", r.get("inForcePremium"));
                p.line("Pending referrals", r.get("pendingReferrals"));
                p.line("Open claims", r.get("openClaims"));
                p.line("Fraud flags", r.get("fraudFlags"));
                p.line("Payments to approve", r.get("pendingPayments"));
                p.line("Overdue invoices", r.get("overdueInvoices"));
                p.line("Receivable", r.get("receivable"));
                p.line("My open tasks", r.get("myOpenTasks"));
                p.line("My unread notices", r.get("myUnread"));
                p.line("Failed jobs", r.get("failedJobs"));
                p.action("Refresh", new Action() {
                    public void run() {
                        show(back);
                    }
                });
                p.open();
            }
        });
    }
}
