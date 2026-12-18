package com.amm.pi.server.security;

import com.amm.pi.server.util.ServiceException;
import junit.framework.TestCase;

public class PasswordHasherTest extends TestCase {

    public void testSaltsAreRandomHex() {
        String a = PasswordHasher.newSalt();
        String b = PasswordHasher.newSalt();
        assertEquals(32, a.length());
        assertTrue(a.matches("[0-9a-f]{32}"));
        assertFalse(a.equals(b));
    }

    public void testHashIsDeterministicPerSaltAndDiffersAcrossSalts() {
        String s1 = PasswordHasher.newSalt();
        String s2 = PasswordHasher.newSalt();
        String h1 = PasswordHasher.hash("Correct7horse", s1, 200);
        assertEquals(40, h1.length());
        assertEquals(h1, PasswordHasher.hash("Correct7horse", s1, 200));
        assertFalse(h1.equals(PasswordHasher.hash("Correct7horse", s2, 200)));
        assertFalse(h1.equals(PasswordHasher.hash("Correct7horsf", s1, 200)));
        assertFalse(h1.equals(PasswordHasher.hash("Correct7horse", s1, 201)));
    }

    public void testVerify() {
        String salt = PasswordHasher.newSalt();
        String h = PasswordHasher.hash("Secret12345", salt, 300);
        assertTrue(PasswordHasher.verify("Secret12345", salt, 300, h));
        assertFalse(PasswordHasher.verify("secret12345", salt, 300, h));
        assertFalse(PasswordHasher.verify("Secret12345", salt, 299, h));
    }

    public void testConstantTimeEquals() {
        assertTrue(PasswordHasher.constantTimeEquals("abc", "abc"));
        assertFalse(PasswordHasher.constantTimeEquals("abc", "abd"));
        assertFalse(PasswordHasher.constantTimeEquals("abc", "abcd"));
    }

    public void testPolicy() throws Exception {
        PasswordHasher.checkPolicy("longenough1");
        String[] bad = {null, "", "short1", "alllettersonly", "1234567890"};
        for (int i = 0; i < bad.length; i++) {
            try {
                PasswordHasher.checkPolicy(bad[i]);
                fail("accepted weak password '" + bad[i] + "'");
            } catch (ServiceException e) {
                assertEquals("WEAK_PASSWORD", e.getCode());
            }
        }
    }

    public void testGeneratedSecretsAreUniqueAndPassPolicy() throws Exception {
        String a = PasswordHasher.randomPassword();
        String b = PasswordHasher.randomPassword();
        assertFalse(a.equals(b));
        PasswordHasher.checkPolicy(a);
        String t = PasswordHasher.randomToken();
        assertTrue(t.matches("[0-9a-f]{32}"));
        assertFalse(t.equals(PasswordHasher.randomToken()));
    }

    public void testDefaultIterationsAreNotTrivial() {
        assertTrue(PasswordHasher.DEFAULT_ITERATIONS >= 10000);
    }
}
