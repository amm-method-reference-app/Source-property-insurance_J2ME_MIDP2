package com.amm.pi.server.integration;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.security.Authenticator;
import com.amm.pi.server.security.Sessions;
import com.amm.pi.server.support.IntegrationCase;
import com.amm.pi.server.web.Dispatcher;
import com.amm.pi.wire.Response;
import java.sql.Connection;

/** Authentication, sessions, lockout and the role matrix, all enforced at the dispatcher boundary. */
public class SecurityTest extends IntegrationCase {

    public void testLoginReturnsRolePermissionsAndToken() {
        Response r = raw(null, "auth.login", "username", "t_agent", "password", passwords.get("t_agent"));
        assertTrue(r.isOk());
        assertEquals("AGENT", r.get("role"));
        assertEquals("N", r.get("mustChange"));
        assertEquals(32, r.get("token").length());
        assertTrue(r.get("perms").indexOf("POLICY_BIND") >= 0);
        assertEquals(-1, r.get("perms").indexOf("ADMIN_USERS"));
        assertEquals("Test AGENT", r.get("fullName"));
    }

    public void testBadCredentialsGiveOneGenericAnswer() {
        Response wrong = raw(null, "auth.login", "username", "t_agent", "password", "not-the-password1");
        Response unknown = raw(null, "auth.login", "username", "nobody", "password", "not-the-password1");
        assertEquals("LOGIN_FAILED", wrong.getCode());
        assertEquals("LOGIN_FAILED", unknown.getCode());
        assertEquals(wrong.getMessage(), unknown.getMessage());
    }

    public void testLockoutAfterFiveFailuresEvenForTheRightPassword() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertEquals("LOGIN_FAILED", raw(null, "auth.login", "username", "t_bill", "password", "wrong-pass-" + i).getCode());
        }
        Response locked = raw(null, "auth.login", "username", "t_bill", "password", passwords.get("t_bill"));
        assertFalse(locked.isOk());
        assertEquals("LOCKED", locked.getCode());
        assertNotNull(text("SELECT locked_until FROM app_user WHERE username = 't_bill'"));
        assertEquals(-1, locked.getMessage().indexOf(passwords.get("t_bill")));
    }

    public void testSuccessfulLoginResetsTheFailureCounter() throws Exception {
        for (int i = 0; i < 3; i++) {
            raw(null, "auth.login", "username", "t_uw", "password", "wrong-pass-" + i);
        }
        assertTrue(raw(null, "auth.login", "username", "t_uw", "password", passwords.get("t_uw")).isOk());
        assertEquals("0", text("SELECT failed_logins FROM app_user WHERE username = 't_uw'"));
    }

    public void testNoTokenAndBadTokenAreRefused() {
        assertEquals("NOT_LOGGED_IN", raw(null, "customer.search", "q", "a").getCode());
        assertEquals("NOT_LOGGED_IN", raw("00000000000000000000000000000000", "customer.search", "q", "a").getCode());
    }

    public void testLogoutEndsTheSession() {
        String t = token("t_agent");
        assertTrue(raw(t, "customer.search", "q", "a", "limit", "5").isOk());
        assertTrue(raw(t, "auth.logout").isOk());
        assertEquals("NOT_LOGGED_IN", raw(t, "customer.search", "q", "a").getCode());
    }

    public void testIdleSessionExpires() throws Exception {
        sessions = new Sessions(30L);
        dispatcher = new Dispatcher(db, config, sessions, jobs);
        Response r = raw(null, "auth.login", "username", "t_agent", "password", passwords.get("t_agent"));
        String t = r.get("token");
        Thread.sleep(120L);
        assertEquals("SESSION_EXPIRED", raw(t, "customer.search", "q", "a").getCode());
    }

    public void testMustChangePasswordGate() throws Exception {
        db.tx(new Database.Work<Object>() {
            public Object run(Connection c) throws Exception {
                Authenticator.createUser(c, "t_new", "New Person", "AGENT", "Temporary99x", true);
                return null;
            }
        });
        Response login = raw(null, "auth.login", "username", "t_new", "password", "Temporary99x");
        assertTrue(login.isOk());
        assertEquals("Y", login.get("mustChange"));
        String t = login.get("token");
        assertEquals("PASSWORD_CHANGE_REQUIRED", raw(t, "customer.search", "q", "a").getCode());
        assertEquals("WEAK_PASSWORD", raw(t, "auth.password", "oldPassword", "Temporary99x", "newPassword", "short1").getCode());
        assertFalse(raw(t, "auth.password", "oldPassword", "Temporary99x", "newPassword", "Temporary99x").isOk());
        assertFalse(raw(t, "auth.password", "oldPassword", "wrong-old-pass1", "newPassword", "Brand-new-pass7").isOk());
        assertTrue(raw(t, "auth.password", "oldPassword", "Temporary99x", "newPassword", "Brand-new-pass7").isOk());
        assertTrue(raw(t, "customer.search", "q", "a", "limit", "5").isOk());
        assertFalse(raw(null, "auth.login", "username", "t_new", "password", "Temporary99x").isOk());
        assertTrue(raw(null, "auth.login", "username", "t_new", "password", "Brand-new-pass7").isOk());
    }

    public void testStoredPasswordsAreSaltedHashesNotPlainText() throws Exception {
        String h1 = text("SELECT pw_hash FROM app_user WHERE username = 't_agent'");
        String s1 = text("SELECT salt FROM app_user WHERE username = 't_agent'");
        String s2 = text("SELECT salt FROM app_user WHERE username = 't_uw'");
        assertEquals(40, h1.length());
        assertFalse(s1.equals(s2));
        assertEquals(-1, h1.indexOf(passwords.get("t_agent")));
        assertEquals(0L, count("SELECT COUNT(*) FROM app_user WHERE pw_hash = ?", passwords.get("t_agent")));
    }

    public void testRoleMatrixDeniesWhatTheRoleDoesNotHold() throws Exception {
        String[][] denied = {
            {"t_agent", "user.list"}, {"t_agent", "audit.search"}, {"t_agent", "config.set"}, {"t_agent", "billing.pay"},
            {"t_agent", "claim.reserve"}, {"t_agent", "job.run"}, {"t_agent", "uw.decide"},
            {"t_audit", "customer.create"}, {"t_audit", "policy.quote"}, {"t_audit", "billing.pay"}, {"t_audit", "user.create"},
            {"t_adj", "claim.payment.decide"}, {"t_adj", "user.list"}, {"t_adj", "billing.refund"},
            {"t_bill", "config.set"}, {"t_bill", "claim.pay"}, {"t_bill", "policy.bind"},
            {"t_uw", "billing.pay"}, {"t_uw", "claim.pay"}, {"t_uw", "user.create"},
            {"t_cmgr", "billing.pay"}, {"t_cmgr", "config.set"},
            {"t_bmgr", "claim.pay"}, {"t_admin", "claim.pay"}, {"t_admin", "policy.bind"},
        };
        for (int i = 0; i < denied.length; i++) {
            fails(denied[i][0], "DENIED", denied[i][1]);
        }
        assertTrue(count("SELECT COUNT(*) FROM audit_log WHERE outcome = 'DENIED'") >= denied.length);
    }

    public void testGrantedOperationsActuallyWork() {
        assertTrue(raw(token("t_admin"), "user.list").isOk());
        assertTrue(raw(token("t_audit"), "audit.search").isOk());
        assertTrue(raw(token("t_admin"), "config.list").isOk());
        assertTrue(raw(token("t_audit"), "customer.search", "q", "a", "limit", "5").isOk());
        assertTrue(raw(token("t_agent"), "system.ping").isOk());
    }

    public void testUnknownAndMalformedOperations() {
        fails("t_agent", "UNKNOWN_OP", "no.such.op");
        assertEquals("BAD_REQUEST", raw(token("t_agent"), "Bad Op!").getCode());
        StringBuffer longOp = new StringBuffer();
        for (int i = 0; i < 41; i++) {
            longOp.append('a');
        }
        assertEquals("BAD_REQUEST", raw(token("t_agent"), longOp.toString()).getCode());
        assertEquals("BAD_REQUEST", raw(null, "x'; DROP TABLE customer;--").getCode());
    }

    public void testSqlInjectionAttemptsAreInert() throws Exception {
        newCustomer();
        Response r = ok("t_agent", "customer.search", "q", "x' OR '1'='1", "limit", "50");
        assertEquals(0, r.rowCount("customers"));
        r = ok("t_agent", "customer.search", "q", "%", "limit", "50");
        assertEquals(0, r.rowCount("customers"));
        assertEquals(1L, count("SELECT COUNT(*) FROM customer"));
    }

    public void testWireTextEntryPointHandlesGarbage() {
        String reply = dispatcher.handleText("this is not a request");
        assertTrue(reply.startsWith("S\tERR"));
        String ok = dispatcher.handleText("OP\tsystem.ping\n");
        assertTrue(ok, ok.startsWith("S\tERR") || ok.startsWith("S\tOK"));
    }

    public void testOperationCatalogue() {
        java.util.List<String> ops = dispatcher.operations();
        assertTrue("operations: " + ops.size(), ops.size() >= 80);
        assertTrue(ops.contains("auth.login"));
        assertTrue(ops.contains("policy.bind"));
        assertTrue(ops.contains("claim.pay"));
        java.util.List<String> sorted = new java.util.ArrayList<String>(ops);
        java.util.Collections.sort(sorted);
        assertEquals(sorted, ops);
    }
}
