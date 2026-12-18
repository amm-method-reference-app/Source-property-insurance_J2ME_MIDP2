package com.amm.pi.server.rules;

import junit.framework.TestCase;

public class PolicyAndUwRulesTest extends TestCase {

    private UwRules.Profile clean() {
        UwRules.Profile p = new UwRules.Profile();
        p.replacementValue = 30000000L;
        p.yearBuilt = 2005;
        p.floodZone = "X";
        p.protectionClass = 4;
        p.occupancy = "OWNER";
        p.roof = "SHINGLE";
        p.claimsLast3y = 0;
        p.moratorium = false;
        return p;
    }

    private UwRules.Decision eval(UwRules.Profile p) {
        return UwRules.evaluate(p, new UwRules.Thresholds());
    }

    public void testPolicyTransitions() {
        assertTrue(PolicyStates.canMove("QUOTE", "ACTIVE"));
        assertTrue(PolicyStates.canMove("QUOTE", "DECLINED"));
        assertTrue(PolicyStates.canMove("REFERRED", "QUOTE"));
        assertTrue(PolicyStates.canMove("ACTIVE", "CANCELLED"));
        assertTrue(PolicyStates.canMove("ACTIVE", "EXPIRED"));
        assertTrue(PolicyStates.canMove("CANCELLED", "ACTIVE"));
        assertFalse(PolicyStates.canMove("EXPIRED", "ACTIVE"));
        assertFalse(PolicyStates.canMove("DECLINED", "ACTIVE"));
        assertFalse(PolicyStates.canMove("QUOTE", "CANCELLED"));
        assertFalse(PolicyStates.canMove("REFERRED", "ACTIVE"));
        assertFalse(PolicyStates.canMove("ACTIVE", "QUOTE"));
    }

    public void testCleanRiskIsAutoApproved() {
        UwRules.Decision d = eval(clean());
        assertEquals(UwRules.AUTO, d.outcome);
        assertEquals(0, d.reasons.size());
    }

    public void testMoratoriumDeclines() {
        UwRules.Profile p = clean();
        p.moratorium = true;
        p.moratoriumReason = "Storm moratorium";
        UwRules.Decision d = eval(p);
        assertEquals(UwRules.DECLINE, d.outcome);
        assertTrue(d.joined().indexOf("Storm moratorium") >= 0);
    }

    public void testVeryHighValueDeclines() {
        UwRules.Profile p = clean();
        p.replacementValue = 200000001L;
        assertEquals(UwRules.DECLINE, eval(p).outcome);
    }

    public void testVacantInPoorProtectionDeclines() {
        UwRules.Profile p = clean();
        p.occupancy = "VACANT";
        p.protectionClass = 9;
        assertEquals(UwRules.DECLINE, eval(p).outcome);
    }

    public void testReferralTriggers() {
        UwRules.Profile p = clean();
        p.replacementValue = 75000001L;
        assertEquals(UwRules.REFER, eval(p).outcome);

        p = clean();
        p.yearBuilt = 1930;
        assertEquals(UwRules.REFER, eval(p).outcome);

        p = clean();
        p.floodZone = "A";
        assertEquals(UwRules.REFER, eval(p).outcome);

        p = clean();
        p.claimsLast3y = 2;
        assertEquals(UwRules.REFER, eval(p).outcome);

        p = clean();
        p.protectionClass = 9;
        assertEquals(UwRules.REFER, eval(p).outcome);

        p = clean();
        p.occupancy = "SEASONAL";
        assertEquals(UwRules.REFER, eval(p).outcome);

        p = clean();
        p.roof = "WOOD";
        p.yearBuilt = 1975;
        assertEquals(UwRules.REFER, eval(p).outcome);
    }

    public void testSeveralReasonsAreAllReported() {
        UwRules.Profile p = clean();
        p.floodZone = "V";
        p.claimsLast3y = 3;
        UwRules.Decision d = eval(p);
        assertEquals(UwRules.REFER, d.outcome);
        assertTrue(d.reasons.size() >= 2);
        assertTrue(d.joined().length() > 0);
    }

    public void testWoodRoofBuiltAfter1980IsNotAReason() {
        UwRules.Profile p = clean();
        p.roof = "WOOD";
        p.yearBuilt = 1995;
        assertEquals(UwRules.AUTO, eval(p).outcome);
    }
}
