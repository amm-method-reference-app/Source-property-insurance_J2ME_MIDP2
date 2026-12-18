package com.amm.pi.midlet;

import java.util.Vector;
import javax.microedition.lcdui.ChoiceGroup;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;

import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Users, roles, configuration, lookups, audit, errors, scheduled jobs and system information. */
final class AdminScreens {
    private static final String[] ROLES = {"AGENT", "UNDERWRITER", "ADJUSTER", "CLAIMS_MGR", "BILLING", "BILLING_MGR", "AUDITOR", "ADMIN"};
    private static final String[] USER_STATUS = {"", "ACTIVE", "DISABLED"};
    private static final String[] USER_STATUS_LABELS = {"Unchanged", "ACTIVE", "DISABLED"};
    private static final String[] OUTCOMES = {"", "OK", "DENIED", "FAILED"};
    private static final String[] OUTCOME_LABELS = {"Any", "OK", "DENIED", "FAILED"};

    private AdminScreens() {
    }

    static void menu() {
        MenuScreen m = new MenuScreen("Administration", Ui.last);
        final Displayable self = m;
        m.item("Users", "ADMIN_USERS", new Action() {
            public void run() {
                users(self);
            }
        });
        m.item("Roles and permissions", "ADMIN_USERS", new Action() {
            public void run() {
                roles(self);
            }
        });
        m.item("Configuration", "ADMIN_CONFIG", new Action() {
            public void run() {
                config(self);
            }
        });
        m.item("Lookup lists", "ADMIN_CONFIG", new Action() {
            public void run() {
                lookups(self);
            }
        });
        m.item("Audit trail", "AUDIT_VIEW", new Action() {
            public void run() {
                audit(self);
            }
        });
        m.item("Error log", "AUDIT_VIEW", new Action() {
            public void run() {
                errors(self);
            }
        });
        m.open();
    }

    /** Dashboard-style operations menu: system information and scheduled jobs. */
    static void operations() {
        MenuScreen m = new MenuScreen("Operations", Ui.last);
        final Displayable self = m;
        m.item("System information", "SYS_VIEW", new Action() {
            public void run() {
                info(self);
            }
        });
        m.item("Scheduled jobs", "JOB_VIEW", new Action() {
            public void run() {
                jobs(self);
            }
        });
        m.open();
    }

    static void info(final Displayable back) {
        Api.call(new Request("system.info"), new Reply() {
            void ok(Response r) {
                Page p = new Page("System", back);
                p.line("Application", r.get("application"));
                p.line("Java", r.get("javaVersion"));
                p.line("Database", r.get("database"));
                p.line("Marker", r.get("marker"));
                p.line("Sessions", r.get("sessions"));
                p.line("Uptime (s)", r.get("uptimeSeconds"));
                p.line("Server time", r.get("serverTime"));
                p.line("Errors logged", r.get("errorsLogged"));
                p.open();
            }
        });
    }

    static void users(final Displayable back) {
        FormScreen f = new FormScreen("Find users", "user.list", "Search", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                ListScreen l = new ListScreen("Users", form, r.rows("users"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " [" + Ui.cell(x, 4) + "]"
                                + (Ui.cell(x, 6).length() > 0 ? " locked" : "");
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        user(row, Ui.last);
                    }
                });
                l.action("New user", new Action() {
                    public void run() {
                        newUser(Ui.last);
                    }
                });
                l.open();
            }
        });
        f.text("q", "User name or name", "", 40, false);
        f.open();
    }

    private static void user(final String[] row, final Displayable back) {
        Page p = new Page(Ui.cell(row, 1), back);
        p.line("Name", Ui.cell(row, 2));
        p.line("Role", Ui.cell(row, 3));
        p.line("Status", Ui.cell(row, 4));
        p.line("Failed logins", Ui.cell(row, 5));
        p.line("Locked until", Ui.cell(row, 6));
        p.line("Must change password", Ui.yesNo(Ui.cell(row, 7)));
        p.line("Last login", Ui.cell(row, 8));
        final Displayable here = p;
        p.action("Change", new Action() {
            public void run() {
                FormScreen f = new FormScreen("Change " + Ui.cell(row, 1), "user.update", "Save", here, new FormDone() {
                    public void done(FormScreen form, Request sent, Response r) {
                        Ui.notice("User updated", new Action() {
                            public void run() {
                                users(Ui.home);
                            }
                        });
                    }
                });
                f.fixed("id", Ui.cell(row, 0));
                f.choice("role", "Role", ROLES, null, Ui.cell(row, 3));
                f.choice("status", "Status", USER_STATUS, USER_STATUS_LABELS, null);
                f.text("fullName", "Full name", Ui.cell(row, 2), 60, false);
                f.choice("unlock", "Unlock account", new String[] {"N", "Y"}, Ui.YES_NO_LABELS_NY, "N");
                f.open();
            }
        });
        p.action("Reset password", new Action() {
            public void run() {
                Ui.confirm("Reset the password for " + Ui.cell(row, 1) + "?", here, new Action() {
                    public void run() {
                        Api.call(new Request("user.reset").put("id", Ui.cell(row, 0)), new Reply() {
                            void ok(Response r) {
                                Ui.alert("Temporary password", "Give this to the user once: " + r.get("temporaryPassword")
                                        + "\nThey must change it at first sign-in.", false, here);
                            }
                        });
                    }
                });
            }
        });
        p.open();
    }

    private static void newUser(final Displayable back) {
        FormScreen f = new FormScreen("New user", "user.create", "Create", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                String pw = r.get("temporaryPassword");
                Ui.alert("User created", pw.length() > 0 ? "Temporary password (shown once): " + pw : "User created with the password you set.",
                        false, Ui.home);
            }
        });
        f.text("username", "User name", "", 30, true);
        f.text("fullName", "Full name", "", 60, true);
        f.choice("role", "Role", ROLES);
        f.open();
    }

    static void roles(final Displayable back) {
        Api.call(new Request("role.list"), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Roles", back, r.rows("roles"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " (" + Ui.cell(x, 2) + " permissions, " + Ui.cell(x, 3) + " users) " + Ui.cell(x, 1);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        rolePerms(Ui.cell(row, 0), Ui.last);
                    }
                });
                l.open();
            }
        });
    }

    private static void rolePerms(final String role, final Displayable back) {
        Api.call(new Request("role.perms").put("role", role), new Reply() {
            void ok(final Response r) {
                final Form f = new Form("Role " + role);
                final ChoiceGroup g = new ChoiceGroup("Permissions", ChoiceGroup.MULTIPLE);
                final Vector rows = r.rows("perms");
                for (int i = 0; i < rows.size(); i++) {
                    String[] x = (String[]) rows.elementAt(i);
                    g.append(Ui.cell(x, 0), null);
                    g.setSelectedIndex(i, "Y".equals(Ui.cell(x, 2)));
                }
                f.append(g);
                final Command save = new Command(Who.has("ADMIN_USERS") ? "Save" : "Close", Command.OK, 1);
                f.addCommand(save);
                f.addCommand(Ui.back());
                f.setCommandListener(new CommandListener() {
                    public void commandAction(Command c, Displayable d) {
                        if (c != save) {
                            Ui.show(back);
                            return;
                        }
                        StringBuffer csv = new StringBuffer();
                        for (int i = 0; i < rows.size(); i++) {
                            if (g.isSelected(i)) {
                                if (csv.length() > 0) {
                                    csv.append(',');
                                }
                                csv.append(Ui.cell((String[]) rows.elementAt(i), 0));
                            }
                        }
                        Ui.last = f;
                        Api.call(new Request("role.save").put("role", role).put("perms", csv.toString()), new Reply() {
                            void ok(Response saved) {
                                Ui.notice("Role saved. Users see the change after they sign in again.", new Action() {
                                    public void run() {
                                        roles(Ui.home);
                                    }
                                });
                            }
                        });
                    }
                });
                Ui.show(f);
            }
        });
    }

    static void config(final Displayable back) {
        Api.call(new Request("config.list"), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Configuration", back, r.rows("config"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " = " + Ui.cell(x, 1);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        editConfig(row, Ui.last);
                    }
                });
                l.open();
            }
        });
    }

    private static void editConfig(String[] row, final Displayable back) {
        FormScreen f = new FormScreen(Ui.cell(row, 0), "config.set", "Save", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Saved", new Action() {
                    public void run() {
                        config(Ui.home);
                    }
                });
            }
        });
        f.append(Ui.cell(row, 2));
        f.fixed("key", Ui.cell(row, 0));
        f.text("value", "Value", Ui.cell(row, 1), 20, true);
        f.open();
    }

    static void lookups(final Displayable back) {
        FormScreen f = new FormScreen("Lookup list", "lookup.list", "Show", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                ListScreen l = new ListScreen("Lookups", form, r.rows("lookups"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " " + Ui.cell(x, 1) + " - " + Ui.cell(x, 2);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        editLookup(row, Ui.last);
                    }
                });
                l.action("Add entry", new Action() {
                    public void run() {
                        editLookup(null, Ui.last);
                    }
                });
                l.open();
            }
        });
        f.text("kind", "Kind (blank = all)", "", 30, false);
        f.open();
    }

    private static void editLookup(String[] row, final Displayable back) {
        if (!Who.has("ADMIN_CONFIG")) {
            return;
        }
        final boolean isNew = row == null;
        FormScreen f = new FormScreen(isNew ? "Add lookup" : "Edit lookup", "lookup.save", "Save", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Saved", new Action() {
                    public void run() {
                        lookups(Ui.home);
                    }
                });
            }
        });
        f.text("kind", "Kind", isNew ? "" : Ui.cell(row, 0), 30, true);
        f.text("code", "Code", isNew ? "" : Ui.cell(row, 1), 30, true);
        f.text("label", "Label", isNew ? "" : Ui.cell(row, 2), 60, true);
        if (!isNew) {
            f.choice("delete", "Delete this entry", new String[] {"N", "Y"}, Ui.YES_NO_LABELS_NY, "N");
        }
        f.open();
    }

    static void audit(final Displayable back) {
        FormScreen f = new FormScreen("Audit trail", "audit.search", "Search", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                ListScreen l = new ListScreen("Audit", form, r.rows("audit"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.clip(Ui.cell(x, 1), 16) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " " + Ui.cell(x, 4) + " "
                                + Ui.cell(x, 5) + " " + Ui.cell(x, 6) + " " + Ui.cell(x, 7);
                    }
                }, null);
                l.open();
                if ("Y".equals(r.get("truncated"))) {
                    Ui.alert("Audit", "Only the most recent rows are shown. Narrow the search.", false, l);
                }
            }
        });
        f.text("user", "User", "", 30, false);
        f.text("action", "Action", "", 30, false);
        f.text("entity", "Entity", "", 30, false);
        f.choice("outcome", "Outcome", OUTCOMES, OUTCOME_LABELS, null);
        f.date("from", "From", "", false);
        f.date("to", "To", "", false);
        f.open();
    }

    static void errors(final Displayable back) {
        Api.call(new Request("error.list"), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Errors", back, r.rows("errors"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.clip(Ui.cell(x, 1), 16) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " " + Ui.cell(x, 4);
                    }
                }, null);
                l.open();
            }
        });
    }

    static void jobs(final Displayable back) {
        Api.call(new Request("job.list"), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Jobs", back, r.rows("jobs"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " " + Ui.cell(x, 3) + " (" + Ui.cell(x, 4) + " items) " + Ui.clip(Ui.cell(x, 2), 16);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        job(row, Ui.last);
                    }
                });
                l.open();
            }
        });
    }

    private static void job(final String[] row, final Displayable back) {
        final Page p = new Page(Ui.cell(row, 0), back);
        p.line("Purpose", Ui.cell(row, 1));
        p.line("Last started", Ui.cell(row, 2));
        p.line("Last status", Ui.cell(row, 3));
        p.line("Last processed", Ui.cell(row, 4));
        p.line("Last message", Ui.cell(row, 5));
        final Displayable here = p;
        p.action("History", new Action() {
            public void run() {
                Api.call(new Request("job.history").put("job", Ui.cell(row, 0)), new Reply() {
                    void ok(Response r) {
                        ListScreen l = new ListScreen("Runs", here, r.rows("runs"), new RowFormat() {
                            public String format(String[] x) {
                                return Ui.clip(Ui.cell(x, 2), 16) + " " + Ui.cell(x, 4) + " " + Ui.cell(x, 5) + " items by "
                                        + Ui.cell(x, 7) + " " + Ui.cell(x, 6);
                            }
                        }, null);
                        l.open();
                    }
                });
            }
        });
        if (Who.has("JOB_RUN")) {
            p.action("Run now", new Action() {
                public void run() {
                    Ui.confirm("Run " + Ui.cell(row, 0) + " now?", here, new Action() {
                        public void run() {
                            Api.call(new Request("job.run").put("job", Ui.cell(row, 0)), new Reply() {
                                void ok(Response r) {
                                    Ui.alert("Job finished", r.get("result"), false, Ui.home);
                                }
                            });
                        }
                    });
                }
            });
        }
        p.open();
    }
}
