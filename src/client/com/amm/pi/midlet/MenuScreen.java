package com.amm.pi.midlet;

import java.util.Vector;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.List;

/** A menu whose entries are hidden when the signed-in user lacks the permission (the server still enforces it). */
class MenuScreen extends List implements CommandListener {
    private final Displayable back;
    private final Vector targets = new Vector();
    private final Actions acts = new Actions(this);

    MenuScreen(String title, Displayable back) {
        super(title, List.IMPLICIT);
        this.back = back;
        if (back != null) {
            addCommand(Ui.back());
        }
        setCommandListener(this);
    }

    /** @param perm permission needed to see the entry; null or empty for none */
    MenuScreen item(String label, String perm, Action a) {
        if (perm == null || Who.hasAny(perm)) {
            append(label, null);
            targets.addElement(a);
        }
        return this;
    }

    void action(String label, Action a) {
        acts.add(label, a);
    }

    int count() {
        return targets.size();
    }

    void open() {
        Ui.show(this);
    }

    public void commandAction(Command c, Displayable d) {
        if (c == List.SELECT_COMMAND) {
            int i = getSelectedIndex();
            if (i >= 0 && i < targets.size()) {
                ((Action) targets.elementAt(i)).run();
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
