package com.amm.pi.midlet;

import java.util.Vector;
import javax.microedition.lcdui.Displayable;

import com.amm.pi.wire.Money;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Server-generated reports shown as text. Money columns arrive as cents and are formatted here. */
final class ReportScreens {
    private ReportScreens() {
    }

    static void menu() {
        final Displayable back = Ui.last;
        Api.call(new Request("report.list"), new Reply() {
            void ok(Response r) {
                ListScreen l = new ListScreen("Reports", back, r.rows("reports"), new RowFormat() {
                    public String format(String[] x) {
                        return Ui.cell(x, 1);
                    }
                }, new RowAction() {
                    public void pick(String[] row) {
                        criteria(Ui.cell(row, 0), Ui.cell(row, 1), Ui.last);
                    }
                });
                l.open();
            }
        });
    }

    private static void criteria(final String code, final String title, final Displayable back) {
        FormScreen f = new FormScreen(title, "report.run", "Run", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                show(code, r, form);
            }
        });
        f.fixed("report", code);
        f.date("from", "From (optional)", "", false);
        f.date("to", "To (optional)", "", false);
        if ("AGING".equals(code)) {
            f.choice("status", "Bucket", new String[] {"", "Current", "1-30", "31-60", "61+"},
                    new String[] {"All", "Current", "1-30", "31-60", "61+"}, null);
        } else if ("POLICIES".equals(code)) {
            f.choice("status", "Status", Ui.BLANK_THEN_POLICY, new String[] {"Any", "QUOTE", "REFERRED", "DECLINED", "ACTIVE",
                    "CANCELLED", "EXPIRED"}, null);
        }
        f.open();
    }

    /** True when column {@code i} of this report holds cents. */
    static boolean isMoney(String code, int i) {
        if ("POLICIES".equals(code)) {
            return i == 6;
        }
        if ("CLAIMS".equals(code)) {
            return i == 5 || i == 6;
        }
        if ("AGING".equals(code)) {
            return i == 5;
        }
        if ("PRODUCTION".equals(code)) {
            return i == 2;
        }
        if ("LOSSRATIO".equals(code)) {
            return i == 2 || i == 3;
        }
        return false;
    }

    static String[] columns(String joined) {
        Vector v = new Vector();
        int from = 0;
        while (from <= joined.length()) {
            int comma = joined.indexOf(',', from);
            if (comma < 0) {
                v.addElement(joined.substring(from));
                break;
            }
            v.addElement(joined.substring(from, comma));
            from = comma + 1;
        }
        String[] out = new String[v.size()];
        v.copyInto(out);
        return out;
    }

    static String line(String code, String[] cols, String[] row) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < row.length; i++) {
            if (i > 0) {
                sb.append(" | ");
            }
            sb.append(isMoney(code, i) ? Money.format(row[i]) : row[i]);
        }
        return sb.toString();
    }

    private static void show(String code, Response r, Displayable back) {
        final Page p = new Page(r.get("title"), back);
        p.line("Generated", r.get("generated"));
        p.line("Columns", Ui.join(columns(r.get("columns")), " | "));
        if ("Y".equals(r.get("empty"))) {
            p.note("No rows match these filters.");
        }
        final String report = code;
        final String[] cols = columns(r.get("columns"));
        p.table(r.rows("rows"), new RowFormat() {
            public String format(String[] x) {
                return line(report, cols, x);
            }
        }, "");
        p.line("Rows", r.get("count"));
        if (r.get("totalText").length() > 0) {
            p.line("Total", r.get("totalText"));
        }
        if ("Y".equals(r.get("truncated"))) {
            p.note("The report was cut off at the row limit.");
        }
        p.open();
    }
}
