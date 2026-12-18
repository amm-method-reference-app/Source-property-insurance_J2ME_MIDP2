package com.amm.pi.midlet;

import java.util.Calendar;
import javax.microedition.lcdui.Alert;
import javax.microedition.lcdui.AlertType;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Item;
import javax.microedition.lcdui.StringItem;

import com.amm.pi.wire.Money;

/** Small LCDUI helpers shared by every screen. CLDC 1.1: no generics, no String.format. */
final class Ui {
    static final String APP = "Property Insurance";
    static final String[] YN = {"Y", "N"};
    static final String[] YES_NO_LABELS = {"Yes", "No"};
    static final String[] YES_NO_LABELS_NY = {"No", "Yes"};
    static final String[] LOSS_TYPES = {"FIRE", "WIND", "WATER", "THEFT", "HAIL", "LIABILITY", "OTHER"};
    static final String[] PAY_METHODS = {"CHECK", "CARD", "ACH", "CASH"};
    static final String[] CATEGORIES = {"INDEMNITY", "EXPENSE"};
    static final String[] ENTITIES = {"CUSTOMER", "POLICY", "CLAIM"};
    static final String[] ROOFS = {"SHINGLE", "TILE", "METAL", "WOOD"};
    static final String[] CONSTRUCTIONS = {"FRAME", "MASONRY", "BRICK", "STEEL"};
    static final String[] OCCUPANCIES = {"OWNER", "TENANT", "VACANT", "SEASONAL"};
    static final String[] FLOOD_ZONES = {"X", "B", "A", "V"};
    static final String[] BLANK_THEN_POLICY = {"", "QUOTE", "REFERRED", "DECLINED", "ACTIVE", "CANCELLED", "EXPIRED"};

    static Display display;
    /** The last real screen shown through {@link #show}; alerts return here. */
    static Displayable last;
    /** The main menu; flows that finish go back here. */
    static Displayable home;

    private Ui() {
    }

    static Command back() {
        return new Command("Back", Command.BACK, 1);
    }

    static void show(Displayable d) {
        last = d;
        display.setCurrent(d);
    }

    static void alert(String title, String text, boolean error, Displayable next) {
        Alert a = new Alert(title, text, null, error ? AlertType.ERROR : AlertType.INFO);
        a.setTimeout(Alert.FOREVER);
        if (next == null) {
            display.setCurrent(a);
        } else {
            display.setCurrent(a, next);
        }
    }

    /** Shows an information alert with an OK button, then runs {@code then}. */
    static void notice(String text, final Action then) {
        Alert a = new Alert(APP, text, null, AlertType.INFO);
        a.setTimeout(Alert.FOREVER);
        final Command ok = new Command("OK", Command.OK, 1);
        a.addCommand(ok);
        a.setCommandListener(new CommandListener() {
            public void commandAction(Command c, Displayable d) {
                then.run();
            }
        });
        display.setCurrent(a);
    }

    static void confirm(String text, final Displayable back, final Action yes) {
        Alert a = new Alert("Please confirm", text, null, AlertType.CONFIRMATION);
        a.setTimeout(Alert.FOREVER);
        final Command ok = new Command("Yes", Command.OK, 1);
        final Command no = new Command("No", Command.CANCEL, 2);
        a.addCommand(ok);
        a.addCommand(no);
        a.setCommandListener(new CommandListener() {
            public void commandAction(Command c, Displayable d) {
                if (c == ok) {
                    yes.run();
                } else {
                    show(back);
                }
            }
        });
        display.setCurrent(a);
    }

    static String cell(String[] row, int i) {
        if (row == null || i < 0 || i >= row.length || row[i] == null) {
            return "";
        }
        return row[i];
    }

    static String cents(String[] row, int i) {
        return Money.format(cell(row, i));
    }

    static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max - 1) + "~";
    }

    static String pad2(int n) {
        return n < 10 ? "0" + n : Integer.toString(n);
    }

    static String today() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) + "-" + pad2(c.get(Calendar.MONTH) + 1) + "-" + pad2(c.get(Calendar.DAY_OF_MONTH));
    }

    /** Cheap shape check only; the server does the real date validation. */
    static boolean looksLikeDate(String s) {
        if (s == null || s.length() != 10 || s.charAt(4) != '-' || s.charAt(7) != '-') {
            return false;
        }
        for (int i = 0; i < 10; i++) {
            if (i != 4 && i != 7 && !Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    static String yesNo(String flag) {
        return "Y".equals(flag) ? "Yes" : "No";
    }

    static void line(Form f, String label, String value) {
        StringItem it = new StringItem(label + ":", value == null || value.length() == 0 ? "-" : value);
        it.setLayout(Item.LAYOUT_NEWLINE_AFTER);
        f.append(it);
    }

    static void heading(Form f, String text) {
        StringItem it = new StringItem(null, "-- " + text + " --");
        it.setLayout(Item.LAYOUT_NEWLINE_BEFORE | Item.LAYOUT_NEWLINE_AFTER);
        f.append(it);
    }

    static void text(Form f, String text) {
        StringItem it = new StringItem(null, text);
        it.setLayout(Item.LAYOUT_NEWLINE_AFTER);
        f.append(it);
    }

    /** A copy of {@code r} (without its token) under a different operation name. */
    static com.amm.pi.wire.Request copyOf(com.amm.pi.wire.Request r, String op) {
        com.amm.pi.wire.Request out = new com.amm.pi.wire.Request(op);
        java.util.Enumeration keys = r.keys();
        while (keys.hasMoreElements()) {
            String k = (String) keys.nextElement();
            out.put(k, r.get(k));
        }
        return out;
    }

    static String join(String[] parts, String sep) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(parts[i]);
        }
        return sb.toString();
    }
}
