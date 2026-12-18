package com.amm.pi.server.rules;

import java.util.HashMap;
import java.util.Map;

/** Immutable-by-convention snapshot of the rating tables (base rates and basis-point factors). */
public final class RatingTables {
    private final Map<String, Long> baseRates = new HashMap<String, Long>();
    private final Map<String, Integer> factors = new HashMap<String, Integer>();
    private long policyFee = 2500;
    private int taxBp = 300;

    public RatingTables baseRate(String cov, long centsPer1000) {
        baseRates.put(cov, Long.valueOf(centsPer1000));
        return this;
    }

    public RatingTables factor(String type, String key, int bp) {
        factors.put(type + ":" + key, Integer.valueOf(bp));
        return this;
    }

    public RatingTables fee(long cents, int taxBasisPoints) {
        this.policyFee = cents;
        this.taxBp = taxBasisPoints;
        return this;
    }

    public boolean hasBaseRate(String cov) {
        return baseRates.containsKey(cov);
    }

    public long baseRate(String cov) {
        Long v = baseRates.get(cov);
        if (v == null) {
            throw new IllegalArgumentException("no base rate for coverage " + cov);
        }
        return v.longValue();
    }

    /** Factor in basis points (10000 = x1.00). Missing factors are an error, never silently 1.0. */
    public int factor(String type, String key) {
        Integer v = factors.get(type + ":" + key);
        if (v == null) {
            throw new IllegalArgumentException("no rating factor " + type + ":" + key);
        }
        return v.intValue();
    }

    public boolean hasFactor(String type, String key) {
        return factors.containsKey(type + ":" + key);
    }

    public long getPolicyFee() {
        return policyFee;
    }

    public int getTaxBp() {
        return taxBp;
    }

    /** Default tables used by the seed and by unit tests. */
    public static RatingTables standard() {
        RatingTables t = new RatingTables();
        t.baseRate("DWELLING", 300).baseRate("OTHER_STRUCT", 250).baseRate("PERSONAL_PROP", 400)
            .baseRate("LOSS_OF_USE", 150).baseRate("LIABILITY", 90).baseRate("MED_PAY", 120);
        t.factor("CONSTRUCTION", "FRAME", 11500).factor("CONSTRUCTION", "MASONRY", 9500)
            .factor("CONSTRUCTION", "BRICK", 9000).factor("CONSTRUCTION", "STEEL", 8500);
        t.factor("ROOF", "SHINGLE", 10000).factor("ROOF", "TILE", 9000).factor("ROOF", "METAL", 8800)
            .factor("ROOF", "WOOD", 13000);
        t.factor("AGE", "A0", 9000).factor("AGE", "A1", 10000).factor("AGE", "A2", 11500).factor("AGE", "A3", 13500);
        int[] pc = {8500, 8800, 9200, 9600, 10000, 10600, 11300, 12200, 13200, 14500};
        for (int i = 0; i < pc.length; i++) {
            t.factor("PC", Integer.toString(i + 1), pc[i]);
        }
        t.factor("ALARM", "Y", 9000).factor("ALARM", "N", 10000);
        t.factor("FLOOD", "X", 10000).factor("FLOOD", "B", 11500).factor("FLOOD", "A", 16000).factor("FLOOD", "V", 22000);
        t.factor("OCCUPANCY", "OWNER", 10000).factor("OCCUPANCY", "TENANT", 11000)
            .factor("OCCUPANCY", "VACANT", 17500).factor("OCCUPANCY", "SEASONAL", 12500);
        t.factor("DEDUCT", "50000", 10000).factor("DEDUCT", "100000", 9400).factor("DEDUCT", "250000", 8600)
            .factor("DEDUCT", "500000", 7800);
        return t;
    }
}
