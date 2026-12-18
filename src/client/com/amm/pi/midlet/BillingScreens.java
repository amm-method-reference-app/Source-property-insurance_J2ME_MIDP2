package com.amm.pi.midlet;

import javax.microedition.lcdui.Displayable;

import com.amm.pi.wire.Money;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Billing accounts, payments, refunds, payment plans, commissions and reinsurance. */
final class BillingScreens {
    private static final String[] INVOICE_FILTER = {"", "OPEN", "OVERDUE", "PAID", "VOID"};
    private static final String[] INVOICE_FILTER_LABELS = {"Any", "OPEN", "OVERDUE", "PAID", "VOID"};
    private static final String[] COMMISSION_FILTER = {"", "ACCRUED", "PAID", "REVERSED"};
    private static final String[] COMMISSION_FILTER_LABELS = {"Any", "ACCRUED", "PAID", "REVERSED"};
    private static final String[] PLANS = {"1", "2", "4", "12"};
    private static final String[] PLAN_LABELS = {"Paid in full", "2 payments", "4 payments", "12 payments"};

    private BillingScreens() {
    }

    static void menu() {
        MenuScreen m = new MenuScreen("Billing", Ui.last);
        final Displayable self = m;
        m.item("Invoices", "BILLING_VIEW", new Action() {
            public void run() {
                invoices(self);
            }
        });
        m.item("Account for a policy", "BILLING_VIEW", new Action() {
            public void run() {
                PolicyScreens.search(self);
            }
        });
        m.item("Commissions", "BILLING_VIEW", new Action() {
            public void run() {
                commissions(self);
            }
        });
        m.item("Reinsurance treaties", "REINS_VIEW", new Action() {
            public void run() {
                treaties(self);
            }
        });
        m.item("Reinsurance summary", "REINS_VIEW", new Action() {
            public void run() {
                summary(self);
            }
        });
        m.open();
    }

    static void invoices(final Displayable back) {
        FormScreen f = new FormScreen("Invoices", "billing.invoices", "Show", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                ListScreen l = new ListScreen("Invoices", form, r.rows("invoices"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " due " + Ui.cell(x, 4) + " "
                                + Ui.cents(x, 5) + "/" + Ui.cents(x, 6) + " " + Ui.cell(x, 7);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        payInvoice(row, Ui.last);
                    }
                });
                l.open();
            }
        });
        f.choice("status", "Status", INVOICE_FILTER, INVOICE_FILTER_LABELS, "OPEN");
        f.open();
    }

    private static void payInvoice(String[] row, final Displayable back) {
        if (!Who.has("BILLING_PAY")) {
            Ui.alert("Invoice", Ui.cell(row, 1) + " is " + Ui.cell(row, 7), false, back);
            return;
        }
        FormScreen f = new FormScreen("Pay " + Ui.cell(row, 1), "billing.pay", "Pay", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Payment " + r.get("paymentId") + " recorded; invoice is " + r.get("invoiceStatus"), new Action() {
                    public void run() {
                        Ui.show(Ui.home);
                    }
                });
            }
        });
        f.fixed("invoiceId", Ui.cell(row, 0));
        f.money("amount", "Amount", "", true);
        f.choice("method", "Method", Ui.PAY_METHODS);
        f.text("reference", "Reference", "", 40, true);
        f.open();
    }

    static void account(final String policyId, final Displayable back) {
        Api.call(new Request("billing.account").put("policyId", policyId), new Reply() {
            void ok(final Response r) {
                final Page p = new Page("Billing " + r.get("policyNo"), back);
                p.line("Policy status", r.get("status"));
                p.line("Premium", Money.format(r.get("premium")));
                p.line("Earned", Money.format(r.get("earned")));
                p.line("Payments", r.get("installments"));
                p.line("Net paid", Money.format(r.get("netPaid")));
                p.line("Refundable", Money.format(r.get("refundable")));
                p.line("Balance due", Money.format(r.get("balanceDue")));
                p.heading("Invoices");
                p.table(r.rows("invoices"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " due " + Ui.cell(x, 2) + " " + Ui.cents(x, 3) + " paid " + Ui.cents(x, 4) + " " + Ui.cell(x, 5);
                    }
                }, "None");
                p.heading("Payments");
                p.table(r.rows("payments"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.clip(Ui.cell(x, 1), 10) + " " + Ui.cell(x, 2) + " " + Ui.cents(x, 3) + " " + Ui.cell(x, 4) + " " + Ui.cell(x, 5);
                    }
                }, "None");
                final Displayable here = p;
                if (Who.has("BILLING_PAY") && r.rowCount("invoices") > 0) {
                    p.action("Pay an invoice", new Action() {
                        public void run() {
                            ListScreen l = new ListScreen("Which invoice?", here, r.rows("invoices"), new RowFormat() {
                                public String format(String[] x) {
                                    return Ui.cell(x, 1) + " " + Ui.cents(x, 3) + " " + Ui.cell(x, 5);
                                }
                            }, new RowAction() {
                                public void pick(String[] row) {
                                    payInvoice(row, here);
                                }
                            });
                            l.open();
                        }
                    });
                    p.action("Change payment plan", new Action() {
                        public void run() {
                            FormScreen f = new FormScreen("Payment plan", "billing.plan", "Change", here, new FormDone() {
                                public void done(FormScreen form, Request sent, Response rr) {
                                    Ui.notice("Plan changed to " + rr.get("installments") + " payment(s)", new Action() {
                                        public void run() {
                                            account(policyId, back);
                                        }
                                    });
                                }
                            });
                            f.fixed("policyId", policyId);
                            f.choice("installments", "Payments", PLANS, PLAN_LABELS, "1");
                            f.open();
                        }
                    });
                }
                if (Who.has("BILLING_REFUND") && r.rowCount("invoices") > 0) {
                    p.action("Refund", new Action() {
                        public void run() {
                            ListScreen l = new ListScreen("Refund which invoice?", here, r.rows("invoices"), new RowFormat() {
                                public String format(String[] x) {
                                    return Ui.cell(x, 1) + " paid " + Ui.cents(x, 4);
                                }
                            }, new RowAction() {
                                public void pick(String[] row) {
                                    refund(row, policyId, back, Ui.last);
                                }
                            });
                            l.open();
                        }
                    });
                }
                p.open();
            }
        });
    }

    private static void refund(String[] row, final String policyId, final Displayable root, final Displayable back) {
        FormScreen f = new FormScreen("Refund " + Ui.cell(row, 1), "billing.refund", "Refund", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Refund recorded", new Action() {
                    public void run() {
                        account(policyId, root);
                    }
                });
            }
        });
        f.fixed("invoiceId", Ui.cell(row, 0));
        f.money("amount", "Amount", "", true);
        f.choice("method", "Method", Ui.PAY_METHODS);
        f.text("reason", "Reason", "", 100, true);
        f.open();
    }

    static void commissions(final Displayable back) {
        FormScreen f = new FormScreen("Commissions", "billing.commissions", "Show", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                final String total = Money.format(r.get("total"));
                ListScreen l = new ListScreen("Total " + total, form, r.rows("commissions"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cents(x, 5) + " " + Ui.cell(x, 6);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        payCommission(row, Ui.last);
                    }
                });
                l.open();
            }
        });
        f.choice("status", "Status", COMMISSION_FILTER, COMMISSION_FILTER_LABELS, "ACCRUED");
        f.open();
    }

    private static void payCommission(final String[] row, final Displayable back) {
        if (!Who.has("BILLING_APPROVE") || !"ACCRUED".equals(Ui.cell(row, 6))) {
            Ui.alert("Commission", Ui.cell(row, 1) + " " + Ui.cell(row, 6), false, back);
            return;
        }
        Ui.confirm("Pay commission of " + Ui.cents(row, 5) + " to " + Ui.cell(row, 2) + "?", back, new Action() {
            public void run() {
                Api.call(new Request("billing.commission.pay").put("id", Ui.cell(row, 0)), new Reply() {
                    void ok(Response r) {
                        Ui.notice("Commission paid", new Action() {
                            public void run() {
                                Ui.show(Ui.home);
                            }
                        });
                    }
                });
            }
        });
    }

    static void treaties(final Displayable back) {
        Api.call(new Request("reins.treaties"), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Treaties", back, r.rows("treaties"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " cede " + bp(Ui.cell(x, 4)) + " retain "
                                + Ui.cents(x, 5) + " limit " + Ui.cents(x, 6) + " " + Ui.cell(x, 9);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        if (Who.has("REINS_ADMIN")) {
                            editTreaty(row, Ui.last);
                        }
                    }
                });
                if (Who.has("REINS_ADMIN")) {
                    l.action("New treaty", new Action() {
                        public void run() {
                            editTreaty(null, Ui.last);
                        }
                    });
                }
                l.open();
            }
        });
    }

    static String bp(String basisPoints) {
        try {
            long v = Long.parseLong(basisPoints);
            return (v / 100) + "." + Ui.pad2((int) (v % 100)) + "%";
        } catch (NumberFormatException e) {
            return basisPoints;
        }
    }

    private static void editTreaty(String[] row, final Displayable back) {
        final boolean isNew = row == null;
        FormScreen f = new FormScreen(isNew ? "New treaty" : "Edit treaty", "reins.treaty.save", "Save", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Treaty saved", new Action() {
                    public void run() {
                        treaties(Ui.home);
                    }
                });
            }
        });
        if (!isNew) {
            f.fixed("id", Ui.cell(row, 0));
        }
        f.text("code", "Code", isNew ? "" : Ui.cell(row, 1), 20, true);
        f.text("name", "Name", isNew ? "" : Ui.cell(row, 2), 60, true);
        f.choice("type", "Type", new String[] {"QUOTA_SHARE", "SURPLUS"}, null, isNew ? null : Ui.cell(row, 3));
        f.number("cessionBp", "Cession (basis points)", isNew ? "" : Ui.cell(row, 4), 5, true);
        f.money("retention", "Retention", isNew ? "" : plain(Ui.cell(row, 5)), true);
        f.money("limit", "Limit", isNew ? "" : plain(Ui.cell(row, 6)), true);
        f.date("from", "From", isNew ? Ui.today() : Ui.cell(row, 7), true);
        f.date("to", "To", isNew ? "" : Ui.cell(row, 8), true);
        f.choice("status", "Status", new String[] {"ACTIVE", "INACTIVE"}, null, isNew ? null : Ui.cell(row, 9));
        f.open();
    }

    /** Cents text to an editable dollar string without grouping commas. */
    private static String plain(String cents) {
        String f = Money.format(cents);
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < f.length(); i++) {
            if (f.charAt(i) != ',') {
                b.append(f.charAt(i));
            }
        }
        return b.toString();
    }

    static void summary(final Displayable back) {
        Api.call(new Request("reins.summary"), new Reply() {
            void ok(Response r) {
                Page p = new Page("Reinsurance", back);
                p.line("Generated", r.get("generated"));
                p.table(r.rows("summary"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " " + Ui.cell(x, 1) + ": " + Ui.cell(x, 2) + " cessions, premium " + Ui.cents(x, 3)
                                + ", limit " + Ui.cents(x, 4);
                    }
                }, "No cessions yet");
                p.open();
            }
        });
    }
}
