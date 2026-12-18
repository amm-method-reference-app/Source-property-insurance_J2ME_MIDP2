package com.amm.pi.midlet;

import javax.microedition.lcdui.Displayable;

import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Tasks, diary entries and notifications. These need no special permission: each user sees their own. */
final class WorkScreens {
    private static final String[] KINDS = {"TASK", "DIARY"};

    private WorkScreens() {
    }

    static void menu() {
        MenuScreen m = new MenuScreen("Tasks & notices", Ui.last);
        final Displayable self = m;
        m.item("My open tasks", null, new Action() {
            public void run() {
                tasks(self, "OPEN", "N");
            }
        });
        m.item("All my tasks", null, new Action() {
            public void run() {
                tasks(self, "", "Y");
            }
        });
        m.item("New task or diary entry", null, new Action() {
            public void run() {
                newTask(self);
            }
        });
        m.item("Unread notices", null, new Action() {
            public void run() {
                notices(self, "N");
            }
        });
        m.item("All notices", null, new Action() {
            public void run() {
                notices(self, "Y");
            }
        });
        m.open();
    }

    static void tasks(final Displayable back, String status, String all) {
        Request req = new Request("task.list").put("all", all);
        if (status.length() > 0) {
            req.put("status", status);
        }
        Api.call(req, new Reply() {
            void ok(Response r) {
                String title = "Tasks";
                if (!"0".equals(r.get("overdue")) && r.get("overdue").length() > 0) {
                    title = "Tasks (" + r.get("overdue") + " overdue)";
                }
                ListScreen l = new ListScreen(title, back, r.rows("tasks"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " due " + Ui.cell(x, 3) + " [" + Ui.cell(x, 4) + "]";
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        task(row, Ui.last);
                    }
                });
                l.open();
            }
        });
    }

    private static void task(final String[] row, final Displayable back) {
        Page p = new Page(Ui.cell(row, 1), back);
        p.line("Title", Ui.cell(row, 2));
        p.line("Due", Ui.cell(row, 3));
        p.line("Status", Ui.cell(row, 4));
        p.line("About", Ui.cell(row, 5) + " " + Ui.cell(row, 6));
        p.line("Details", Ui.cell(row, 7));
        if ("OPEN".equals(Ui.cell(row, 4))) {
            p.action("Mark done", new Action() {
                public void run() {
                    Api.call(new Request("task.done").put("id", Ui.cell(row, 0)), new Reply() {
                        void ok(Response r) {
                            Ui.notice("Task completed", new Action() {
                                public void run() {
                                    Ui.show(Ui.home);
                                }
                            });
                        }
                    });
                }
            });
        }
        p.open();
    }

    static void newTask(final Displayable back) {
        FormScreen f = new FormScreen("New task", "task.create", "Create", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Created", new Action() {
                    public void run() {
                        Ui.show(Ui.home);
                    }
                });
            }
        });
        f.choice("kind", "Kind", KINDS);
        f.text("title", "Title", "", 80, true);
        f.text("description", "Details", "", 200, false);
        f.date("due", "Due", Ui.today(), true);
        f.text("assignee", "Assign to (blank = me)", "", 30, false);
        f.choice("entityType", "About", Ui.ENTITIES);
        f.number("entityId", "Record id", "1", 10, true);
        f.open();
    }

    static void notices(final Displayable back, String all) {
        Api.call(new Request("notify.list").put("all", all), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Notices", back, r.rows("notes"), new RowFormat() {
                    public String format(String[] x) {
                        return ("Y".equals(Ui.cell(x, 3)) ? "" : "* ") + Ui.clip(Ui.cell(x, 1), 10) + " " + Ui.cell(x, 2);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        read(Ui.cell(row, 0), Ui.cell(row, 2));
                    }
                });
                l.action("Mark all read", new Action() {
                    public void run() {
                        read("ALL", "All notices marked read");
                    }
                });
                l.open();
            }
        });
    }

    private static void read(String id, final String text) {
        Api.call(new Request("notify.read").put("id", id), new Reply() {
            void ok(Response r) {
                Ui.notice(text, new Action() {
                    public void run() {
                        Ui.show(Ui.home);
                    }
                });
            }
        });
    }
}
