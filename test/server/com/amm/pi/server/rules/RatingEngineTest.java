package com.amm.pi.server.rules;

import com.amm.pi.server.util.ServiceException;
import junit.framework.TestCase;

public class RatingEngineTest extends TestCase {

    private RatingEngine.Risk risk(String construction) {
        RatingEngine.Risk r = new RatingEngine.Risk();
        r.construction = construction;
        r.roof = "SHINGLE";
        r.yearBuilt = 2010;
        r.protectionClass = 5;
        r.alarm = false;
        r.floodZone = "X";
        r.occupancy = "OWNER";
        return r;
    }

    private Premium rate(RatingTables t, RatingEngine.Risk r, long deductible, int term)
            throws ServiceException {
        return RatingEngine.rate(t, r, RatingEngine.defaultLimits(30000000L), deductible, term, 2024);
    }

    private String codeOf(RatingTables t, RatingEngine.Risk r, long[] limits, long ded, int term) {
        try {
            RatingEngine.rate(t, r, limits, ded, term, 2024);
        } catch (ServiceException e) {
            return e.getCode();
        }
        return "NONE";
    }

    public void testAgeBrackets() {
        assertEquals("A0", RatingEngine.ageBracket(2020, 2024));
        assertEquals("A0", RatingEngine.ageBracket(2014, 2024));
        assertEquals("A1", RatingEngine.ageBracket(2013, 2024));
        assertEquals("A1", RatingEngine.ageBracket(1999, 2024));
        assertEquals("A2", RatingEngine.ageBracket(1998, 2024));
        assertEquals("A2", RatingEngine.ageBracket(1974, 2024));
        assertEquals("A3", RatingEngine.ageBracket(1973, 2024));
    }

    public void testMulBpRoundsHalfUp() {
        assertEquals(1000L, RatingEngine.mulBp(1000L, 10000));
        assertEquals(1150L, RatingEngine.mulBp(1000L, 11500));
        assertEquals(1L, RatingEngine.mulBp(1L, 5000));
        assertEquals(0L, RatingEngine.mulBp(1L, 4999));
        assertEquals(0L, RatingEngine.mulBp(0L, 12345));
    }

    public void testDefaultLimitsFollowDwelling() {
        long[] l = RatingEngine.defaultLimits(30000000L);
        assertEquals(6, l.length);
        assertEquals(30000000L, l[0]);
        assertEquals(3000000L, l[1]);
        assertEquals(15000000L, l[2]);
        assertEquals(6000000L, l[3]);
        assertEquals(30000000L, l[4]);
        assertEquals(500000L, l[5]);
    }

    public void testInsuranceToValueBounds() throws Exception {
        RatingEngine.checkInsuranceToValue(80L, 100L);
        RatingEngine.checkInsuranceToValue(150L, 100L);
        try {
            RatingEngine.checkInsuranceToValue(79L, 100L);
            fail("underinsured accepted");
        } catch (ServiceException e) {
            assertEquals("UNDERINSURED", e.getCode());
        }
        try {
            RatingEngine.checkInsuranceToValue(151L, 100L);
            fail("overinsured accepted");
        } catch (ServiceException e) {
            assertEquals("OVERINSURED", e.getCode());
        }
    }

    public void testPremiumIsInternallyConsistent() throws Exception {
        RatingTables t = RatingTables.standard().fee(2500L, 400);
        Premium p = rate(t, risk("FRAME"), 100000L, 12);
        assertEquals(6, p.coverages.size());
        assertEquals(6, p.premiums.size());
        long sum = 0;
        for (int i = 0; i < p.premiums.size(); i++) {
            assertTrue(p.premiums.get(i).longValue() > 0);
            sum += p.premiums.get(i).longValue();
        }
        assertEquals(sum, p.subtotal);
        assertEquals(2500L, p.fee);
        assertEquals(RatingEngine.mulBp(p.subtotal, 400), p.tax);
        assertEquals(p.subtotal + p.fee + p.tax, p.total);
        assertEquals(12, p.termMonths);
    }

    public void testSixMonthTermIsHalfOfTwelve() throws Exception {
        RatingTables t = RatingTables.standard();
        Premium a = rate(t, risk("FRAME"), 100000L, 12);
        Premium b = rate(t, risk("FRAME"), 100000L, 6);
        for (int i = 0; i < a.premiums.size(); i++) {
            long expected = (a.premiums.get(i).longValue() * 6 + 6) / 12;
            assertEquals(expected, b.premiums.get(i).longValue());
        }
    }

    public void testRiskFactorsMoveThePremiumTheRightWay() throws Exception {
        RatingTables t = RatingTables.standard();
        long frame = rate(t, risk("FRAME"), 100000L, 12).subtotal;
        long brick = rate(t, risk("BRICK"), 100000L, 12).subtotal;
        assertTrue("frame must cost more than brick", frame > brick);

        RatingEngine.Risk flood = risk("FRAME");
        flood.floodZone = "V";
        assertTrue(rate(t, flood, 100000L, 12).subtotal > frame);

        RatingEngine.Risk alarm = risk("FRAME");
        alarm.alarm = true;
        assertTrue(rate(t, alarm, 100000L, 12).subtotal < frame);

        assertTrue(rate(t, risk("FRAME"), 500000L, 12).subtotal
                < rate(t, risk("FRAME"), 50000L, 12).subtotal);
    }

    public void testRatingErrors() {
        RatingTables t = RatingTables.standard();
        long[] ok = RatingEngine.defaultLimits(30000000L);
        assertEquals("BAD_TERM", codeOf(t, risk("FRAME"), ok, 100000L, 9));
        assertEquals("NO_DWELLING", codeOf(t, risk("FRAME"), RatingEngine.defaultLimits(0L), 100000L, 12));
        assertEquals("BAD_DEDUCTIBLE", codeOf(t, risk("FRAME"), ok, 77777L, 12));
        try {
            codeOf(t, risk("FRAME"), new long[3], 100000L, 12);
            fail("short limits accepted");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }
}
