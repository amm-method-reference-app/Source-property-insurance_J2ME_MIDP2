package com.amm.pi.midlet;

import java.util.Vector;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.Displayable;

/** Maps screen commands to {@link Action}s. */
final class Actions {
    private final Displayable owner;
    private final Vector commands = new Vector();
    private final Vector actions = new Vector();

    Actions(Displayable owner) {
        this.owner = owner;
    }

    void add(String label, Action action) {
        Command c = new Command(label, Command.ITEM, 2 + commands.size());
        owner.addCommand(c);
        commands.addElement(c);
        actions.addElement(action);
    }

    boolean fire(Command c) {
        for (int i = 0; i < commands.size(); i++) {
            if (commands.elementAt(i) == c) {
                ((Action) actions.elementAt(i)).run();
                return true;
            }
        }
        return false;
    }

    int size() {
        return commands.size();
    }
}
