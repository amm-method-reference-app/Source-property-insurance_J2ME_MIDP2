package com.amm.pi.server.rules;

/** Pure claim rules: status transitions and the fraud indicator score. */
public final class ClaimRules {
    public static final String[] LOSS_TYPES = {"FIRE", "WIND", "WATER", "THEFT", "HAIL", "LIABILITY", "OTHER"};

    private static final String[][] ALLOWED = {
        {"OPEN", "INVESTIGATING"}, {"OPEN", "APPROVED"}, {"OPEN", "DENIED"},
        {"INVESTIGATING", "APPROVED"}, {"INVESTIGATING", "DENIED"},
        {"APPROVED", "SETTLED"}, {"APPROVED", "DENIED"},
        {"SETTLED", "CLOSED"}, {"DENIED", "CLOSED"},
        {"CLOSED", "REOPENED"}, {"DENIED", "REOPENED"},
        {"REOPENED", "INVESTIGATING"}, {"REOPENED", "APPROVED"}, {"REOPENED", "DENIED"}
    };

    private ClaimRules() {
    }

    public static boolean canMove(String from, String to) {
        for (int i = 0; i < ALLOWED.length; i++) {
            if (ALLOWED[i][0].equals(from) && ALLOWED[i][1].equals(to)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isPayable(String status) {
        return "APPROVED".equals(status) || "INVESTIGATING".equals(status) || "REOPENED".equals(status);
    }

    public static final class FraudInput {
        public int daysFromPolicyStartToLoss;
        public int daysFromLossToReport;
        public long estimate;
        public long dwellingLimit;
        public int priorClaims12m;
        public String lossType;
        public String occupancy;
    }

    /** 0-100 indicator score; each indicator adds fixed points. */
    public static int fraudScore(FraudInput f) {
        int s = 0;
        if (f.daysFromPolicyStartToLoss >= 0 && f.daysFromPolicyStartToLoss <= 30) {
            s += 30;
        }
        if (f.dwellingLimit > 0 && f.estimate * 2 > f.dwellingLimit) {
            s += 20;
        }
        if (f.daysFromLossToReport > 14) {
            s += 15;
        }
        if (f.priorClaims12m >= 2) {
            s += 20;
        }
        if ("THEFT".equals(f.lossType)) {
            s += 10;
        }
        if ("FIRE".equals(f.lossType) && "VACANT".equals(f.occupancy)) {
            s += 25;
        }
        if (f.estimate >= 1000000L && f.estimate % 1000000L == 0) {
            s += 5;
        }
        return s > 100 ? 100 : s;
    }
}
