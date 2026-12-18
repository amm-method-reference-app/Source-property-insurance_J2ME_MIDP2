package com.amm.pi.midlet;

import java.util.Vector;
import javax.microedition.lcdui.ChoiceGroup;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Item;
import javax.microedition.lcdui.TextField;

import com.amm.pi.wire.Money;
import com.amm.pi.wire.Request;

/**
 * A data-entry form that checks what it can on the handset, builds the wire request and sends it.
 * The server repeats every check; this only saves a round trip. Money is typed in dollars and sent as cents.
 */
final class FormScreen extends Form implements CommandListener {
    private static final int TEXT = 0;
    private static final int MONEY = 1;
    private static final int CHOICE = 2;
    private static final int FIXED = 3;
    private static final int NUMBER = 4;
    private static final int DATE = 5;

    private static final class Field {
        String key;
        String label;
        int kind;
        boolean required;
        Item item;
        String[] values;
        String fixed;
    }

    private final String op;
    private final Displayable back;
    private final FormDone done;
    private final Vector fields = new Vector();
    private final Command send;

    FormScreen(String title, String op, String sendLabel, Displayable back, FormDone done) {
        super(title);
        this.op = op;
        this.back = back;
        this.done = done;
        this.send = new Command(sendLabel, Command.OK, 1);
        addCommand(send);
        if (back != null) {
            addCommand(Ui.back());
        }
        setCommandListener(this);
    }

    private Field add(String key, String label, int kind, boolean required, Item item) {
        Field f = new Field();
        f.key = key;
        f.label = label;
        f.kind = kind;
        f.required = required;
        f.item = item;
        fields.addElement(f);
        if (item != null) {
            append(item);
        }
        return f;
    }

    FormScreen text(String key, String label, String initial, int max, boolean required) {
        add(key, label, TEXT, required, new TextField(label, initial == null ? "" : initial, max, TextField.ANY));
        return this;
    }

    FormScreen email(String key, String label, String initial, boolean required) {
        add(key, label, TEXT, required, new TextField(label, initial == null ? "" : initial, 80, TextField.EMAILADDR));
        return this;
    }

    FormScreen phone(String key, String label, String initial, boolean required) {
        add(key, label, TEXT, required, new TextField(label, initial == null ? "" : initial, 20, TextField.PHONENUMBER));
        return this;
    }

    FormScreen secret(String key, String label) {
        add(key, label, TEXT, true, new TextField(label, "", 64, TextField.ANY | TextField.PASSWORD));
        return this;
    }

    FormScreen number(String key, String label, String initial, int max, boolean required) {
        add(key, label, NUMBER, required, new TextField(label, initial == null ? "" : initial, max, TextField.NUMERIC));
        return this;
    }

    FormScreen date(String key, String label, String initial, boolean required) {
        add(key, label + " (yyyy-mm-dd)", DATE, required,
                new TextField(label + " (yyyy-mm-dd)", initial == null ? "" : initial, 10, TextField.ANY));
        return this;
    }

    /** A dollar amount such as 1,250.00, sent to the server as whole cents. */
    FormScreen money(String key, String label, String initial, boolean required) {
        add(key, label + " ($)", MONEY, required,
                new TextField(label + " ($)", initial == null ? "" : initial, 16, TextField.DECIMAL));
        return this;
    }

    FormScreen choice(String key, String label, String[] values, String[] labels, String selected) {
        ChoiceGroup g = new ChoiceGroup(label, ChoiceGroup.POPUP);
        int pick = 0;
        for (int i = 0; i < values.length; i++) {
            g.append(labels == null ? values[i] : labels[i], null);
            if (values[i].equals(selected)) {
                pick = i;
            }
        }
        g.setSelectedIndex(pick, true);
        Field f = add(key, label, CHOICE, false, g);
        f.values = values;
        return this;
    }

    FormScreen choice(String key, String label, String[] values) {
        return choice(key, label, values, null, null);
    }

    /** A value sent with the request but not shown. */
    FormScreen fixed(String key, String value) {
        Field f = add(key, key, FIXED, false, null);
        f.fixed = value;
        return this;
    }

    void open() {
        Ui.show(this);
    }

    /** Builds the request from the form, or returns null after showing the first problem found. */
    Request build() {
        Request req = new Request(op);
        for (int i = 0; i < fields.size(); i++) {
            Field f = (Field) fields.elementAt(i);
            String value = valueOf(f);
            if (value == null) {
                return null;
            }
            if (value.length() > 0) {
                req.put(f.key, value);
            }
        }
        return req;
    }

    private String valueOf(Field f) {
        if (f.kind == FIXED) {
            return f.fixed;
        }
        if (f.kind == CHOICE) {
            ChoiceGroup g = (ChoiceGroup) f.item;
            return f.values[g.getSelectedIndex()];
        }
        String v = ((TextField) f.item).getString().trim();
        if (v.length() == 0) {
            if (f.required) {
                problem(f.label + " is required");
                return null;
            }
            return "";
        }
        if (f.kind == DATE && !Ui.looksLikeDate(v)) {
            problem(f.label + " must look like 2025-01-31");
            return null;
        }
        if (f.kind == NUMBER) {
            for (int i = 0; i < v.length(); i++) {
                if (!Character.isDigit(v.charAt(i))) {
                    problem(f.label + " must be a whole number");
                    return null;
                }
            }
        }
        if (f.kind == MONEY) {
            try {
                return Long.toString(Money.parse(v));
            } catch (NumberFormatException e) {
                problem(f.label + " must be an amount such as 1250.00");
                return null;
            }
        }
        return v;
    }

    private void problem(String text) {
        Ui.alert("Check the form", text, true, this);
    }

    public void commandAction(Command c, Displayable d) {
        if (c.getCommandType() == Command.BACK) {
            if (back != null) {
                Ui.show(back);
            }
            return;
        }
        if (c != send || Api.isBusy()) {
            return;
        }
        final Request req = build();
        if (req == null) {
            return;
        }
        Ui.last = this;
        final FormScreen self = this;
        Api.call(req, new Reply() {
            void ok(com.amm.pi.wire.Response r) {
                done.done(self, req, r);
            }
        });
    }
}
