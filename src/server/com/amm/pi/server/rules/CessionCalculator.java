package com.amm.pi.server.rules;

/** Pure reinsurance cession arithmetic for quota-share and surplus treaties (cents). */
public final class CessionCalculator {
    private CessionCalculator() {
    }

    public static final class Cession {
        public long cededPremium;
        public long cededLimit;
    }

    /**
     * QUOTA_SHARE cedes a fixed share. SURPLUS retains {@code retention} and cedes the excess up to
     * {@code treatyLimit}, with premium following the ceded proportion of the insured value.
     */
    public static Cession compute(String type, int cessionBp, long retention, long treatyLimit, long insuredValue, long premium) {
        Cession c = new Cession();
        if (insuredValue <= 0 || premium < 0) {
            return c;
        }
        if ("QUOTA_SHARE".equals(type)) {
            c.cededPremium = RatingEngine.mulBp(premium, cessionBp);
            c.cededLimit = RatingEngine.mulBp(insuredValue, cessionBp);
        } else if ("SURPLUS".equals(type)) {
            long excess = insuredValue - retention;
            if (excess > 0) {
                long ceded = Math.min(excess, treatyLimit);
                c.cededLimit = ceded;
                c.cededPremium = premium * ceded / insuredValue;
            }
        } else {
            throw new IllegalArgumentException("unknown treaty type " + type);
        }
        return c;
    }
}
