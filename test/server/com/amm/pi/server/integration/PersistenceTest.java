package com.amm.pi.server.integration;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.support.IntegrationCase;
import com.amm.pi.wire.Response;

/** Work acknowledged to a caller must still be there after the database is closed and reopened. */
public class PersistenceTest extends IntegrationCase {

    public void testBoundPolicyAndPaymentSurviveARestart() throws Exception {
        long p = activePolicy(2);
        long inv = firstInvoice(p);
        ok("t_bill", "billing.pay", "invoiceId", String.valueOf(inv), "amount", "2500", "method", "CASH", "reference", "P1");
        String no = text("SELECT policy_no FROM policy WHERE policy_id = ?", Long.valueOf(p));
        db.shutdown();

        db = new Database(db.getUrl(), "SA", "");
        buildServices();
        assertEquals(no, text("SELECT policy_no FROM policy WHERE policy_id = ?", Long.valueOf(p)));
        assertEquals(2500L, count("SELECT paid_amount FROM invoice WHERE invoice_id = ?", Long.valueOf(inv)));
        Response acct = ok("t_bill", "billing.account", "policyId", String.valueOf(p));
        assertEquals(no, acct.get("policyNo"));
        assertEquals(1, acct.rowCount("payments"));
    }

    public void testNumberingContinuesAfterARestartWithoutReuse() throws Exception {
        long first = activePolicy(1);
        String firstNo = text("SELECT policy_no FROM policy WHERE policy_id = ?", Long.valueOf(first));
        db.shutdown();
        db = new Database(db.getUrl(), "SA", "");
        buildServices();
        long second = activePolicy(1);
        String secondNo = text("SELECT policy_no FROM policy WHERE policy_id = ?", Long.valueOf(second));
        assertFalse(firstNo.equals(secondNo));
        assertTrue(second > first);
    }

    public void testSessionsDoNotSurviveARestart() throws Exception {
        String t = token("t_agent");
        db.shutdown();
        db = new Database(db.getUrl(), "SA", "");
        buildServices();
        assertEquals("NOT_LOGGED_IN", raw(t, "customer.search", "q", "a").getCode());
        assertTrue(raw(null, "auth.login", "username", "t_agent", "password", passwords.get("t_agent")).isOk());
    }
}
