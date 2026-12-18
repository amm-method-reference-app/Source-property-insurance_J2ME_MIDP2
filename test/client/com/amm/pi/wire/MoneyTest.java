package com.amm.pi.wire;

import junit.framework.TestCase;

public class MoneyTest extends TestCase {

    public void testFormatWholeAndFraction() {
        assertEquals("0.00", Money.format(0L));
        assertEquals("0.05", Money.format(5L));
        assertEquals("1.00", Money.format(100L));
        assertEquals("1,234.56", Money.format(123456L));
        assertEquals("1,234,567.89", Money.format(123456789L));
    }

    public void testFormatNegative() {
        assertEquals("-1,234.56", Money.format(-123456L));
        assertEquals("-0.07", Money.format(-7L));
    }

    public void testFormatTextPassesThroughWhenNotNumeric() {
        assertEquals("n/a", Money.format("n/a"));
        assertEquals("1,234.56", Money.format("123456"));
    }

    public void testParseAcceptedForms() {
        assertEquals(123400L, Money.parse("1234"));
        assertEquals(123450L, Money.parse("1,234.5"));
        assertEquals(123456L, Money.parse("1234.56"));
        assertEquals(5L, Money.parse("0.05"));
    }

    public void testParseRejectsBadInput() {
        String[] bad = {"", "abc", "1.234", "12x", "1.2.3", "--5"};
        for (int i = 0; i < bad.length; i++) {
            try {
                Money.parse(bad[i]);
                fail("expected NumberFormatException for '" + bad[i] + "'");
            } catch (NumberFormatException expected) {
                // ok
            }
        }
    }

    public void testParseRejectsNullAndHugeWholePart() {
        try {
            Money.parse(null);
            fail("null accepted");
        } catch (NumberFormatException expected) {
            // ok
        }
        try {
            Money.parse("12345678901234");
            fail("14-digit whole part accepted");
        } catch (NumberFormatException expected) {
            // ok
        }
    }

    public void testRoundTrip() {
        long[] values = {0L, 1L, 99L, 100L, 123456L, 99999999L};
        for (int i = 0; i < values.length; i++) {
            assertEquals(values[i], Money.parse(Money.format(values[i])));
        }
    }
}
