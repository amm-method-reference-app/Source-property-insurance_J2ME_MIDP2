package com.amm.pi.midlet;

import javax.microedition.lcdui.Displayable;

import com.amm.pi.wire.Money;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Policy search and detail, quote worksheet, bind, endorse, cancel, reinstate and renew. */
final class PolicyScreens {
    private static final String[] DEDUCTIBLES = {"50000", "100000", "250000", "500000"};
    private static final String[] DEDUCTIBLE_LABELS = {"$500", "$1,000", "$2,500", "$5,000"};
    private static final String[] TERMS = {"12", "6"};
    private static final String[] TERM_LABELS = {"12 months", "6 months"};
    private static final String[] PLANS = {"1", "2", "4", "12"};
    private static final String[] PLAN_LABELS = {"Paid in full", "2 payments", "4 payments", "12 payments"};

    private PolicyScreens() {
    }

    static void menu() {
        MenuScreen m = new MenuScreen("Policies", Ui.last);
        final Displayable self = m;
        m.item("Search policies", "POLICY_VIEW", new Action() {
            public void run() {
                search(self);
            }
        });
        m.item("New quote (find customer)", "POLICY_QUOTE", new Action() {
            public void run() {
                CustomerScreens.search(self);
            }
        });
        m.open();
    }

    static void search(final Displayable back) {
        FormScreen f = new FormScreen("Find policy", "policy.search", "Search", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                ListScreen l = new ListScreen("Policies", form, r.rows("policies"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " [" + Ui.cell(x, 4) + "] " + Ui.cents(x, 7);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        detail(Ui.cell(row, 0), Ui.last);
                    }
                });
                l.open();
                if ("Y".equals(r.get("truncated"))) {
                    Ui.alert("Policies", "More matches exist than are shown. Narrow the search.", false, l);
                }
            }
        });
        f.text("q", "Policy no. or name", "", 40, false);
        f.choice("status", "Status", Ui.BLANK_THEN_POLICY, new String[] {"Any", "QUOTE", "REFERRED", "DECLINED", "ACTIVE",
                "CANCELLED", "EXPIRED"}, null);
        f.fixed("limit", "25");
        f.open();
    }

    static void detail(final String id, final Displayable back) {
        Api.call(new Request("policy.get").put("id", id), new Reply() {
            void ok(final Response r) {
                final Page p = new Page("Policy " + r.get("no"), back);
                final String status = r.get("status");
                p.line("Status", status);
                p.line("Insured", r.get("first") + " " + r.get("last"));
                p.line("Property", r.get("address") + ", " + r.get("city") + " " + r.get("state") + " " + r.get("zip"));
                p.line("Term", r.get("effective") + " to " + r.get("expiry") + " (" + r.get("termMonths") + " mo)");
                p.line("Deductible", Money.format(r.get("deductible")));
                p.line("Premium", Money.format(r.get("premium")));
                p.line("Earned", Money.format(r.get("earned")));
                p.line("Payments", r.get("installments"));
                if (r.get("cancelDate").length() > 0) {
                    p.line("Cancelled", r.get("cancelDate") + " " + r.get("cancelReason"));
                }
                p.heading("Coverages");
                p.table(r.rows("coverages"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " limit " + Ui.cents(x, 1) + " premium " + Ui.cents(x, 2);
                    }
                }, "None");
                p.heading("Endorsements");
                p.table(r.rows("endorsements"), new RowFormat() {
                    public String format(String[] x) {
                        return "#" + Ui.cell(x, 0) + " " + Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " change " + Ui.cents(x, 3);
                    }
                }, "None");
                p.heading("Invoices");
                p.table(r.rows("invoices"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " due " + Ui.cell(x, 2) + " " + Ui.cents(x, 3) + " paid " + Ui.cents(x, 4) + " " + Ui.cell(x, 5);
                    }
                }, "None");
                p.heading("Claims");
                p.table(r.rows("claims"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3);
                    }
                }, "None");
                p.heading("History");
                p.table(r.rows("history"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.clip(Ui.cell(x, 0), 10) + " " + Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3);
                    }
                }, "None");
                actions(p, id, r, status);
                p.open();
            }
        });
    }

    private static void actions(final Page p, final String id, final Response r, final String status) {
        final Displayable here = p;
        if ("QUOTE".equals(status) && Who.has("POLICY_BIND")) {
            p.action("Bind policy", new Action() {
                public void run() {
                    Ui.confirm("Bind policy " + r.get("no") + " for " + Money.format(r.get("premium")) + "?", here, new Action() {
                        public void run() {
                            simple(new Request("policy.bind").put("id", id), "Policy bound", id, here);
                        }
                    });
                }
            });
        }
        if ("ACTIVE".equals(status)) {
            if (Who.has("POLICY_ENDORSE")) {
                p.action("Endorse", new Action() {
                    public void run() {
                        endorse(id, r, here);
                    }
                });
            }
            if (Who.has("POLICY_CANCEL")) {
                p.action("Cancel policy", new Action() {
                    public void run() {
                        cancel(id, here);
                    }
                });
            }
            if (Who.has("BILLING_VIEW")) {
                p.action("Billing", new Action() {
                    public void run() {
                        BillingScreens.account(id, here);
                    }
                });
            }
            if (Who.has("CLAIM_EDIT")) {
                p.action("Report loss", new Action() {
                    public void run() {
                        ClaimScreens.fnolFor(id, r.get("no"), here);
                    }
                });
            }
        }
        if ("CANCELLED".equals(status) && Who.has("POLICY_CANCEL")) {
            p.action("Reinstate", new Action() {
                public void run() {
                    Ui.confirm("Reinstate policy " + r.get("no") + "?", here, new Action() {
                        public void run() {
                            simple(new Request("policy.reinstate").put("id", id), "Policy reinstated", id, here);
                        }
                    });
                }
            });
        }
        if (("ACTIVE".equals(status) || "EXPIRED".equals(status)) && Who.has("POLICY_BIND")) {
            p.action("Renew", new Action() {
                public void run() {
                    Api.call(new Request("policy.renew").put("id", id), new Reply() {
                        void ok(final Response rr) {
                            Ui.notice("Renewal " + rr.get("no") + " created (" + rr.get("status") + ")", new Action() {
                                public void run() {
                                    detail(rr.get("id"), here);
                                }
                            });
                        }
                    });
                }
            });
        }
        if (Who.has("REINS_VIEW")) {
            p.action("Reinsurance", new Action() {
                public void run() {
                    UnderwritingScreens.reinsurance(id, here);
                }
            });
        }
        p.action("Documents", new Action() {
            public void run() {
                DocumentScreens.forEntity("POLICY", id, "Policy " + r.get("no"), here);
            }
        });
    }

    private static void simple(Request req, final String done, final String id, final Displayable back) {
        Api.call(req, new Reply() {
            void ok(Response r) {
                Ui.notice(done, new Action() {
                    public void run() {
                        detail(id, back);
                    }
                });
            }
        });
    }

    private static void endorse(final String id, Response policy, final Displayable back) {
        FormScreen f = new FormScreen("Endorse", "policy.endorse", "Apply", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Endorsement applied. Premium change " + Money.format(r.get("premiumChange")), new Action() {
                    public void run() {
                        detail(id, back);
                    }
                });
            }
        });
        f.fixed("id", id);
        f.date("effective", "Effective", Ui.today(), true);
        f.money("dwellingLimit", "New dwelling limit", "", true);
        f.text("description", "Reason", "", 100, true);
        f.open();
    }

    private static void cancel(final String id, final Displayable back) {
        FormScreen f = new FormScreen("Cancel policy", "policy.cancel", "Cancel policy", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Policy cancelled", new Action() {
                    public void run() {
                        detail(id, back);
                    }
                });
            }
        });
        f.fixed("id", id);
        f.date("date", "Cancel date", Ui.today(), true);
        f.text("reason", "Reason", "", 100, true);
        f.open();
    }

    /** Step 1 of a new quote: choose the property, then enter the terms. */
    static void worksheet(final String customerId, Response customer, final Displayable back) {
        if (customer.rowCount("properties") == 0) {
            Ui.alert("New quote", "Add a property to this customer first.", true, back);
            return;
        }
        ListScreen l = new ListScreen("Insure which property?", back, customer.rows("properties"), new RowFormat() {
            public String format(String[] x) {
                return Ui.cell(x, 1) + ", " + Ui.cell(x, 2) + " " + Ui.cell(x, 3);
            }
        }, new RowAction() {
            public void pick(String[] row) {
                terms(customerId, Ui.cell(row, 0), Ui.cell(row, 5), Ui.last);
            }
        });
        l.open();
    }

    private static void terms(final String customerId, final String propertyId, String replacementValue, final Displayable back) {
        FormScreen f = new FormScreen("Quote terms", "policy.worksheet", "Rate", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                showWorksheet(sent, r, form);
            }
        });
        f.fixed("customerId", customerId);
        f.fixed("propertyId", propertyId);
        f.date("effective", "Effective", Ui.today(), true);
        f.choice("termMonths", "Term", TERMS, TERM_LABELS, "12");
        f.choice("deductible", "Deductible", DEDUCTIBLES, DEDUCTIBLE_LABELS, "100000");
        f.money("dwellingLimit", "Dwelling limit", stripGrouping(Money.format(replacementValue)), true);
        f.choice("installments", "Payment plan", PLANS, PLAN_LABELS, "1");
        f.open();
    }

    private static String stripGrouping(String s) {
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != ',') {
                b.append(s.charAt(i));
            }
        }
        return b.toString();
    }

    private static void showWorksheet(final Request sent, Response r, final Displayable back) {
        final Page p = new Page("Rating worksheet", back);
        p.line("Decision", r.get("decision"));
        p.heading("Coverages");
        p.table(r.rows("coverages"), new RowFormat() {
            public String format(String[] x) {
                return Ui.cell(x, 0) + " limit " + Ui.cents(x, 1) + " premium " + Ui.cents(x, 2);
            }
        }, "None");
        p.line("Subtotal", Money.format(r.get("subtotal")));
        p.line("Policy fee", Money.format(r.get("fee")));
        p.line("Tax", Money.format(r.get("tax")));
        p.line("Total premium", Money.format(r.get("premium")));
        p.line("Rating factor (bp)", r.get("factorBp"));
        if (r.rowCount("reasons") > 0) {
            p.heading("Referral reasons");
            p.table(r.rows("reasons"), new RowFormat() {
                public String format(String[] x) {
                    return Ui.cell(x, 0);
                }
            }, "");
        }
        p.action("Save as quote", new Action() {
            public void run() {
                Api.call(Ui.copyOf(sent, "policy.quote"), new Reply() {
                    void ok(final Response q) {
                        Ui.notice("Quote " + q.get("no") + " saved (" + q.get("status") + ")", new Action() {
                            public void run() {
                                detail(q.get("id"), Ui.home);
                            }
                        });
                    }
                });
            }
        });
        p.open();
    }
}
