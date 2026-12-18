package com.amm.pi.server.security;

import java.util.HashMap;
import java.util.Map;

/** Permission catalogue and the default role grants used by the demo seed. */
public final class Perms {
    public static final String[][] CATALOG = {
        {"CUSTOMER_VIEW", "Search and view customers and properties"},
        {"CUSTOMER_EDIT", "Create and edit customers and properties"},
        {"POLICY_VIEW", "Search and view policies"},
        {"POLICY_QUOTE", "Create quotes and run quote worksheets"},
        {"POLICY_BIND", "Bind quotes and renewals"},
        {"POLICY_ENDORSE", "Endorse policies"},
        {"POLICY_CANCEL", "Cancel and reinstate policies"},
        {"UW_REVIEW", "Work the underwriting referral queue"},
        {"UW_ADMIN", "Maintain rating tables and moratoriums"},
        {"CLAIM_VIEW", "Search and view claims"},
        {"CLAIM_EDIT", "File, assign and update claims"},
        {"CLAIM_RESERVE", "Set claim reserves"},
        {"CLAIM_PAY", "Request claim payments"},
        {"CLAIM_APPROVE", "Approve large claim payments"},
        {"CLAIM_CLOSE", "Settle, close and reopen claims"},
        {"FRAUD_REVIEW", "Review fraud flags"},
        {"SUBRO_MANAGE", "Manage subrogation and recoveries"},
        {"BILLING_VIEW", "View invoices and balances"},
        {"BILLING_PAY", "Enter payments"},
        {"BILLING_REFUND", "Issue refunds"},
        {"BILLING_APPROVE", "Approve refunds above the threshold"},
        {"REINS_VIEW", "View treaties and cessions"},
        {"REINS_ADMIN", "Maintain treaties"},
        {"DOC_VIEW", "View documents and correspondence"},
        {"DOC_EDIT", "Upload documents and generate correspondence"},
        {"WORKFLOW", "Use tasks, diaries and notifications"},
        {"REPORT_VIEW", "Run reports"},
        {"ADMIN_USERS", "Maintain users"},
        {"ADMIN_CONFIG", "Maintain configuration and lookups"},
        {"AUDIT_VIEW", "Search audit and error logs"},
        {"JOB_RUN", "Run batch jobs"},
        {"JOB_VIEW", "View batch job history"},
        {"SYS_VIEW", "View dashboard and system information"}
    };

    private static final String[] COMMON = {"CUSTOMER_VIEW", "POLICY_VIEW", "CLAIM_VIEW", "DOC_VIEW", "WORKFLOW", "SYS_VIEW"};

    private static final Map<String, String[]> EXTRA = new HashMap<String, String[]>();
    static {
        EXTRA.put("AGENT", new String[] {"CUSTOMER_EDIT", "POLICY_QUOTE", "POLICY_BIND", "POLICY_ENDORSE", "DOC_EDIT",
            "BILLING_VIEW", "REPORT_VIEW"});
        EXTRA.put("UNDERWRITER", new String[] {"POLICY_QUOTE", "POLICY_ENDORSE", "POLICY_CANCEL", "UW_REVIEW", "UW_ADMIN",
            "REINS_VIEW", "REPORT_VIEW", "DOC_EDIT"});
        EXTRA.put("ADJUSTER", new String[] {"CLAIM_EDIT", "CLAIM_RESERVE", "CLAIM_PAY", "SUBRO_MANAGE", "DOC_EDIT"});
        EXTRA.put("CLAIMS_MGR", new String[] {"CLAIM_EDIT", "CLAIM_RESERVE", "CLAIM_PAY", "CLAIM_APPROVE", "CLAIM_CLOSE",
            "FRAUD_REVIEW", "SUBRO_MANAGE", "DOC_EDIT", "REPORT_VIEW"});
        EXTRA.put("BILLING", new String[] {"BILLING_VIEW", "BILLING_PAY", "BILLING_REFUND", "POLICY_CANCEL", "REPORT_VIEW",
            "DOC_EDIT"});
        EXTRA.put("BILLING_MGR", new String[] {"BILLING_VIEW", "BILLING_PAY", "BILLING_REFUND", "BILLING_APPROVE",
            "POLICY_CANCEL", "REPORT_VIEW", "REINS_VIEW", "REINS_ADMIN"});
        EXTRA.put("AUDITOR", new String[] {"AUDIT_VIEW", "REPORT_VIEW", "BILLING_VIEW", "REINS_VIEW", "JOB_VIEW"});
        EXTRA.put("ADMIN", new String[] {"ADMIN_USERS", "ADMIN_CONFIG", "AUDIT_VIEW", "JOB_RUN", "JOB_VIEW", "REPORT_VIEW"});
    }

    private Perms() {
    }

    public static String[] roles() {
        return new String[] {"AGENT", "UNDERWRITER", "ADJUSTER", "CLAIMS_MGR", "BILLING", "BILLING_MGR", "AUDITOR", "ADMIN"};
    }

    public static String roleDescription(String role) {
        return role.substring(0, 1) + role.substring(1).toLowerCase().replace('_', ' ') + " role";
    }

    public static String[] grants(String role) {
        String[] extra = EXTRA.get(role);
        if (extra == null) {
            return new String[0];
        }
        String[] all = new String[COMMON.length + extra.length];
        System.arraycopy(COMMON, 0, all, 0, COMMON.length);
        System.arraycopy(extra, 0, all, COMMON.length, extra.length);
        return all;
    }
}
