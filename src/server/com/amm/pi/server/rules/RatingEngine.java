package com.amm.pi.server.rules;

import com.amm.pi.server.util.ServiceException;

/**
 * Pure premium calculation. Integer arithmetic only: base = limit * rate / $1000, then each
 * factor is applied in basis points with half-up rounding. No datastore access.
 */
public final class RatingEngine {
    public static final String[] COVERAGES = {"DWELLING", "OTHER_STRUCT", "PERSONAL_PROP", "LOSS_OF_USE", "LIABILITY", "MED_PAY"};
    public static final long[] DEDUCTIBLES = {50000, 100000, 250000, 500000};

    private RatingEngine() {
    }

    /** Age bracket key for a build year relative to the rating year. */
    public static String ageBracket(int yearBuilt, int ratingYear) {
        int age = ratingYear - yearBuilt;
        if (age <= 10) {
            return "A0";
        }
        if (age <= 25) {
            return "A1";
        }
        if (age <= 50) {
            return "A2";
        }
        return "A3";
    }

    public static long mulBp(long amount, int bp) {
        return (amount * bp + 5000L) / 10000L;
    }

    /**
     * @param limitsCents coverage limits parallel to {@link #COVERAGES}; zero or negative means "not purchased"
     */
    public static Premium rate(RatingTables t, Risk risk, long[] limitsCents, long deductible, int termMonths, int ratingYear)
        throws ServiceException {
        if (termMonths != 6 && termMonths != 12) {
            throw new ServiceException("BAD_TERM", "Term must be 6 or 12 months");
        }
        if (limitsCents.length != COVERAGES.length) {
            throw new IllegalArgumentException("one limit per coverage required");
        }
        if (limitsCents[0] <= 0) {
            throw new ServiceException("NO_DWELLING", "Dwelling coverage is mandatory");
        }
        if (!t.hasFactor("DEDUCT", Long.toString(deductible))) {
            throw new ServiceException("BAD_DEDUCTIBLE", "Deductible is not offered");
        }
        int[] f = new int[] {
            t.factor("CONSTRUCTION", risk.construction), t.factor("ROOF", risk.roof),
            t.factor("AGE", ageBracket(risk.yearBuilt, ratingYear)), t.factor("PC", Integer.toString(risk.protectionClass)),
            t.factor("ALARM", risk.alarm ? "Y" : "N"), t.factor("FLOOD", risk.floodZone),
            t.factor("OCCUPANCY", risk.occupancy), t.factor("DEDUCT", Long.toString(deductible))
        };
        long combined = 10000;
        for (int i = 0; i < f.length; i++) {
            combined = mulBp(combined, f[i]);
        }
        Premium p = new Premium();
        p.termMonths = termMonths;
        p.combinedFactorBp = (int) combined;
        for (int i = 0; i < COVERAGES.length; i++) {
            if (limitsCents[i] <= 0) {
                continue;
            }
            long annual = mulBp(limitsCents[i] * t.baseRate(COVERAGES[i]) / 100000L, (int) combined);
            long term = (annual * termMonths + 6) / 12;
            p.coverages.add(COVERAGES[i]);
            p.limits.add(Long.valueOf(limitsCents[i]));
            p.premiums.add(Long.valueOf(term));
            p.subtotal += term;
        }
        p.fee = t.getPolicyFee();
        p.tax = mulBp(p.subtotal, t.getTaxBp());
        p.total = p.subtotal + p.fee + p.tax;
        return p;
    }

    /** Standard coverage limits for a dwelling value: 100/10/50/20 percent plus fixed liability and med-pay. */
    public static long[] defaultLimits(long dwellingCents) {
        return new long[] {dwellingCents, dwellingCents / 10, dwellingCents / 2, dwellingCents / 5, 30000000L, 500000L};
    }

    /** Dwelling must be insured to between 80% and 150% of replacement value. */
    public static void checkInsuranceToValue(long dwellingLimit, long replacementValue) throws ServiceException {
        if (dwellingLimit * 100 < replacementValue * 80) {
            throw new ServiceException("UNDERINSURED", "Dwelling limit must be at least 80% of replacement value");
        }
        if (dwellingLimit * 100 > replacementValue * 150) {
            throw new ServiceException("OVERINSURED", "Dwelling limit cannot exceed 150% of replacement value");
        }
    }

    /** Risk attributes the rating engine needs. */
    public static final class Risk {
        public String construction;
        public String roof;
        public int yearBuilt;
        public int protectionClass;
        public boolean alarm;
        public String floodZone;
        public String occupancy;
    }
}
