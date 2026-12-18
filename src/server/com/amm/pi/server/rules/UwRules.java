package com.amm.pi.server.rules;

import java.util.ArrayList;
import java.util.List;

/** Pure underwriting rules: automatic acceptance, referral to an underwriter, or decline. */
public final class UwRules {
    public static final String AUTO = "AUTO";
    public static final String REFER = "REFER";
    public static final String DECLINE = "DECLINE";

    private UwRules() {
    }

    public static final class Thresholds {
        public long referValue = 75000000L;
        public long declineValue = 200000000L;
        public int referBeforeYear = 1940;
        public int referClaims3y = 2;
    }

    public static final class Profile {
        public long replacementValue;
        public int yearBuilt;
        public String floodZone;
        public int protectionClass;
        public String occupancy;
        public String roof;
        public int claimsLast3y;
        public boolean moratorium;
        public String moratoriumReason;
    }

    public static final class Decision {
        public String outcome = AUTO;
        public final List<String> reasons = new ArrayList<String>();

        public String joined() {
            StringBuffer sb = new StringBuffer();
            for (int i = 0; i < reasons.size(); i++) {
                if (i > 0) {
                    sb.append("; ");
                }
                sb.append(reasons.get(i));
            }
            return sb.toString();
        }
    }

    public static Decision evaluate(Profile p, Thresholds t) {
        Decision d = new Decision();
        if (p.moratorium) {
            d.outcome = DECLINE;
            d.reasons.add("Moratorium in force: " + p.moratoriumReason);
        }
        if (p.replacementValue > t.declineValue) {
            d.outcome = DECLINE;
            d.reasons.add("Replacement value exceeds the automatic decline limit");
        }
        if ("VACANT".equals(p.occupancy) && p.protectionClass >= 9) {
            d.outcome = DECLINE;
            d.reasons.add("Vacant property in poor fire protection class");
        }
        if (DECLINE.equals(d.outcome)) {
            return d;
        }
        if (p.replacementValue > t.referValue) {
            refer(d, "Replacement value above referral threshold");
        }
        if (p.yearBuilt < t.referBeforeYear) {
            refer(d, "Built before " + t.referBeforeYear);
        }
        if ("A".equals(p.floodZone) || "V".equals(p.floodZone)) {
            refer(d, "High-risk flood zone " + p.floodZone);
        }
        if (p.claimsLast3y >= t.referClaims3y) {
            refer(d, p.claimsLast3y + " claims in the last 3 years");
        }
        if (p.protectionClass >= 9) {
            refer(d, "Poor fire protection class " + p.protectionClass);
        }
        if ("VACANT".equals(p.occupancy) || "SEASONAL".equals(p.occupancy)) {
            refer(d, "Occupancy is " + p.occupancy);
        }
        if ("WOOD".equals(p.roof) && p.yearBuilt < 1980) {
            refer(d, "Older wood-shake roof");
        }
        return d;
    }

    private static void refer(Decision d, String reason) {
        d.outcome = REFER;
        d.reasons.add(reason);
    }
}
