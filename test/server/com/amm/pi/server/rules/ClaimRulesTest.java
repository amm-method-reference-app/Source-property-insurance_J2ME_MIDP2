package com.amm.pi.server.rules;

import junit.framework.TestCase;

public class ClaimRulesTest extends TestCase {

    private ClaimRules.FraudInput quiet() {
        ClaimRules.FraudInput f = new ClaimRules.FraudInput();
        f.daysFromPolicyStartToLoss = 400;
        f.daysFromLossToReport = 1;
        f.estimate = 123456L;
        f.dwellingLimit = 30000000L;
        f.priorClaims12m = 0;
        f.lossType = "WATER";
        f.occupancy = "OWNER";
        return f;
    }

    public void testStatusGraph() {
        assertTrue(ClaimRules.canMove("OPEN", "INVESTIGATING"));
        assertTrue(ClaimRules.canMove("OPEN", "APPROVED"));
        assertTrue(ClaimRules.canMove("INVESTIGATING", "DENIED"));
        assertTrue(ClaimRules.canMove("APPROVED", "SETTLED"));
        assertTrue(ClaimRules.canMove("SETTLED", "CLOSED"));
        assertTrue(ClaimRules.canMove("CLOSED", "REOPENED"));
        assertTrue(ClaimRules.canMove("DENIED", "REOPENED"));
        assertFalse(ClaimRules.canMove("OPEN", "SETTLED"));
        assertFalse(ClaimRules.canMove("OPEN", "CLOSED"));
        assertFalse(ClaimRules.canMove("CLOSED", "OPEN"));
        assertFalse(ClaimRules.canMove("SETTLED", "APPROVED"));
        assertFalse(ClaimRules.canMove("NOPE", "OPEN"));
    }

    public void testPayableStatuses() {
        assertTrue(ClaimRules.isPayable("APPROVED"));
        assertTrue(ClaimRules.isPayable("INVESTIGATING"));
        assertTrue(ClaimRules.isPayable("REOPENED"));
        assertFalse(ClaimRules.isPayable("OPEN"));
        assertFalse(ClaimRules.isPayable("DENIED"));
        assertFalse(ClaimRules.isPayable("CLOSED"));
        assertFalse(ClaimRules.isPayable("SETTLED"));
    }

    public void testLossTypesListed() {
        assertEquals(7, ClaimRules.LOSS_TYPES.length);
    }

    public void testQuietClaimScoresZero() {
        assertEquals(0, ClaimRules.fraudScore(quiet()));
    }

    public void testIndividualIndicators() {
        ClaimRules.FraudInput f = quiet();
        f.daysFromPolicyStartToLoss = 10;
        assertEquals(30, ClaimRules.fraudScore(f));

        f = quiet();
        f.estimate = 20000001L;
        assertEquals(20, ClaimRules.fraudScore(f));

        f = quiet();
        f.daysFromLossToReport = 15;
        assertEquals(15, ClaimRules.fraudScore(f));

        f = quiet();
        f.priorClaims12m = 2;
        assertEquals(20, ClaimRules.fraudScore(f));

        f = quiet();
        f.lossType = "THEFT";
        assertEquals(10, ClaimRules.fraudScore(f));

        f = quiet();
        f.lossType = "FIRE";
        f.occupancy = "VACANT";
        assertEquals(25, ClaimRules.fraudScore(f));

        f = quiet();
        f.estimate = 2000000L;
        assertEquals(5, ClaimRules.fraudScore(f));
    }

    public void testScoreIsCappedAtOneHundred() {
        ClaimRules.FraudInput f = quiet();
        f.daysFromPolicyStartToLoss = 5;
        f.estimate = 20000001L;
        f.daysFromLossToReport = 30;
        f.priorClaims12m = 3;
        f.lossType = "THEFT";
        assertEquals(95, ClaimRules.fraudScore(f));
        f.lossType = "FIRE";
        f.occupancy = "VACANT";
        f.estimate = 20000001L;
        assertEquals(100, ClaimRules.fraudScore(f));
    }
}
