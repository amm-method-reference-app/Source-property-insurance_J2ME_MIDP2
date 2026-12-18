package com.amm.pi.midlet;

import javax.microedition.lcdui.Displayable;

import com.amm.pi.wire.Money;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Claims: search, first notice of loss, detail, reserves, payments, approvals, fraud review and subrogation. */
final class ClaimScreens {
    private static final String[] STATUS_CHANGES = {"INVESTIGATING", "APPROVED", "DENIED", "SETTLED", "CLOSED", "REOPENED"};
    private static final String[] STATUS_FILTER = {"", "OPEN", "INVESTIGATING", "APPROVED", "DENIED", "SETTLED", "CLOSED", "REOPENED"};
    private static final String[] STATUS_FILTER_LABELS = {"Any", "OPEN", "INVESTIGATING", "APPROVED", "DENIED", "SETTLED",
        "CLOSED", "REOPENED"};
    private static final String[] FRAUD_DECISIONS = {"CLEARED", "CONFIRMED", "SIU"};

    /** The claim whose page is open; forms return to a refreshed copy of it. */
    private static String currentClaim = "";

    private ClaimScreens() {
    }

    static void menu() {
        MenuScreen m = new MenuScreen("Claims", Ui.last);
        final Displayable self = m;
        m.item("Search claims", "CLAIM_VIEW", new Action() {
            public void run() {
                search(self);
            }
        });
        m.item("Report a loss (find policy)", "CLAIM_EDIT", new Action() {
            public void run() {
                PolicyScreens.search(self);
            }
        });
        m.item("Payments awaiting approval", "CLAIM_APPROVE", new Action() {
            public void run() {
                approvals(self);
            }
        });
        m.open();
    }

    static void search(final Displayable back) {
        FormScreen f = new FormScreen("Find claim", "claim.search", "Search", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                ListScreen l = new ListScreen("Claims", form, r.rows("claims"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 4) + " [" + Ui.cell(x, 5) + "] " + Ui.cell(x, 3) + " est " + Ui.cents(x, 6)
                                + ("Y".equals(Ui.cell(x, 8)) || "FLAGGED".equals(Ui.cell(x, 8)) ? " FRAUD?" : "");
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        detail(Ui.cell(row, 0), Ui.last);
                    }
                });
                l.open();
                if ("Y".equals(r.get("truncated"))) {
                    Ui.alert("Claims", "More matches exist than are shown. Narrow the search.", false, l);
                }
            }
        });
        f.text("q", "Claim, policy or name", "", 40, false);
        f.choice("status", "Status", STATUS_FILTER, STATUS_FILTER_LABELS, null);
        f.choice("mine", "Only my claims", Ui.YN, Ui.YES_NO_LABELS, "N");
        f.choice("flagged", "Only fraud flagged", Ui.YN, Ui.YES_NO_LABELS, "N");
        f.fixed("limit", "25");
        f.open();
    }

    /** Called from a customer page: choose which policy the loss is on. */
    static void fnol(Response customer, final Displayable back) {
        if (customer.rowCount("policies") == 0) {
            Ui.alert("Report loss", "This customer has no policy.", true, back);
            return;
        }
        ListScreen l = new ListScreen("Which policy?", back, customer.rows("policies"), new RowFormat() {
            public String format(String[] x) {
                return Ui.cell(x, 1) + " " + Ui.cell(x, 2);
            }
        }, new RowAction() {
            public void pick(String[] row) {
                fnolFor(Ui.cell(row, 0), Ui.cell(row, 1), Ui.last);
            }
        });
        l.open();
    }

    static void fnolFor(String policyId, String policyNo, final Displayable back) {
        FormScreen f = new FormScreen("Loss on " + policyNo, "claim.fnol", "Report", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                String extra = "OPEN".equals(r.get("status")) ? "" : " (" + r.get("status") + ")";
                if (r.get("fraudStatus").length() > 0 && !"NONE".equals(r.get("fraudStatus")) && !"CLEAR".equals(r.get("fraudStatus"))) {
                    extra += " fraud: " + r.get("fraudStatus");
                }
                final String id = r.get("id");
                Ui.notice("Claim " + r.get("no") + " opened" + extra, new Action() {
                    public void run() {
                        detail(id, Ui.home);
                    }
                });
            }
        });
        f.fixed("policyId", policyId);
        f.date("lossDate", "Date of loss", Ui.today(), true);
        f.choice("lossType", "Type of loss", Ui.LOSS_TYPES);
        f.text("description", "What happened", "", 300, true);
        f.money("estimate", "Estimated loss", "", true);
        f.open();
    }

    static void detail(final String id, final Displayable back) {
        Api.call(new Request("claim.get").put("id", id), new Reply() {
            void ok(final Response r) {
                final Page p = new Page("Claim " + r.get("no"), back);
                p.line("Status", r.get("status"));
                p.line("Policy", r.get("policyNo"));
                p.line("Insured", r.get("first") + " " + r.get("last"));
                p.line("Loss", r.get("lossType") + " on " + r.get("lossDate") + " (reported " + r.get("reportedDate") + ")");
                p.line("What happened", r.get("description"));
                p.line("Adjuster", r.get("adjuster"));
                p.line("Estimate", Money.format(r.get("estimate")));
                p.line("Reserve", Money.format(r.get("reserve")));
                p.line("Paid", Money.format(r.get("paid")));
                p.line("Recovered", Money.format(r.get("recovered")));
                p.line("Fraud", r.get("fraudStatus") + " (score " + r.get("fraudScore") + ")");
                if (r.get("closedDate").length() > 0) {
                    p.line("Closed", r.get("closedDate"));
                }
                p.heading("Reserves");
                p.table(r.rows("reserves"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.clip(Ui.cell(x, 0), 10) + " " + Ui.cell(x, 2) + " " + Ui.cents(x, 3) + " -> " + Ui.cents(x, 4) + " " + Ui.cell(x, 5);
                    }
                }, "None");
                p.heading("Payments");
                p.table(r.rows("payments"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " " + Ui.cents(x, 4) + " " + Ui.cell(x, 5);
                    }
                }, "None");
                p.heading("Subrogation");
                p.table(r.rows("subrogation"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " demand " + Ui.cents(x, 2) + " recovered " + Ui.cents(x, 3) + " " + Ui.cell(x, 4);
                    }
                }, "None");
                p.heading("Activity");
                p.table(r.rows("activity"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.clip(Ui.cell(x, 0), 10) + " " + Ui.cell(x, 1) + " " + Ui.cell(x, 2) + ": " + Ui.cell(x, 3);
                    }
                }, "None");
                actions(p, id, r);
                p.open();
            }
        });
    }

    private static void actions(final Page p, final String id, final Response r) {
        currentClaim = id;
        final Displayable here = p;
        if (Who.has("CLAIM_EDIT")) {
            p.action("Add note", new Action() {
                public void run() {
                    form("Add note", "claim.note", "Save", id, here).text("note", "Note", "", 200, true).open();
                }
            });
            p.action("Assign adjuster", new Action() {
                public void run() {
                    form("Assign adjuster", "claim.assign", "Assign", id, here).text("adjuster", "Adjuster user name", "", 30, true).open();
                }
            });
        }
        if (Who.has("CLAIM_RESERVE")) {
            p.action("Change reserve", new Action() {
                public void run() {
                    form("Change reserve", "claim.reserve", "Apply", id, here)
                            .choice("category", "Category", Ui.CATEGORIES)
                            .money("change", "Change (negative lowers)", "", true)
                            .text("reason", "Reason", "", 100, true).open();
                }
            });
        }
        if (Who.has("CLAIM_PAY")) {
            p.action("Request payment", new Action() {
                public void run() {
                    form("Request payment", "claim.pay", "Request", id, here)
                            .choice("category", "Category", Ui.CATEGORIES)
                            .text("payee", "Payee", "", 80, true)
                            .money("amount", "Amount", "", true)
                            .text("memo", "Memo", "", 100, true).open();
                }
            });
        }
        if (Who.has("CLAIM_EDIT") || Who.has("CLAIM_CLOSE")) {
            p.action("Change status", new Action() {
                public void run() {
                    form("Change status", "claim.status", "Apply", id, here)
                            .choice("status", "New status", STATUS_CHANGES)
                            .text("note", "Note", "", 150, true).open();
                }
            });
        }
        if (Who.has("FRAUD_REVIEW")) {
            p.action("Score fraud risk", new Action() {
                public void run() {
                    Api.call(new Request("claim.fraud.score").put("id", id), new Reply() {
                        void ok(Response s) {
                            Ui.notice("Score " + s.get("score") + ", status " + s.get("fraudStatus"), new Action() {
                                public void run() {
                                    detail(id, Ui.home);
                                }
                            });
                        }
                    });
                }
            });
            p.action("Fraud decision", new Action() {
                public void run() {
                    form("Fraud decision", "claim.fraud.decide", "Decide", id, here)
                            .choice("decision", "Decision", FRAUD_DECISIONS)
                            .text("note", "Note", "", 150, true).open();
                }
            });
        }
        if (Who.has("SUBRO_MANAGE")) {
            p.action("Open subrogation", new Action() {
                public void run() {
                    form("Open subrogation", "claim.subro.open", "Open", id, here)
                            .text("party", "Responsible party", "", 80, true)
                            .money("demand", "Demand", "", true).open();
                }
            });
            if (r.rowCount("subrogation") > 0) {
                p.action("Record recovery", new Action() {
                    public void run() {
                        ListScreen l = new ListScreen("Which demand?", here, r.rows("subrogation"), new RowFormat() {
                            public String format(String[] x) {
                                return Ui.cell(x, 1) + " " + Ui.cents(x, 2);
                            }
                        }, new RowAction() {
                            public void pick(String[] row) {
                                form("Record recovery", "claim.subro.recover", "Record", Ui.cell(row, 0), here)
                                        .money("amount", "Amount recovered", "", true).open();
                            }
                        });
                        l.open();
                    }
                });
            }
        }
        p.action("Documents", new Action() {
            public void run() {
                DocumentScreens.forEntity("CLAIM", id, "Claim " + r.get("no"), here);
            }
        });
    }

    /** A form that sends {@code op} with the claim (or sub-record) id and returns to a refreshed claim page. */
    private static FormScreen form(String title, String op, String send, final String id, final Displayable back) {
        final String claim = currentClaim;
        FormScreen f = new FormScreen(title, op, send, back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Done", new Action() {
                    public void run() {
                        detail(claim, Ui.home);
                    }
                });
            }
        });
        f.fixed("id", id);
        return f;
    }

    static void approvals(final Displayable back) {
        Api.call(new Request("claim.payments"), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Awaiting approval", back, r.rows("payments"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " " + Ui.cents(x, 4) + " by " + Ui.cell(x, 5);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        decide(Ui.cell(row, 0), Ui.cell(row, 1), Ui.cell(row, 2), Ui.cents(row, 4), Ui.last);
                    }
                });
                l.open();
            }
        });
    }

    private static void decide(final String paymentId, String claimNo, String payee, String amount, final Displayable back) {
        final Page p = new Page("Payment " + claimNo, back);
        p.line("Claim", claimNo);
        p.line("Payee", payee);
        p.line("Amount", amount);
        p.action("Approve", new Action() {
            public void run() {
                send(paymentId, "APPROVE", back);
            }
        });
        p.action("Reject", new Action() {
            public void run() {
                send(paymentId, "REJECT", back);
            }
        });
        p.open();
    }

    private static void send(String paymentId, final String decision, final Displayable back) {
        Api.call(new Request("claim.payment.decide").put("id", paymentId).put("decision", decision), new Reply() {
            void ok(Response r) {
                Ui.notice("Payment " + ("APPROVE".equals(decision) ? "approved" : "rejected"), new Action() {
                    public void run() {
                        approvals(Ui.home);
                    }
                });
            }
        });
    }
}
