package com.amm.pi.server.integration;

import com.amm.pi.server.db.Faults;
import com.amm.pi.server.support.IntegrationCase;
import com.amm.pi.wire.Response;

/**
 * Each test arms a failure point inside a unit of work, proves the caller sees INTERNAL, and proves that nothing the unit
 * had already written survived; then it repeats the operation without the fault to prove the operation itself was valid.
 */
public class RollbackTest extends IntegrationCase {

    private void assertInternal(Response r) {
        assertFalse(r.isOk());
        assertEquals("INTERNAL", r.getCode());
        assertTrue(r.getMessage(), r.getMessage().indexOf("Nothing was changed") >= 0);
    }

    private long quoted() {
        long c = newCustomer();
        return quote(c, newProperty(c), 4);
    }

    public void testBindFailingAfterInvoicesLeavesNothing() throws Exception {
        long q = quoted();
        Faults.arm("bind.afterInvoices");
        assertInternal(raw(token("t_agent"), "policy.bind", "id", String.valueOf(q)));
        Faults.clear();
        assertEquals("QUOTE", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(q)));
        assertEquals(0L, count("SELECT COUNT(*) FROM invoice"));
        assertEquals(0L, count("SELECT COUNT(*) FROM commission"));
        assertEquals(0L, count("SELECT COUNT(*) FROM cession"));
        ok("t_agent", "policy.bind", "id", String.valueOf(q));
        assertEquals(4L, count("SELECT COUNT(*) FROM invoice"));
    }

    public void testBindFailingAfterCommissionLeavesNothing() throws Exception {
        long q = quoted();
        Faults.arm("bind.afterCommission");
        assertInternal(raw(token("t_agent"), "policy.bind", "id", String.valueOf(q)));
        Faults.clear();
        assertEquals("QUOTE", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(q)));
        assertEquals(0L, count("SELECT COUNT(*) FROM invoice"));
        assertEquals(0L, count("SELECT COUNT(*) FROM commission"));
    }

    public void testEndorsementRollsBack() throws Exception {
        long p = activePolicy(1);
        String before = text("SELECT total_premium FROM policy WHERE policy_id = ?", Long.valueOf(p));
        Faults.arm("endorse.afterPolicy");
        assertInternal(raw(token("t_agent"), "policy.endorse", "id", String.valueOf(p), "effective", ymd(10),
            "dwellingLimit", "34000000", "description", "More cover"));
        Faults.clear();
        assertEquals(0L, count("SELECT COUNT(*) FROM endorsement"));
        assertEquals(before, text("SELECT total_premium FROM policy WHERE policy_id = ?", Long.valueOf(p)));
        ok("t_agent", "policy.endorse", "id", String.valueOf(p), "effective", ymd(10), "dwellingLimit", "34000000",
            "description", "More cover");
        assertEquals(1L, count("SELECT COUNT(*) FROM endorsement"));
    }

    public void testCancellationRollsBack() throws Exception {
        long p = activePolicy(4);
        Faults.arm("cancel.afterInvoices");
        assertInternal(raw(token("t_uw"), "policy.cancel", "id", String.valueOf(p), "date", ymd(20), "reason", "Test"));
        Faults.clear();
        assertEquals("ACTIVE", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(p)));
        assertEquals(4L, count("SELECT COUNT(*) FROM invoice WHERE status = 'OPEN'"));
        assertEquals(0L, count("SELECT COUNT(*) FROM invoice WHERE status = 'VOID'"));
    }

    public void testPaymentPlanChangeRollsBack() throws Exception {
        long p = activePolicy(4);
        Faults.arm("plan.afterVoid");
        assertInternal(raw(token("t_bmgr"), "billing.plan", "policyId", String.valueOf(p), "installments", "2"));
        Faults.clear();
        assertEquals(4L, count("SELECT COUNT(*) FROM invoice WHERE status = 'OPEN'"));
        assertEquals(0L, count("SELECT COUNT(*) FROM invoice WHERE status = 'VOID'"));
    }

    public void testBillingPaymentRollsBack() throws Exception {
        long p = activePolicy(1);
        long inv = firstInvoice(p);
        Faults.arm("payment.afterInsert");
        assertInternal(raw(token("t_bill"), "billing.pay", "invoiceId", String.valueOf(inv), "amount", "1000",
            "method", "CASH", "reference", "R1"));
        Faults.clear();
        assertEquals(0L, count("SELECT COUNT(*) FROM payment"));
        assertEquals(0L, count("SELECT paid_amount FROM invoice WHERE invoice_id = ?", Long.valueOf(inv)));
    }

    public void testRefundRollsBack() throws Exception {
        long[] x = paidAndCancelledPolicy();
        String inv = String.valueOf(x[1]);
        long paid = count("SELECT paid_amount FROM invoice WHERE invoice_id = ?", Long.valueOf(x[1]));
        Faults.arm("refund.afterInsert");
        assertInternal(raw(token("t_bill"), "billing.refund", "invoiceId", inv, "amount", "1000", "method", "ACH", "reason", "Test"));
        Faults.clear();
        assertEquals(0L, count("SELECT COUNT(*) FROM payment WHERE kind = 'REFUND'"));
        assertEquals(paid, count("SELECT paid_amount FROM invoice WHERE invoice_id = ?", Long.valueOf(x[1])));
        ok("t_bill", "billing.refund", "invoiceId", inv, "amount", "1000", "method", "ACH", "reason", "Test");
    }

    public void testFirstNoticeOfLossRollsBack() throws Exception {
        long p = activePolicy(1);
        Faults.arm("fnol.afterInsert");
        assertInternal(raw(token("t_adj"), "claim.fnol", "policyId", String.valueOf(p), "lossDate", ymd(-1),
            "lossType", "FIRE", "description", "Kitchen fire", "estimate", "900000"));
        Faults.clear();
        assertEquals(0L, count("SELECT COUNT(*) FROM claim"));
        assertEquals(0L, count("SELECT COUNT(*) FROM claim_activity"));
    }

    public void testReserveRollsBack() throws Exception {
        long p = activePolicy(1);
        long claim = newClaim(p, "500000");
        String id = String.valueOf(claim);
        ok("t_adj", "claim.status", "id", id, "status", "INVESTIGATING", "note", "x");
        Faults.arm("reserve.afterRow");
        assertInternal(raw(token("t_adj"), "claim.reserve", "id", id, "category", "INDEMNITY", "change", "400000", "reason", "Initial"));
        Faults.clear();
        assertEquals(0L, count("SELECT COUNT(*) FROM claim_reserve"));
        assertEquals(0L, count("SELECT COALESCE(SUM(change_amount), 0) FROM claim_reserve"));
    }

    public void testClaimPaymentRollsBack() throws Exception {
        long p = activePolicy(1);
        long claim = investigatedClaim(p, "800000");
        Faults.arm("pay.afterInsert");
        assertInternal(raw(token("t_adj"), "claim.pay", "id", String.valueOf(claim), "category", "INDEMNITY",
            "payee", "Pat", "amount", "100000", "memo", "Part"));
        Faults.clear();
        assertEquals(0L, count("SELECT COUNT(*) FROM claim_payment"));
        assertEquals(0L, count("SELECT paid_total FROM claim WHERE claim_id = ?", Long.valueOf(claim)));
        assertEquals("PAID", ok("t_adj", "claim.pay", "id", String.valueOf(claim), "category", "INDEMNITY",
            "payee", "Pat", "amount", "100000", "memo", "Part").get("status"));
    }

    public void testApprovalRollsBackAndPaymentStaysPending() throws Exception {
        long p = activePolicy(1);
        long claim = investigatedClaim(p, "2000000");
        Response pay = ok("t_adj", "claim.pay", "id", String.valueOf(claim), "category", "INDEMNITY", "payee", "Pat",
            "amount", "1500000", "memo", "Large");
        String payId = pay.get("paymentId");
        Faults.arm("approve.afterPayment");
        assertInternal(raw(token("t_cmgr"), "claim.payment.decide", "id", payId, "decision", "APPROVE"));
        Faults.clear();
        assertEquals("PENDING", text("SELECT status FROM claim_payment WHERE payment_id = ?", Long.valueOf(payId)));
        assertEquals(0L, count("SELECT paid_total FROM claim WHERE claim_id = ?", Long.valueOf(claim)));
        ok("t_cmgr", "claim.payment.decide", "id", payId, "decision", "APPROVE");
        assertEquals("PAID", text("SELECT status FROM claim_payment WHERE payment_id = ?", Long.valueOf(payId)));
    }

    public void testSubrogationRecoveryRollsBack() throws Exception {
        long p = activePolicy(1);
        long claim = investigatedClaim(p, "700000");
        String id = String.valueOf(claim);
        ok("t_adj", "claim.pay", "id", id, "category", "INDEMNITY", "payee", "Pat", "amount", "300000", "memo", "Paid first");
        ok("t_adj", "claim.subro.open", "id", id, "party", "Acme", "demand", "300000");
        Faults.arm("recover.afterSubro");
        assertInternal(raw(token("t_adj"), "claim.subro.recover", "id", id, "amount", "100000"));
        Faults.clear();
        assertEquals(0L, count("SELECT recovered_amount FROM subrogation WHERE claim_id = ?", Long.valueOf(claim)));
        assertEquals("OPEN", text("SELECT status FROM subrogation WHERE claim_id = ?", Long.valueOf(claim)));
    }

    public void testFailureIsLoggedWithoutLeakingInternals() throws Exception {
        long p = activePolicy(1);
        Faults.arm("fnol.afterInsert");
        Response r = raw(token("t_adj"), "claim.fnol", "policyId", String.valueOf(p), "lossDate", ymd(-1),
            "lossType", "FIRE", "description", "x", "estimate", "1000");
        Faults.clear();
        assertEquals("INTERNAL", r.getCode());
        assertEquals(-1, r.getMessage().indexOf("IllegalStateException"));
        assertEquals(-1, r.getMessage().indexOf("at com.amm"));
        assertTrue(count("SELECT COUNT(*) FROM error_log") >= 1);
    }
}
