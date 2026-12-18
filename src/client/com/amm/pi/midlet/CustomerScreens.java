package com.amm.pi.midlet;

import javax.microedition.lcdui.Displayable;

import com.amm.pi.wire.Money;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Customer search, detail, create/edit and property maintenance. */
final class CustomerScreens {
    private CustomerScreens() {
    }

    static void menu() {
        MenuScreen m = new MenuScreen("Customers", Ui.last);
        final Displayable self = m;
        m.item("Search customers", "CUSTOMER_VIEW", new Action() {
            public void run() {
                search(self);
            }
        });
        m.item("New customer", "CUSTOMER_EDIT", new Action() {
            public void run() {
                edit(null, self);
            }
        });
        m.open();
    }

    static void search(final Displayable back) {
        FormScreen f = new FormScreen("Find customer", "customer.search", "Search", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                results(r, form);
            }
        });
        f.text("q", "Name, number or city", "", 40, false);
        f.fixed("limit", "25");
        f.open();
    }

    private static void results(Response r, Displayable back) {
        ListScreen l = new ListScreen("Customers", back, r.rows("customers"), new RowFormat() {
            public String format(String[] x) {
                return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + ", " + Ui.cell(x, 3) + " (" + Ui.cell(x, 4) + " " + Ui.cell(x, 5) + ")"
                        + ("INACTIVE".equals(Ui.cell(x, 6)) ? " [inactive]" : "");
            }
        }, new RowAction() {
            public void pick(String[] row) {
                detail(Ui.cell(row, 0), Ui.last);
            }
        });
        l.open();
        if ("Y".equals(r.get("truncated"))) {
            Ui.alert("Customers", "More matches exist than are shown. Narrow the search.", false, l);
        }
    }

    static void detail(final String id, final Displayable back) {
        Api.call(new Request("customer.get").put("id", id), new Reply() {
            void ok(final Response r) {
                Page p = new Page(r.get("no"), back);
                p.line("Name", r.get("first") + " " + r.get("last"));
                p.line("Born", r.get("dob"));
                p.line("Email", r.get("email"));
                p.line("Phone", r.get("phone"));
                p.line("Address", r.get("address") + ", " + r.get("city") + " " + r.get("state") + " " + r.get("zip"));
                p.line("Status", r.get("status"));
                p.line("Claims", r.get("claimCount"));
                p.heading("Properties");
                p.table(r.rows("properties"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + ", " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " value " + Ui.cents(x, 5);
                    }
                }, "No properties yet");
                p.heading("Policies");
                p.table(r.rows("policies"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " to " + Ui.cell(x, 4) + " prem " + Ui.cents(x, 5);
                    }
                }, "No policies yet");
                final Displayable here = p;
                if (Who.has("CUSTOMER_EDIT")) {
                    p.action("Edit customer", new Action() {
                        public void run() {
                            edit(r, here);
                        }
                    });
                    p.action("Add property", new Action() {
                        public void run() {
                            editProperty(id, null, here);
                        }
                    });
                }
                if (r.rowCount("properties") > 0) {
                    p.action("Open property", new Action() {
                        public void run() {
                            pickProperty(r, here);
                        }
                    });
                }
                if (r.rowCount("policies") > 0) {
                    p.action("Open policy", new Action() {
                        public void run() {
                            ListScreen l = new ListScreen("Policies", here, r.rows("policies"), new RowFormat() {
                                public String format(String[] x) {
                                    return Ui.cell(x, 1) + " " + Ui.cell(x, 2);
                                }
                            }, new RowAction() {
                                public void pick(String[] row) {
                                    PolicyScreens.detail(Ui.cell(row, 0), Ui.last);
                                }
                            });
                            l.open();
                        }
                    });
                }
                if (Who.has("POLICY_QUOTE")) {
                    p.action("New quote", new Action() {
                        public void run() {
                            PolicyScreens.worksheet(id, r, here);
                        }
                    });
                }
                if (Who.has("CLAIM_EDIT")) {
                    p.action("Report loss", new Action() {
                        public void run() {
                            ClaimScreens.fnol(r, here);
                        }
                    });
                }
                p.open();
            }
        });
    }

    private static void pickProperty(Response customer, final Displayable back) {
        ListScreen l = new ListScreen("Properties", back, customer.rows("properties"), new RowFormat() {
            public String format(String[] x) {
                return Ui.cell(x, 1) + ", " + Ui.cell(x, 2);
            }
        }, new RowAction() {
            public void pick(String[] row) {
                property(Ui.cell(row, 0), Ui.last);
            }
        });
        l.open();
    }

    static void edit(final Response existing, final Displayable back) {
        final boolean isNew = existing == null;
        FormScreen f = new FormScreen(isNew ? "New customer" : "Edit customer", isNew ? "customer.create" : "customer.update",
                "Save", back, new FormDone() {
                    public void done(FormScreen form, Request sent, Response r) {
                        final String id = isNew ? r.get("id") : existing.get("id");
                        Ui.notice(isNew ? "Customer " + r.get("no") + " created" : "Customer saved", new Action() {
                            public void run() {
                                detail(id, back);
                            }
                        });
                    }
                });
        if (!isNew) {
            f.fixed("id", existing.get("id"));
        }
        f.text("first", "First name", isNew ? "" : existing.get("first"), 40, true);
        f.text("last", "Last name", isNew ? "" : existing.get("last"), 40, true);
        f.date("dob", "Date of birth", isNew ? "" : existing.get("dob"), true);
        f.email("email", "Email", isNew ? "" : existing.get("email"), true);
        f.phone("phone", "Phone", isNew ? "" : existing.get("phone"), true);
        f.text("address", "Address", isNew ? "" : existing.get("address"), 80, true);
        f.text("city", "City", isNew ? "" : existing.get("city"), 40, true);
        f.text("state", "State (2 letters)", isNew ? "" : existing.get("state"), 2, true);
        f.text("zip", "ZIP", isNew ? "" : existing.get("zip"), 10, true);
        if (!isNew) {
            f.choice("status", "Status", new String[] {"ACTIVE", "INACTIVE"}, null, existing.get("status"));
        }
        f.open();
    }

    static void property(final String id, final Displayable back) {
        Api.call(new Request("property.get").put("id", id), new Reply() {
            void ok(final Response r) {
                Page p = new Page("Property " + r.get("id"), back);
                p.line("Address", r.get("address") + ", " + r.get("city") + " " + r.get("state") + " " + r.get("zip"));
                p.line("Construction", r.get("construction"));
                p.line("Year built", r.get("yearBuilt"));
                p.line("Square feet", r.get("squareFeet"));
                p.line("Roof", r.get("roof"));
                p.line("Occupancy", r.get("occupancy"));
                p.line("Protection class", r.get("protectionClass"));
                p.line("Alarm", Ui.yesNo(r.get("alarm")));
                p.line("Flood zone", r.get("floodZone"));
                p.line("Replacement value", Money.format(r.get("value")));
                p.line("Status", r.get("status"));
                final Displayable here = p;
                if (Who.has("CUSTOMER_EDIT")) {
                    p.action("Edit property", new Action() {
                        public void run() {
                            editProperty(r.get("customerId"), r, here);
                        }
                    });
                }
                if (Who.has("POLICY_VIEW")) {
                    p.action("History", new Action() {
                        public void run() {
                            history(id, here);
                        }
                    });
                }
                p.open();
            }
        });
    }

    private static void history(String id, final Displayable back) {
        Api.call(new Request("property.history").put("id", id), new Reply() {
            void ok(Response r) {
                Page p = new Page("Property history", back);
                p.heading("Policies");
                p.table(r.rows("policies"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " to " + Ui.cell(x, 4) + " prem " + Ui.cents(x, 5);
                    }
                }, "None");
                p.heading("Claims");
                p.table(r.rows("claims"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " on " + Ui.cell(x, 3) + " " + Ui.cell(x, 4) + " paid " + Ui.cents(x, 5);
                    }
                }, "None");
                p.open();
            }
        });
    }

    static void editProperty(final String customerId, final Response existing, final Displayable back) {
        final boolean isNew = existing == null;
        FormScreen f = new FormScreen(isNew ? "Add property" : "Edit property", isNew ? "property.create" : "property.update",
                "Save", back, new FormDone() {
                    public void done(FormScreen form, Request sent, Response r) {
                        Ui.notice("Property saved", new Action() {
                            public void run() {
                                detail(customerId, Ui.home);
                            }
                        });
                    }
                });
        if (isNew) {
            f.fixed("customerId", customerId);
        } else {
            f.fixed("id", existing.get("id"));
        }
        f.text("address", "Address", isNew ? "" : existing.get("address"), 80, true);
        f.text("city", "City", isNew ? "" : existing.get("city"), 40, true);
        f.text("state", "State (2 letters)", isNew ? "" : existing.get("state"), 2, true);
        f.text("zip", "ZIP", isNew ? "" : existing.get("zip"), 10, true);
        f.choice("construction", "Construction", Ui.CONSTRUCTIONS, null, isNew ? null : existing.get("construction"));
        f.number("yearBuilt", "Year built", isNew ? "" : existing.get("yearBuilt"), 4, true);
        f.number("squareFeet", "Square feet", isNew ? "" : existing.get("squareFeet"), 5, true);
        f.choice("roof", "Roof", Ui.ROOFS, null, isNew ? null : existing.get("roof"));
        f.choice("occupancy", "Occupancy", Ui.OCCUPANCIES, null, isNew ? null : existing.get("occupancy"));
        f.number("protectionClass", "Protection class (1-10)", isNew ? "" : existing.get("protectionClass"), 2, true);
        f.choice("alarm", "Alarm", Ui.YN, Ui.YES_NO_LABELS, isNew ? "N" : existing.get("alarm"));
        f.choice("floodZone", "Flood zone", Ui.FLOOD_ZONES, null, isNew ? null : existing.get("floodZone"));
        f.money("value", "Replacement value", isNew ? "" : Money.format(existing.get("value")), true);
        f.open();
    }
}
