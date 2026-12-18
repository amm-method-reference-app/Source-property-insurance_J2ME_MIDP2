package com.amm.pi.server.rules;

/** Legal policy status transitions. */
public final class PolicyStates {
    private static final String[][] ALLOWED = {
        {"QUOTE", "ACTIVE"}, {"QUOTE", "DECLINED"}, {"QUOTE", "EXPIRED"},
        {"REFERRED", "QUOTE"}, {"REFERRED", "DECLINED"}, {"REFERRED", "EXPIRED"},
        {"ACTIVE", "CANCELLED"}, {"ACTIVE", "EXPIRED"},
        {"CANCELLED", "ACTIVE"}
    };

    private PolicyStates() {
    }

    public static boolean canMove(String from, String to) {
        for (int i = 0; i < ALLOWED.length; i++) {
            if (ALLOWED[i][0].equals(from) && ALLOWED[i][1].equals(to)) {
                return true;
            }
        }
        return false;
    }
}
