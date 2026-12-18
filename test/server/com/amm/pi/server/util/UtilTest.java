package com.amm.pi.server.util;

import java.sql.Date;
import java.util.ArrayList;
import java.util.List;
import junit.framework.TestCase;

public class UtilTest extends TestCase {

    private String code(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            return "RT:" + e.getMessage();
        }
        return "NONE";
    }

    // ---- Csv ----

    public void testCsvPlainAndQuoted() {
        assertEquals("abc", Csv.field("abc"));
        assertEquals("", Csv.field(null));
        assertEquals("\"a,b\"", Csv.field("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", Csv.field("say \"hi\""));
        assertEquals("\"two\nlines\"", Csv.field("two\nlines"));
        assertEquals("\" padded\"", Csv.field(" padded"));
    }

    public void testCsvNeutralisesFormulas() {
        assertEquals("'=SUM(A1)", Csv.field("=SUM(A1)"));
        assertEquals("'@cmd", Csv.field("@cmd"));
        assertEquals("'-x", Csv.field("-x"));
        assertEquals("-12.50", Csv.field("-12.50"));
        assertEquals("+5", Csv.field("+5"));
    }

    public void testCsvLineAndTable() {
        assertEquals("a,\"b,c\",d\r\n", Csv.line(new String[] {"a", "b,c", "d"}));
        List<String[]> rows = new ArrayList<String[]>();
        rows.add(new String[] {"1", "x"});
        rows.add(new String[] {"2", "=bad"});
        assertEquals("h1,h2\r\n1,x\r\n2,'=bad\r\n", Csv.table(new String[] {"h1", "h2"}, rows));
    }

    // ---- Validation ----

    private void expect(String expectedCode, String field, String kind, String value) {
        try {
            if ("email".equals(kind)) {
                Validation.email(field, value);
            } else if ("phone".equals(kind)) {
                Validation.phone(field, value);
            } else if ("state".equals(kind)) {
                Validation.state(field, value);
            } else if ("zip".equals(kind)) {
                Validation.zip(field, value);
            } else if ("cents".equals(kind)) {
                Validation.cents(field, value);
            } else if ("id".equals(kind)) {
                Validation.id(field, value);
            } else if ("required".equals(kind)) {
                Validation.required(field, value, 5);
            }
            fail(kind + " '" + value + "' should be rejected");
        } catch (ServiceException e) {
            assertEquals(expectedCode, e.getCode());
        }
    }

    public void testEmail() throws Exception {
        assertEquals("a.b@example.org", Validation.email("Email", "a.b@example.org"));
        expect("BAD_EMAIL", "Email", "email", "nope");
        expect("BAD_EMAIL", "Email", "email", "a@b");
    }

    public void testPhone() throws Exception {
        Validation.phone("Phone", "+1 (555) 010-2030");
        expect("BAD_PHONE", "Phone", "phone", "12345");
        expect("BAD_PHONE", "Phone", "phone", "555-CALL-NOW");
    }

    public void testStateAndZip() throws Exception {
        assertEquals("TX", Validation.state("State", "TX"));
        expect("BAD_STATE", "State", "state", "ZZ");
        expect("TOO_LONG", "State", "state", "Texas");
        Validation.zip("Zip", "75001");
        Validation.zip("Zip", "75001-1234");
        expect("BAD_ZIP", "Zip", "zip", "7500");
        expect("BAD_ZIP", "Zip", "zip", "ABCDE");
    }

    public void testRequiredAndOptional() throws Exception {
        assertEquals("abc", Validation.required("F", " abc ", 5));
        expect("REQUIRED", "F", "required", "");
        try {
            Validation.required("F", "toolongvalue", 5);
            fail("over-long value accepted");
        } catch (ServiceException e) {
            assertNotNull(e.getCode());
        }
        assertEquals("", Validation.optional("F", null, 5));
    }

    public void testAdultDob() throws Exception {
        Date today = Clock.today();
        Date ok = Dates.addMonths(today, -12 * 30);
        assertNotNull(Validation.adultDob("DOB", Dates.format(ok), 18));
        try {
            Validation.adultDob("DOB", Dates.format(Dates.addMonths(today, -12 * 10)), 18);
            fail("minor accepted");
        } catch (ServiceException e) {
            assertEquals("UNDERAGE", e.getCode());
        }
        try {
            Validation.adultDob("DOB", "not-a-date", 18);
            fail("garbage accepted");
        } catch (ServiceException e) {
            assertEquals("BAD_DATE", e.getCode());
        }
    }

    public void testMoney() throws Exception {
        assertEquals(1234L, Validation.cents("A", "1234"));
        assertEquals(-5L, Validation.cents("A", "-5"));
        expect("BAD_AMOUNT", "A", "cents", "12.5");
        expect("BAD_AMOUNT", "A", "cents", "1234567890123456");
        assertEquals(100L, Validation.positiveCents("A", "100", 1000L));
        try {
            Validation.positiveCents("A", "0", 1000L);
            fail("zero accepted");
        } catch (ServiceException e) {
            assertEquals("BAD_AMOUNT", e.getCode());
        }
        try {
            Validation.positiveCents("A", "1001", 1000L);
            fail("over max accepted");
        } catch (ServiceException e) {
            assertEquals("BAD_AMOUNT", e.getCode());
        }
    }

    public void testIntRangeIdAndOneOf() throws Exception {
        assertEquals(5, Validation.intRange("N", "5", 1, 10));
        try {
            Validation.intRange("N", "11", 1, 10);
            fail("out of range accepted");
        } catch (ServiceException e) {
            assertEquals("OUT_OF_RANGE", e.getCode());
        }
        try {
            Validation.intRange("N", "x", 1, 10);
            fail("non number accepted");
        } catch (ServiceException e) {
            assertEquals("BAD_NUMBER", e.getCode());
        }
        assertEquals(12L, Validation.id("Id", "12"));
        expect("BAD_ID", "Id", "id", "0");
        expect("BAD_ID", "Id", "id", "abc");
        assertEquals("CASH", Validation.oneOf("M", " cash ", new String[] {"CASH", "CHECK"}));
        try {
            Validation.oneOf("M", "GOLD", new String[] {"CASH", "CHECK"});
            fail("unknown value accepted");
        } catch (ServiceException e) {
            assertEquals("BAD_VALUE", e.getCode());
        }
    }

    public void testLikeTermEscapesWildcards() {
        assertEquals("SMITH%", Validation.likeTerm("smith"));
        assertEquals("!%!_!!%", Validation.likeTerm("%_!"));
        assertEquals("%", Validation.likeTerm(null));
    }

    // ---- Dates and Clock ----

    public void testDateParseIsStrict() throws Exception {
        Date d = Dates.parse("D", "2024-02-29");
        assertEquals("2024-02-29", Dates.format(d));
        try {
            Dates.parse("D", "2023-02-29");
            fail("impossible date accepted");
        } catch (ServiceException e) {
            assertEquals("BAD_DATE", e.getCode());
        }
        try {
            Dates.parse("D", "29/02/2024");
            fail("wrong format accepted");
        } catch (ServiceException e) {
            assertEquals("BAD_DATE", e.getCode());
        }
    }

    public void testDateArithmetic() throws Exception {
        Date a = Dates.parse("D", "2024-01-31");
        assertEquals("2024-02-10", Dates.format(Dates.addDays(a, 10)));
        assertEquals("2024-02-29", Dates.format(Dates.addMonths(a, 1)));
        Date b = Dates.parse("D", "2024-03-01");
        assertEquals(30, Dates.daysBetween(a, b));
        assertEquals(-30, Dates.daysBetween(b, a));
        assertTrue(Dates.before(a, b));
        assertFalse(Dates.before(b, a));
        assertEquals(1, Dates.yearsBetween(Dates.parse("D", "2023-03-02"), b));
        assertEquals(2024, Dates.year(b));
    }

    public void testClockFixAndUnfix() throws Exception {
        Date fixed = Dates.parse("D", "2020-06-15");
        try {
            Clock.fix(fixed);
            assertTrue(Clock.isFixed());
            assertEquals("2020-06-15", Dates.format(Clock.today()));
        } finally {
            Clock.unfix();
        }
        assertFalse(Clock.isFixed());
        assertTrue(Dates.year(Clock.today()) >= 2024);
    }

    public void testTimestampFormat() {
        String s = Dates.formatTs(new java.util.Date(0L));
        assertEquals(16, s.length());
        assertEquals('-', s.charAt(4));
        assertEquals(':', s.charAt(13));
    }
}
