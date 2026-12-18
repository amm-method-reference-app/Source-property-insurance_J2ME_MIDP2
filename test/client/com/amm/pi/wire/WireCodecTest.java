package com.amm.pi.wire;

import java.util.Vector;
import junit.framework.TestCase;

public class WireCodecTest extends TestCase {

    public void testRequestRoundTripWithAwkwardValues() {
        Request r = new Request("customer.create");
        r.setToken("abc123");
        r.put("first", "Ann\tMarie");
        r.put("note", "line1\nline2\r\nback\\slash");
        r.put("amount", 12345L);
        Request back = WireCodec.decodeRequest(WireCodec.encode(r));
        assertEquals("customer.create", back.getOp());
        assertEquals("abc123", back.getToken());
        assertEquals("Ann\tMarie", back.get("first"));
        assertEquals("line1\nline2\r\nback\\slash", back.get("note"));
        assertEquals("12345", back.get("amount"));
        assertNull(back.get("missing"));
        assertEquals(3, back.size());
    }

    public void testRequestWithoutOpIsRejected() {
        try {
            WireCodec.decodeRequest("P\tk\tv\n");
            fail("request without OP accepted");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().indexOf("OP") >= 0);
        }
    }

    public void testOkResponseRoundTrip() {
        Response r = Response.ok();
        r.put("id", 7L).put("name", "A\tB");
        r.addRow("items", new String[] {"1", "x\ty", ""});
        r.addRow("items", new String[] {"2", "z", "last"});
        Response back = WireCodec.decodeResponse(WireCodec.encode(r));
        assertTrue(back.isOk());
        assertEquals(7L, back.getLong("id"));
        assertEquals("A\tB", back.get("name"));
        assertEquals("", back.get("absent"));
        assertTrue(back.has("id"));
        assertFalse(back.has("absent"));
        assertEquals(2, back.rowCount("items"));
        String[] first = (String[]) back.rows("items").elementAt(0);
        assertEquals(3, first.length);
        assertEquals("x\ty", first[1]);
        assertEquals("", first[2]);
        assertEquals(0, back.rows("nothing").size());
    }

    public void testErrorResponseRoundTrip() {
        Response r = Response.error("DENIED", "You may not do that");
        Response back = WireCodec.decodeResponse(WireCodec.encode(r));
        assertFalse(back.isOk());
        assertEquals("DENIED", back.getCode());
        assertEquals("You may not do that", back.getMessage());
    }

    public void testResponseWithoutStatusIsRejected() {
        try {
            WireCodec.decodeResponse("F\tk\tv\n");
            fail("response without S line accepted");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    public void testEscapeUnescape() {
        String raw = "a\\b\tc\rd\ne";
        String esc = WireCodec.escape(raw);
        assertEquals(-1, esc.indexOf('\t'));
        assertEquals(-1, esc.indexOf('\n'));
        assertEquals(-1, esc.indexOf('\r'));
        assertEquals(raw, WireCodec.unescape(esc));
    }

    public void testSplitKeepsEmptyTrailingTokens() {
        Vector v = WireCodec.split("a\t\tb\t", '\t');
        assertEquals(4, v.size());
        assertEquals("a", v.elementAt(0));
        assertEquals("", v.elementAt(1));
        assertEquals("b", v.elementAt(2));
        assertEquals("", v.elementAt(3));
    }
}
