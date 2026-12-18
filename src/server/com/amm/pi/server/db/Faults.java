package com.amm.pi.server.db;

import java.util.HashSet;
import java.util.Set;

/**
 * Test-only fault injection. Services call hit("label") at points between
 * related writes; when a label is armed the call throws, letting tests prove
 * that the surrounding transaction rolled back. Nothing is armed in production.
 */
public final class Faults {
    private static final Set<String> ARMED = new HashSet<String>();

    private Faults() {
    }

    public static synchronized void arm(String label) {
        ARMED.add(label);
    }

    public static synchronized void clear() {
        ARMED.clear();
    }

    public static synchronized void hit(String label) {
        if (!ARMED.isEmpty() && ARMED.contains(label)) {
            throw new IllegalStateException("injected fault at " + label);
        }
    }
}
