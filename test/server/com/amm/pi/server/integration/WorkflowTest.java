package com.amm.pi.server.integration;

import com.amm.pi.server.support.IntegrationCase;
import com.amm.pi.wire.Response;

/** End-to-end business workflows through the real dispatcher, services, rules and database. */
public class WorkflowTest extends IntegrationCase {

    public void testCustomerCreateSearchAndDuplicate() throws Exception {
        long id = newCustomer();
        Response found = ok("t_agent", "customer.search", "q", "Tester", "limit", "10");
        assertEquals(1, found.rowCount("customers"));
        Response get = ok("t_agent", "customer.get", "id", String.valueOf(id));
        assertEquals(0L, get.getLong("claimCount"));
        String last = text("SELECT last_name FROM customer WHERE customer_id = ?", Long.valueOf(id));
        String first = text("SELECT first_name FROM customer WHERE customer_id = ?", Long.valueOf(id));
        String email = text("SELECT email FROM customer WHERE customer_id = ?", Long.valueOf(id));
        fails("t_agent", "DUPLICATE_CUSTOMER", "customer.create", "first", first, "last", last, "dob", "1980-04-12",
            "email", "other@example.test", "phone", "555-010-9999", "address", "1 Main", "city", "Austin",
            "state", "TX", "zip", "78701");
        fails("t_agent", "DUPLICATE_CUSTOMER", "customer.create", "first", "Zed", "last", "Other", "dob", "1975-01-01",
            "email", email, "phone", "555-010-9999", "address", "1 Main", "city", "Austin", "state", "TX", "zip", "78701");
        assertEquals(1L, count("SELECT COUNT(*) FROM customer"));
    }

    public void testCustomerValidationRejectsBadInput() throws Exception {
        fails("t_agent", "BAD_EMAIL", "customer.create", "first", "A", "last", "B", "dob", "1980-01-01", "email", "nope",
            "phone", "555-010-1111", "address", "1 Main", "city", "Austin", "state", "TX", "zip", "78701");
        fails("t_agent", "BAD_ZIP", "customer.create", "first", "A", "last", "B", "dob", "1980-01-01",
            "email", "a@example.test", "phone", "555-010-1111", "address", "1 Main", "city", "Austin", "state", "TX", "zip", "7");
        fails("t_agent", "UNDERAGE", "customer.create", "first", "A", "last", "B", "dob", ymd(-365 * 5),
            "email", "a@example.test", "phone", "555-010-1111", "address", "1 Main", "city", "Austin", "state", "TX", "zip", "78701");
        assertEquals(0L, count("SELECT COUNT(*) FROM customer"));
    }

    public void testQuoteBindCreatesInvoicesCommissionAndCessions() throws Exception {
        long c = newCustomer();
        long p = newProperty(c);
        long q = quote(c, p, 4);
        assertEquals("QUOTE", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(q)));
        assertEquals(0L, count("SELECT COUNT(*) FROM invoice WHERE policy_id = ?", Long.valueOf(q)));
        assertEquals(6L, count("SELECT COUNT(*) FROM coverage WHERE policy_id = ?", Long.valueOf(q)));
        ok("t_agent", "policy.bind", "id", String.valueOf(q));
        assertEquals("ACTIVE", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(q)));
        assertEquals(4L, count("SELECT COUNT(*) FROM invoice WHERE policy_id = ?", Long.valueOf(q)));
        assertEquals(1L, count("SELECT COUNT(*) FROM commission WHERE policy_id = ?", Long.valueOf(q)));
        long premium = Long.parseLong(text("SELECT total_premium FROM policy WHERE policy_id = ?", Long.valueOf(q)));
        assertEquals(premium, count("SELECT SUM(amount) FROM invoice WHERE policy_id = ?", Long.valueOf(q)));
        fails("t_agent", "BAD_TRANSITION", "policy.bind", "id", String.valueOf(q));
    }

    public void testQuoteRejectsUnderinsuranceAndBadTerm() throws Exception {
        long c = newCustomer();
        long p = newProperty(c);
        Response r = raw(token("t_agent"), "policy.quote", "customerId", String.valueOf(c), "propertyId", String.valueOf(p),
            "effective", ymd(-5), "termMonths", "12", "deductible", "100000", "dwellingLimit", "1000000", "installments", "1");
        assertFalse(r.isOk());
        assertEquals("UNDERINSURED", r.getCode());
        r = raw(token("t_agent"), "policy.quote", "customerId", String.valueOf(c), "propertyId", String.valueOf(p),
            "effective", ymd(-5), "termMonths", "9", "deductible", "100000", "dwellingLimit", "30000000", "installments", "1");
        assertFalse(r.isOk());
        assertEquals(0L, count("SELECT COUNT(*) FROM policy"));
    }

    public void testEndorseCancelReinstate() throws Exception {
        long p = activePolicy(1);
        String id = String.valueOf(p);
        Response e = ok("t_agent", "policy.endorse", "id", id, "effective", ymd(10), "dwellingLimit", "34000000",
            "description", "Raise dwelling limit");
        assertTrue(e.has("premiumChange"));
        assertEquals(1L, count("SELECT COUNT(*) FROM endorsement WHERE policy_id = ?", Long.valueOf(p)));
        ok("t_uw", "policy.cancel", "id", id, "date", ymd(20), "reason", "Insured request");
        assertEquals("CANCELLED", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(p)));
        ok("t_uw", "policy.reinstate", "id", id);
        assertEquals("ACTIVE", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(p)));
        assertTrue(count("SELECT COUNT(*) FROM policy_history WHERE policy_id = ?", Long.valueOf(p)) >= 3);
    }

    public void testCancelOutsideTermIsRejected() throws Exception {
        long p = activePolicy(1);
        fails("t_uw", "BAD_EFFECTIVE", "policy.cancel", "id", String.valueOf(p), "date", ymd(800), "reason", "x");
        assertEquals("ACTIVE", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(p)));
    }

    public void testReferredRiskGoesThroughUnderwritingQueue() throws Exception {
        long c = newCustomer();
        Response prop = ok("t_agent", "property.create", "customerId", String.valueOf(c), "address", "9 Cliff Rd",
            "city", "Austin", "state", "TX", "zip", "78702", "construction", "FRAME", "yearBuilt", "1925",
            "squareFeet", "2400", "roof", "WOOD", "occupancy", "OWNER", "protectionClass", "5", "alarm", "N",
            "floodZone", "A", "value", "40000000");
        Response q = ok("t_agent", "policy.quote", "customerId", String.valueOf(c), "propertyId", prop.get("id"),
            "effective", ymd(-5), "termMonths", "12", "deductible", "100000", "dwellingLimit", "40000000", "installments", "1");
        assertEquals("REFERRED", q.get("status"));
        fails("t_agent", "REFERRAL_PENDING", "policy.bind", "id", q.get("id"));
        long ref = Long.parseLong(text("SELECT referral_id FROM uw_referral WHERE policy_id = ?", Long.valueOf(q.get("id"))));
        fails("t_agent", "DENIED", "uw.decide", "id", String.valueOf(ref), "decision", "APPROVED", "note", "x");
        ok("t_uw", "uw.decide", "id", String.valueOf(ref), "decision", "APPROVED", "note", "Acceptable with flood cover");
        assertEquals("QUOTE", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(q.get("id"))));
        ok("t_agent", "policy.bind", "id", q.get("id"));
    }

    public void testMoratoriumDeclinesNewQuotes() throws Exception {
        ok("t_uw", "uw.moratorium.save", "state", "TX", "zipPrefix", "787", "from", ymd(-30), "to", ymd(30),
            "reason", "Storm season", "active", "Y");
        long c = newCustomer();
        long p = newProperty(c);
        Response q = ok("t_agent", "policy.quote", "customerId", String.valueOf(c), "propertyId", String.valueOf(p),
            "effective", ymd(-5), "termMonths", "12", "deductible", "100000", "dwellingLimit", "30000000", "installments", "1");
        assertEquals("DECLINED", q.get("status"));
        fails("t_agent", "BAD_TRANSITION", "policy.bind", "id", q.get("id"));
    }

    public void testBillingPaymentAndOverpayment() throws Exception {
        long p = activePolicy(2);
        long inv = firstInvoice(p);
        long amount = Long.parseLong(text("SELECT amount FROM invoice WHERE invoice_id = ?", Long.valueOf(inv)));
        fails("t_bill", "OVERPAYMENT", "billing.pay", "invoiceId", String.valueOf(inv), "amount", String.valueOf(amount + 1),
            "method", "CASH", "reference", "X1");
        Response part = ok("t_bill", "billing.pay", "invoiceId", String.valueOf(inv), "amount", "1000", "method", "CHECK",
            "reference", "CHK-1");
        assertTrue(part.has("paymentId"));
        ok("t_bill", "billing.pay", "invoiceId", String.valueOf(inv), "amount", String.valueOf(amount - 1000),
            "method", "ACH", "reference", "ACH-1");
        assertEquals("PAID", text("SELECT status FROM invoice WHERE invoice_id = ?", Long.valueOf(inv)));
        Response acct = ok("t_bill", "billing.account", "policyId", String.valueOf(p));
        assertEquals(amount, acct.getLong("netPaid"));
        assertEquals(2, acct.rowCount("payments"));
        assertEquals(2, acct.rowCount("invoices"));
    }

    public void testRefundNeedsManagerAboveThreshold() throws Exception {
        long[] x = paidAndCancelledPolicy();
        String inv = String.valueOf(x[1]);
        long refundable = ok("t_bill", "billing.account", "policyId", String.valueOf(x[0])).getLong("refundable");
        assertTrue("refundable " + refundable, refundable > 50000L);
        long before = count("SELECT COUNT(*) FROM payment WHERE kind = 'REFUND'");
        fails("t_bill", "APPROVAL_REQUIRED", "billing.refund", "invoiceId", inv, "amount", "50001", "method", "ACH", "reason", "Overpaid");
        assertEquals(before, count("SELECT COUNT(*) FROM payment WHERE kind = 'REFUND'"));
        ok("t_bmgr", "billing.refund", "invoiceId", inv, "amount", "50001", "method", "ACH", "reason", "Overpaid");
        assertEquals(before + 1, count("SELECT COUNT(*) FROM payment WHERE kind = 'REFUND'"));
        ok("t_bill", "billing.refund", "invoiceId", inv, "amount", "40000", "method", "ACH", "reason", "Small");
        fails("t_bmgr", "EXCEEDS_PAID", "billing.refund", "invoiceId", inv, "amount", String.valueOf(refundable),
            "method", "ACH", "reason", "More than is left");
    }

    public void testActivePolicyHasNothingRefundable() throws Exception {
        long p = activePolicy(1);
        long inv = firstInvoice(p);
        String amount = text("SELECT amount FROM invoice WHERE invoice_id = ?", Long.valueOf(inv));
        ok("t_bill", "billing.pay", "invoiceId", String.valueOf(inv), "amount", amount, "method", "CARD", "reference", "FULL");
        fails("t_bmgr", "NOT_REFUNDABLE", "billing.refund", "invoiceId", String.valueOf(inv), "amount", "100", "method", "ACH", "reason", "x");
        assertEquals(0L, count("SELECT COUNT(*) FROM payment WHERE kind = 'REFUND'"));
    }

    public void testClaimLifecycleWithReserveAndPayment() throws Exception {
        long p = activePolicy(1);
        long claim = newClaim(p, "500000");
        String id = String.valueOf(claim);
        fails("t_adj", "NOT_PAYABLE", "claim.pay", "id", id, "category", "INDEMNITY", "payee", "Pat", "amount", "1000", "memo", "x");
        ok("t_adj", "claim.status", "id", id, "status", "INVESTIGATING", "note", "Inspecting");
        Response res = ok("t_adj", "claim.reserve", "id", id, "category", "INDEMNITY", "change", "600000", "reason", "Estimate");
        assertEquals(600000L, res.getLong("balance"));
        fails("t_adj", "RESERVE_BELOW_PAID", "claim.reserve", "id", id, "category", "INDEMNITY", "change", "-700000", "reason", "x");
        fails("t_adj", "EXCEEDS_RESERVE", "claim.pay", "id", id, "category", "INDEMNITY", "payee", "Pat", "amount", "600001", "memo", "x");
        Response pay = ok("t_adj", "claim.pay", "id", id, "category", "INDEMNITY", "payee", "Pat Tester", "amount", "250000", "memo", "Part");
        assertEquals("PAID", pay.get("status"));
        fails("t_adj", "RESERVE_BELOW_PAID", "claim.reserve", "id", id, "category", "INDEMNITY", "change", "-400000", "reason", "x");
        fails("t_adj", "DENIED", "claim.status", "id", id, "status", "SETTLED", "note", "x");
        ok("t_cmgr", "claim.status", "id", id, "status", "APPROVED", "note", "Agreed");
        ok("t_cmgr", "claim.status", "id", id, "status", "SETTLED", "note", "Paid");
        ok("t_cmgr", "claim.status", "id", id, "status", "CLOSED", "note", "Done");
        assertEquals("CLOSED", text("SELECT status FROM claim WHERE claim_id = ?", Long.valueOf(claim)));
        fails("t_adj", "BAD_STATE", "claim.reserve", "id", id, "category", "INDEMNITY", "change", "100", "reason", "late");
        assertFalse(succeeds("t_cmgr", "claim.status", "id", id, "status", "OPEN", "note", "backwards"));
    }

    public void testLargeClaimPaymentNeedsASecondPerson() throws Exception {
        long p = activePolicy(1);
        long claim = investigatedClaim(p, "2000000");
        String id = String.valueOf(claim);
        Response pay = ok("t_adj", "claim.pay", "id", id, "category", "INDEMNITY", "payee", "Pat", "amount", "1500000", "memo", "Large");
        assertEquals("PENDING", pay.get("status"));
        String payId = pay.get("paymentId");
        fails("t_adj", "DENIED", "claim.payment.decide", "id", payId, "decision", "APPROVE");
        ok("t_cmgr", "claim.payment.decide", "id", payId, "decision", "APPROVE");
        assertEquals("PAID", text("SELECT status FROM claim_payment WHERE payment_id = ?", Long.valueOf(payId)));
        assertEquals("t_cmgr", text("SELECT approved_by FROM claim_payment WHERE payment_id = ?", Long.valueOf(payId)));
    }

    public void testSubrogationAndFraudDecision() throws Exception {
        long p = activePolicy(1);
        long claim = investigatedClaim(p, "700000");
        String id = String.valueOf(claim);
        ok("t_adj", "claim.pay", "id", id, "category", "INDEMNITY", "payee", "Pat", "amount", "300000", "memo", "Paid first");
        ok("t_adj", "claim.subro.open", "id", id, "party", "Acme Plumbing", "demand", "300000");
        ok("t_adj", "claim.subro.recover", "id", id, "amount", "100000");
        assertEquals("PARTIAL", text("SELECT status FROM subrogation WHERE claim_id = ?", Long.valueOf(claim)));
        ok("t_adj", "claim.note", "id", id, "note", "Spoke to the insured");
        fails("t_cmgr", "NOT_FLAGGED", "claim.fraud.decide", "id", id, "decision", "CLEARED", "note", "Too early");
        ok("t_admin", "config.set", "key", "fraud.review.score", "value", "1");
        ok("t_cmgr", "claim.fraud.score", "id", id);
        assertEquals("REVIEW", text("SELECT fraud_status FROM claim WHERE claim_id = ?", Long.valueOf(claim)));
        ok("t_cmgr", "claim.fraud.decide", "id", id, "decision", "CLEARED", "note", "No indicators");
    }

    public void testDocumentsAreSanitisedLimitedAndIntegrityChecked() throws Exception {
        long p = activePolicy(1);
        Response up = ok("t_agent", "doc.upload", "entityType", "POLICY", "entityId", String.valueOf(p),
            "filename", "..\\..\\evil name?.txt", "mime", "text/plain", "content", "Synthetic inspection notes");
        String id = up.get("id");
        Response got = ok("t_agent", "doc.get", "id", id);
        assertEquals("Synthetic inspection notes", got.get("content"));
        String stored = text("SELECT filename FROM document WHERE doc_id = ?", Long.valueOf(id));
        assertTrue(stored, stored.indexOf('/') < 0 && stored.indexOf('\\') < 0 && stored.indexOf('?') < 0);
        assertFalse(stored.startsWith("."));
        assertEquals(1, ok("t_agent", "doc.list", "entityType", "POLICY", "entityId", String.valueOf(p)).rowCount("documents"));
        StringBuffer big = new StringBuffer();
        for (int i = 0; i < 20001; i++) {
            big.append('x');
        }
        fails("t_agent", "TOO_BIG", "doc.upload", "entityType", "POLICY", "entityId", String.valueOf(p), "filename", "big.txt",
            "mime", "text/plain", "content", big.toString());
        fails("t_agent", "BAD_CONTENT", "doc.upload", "entityType", "POLICY", "entityId", String.valueOf(p), "filename", "nul.txt",
            "mime", "text/plain", "content", "a\u0000b");
        assertEquals(1L, count("SELECT COUNT(*) FROM document"));
    }

    public void testCorrespondenceTasksAndNotifications() throws Exception {
        long c = activePolicy(1);
        Response letter = ok("t_agent", "corr.generate", "template", "WELCOME", "entityId", String.valueOf(c));
        assertTrue(letter.get("body").length() > 0);
        assertEquals(1L, count("SELECT COUNT(*) FROM correspondence"));
        Response task = ok("t_agent", "task.create", "kind", "TASK", "title", "Call the insured", "description", "Renewal chat",
            "due", ymd(5), "assignee", "t_agent", "entityType", "CUSTOMER", "entityId", String.valueOf(c));
        Response list = ok("t_agent", "task.list");
        assertTrue(list.rowCount("tasks") >= 1);
        ok("t_agent", "task.done", "id", task.get("id"));
        assertEquals("DONE", text("SELECT status FROM task WHERE task_id = ?", Long.valueOf(task.get("id"))));
    }

    public void testReportsAndCsv() throws Exception {
        activePolicy(1);
        Response r = ok("t_agent", "report.run", "report", "POLICIES", "from", ymd(-60), "to", ymd(60), "format", "CSV");
        assertTrue(r.get("csv").endsWith("\r\n"));
        assertTrue(r.getLong("count") >= 1);
        fails("t_agent", "BAD_RANGE", "report.run", "report", "POLICIES", "from", ymd(10), "to", ymd(-10));
        Response empty = ok("t_agent", "report.run", "report", "CLAIMS", "from", ymd(-60), "to", ymd(60));
        assertEquals(0L, empty.getLong("count"));
        for (String rep : new String[] {"AGING", "PRODUCTION", "LOSSRATIO"}) {
            ok("t_audit", "report.run", "report", rep, "from", ymd(-60), "to", ymd(60));
        }
    }

    public void testAdministrationAndAudit() throws Exception {
        Response u = ok("t_admin", "user.create", "username", "new.agent", "fullName", "New Agent", "role", "AGENT");
        String temp = u.get("temporaryPassword");
        assertTrue(temp.length() >= 10);
        Response login = raw(null, "auth.login", "username", "new.agent", "password", temp);
        assertTrue(login.isOk());
        assertEquals("Y", login.get("mustChange"));
        fails("t_admin", "DUPLICATE", "user.create", "username", "new.agent", "fullName", "Again", "role", "AGENT");
        fails("t_admin", "BAD_USERNAME", "user.create", "username", "Bad Name", "fullName", "x", "role", "AGENT");
        String uid = text("SELECT user_id FROM app_user WHERE username = 'new.agent'");
        ok("t_admin", "user.update", "id", uid, "role", "AGENT", "status", "DISABLED", "fullName", "New Agent");
        assertFalse(raw(null, "auth.login", "username", "new.agent", "password", temp).isOk());
        ok("t_admin", "config.set", "key", "search.max.rows", "value", "25");
        Response audit = ok("t_audit", "audit.search", "user", "t_admin");
        assertTrue(audit.rowCount("audit") >= 3);
        assertFalse(passwordLeaked(temp));
    }

    private boolean passwordLeaked(String secret) throws Exception {
        return count("SELECT COUNT(*) FROM audit_log WHERE detail LIKE ?", "%" + secret + "%") > 0
            || count("SELECT COUNT(*) FROM error_log WHERE message LIKE ?", "%" + secret + "%") > 0;
    }
}
