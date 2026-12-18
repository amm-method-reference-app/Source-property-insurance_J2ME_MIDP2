package com.amm.pi.server.integration;

import com.amm.pi.server.support.IntegrationCase;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/** Many callers racing for the same money or the same unique record: the totals must still add up. */
public class ConcurrencyTest extends IntegrationCase {

    private List<Response> race(int threads, final String user, final Request[] requests) throws Exception {
        final String tok = token(user);
        final List<Response> results = new ArrayList<Response>();
        final CountDownLatch ready = new CountDownLatch(threads);
        final CountDownLatch go = new CountDownLatch(1);
        List<Thread> ts = new ArrayList<Thread>();
        for (int i = 0; i < threads; i++) {
            final Request r = requests[i];
            r.setToken(tok);
            Thread t = new Thread() {
                public void run() {
                    ready.countDown();
                    try {
                        go.await();
                    } catch (InterruptedException e) {
                        return;
                    }
                    Response resp = dispatcher.dispatch(r);
                    synchronized (results) {
                        results.add(resp);
                    }
                }
            };
            ts.add(t);
            t.start();
        }
        ready.await();
        go.countDown();
        for (int i = 0; i < ts.size(); i++) {
            ts.get(i).join(60000L);
        }
        assertEquals(threads, results.size());
        return results;
    }

    private int okCount(List<Response> rs) {
        int n = 0;
        for (int i = 0; i < rs.size(); i++) {
            if (rs.get(i).isOk()) {
                n++;
            }
        }
        return n;
    }

    public void testOnlyOnePaymentWinsTheWholeInvoice() throws Exception {
        long p = activePolicy(1);
        long inv = firstInvoice(p);
        long amount = Long.parseLong(text("SELECT amount FROM invoice WHERE invoice_id = ?", Long.valueOf(inv)));
        Request[] reqs = new Request[8];
        for (int i = 0; i < reqs.length; i++) {
            reqs[i] = new Request("billing.pay");
            reqs[i].put("invoiceId", String.valueOf(inv));
            reqs[i].put("amount", String.valueOf(amount));
            reqs[i].put("method", "CARD");
            reqs[i].put("reference", "RACE-" + i);
        }
        List<Response> rs = race(reqs.length, "t_bill", reqs);
        assertEquals(1, okCount(rs));
        for (int i = 0; i < rs.size(); i++) {
            if (!rs.get(i).isOk()) {
                assertTrue(rs.get(i).getCode(), "OVERPAYMENT".equals(rs.get(i).getCode()) || "NOT_PAYABLE".equals(rs.get(i).getCode()));
            }
        }
        assertEquals(amount, count("SELECT paid_amount FROM invoice WHERE invoice_id = ?", Long.valueOf(inv)));
        assertEquals(amount, count("SELECT SUM(amount) FROM payment WHERE invoice_id = ? AND kind = 'PAYMENT'", Long.valueOf(inv)));
        assertEquals(1L, count("SELECT COUNT(*) FROM payment WHERE invoice_id = ?", Long.valueOf(inv)));
    }

    public void testPartPaymentsNeverExceedTheInvoice() throws Exception {
        long p = activePolicy(1);
        long inv = firstInvoice(p);
        long amount = Long.parseLong(text("SELECT amount FROM invoice WHERE invoice_id = ?", Long.valueOf(inv)));
        long slice = amount / 3 + 1;
        Request[] reqs = new Request[10];
        for (int i = 0; i < reqs.length; i++) {
            reqs[i] = new Request("billing.pay");
            reqs[i].put("invoiceId", String.valueOf(inv));
            reqs[i].put("amount", String.valueOf(slice));
            reqs[i].put("method", "ACH");
            reqs[i].put("reference", "SLICE-" + i);
        }
        List<Response> rs = race(reqs.length, "t_bill", reqs);
        int accepted = okCount(rs);
        assertEquals(2, accepted);
        long paid = count("SELECT paid_amount FROM invoice WHERE invoice_id = ?", Long.valueOf(inv));
        assertEquals(slice * accepted, paid);
        assertTrue(paid <= amount);
        assertEquals(paid, count("SELECT SUM(amount) FROM payment WHERE invoice_id = ?", Long.valueOf(inv)));
    }

    public void testClaimPaymentsNeverExceedTheReserve() throws Exception {
        long p = activePolicy(1);
        long claim = investigatedClaim(p, "100000");
        Request[] reqs = new Request[8];
        for (int i = 0; i < reqs.length; i++) {
            reqs[i] = new Request("claim.pay");
            reqs[i].put("id", String.valueOf(claim));
            reqs[i].put("category", "INDEMNITY");
            reqs[i].put("payee", "Pat Tester");
            reqs[i].put("amount", "30000");
            reqs[i].put("memo", "Race " + i);
        }
        List<Response> rs = race(reqs.length, "t_adj", reqs);
        assertEquals(3, okCount(rs));
        assertEquals(90000L, count("SELECT SUM(amount) FROM claim_payment WHERE claim_id = ? AND status = 'PAID'", Long.valueOf(claim)));
        assertEquals(90000L, count("SELECT paid_total FROM claim WHERE claim_id = ?", Long.valueOf(claim)));
    }

    public void testSameCustomerCreatedTwiceAtOnceIsStoredOnce() throws Exception {
        Request[] reqs = new Request[6];
        for (int i = 0; i < reqs.length; i++) {
            reqs[i] = new Request("customer.create");
            reqs[i].put("first", "Twin");
            reqs[i].put("last", "Customer");
            reqs[i].put("dob", "1981-02-03");
            reqs[i].put("email", "twin" + i + "@example.test");
            reqs[i].put("phone", "555-010-7777");
            reqs[i].put("address", "1 Race Road");
            reqs[i].put("city", "Austin");
            reqs[i].put("state", "TX");
            reqs[i].put("zip", "78701");
        }
        List<Response> rs = race(reqs.length, "t_agent", reqs);
        assertEquals(1, okCount(rs));
        assertEquals(1L, count("SELECT COUNT(*) FROM customer"));
    }

    public void testParallelBindsOfDifferentPoliciesAllSucceedWithUniqueNumbers() throws Exception {
        final int n = 6;
        Request[] reqs = new Request[n];
        for (int i = 0; i < n; i++) {
            long c = newCustomer();
            long q = quote(c, newProperty(c), 2);
            reqs[i] = new Request("policy.bind");
            reqs[i].put("id", String.valueOf(q));
        }
        List<Response> rs = race(n, "t_agent", reqs);
        assertEquals(n, okCount(rs));
        assertEquals((long) n, count("SELECT COUNT(DISTINCT policy_no) FROM policy"));
        assertEquals((long) n * 2, count("SELECT COUNT(DISTINCT invoice_no) FROM invoice"));
    }
}
