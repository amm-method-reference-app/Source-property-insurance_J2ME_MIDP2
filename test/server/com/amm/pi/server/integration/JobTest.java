package com.amm.pi.server.integration;

import com.amm.pi.server.support.IntegrationCase;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;
import com.amm.pi.wire.Response;

/** The nine batch jobs run for real against the database and leave a durable run record. */
public class JobTest extends IntegrationCase {

    public void testEveryJobRunsAndIsRecorded() throws Exception {
        activePolicy(2);
        java.util.List<String> names = jobs.names();
        assertEquals(9, names.size());
        for (int i = 0; i < names.size(); i++) {
            String result = jobs.run(names.get(i), "test");
            assertTrue(names.get(i) + " -> " + result, result.startsWith("SUCCESS"));
        }
        assertEquals(9L, count("SELECT COUNT(*) FROM job_run"));
        assertEquals(0L, count("SELECT COUNT(*) FROM job_run WHERE status = 'FAILED'"));
    }

    public void testJobsAreRunnableAndVisibleThroughTheService() throws Exception {
        fails("t_agent", "DENIED", "job.run", "job", "EXPIRATION");
        ok("t_admin", "job.run", "job", "EXPIRATION");
        assertTrue(ok("t_audit", "job.history").rowCount("runs") + ok("t_audit", "job.list").rowCount("jobs") > 0);
        assertFalse(succeeds("t_admin", "job.run", "job", "NO_SUCH_JOB"));
    }

    public void testExpirationJobExpiresLapsedPolicies() throws Exception {
        long p = activePolicy(1);
        try {
            Clock.fix(Dates.addDays(Clock.today(), 400));
            String result = jobs.run("EXPIRATION", "test");
            assertTrue(result, result.startsWith("SUCCESS"));
        } finally {
            Clock.unfix();
        }
        assertEquals("EXPIRED", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(p)));
    }

    public void testRenewalJobCreatesOneRenewalQuoteAndIsRepeatable() throws Exception {
        long p = activePolicy(1);
        try {
            Clock.fix(Dates.addDays(Clock.today(), 320));
            jobs.run("RENEWAL", "test");
            long first = count("SELECT COUNT(*) FROM policy WHERE prior_policy_id = ?", Long.valueOf(p));
            jobs.run("RENEWAL", "test");
            assertEquals(first, count("SELECT COUNT(*) FROM policy WHERE prior_policy_id = ?", Long.valueOf(p)));
            assertEquals(1L, first);
        } finally {
            Clock.unfix();
        }
    }

    public void testOverdueInvoicesAreFlaggedAndNoticeTaskRaised() throws Exception {
        long p = activePolicy(4);
        try {
            Clock.fix(Dates.addDays(Clock.today(), 40));
            assertTrue(jobs.run("PAYMENT_BATCH", "test").startsWith("SUCCESS"));
            assertTrue(jobs.run("CANCEL_NOTICE", "test").startsWith("SUCCESS"));
        } finally {
            Clock.unfix();
        }
        assertTrue(count("SELECT COUNT(*) FROM invoice WHERE policy_id = ? AND status = 'OVERDUE'", Long.valueOf(p)) >= 1);
        assertEquals("ACTIVE", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(p)));
        assertEquals(1L, count("SELECT COUNT(*) FROM task WHERE title = 'Cancellation notice' AND entity_id = ?", Long.valueOf(p)));
        assertTrue(ok("t_bill", "billing.invoices", "status", "OVERDUE").rowCount("invoices") >= 1);
        try {
            Clock.fix(Dates.addDays(Clock.today(), 40));
            jobs.run("CANCEL_NOTICE", "test");
        } finally {
            Clock.unfix();
        }
        assertEquals("a second run must not duplicate the task", 1L,
            count("SELECT COUNT(*) FROM task WHERE title = 'Cancellation notice' AND entity_id = ?", Long.valueOf(p)));
    }

    public void testLongOverdueInvoiceCancelsThePolicyForNonPayment() throws Exception {
        long p = activePolicy(4);
        try {
            Clock.fix(Dates.addDays(Clock.today(), 100));
            jobs.run("PAYMENT_BATCH", "test");
            assertTrue(jobs.run("CANCEL_NOTICE", "test").startsWith("SUCCESS"));
        } finally {
            Clock.unfix();
        }
        assertEquals("CANCELLED", text("SELECT status FROM policy WHERE policy_id = ?", Long.valueOf(p)));
        assertEquals("Non-payment", text("SELECT cancel_reason FROM policy WHERE policy_id = ?", Long.valueOf(p)));
    }

    public void testFraudScoringAndReserveRecalcOnAnOpenClaim() throws Exception {
        long p = activePolicy(1);
        long claim = investigatedClaim(p, "300000");
        assertTrue(jobs.run("FRAUD_SCORING", "test").startsWith("SUCCESS"));
        assertTrue(jobs.run("RESERVE_RECALC", "test").startsWith("SUCCESS"));
        assertTrue(jobs.run("CLAIMS_AGING", "test").startsWith("SUCCESS"));
        assertNotNull(text("SELECT fraud_score FROM claim WHERE claim_id = ?", Long.valueOf(claim)));
    }

    public void testUnknownJobIsRejected() throws Exception {
        try {
            jobs.run("NOT_A_JOB", "test");
            fail("unknown job accepted");
        } catch (com.amm.pi.server.util.ServiceException expected) {
            assertNotNull(expected.getCode());
        }
    }
}
