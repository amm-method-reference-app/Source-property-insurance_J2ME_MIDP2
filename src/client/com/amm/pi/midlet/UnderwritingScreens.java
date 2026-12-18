package com.amm.pi.midlet;

import javax.microedition.lcdui.Displayable;

import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Referral queue, moratoria, rating tables and reinsurance on a policy. */
final class UnderwritingScreens {
    private static final String[] REFERRAL_STATUS = {"PENDING", "APPROVED", "REJECTED", ""};
    private static final String[] REFERRAL_LABELS = {"PENDING", "APPROVED", "REJECTED", "Any"};
    private static final String[] DECISIONS = {"APPROVED", "REJECTED"};

    private UnderwritingScreens() {
    }

    static void menu() {
        MenuScreen m = new MenuScreen("Underwriting", Ui.last);
        final Displayable self = m;
        m.item("Referral queue", "UW_REVIEW", new Action() {
            public void run() {
                queue(self);
            }
        });
        m.item("Moratoria", "POLICY_VIEW", new Action() {
            public void run() {
                moratoria(self);
            }
        });
        m.item("Rating tables", "POLICY_VIEW", new Action() {
            public void run() {
                rating(self);
            }
        });
        m.item("Reinsurance (all treaties)", "REINS_VIEW", new Action() {
            public void run() {
                reinsurance("", self);
            }
        });
        m.open();
    }

    static void queue(final Displayable back) {
        FormScreen f = new FormScreen("Referrals", "uw.queue", "Show", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                ListScreen l = new ListScreen("Referrals", form, r.rows("referrals"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " " + Ui.cents(x, 8) + " [" + Ui.cell(x, 5) + "] " + Ui.cell(x, 4);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        referral(row, Ui.last);
                    }
                });
                l.open();
            }
        });
        f.choice("status", "Status", REFERRAL_STATUS, REFERRAL_LABELS, "PENDING");
        f.open();
    }

    private static void referral(final String[] row, final Displayable back) {
        Page p = new Page("Referral " + Ui.cell(row, 2), back);
        p.line("Policy", Ui.cell(row, 2) + " (" + Ui.cell(row, 3) + ")");
        p.line("Premium", Ui.cents(row, 8));
        p.line("Reason", Ui.cell(row, 4));
        p.line("Status", Ui.cell(row, 5));
        p.line("Requested", Ui.cell(row, 6) + " " + Ui.cell(row, 7));
        final Displayable here = p;
        if ("PENDING".equals(Ui.cell(row, 5)) && Who.has("UW_REVIEW")) {
            p.action("Decide", new Action() {
                public void run() {
                    FormScreen f = new FormScreen("Decision", "uw.decide", "Decide", here, new FormDone() {
                        public void done(FormScreen form, Request sent, Response r) {
                            Ui.notice("Decision recorded", new Action() {
                                public void run() {
                                    queue(Ui.home);
                                }
                            });
                        }
                    });
                    f.fixed("id", Ui.cell(row, 0));
                    f.choice("decision", "Decision", DECISIONS);
                    f.text("note", "Note", "", 150, true);
                    f.open();
                }
            });
        }
        p.action("Open policy", new Action() {
            public void run() {
                PolicyScreens.detail(Ui.cell(row, 1), here);
            }
        });
        p.open();
    }

    static void moratoria(final Displayable back) {
        Api.call(new Request("uw.moratoria"), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Moratoria", back, r.rows("moratoria"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + "* " + Ui.cell(x, 3) + " to " + Ui.cell(x, 4) + " "
                                + ("Y".equals(Ui.cell(x, 6)) ? "ACTIVE" : "off") + " " + Ui.cell(x, 5);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        if (Who.has("UW_ADMIN")) {
                            editMoratorium(row, Ui.last);
                        }
                    }
                });
                if (Who.has("UW_ADMIN")) {
                    l.action("New moratorium", new Action() {
                        public void run() {
                            editMoratorium(null, Ui.last);
                        }
                    });
                }
                l.open();
            }
        });
    }

    private static void editMoratorium(String[] row, final Displayable back) {
        final boolean isNew = row == null;
        FormScreen f = new FormScreen(isNew ? "New moratorium" : "Edit moratorium", "uw.moratorium.save", "Save", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Moratorium saved", new Action() {
                    public void run() {
                        moratoria(Ui.home);
                    }
                });
            }
        });
        if (!isNew) {
            f.fixed("id", Ui.cell(row, 0));
        }
        f.text("state", "State", isNew ? "" : Ui.cell(row, 1), 2, true);
        f.text("zipPrefix", "ZIP prefix", isNew ? "" : Ui.cell(row, 2), 5, true);
        f.date("from", "From", isNew ? Ui.today() : Ui.cell(row, 3), true);
        f.date("to", "To", isNew ? "" : Ui.cell(row, 4), true);
        f.text("reason", "Reason", isNew ? "" : Ui.cell(row, 5), 100, true);
        f.choice("active", "Active", Ui.YN, Ui.YES_NO_LABELS, isNew ? "Y" : Ui.cell(row, 6));
        f.open();
    }

    static void rating(final Displayable back) {
        Api.call(new Request("uw.rating"), new Reply() {
            void ok(final Response r) {
                Page p = new Page("Rating tables", back);
                p.heading("Base rates per 1,000");
                p.table(r.rows("base"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " " + Ui.cell(x, 1) + " " + Ui.cell(x, 2);
                    }
                }, "None");
                p.heading("Factors (basis points)");
                p.table(r.rows("factors"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " " + Ui.cell(x, 1) + " = " + Ui.cell(x, 2);
                    }
                }, "None");
                final Displayable here = p;
                if (Who.has("UW_ADMIN")) {
                    p.action("Change base rate", new Action() {
                        public void run() {
                            ListScreen l = new ListScreen("Which coverage?", here, r.rows("base"), new RowFormat() {
                                public String format(String[] x) {
                                    return Ui.cell(x, 0) + " " + Ui.cell(x, 1);
                                }
                            }, new RowAction() {
                                public void pick(String[] row) {
                                    FormScreen f = new FormScreen("Base rate " + Ui.cell(row, 0), "uw.rating.base", "Save", Ui.last,
                                            savedThenRating("Base rate saved"));
                                    f.fixed("code", Ui.cell(row, 0));
                                    f.number("rate", "Rate per 1,000 (1-100000)", Ui.cell(row, 1), 6, true);
                                    f.open();
                                }
                            });
                            l.open();
                        }
                    });
                    p.action("Change factor", new Action() {
                        public void run() {
                            ListScreen l = new ListScreen("Which factor?", here, r.rows("factors"), new RowFormat() {
                                public String format(String[] x) {
                                    return Ui.cell(x, 0) + " " + Ui.cell(x, 1) + " " + Ui.cell(x, 2);
                                }
                            }, new RowAction() {
                                public void pick(String[] row) {
                                    FormScreen f = new FormScreen("Factor " + Ui.cell(row, 1), "uw.rating.factor", "Save", Ui.last,
                                            savedThenRating("Factor saved"));
                                    f.fixed("type", Ui.cell(row, 0));
                                    f.fixed("key", Ui.cell(row, 1));
                                    f.number("bp", "Basis points", Ui.cell(row, 2), 6, true);
                                    f.open();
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

    private static FormDone savedThenRating(final String message) {
        return new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice(message, new Action() {
                    public void run() {
                        rating(Ui.home);
                    }
                });
            }
        };
    }

    static void reinsurance(String policyId, final Displayable back) {
        Request req = new Request("uw.reinsurance");
        if (policyId.length() > 0) {
            req.put("policyId", policyId);
        }
        Api.call(req, new Reply() {
            void ok(Response r) {
                Page p = new Page("Reinsurance", back);
                p.heading("Treaties");
                p.table(r.rows("treaties"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 3) + " cede " + BillingScreens.bp(Ui.cell(x, 4)) + " " + Ui.cell(x, 9);
                    }
                }, "None");
                p.heading("Cessions");
                p.table(r.rows("cessions"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " premium " + Ui.cents(x, 1) + " limit " + Ui.cents(x, 2) + " " + Ui.cell(x, 3);
                    }
                }, "None for this policy");
                p.open();
            }
        });
    }
}
