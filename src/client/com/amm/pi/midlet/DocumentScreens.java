package com.amm.pi.midlet;

import javax.microedition.lcdui.Displayable;

import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Synthetic documents and generated correspondence for a customer, policy or claim. */
final class DocumentScreens {
    private static final String[] MIMES = {"text/plain", "text/csv"};

    private DocumentScreens() {
    }

    static void menu() {
        MenuScreen m = new MenuScreen("Documents & letters", Ui.last);
        final Displayable self = m;
        m.item("Documents for a record", "DOC_VIEW", new Action() {
            public void run() {
                lookup(self);
            }
        });
        m.item("Letter templates", "DOC_VIEW", new Action() {
            public void run() {
                templates(self);
            }
        });
        m.open();
    }

    private static void lookup(final Displayable back) {
        FormScreen f = new FormScreen("Which record?", "doc.list", "Show", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                forEntity(sent.get("entityType"), sent.get("entityId"), sent.get("entityType") + " " + sent.get("entityId"), back);
            }
        });
        f.choice("entityType", "Record type", Ui.ENTITIES);
        f.number("entityId", "Record id", "", 10, true);
        f.open();
    }

    static void forEntity(final String type, final String id, final String label, final Displayable back) {
        Api.call(new Request("doc.list").put("entityType", type).put("entityId", id), new Reply() {
            void ok(final Response r) {
                final Page p = new Page(label, back);
                p.heading("Documents");
                p.table(r.rows("documents"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " " + Ui.cell(x, 2) + " " + Ui.cell(x, 3) + " bytes by " + Ui.cell(x, 4);
                    }
                }, "No documents");
                final Displayable here = p;
                if (r.rowCount("documents") > 0) {
                    p.action("Read a document", new Action() {
                        public void run() {
                            ListScreen l = new ListScreen("Which document?", here, r.rows("documents"), new RowFormat() {
                                public String format(String[] x) {
                                    return Ui.cell(x, 1);
                                }
                            }, new RowAction() {
                                public void pick(String[] row) {
                                    read(Ui.cell(row, 0), Ui.last);
                                }
                            });
                            l.open();
                        }
                    });
                }
                if (Who.has("DOC_EDIT")) {
                    p.action("Add a note document", new Action() {
                        public void run() {
                            upload(type, id, label, back);
                        }
                    });
                    p.action("Generate letter", new Action() {
                        public void run() {
                            generate(type, id, here);
                        }
                    });
                }
                p.action("Letters", new Action() {
                    public void run() {
                        letters(type, id, here);
                    }
                });
                p.open();
            }
        });
    }

    private static void read(String docId, final Displayable back) {
        Api.call(new Request("doc.get").put("id", docId), new Reply() {
            void ok(Response r) {
                Page p = new Page(r.get("filename"), back);
                p.line("Type", r.get("mime"));
                p.line("Size", r.get("size") + " bytes");
                p.line("Uploaded", r.get("uploadedBy") + " " + r.get("uploadedAt"));
                p.line("SHA-256", Ui.clip(r.get("sha256"), 20));
                p.note(r.get("content"));
                p.open();
            }
        });
    }

    private static void upload(final String type, final String id, final String label, final Displayable back) {
        FormScreen f = new FormScreen("Add document", "doc.upload", "Upload", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.notice("Document saved", new Action() {
                    public void run() {
                        forEntity(type, id, label, Ui.home);
                    }
                });
            }
        });
        f.fixed("entityType", type);
        f.fixed("entityId", id);
        f.text("filename", "File name", "note.txt", 60, true);
        f.choice("mime", "Type", MIMES);
        f.text("content", "Text", "", 500, true);
        f.open();
    }

    static void templates(final Displayable back) {
        Api.call(new Request("template.list"), new Reply() {
            void ok(Response r) {
                Page p = new Page("Templates", back);
                p.table(r.rows("templates"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " - " + Ui.cell(x, 1) + " (" + Ui.cell(x, 2) + ")";
                    }
                }, "No templates");
                p.open();
            }
        });
    }

    private static void generate(final String type, final String id, final Displayable back) {
        Api.call(new Request("template.list").put("entityType", type), new Reply() {
            void ok(Response r) {
                if (r.rowCount("templates") == 0) {
                    Ui.alert("Letters", "No template exists for this record type.", true, back);
                    return;
                }
                ListScreen l = new ListScreen("Which template?", back, r.rows("templates"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 0) + " - " + Ui.cell(x, 1);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        Request req = new Request("corr.generate").put("template", Ui.cell(row, 0)).put("entityType", type)
                                .put("entityId", id);
                        Api.call(req, new Reply() {
                            void ok(final Response g) {
                                Ui.notice("Letter " + g.get("id") + " generated", new Action() {
                                    public void run() {
                                        letter(g.get("id"), Ui.home);
                                    }
                                });
                            }
                        });
                    }
                });
                l.open();
            }
        });
    }

    private static void letters(String type, String id, final Displayable back) {
        Api.call(new Request("corr.list").put("entityType", type).put("entityId", id), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Letters", back, r.rows("letters"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1) + " by " + Ui.cell(x, 2) + " " + Ui.clip(Ui.cell(x, 3), 10);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        letter(Ui.cell(row, 0), Ui.last);
                    }
                });
                l.open();
            }
        });
    }

    private static void letter(String id, final Displayable back) {
        Api.call(new Request("corr.get").put("id", id), new Reply() {
            void ok(Response r) {
                Page p = new Page(r.get("template"), back);
                p.line("Created", r.get("createdBy") + " " + r.get("createdAt"));
                p.note(r.get("body"));
                p.open();
            }
        });
    }
}
