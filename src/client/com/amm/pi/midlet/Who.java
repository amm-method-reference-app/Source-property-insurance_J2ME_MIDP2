package com.amm.pi.midlet;

import com.amm.pi.wire.Response;

/** The signed-in user as reported by the server. Permissions only hide menu entries; the server enforces them. */
final class Who {
    static String token;
    static String username = "";
    static String fullName = "";
    static String role = "";
    static boolean mustChange;
    private static String perms = ",";

    private Who() {
    }

    static void signIn(Response r) {
        token = r.get("token");
        username = r.get("username");
        fullName = r.get("full_name");
        role = r.get("role");
        mustChange = "Y".equals(r.get("mustChange"));
        perms = "," + r.get("perms") + ",";
    }

    static void clear() {
        token = null;
        username = "";
        fullName = "";
        role = "";
        mustChange = false;
        perms = ",";
    }

    static boolean signedIn() {
        return token != null;
    }

    /** True when the user holds at least one of the comma-separated permissions. */
    static boolean hasAny(String list) {
        int from = 0;
        while (from <= list.length()) {
            int comma = list.indexOf(',', from);
            String one = comma < 0 ? list.substring(from) : list.substring(from, comma);
            if (has(one)) {
                return true;
            }
            if (comma < 0) {
                break;
            }
            from = comma + 1;
        }
        return false;
    }

    static boolean has(String perm) {
        return perm == null || perm.length() == 0 || perms.indexOf("," + perm + ",") >= 0;
    }
}
