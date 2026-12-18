package com.amm.pi.midlet;

import java.util.Vector;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;

/** A read-only detail page with a Back command and any number of named actions. */
class Page extends Form implements CommandListener {
    private final Displayable back;
    private final Actions acts = new Actions(this);

    Page(String title, Displayable back) {
        super(title);
        this.back = back;
        if (back != null) {
            addCommand(Ui.back());
        }
        setCommandListener(this);
    }

    void action(String label, Action a) {
        acts.add(label, a);
    }

    void line(String label, String value) {
        Ui.line(this, label, value);
    }

    void money(String label, String cents) {
        Ui.line(this, label, Ui.cents(new String[] {cents}, 0));
    }

    void heading(String text) {
        Ui.heading(this, text);
    }

    void note(String text) {
        Ui.text(this, text);
    }

    /** Appends one line per row, or {@code empty} when there are none. */
    void table(Vector rows, RowFormat fmt, String empty) {
        if (rows == null || rows.size() == 0) {
            Ui.text(this, empty);
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            Ui.text(this, fmt.format((String[]) rows.elementAt(i)));
        }
    }

    void open() {
        Ui.show(this);
    }

    public void commandAction(Command c, Displayable d) {
        if (c.getCommandType() == Command.BACK) {
            if (back != null) {
                Ui.show(back);
            }
            return;
        }
        acts.fire(c);
    }
}
