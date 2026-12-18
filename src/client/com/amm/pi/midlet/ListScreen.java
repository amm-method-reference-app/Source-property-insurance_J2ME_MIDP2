package com.amm.pi.midlet;

import java.util.Vector;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.List;

/** A pick-list built from result rows. An empty result shows a single "no records" line. */
class ListScreen extends List implements CommandListener {
    private final Displayable back;
    private final Vector rows;
    private final RowAction onPick;
    private final Actions acts = new Actions(this);

    ListScreen(String title, Displayable back, Vector rows, RowFormat fmt, RowAction onPick) {
        super(title, List.IMPLICIT);
        this.back = back;
        this.rows = rows == null ? new Vector() : rows;
        this.onPick = onPick;
        for (int i = 0; i < this.rows.size(); i++) {
            append(Ui.clip(fmt.format((String[]) this.rows.elementAt(i)), 120), null);
        }
        if (this.rows.size() == 0) {
            append("(no records)", null);
        }
        if (back != null) {
            addCommand(Ui.back());
        }
        setCommandListener(this);
    }

    void action(String label, Action a) {
        acts.add(label, a);
    }

    void open() {
        Ui.show(this);
    }

    public void commandAction(Command c, Displayable d) {
        if (c == List.SELECT_COMMAND) {
            int i = getSelectedIndex();
            if (i >= 0 && i < rows.size() && onPick != null) {
                onPick.pick((String[]) rows.elementAt(i));
            }
        } else if (c.getCommandType() == Command.BACK) {
            if (back != null) {
                Ui.show(back);
            }
        } else {
            acts.fire(c);
        }
    }
}
