package com.amm.pi.server;

import com.amm.pi.server.integration.ConcurrencyTest;
import com.amm.pi.server.integration.GatewayTest;
import com.amm.pi.server.integration.JobTest;
import com.amm.pi.server.integration.PersistenceTest;
import com.amm.pi.server.integration.RollbackTest;
import com.amm.pi.server.integration.SecurityTest;
import com.amm.pi.server.integration.WorkflowTest;
import com.amm.pi.server.rules.CessionCalculatorTest;
import com.amm.pi.server.rules.ClaimRulesTest;
import com.amm.pi.server.rules.PolicyAndUwRulesTest;
import com.amm.pi.server.rules.RatingEngineTest;
import com.amm.pi.server.security.PasswordHasherTest;
import com.amm.pi.server.tools.DemoToolTest;
import com.amm.pi.server.util.ConfigTest;
import com.amm.pi.server.util.UtilTest;
import com.amm.pi.wire.MoneyTest;
import com.amm.pi.wire.WireCodecTest;
import junit.framework.Test;
import junit.framework.TestResult;
import junit.framework.TestSuite;

/** Runs every unit and integration test. Exit status is non-zero when anything fails. */
public class AllTests {
    private AllTests() {
    }

    public static Test suite() {
        TestSuite s = new TestSuite("Property insurance - all tests");
        s.addTestSuite(MoneyTest.class);
        s.addTestSuite(WireCodecTest.class);
        s.addTestSuite(RatingEngineTest.class);
        s.addTestSuite(CessionCalculatorTest.class);
        s.addTestSuite(ClaimRulesTest.class);
        s.addTestSuite(PolicyAndUwRulesTest.class);
        s.addTestSuite(UtilTest.class);
        s.addTestSuite(ConfigTest.class);
        s.addTestSuite(PasswordHasherTest.class);
        s.addTestSuite(WorkflowTest.class);
        s.addTestSuite(RollbackTest.class);
        s.addTestSuite(SecurityTest.class);
        s.addTestSuite(ConcurrencyTest.class);
        s.addTestSuite(GatewayTest.class);
        s.addTestSuite(JobTest.class);
        s.addTestSuite(PersistenceTest.class);
        s.addTestSuite(DemoToolTest.class);
        return s;
    }

    public static void main(String[] args) {
        TestResult r = junit.textui.TestRunner.run(suite());
        System.exit(r.wasSuccessful() ? 0 : 1);
    }
}
