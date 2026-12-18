package com.amm.pi.server.rules;

import junit.framework.TestCase;

public class CessionCalculatorTest extends TestCase {

    public void testQuotaShareCedesFixedShare() {
        CessionCalculator.Cession c =
                CessionCalculator.compute("QUOTA_SHARE", 3000, 0L, 0L, 50000000L, 100000L);
        assertEquals(30000L, c.cededPremium);
        assertEquals(15000000L, c.cededLimit);
    }

    public void testSurplusCedesOnlyTheExcessOverRetention() {
        CessionCalculator.Cession c =
                CessionCalculator.compute("SURPLUS", 0, 20000000L, 100000000L, 50000000L, 100000L);
        assertEquals(30000000L, c.cededLimit);
        assertEquals(60000L, c.cededPremium);
    }

    public void testSurplusIsCappedByTreatyLimit() {
        CessionCalculator.Cession c =
                CessionCalculator.compute("SURPLUS", 0, 10000000L, 10000000L, 50000000L, 100000L);
        assertEquals(10000000L, c.cededLimit);
        assertEquals(20000L, c.cededPremium);
    }

    public void testSurplusBelowRetentionCedesNothing() {
        CessionCalculator.Cession c =
                CessionCalculator.compute("SURPLUS", 0, 60000000L, 100000000L, 50000000L, 100000L);
        assertEquals(0L, c.cededLimit);
        assertEquals(0L, c.cededPremium);
    }

    public void testDegenerateInputsGiveZeros() {
        CessionCalculator.Cession a = CessionCalculator.compute("QUOTA_SHARE", 3000, 0L, 0L, 0L, 100L);
        assertEquals(0L, a.cededPremium);
        assertEquals(0L, a.cededLimit);
        CessionCalculator.Cession b = CessionCalculator.compute("QUOTA_SHARE", 3000, 0L, 0L, 100L, -1L);
        assertEquals(0L, b.cededPremium);
    }

    public void testUnknownTypeIsRejected() {
        try {
            CessionCalculator.compute("WHATEVER", 100, 0L, 0L, 100L, 100L);
            fail("unknown treaty type accepted");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }
}
