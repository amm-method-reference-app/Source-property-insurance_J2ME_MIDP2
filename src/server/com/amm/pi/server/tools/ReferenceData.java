package com.amm.pi.server.tools;

import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.rules.RatingTables;
import com.amm.pi.server.security.Perms;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Reference data every installation needs (permissions, roles, configuration, rating tables, lookups and letter templates).
 * It holds no customers, no users and no business records; those come from the separate demo seed.
 */
public final class ReferenceData {
    private ReferenceData() {
    }

    private static final String[][] CONFIG = {
        {"auth.max.failed", "5", "Failed sign-ins before an account is locked"},
        {"auth.lock.minutes", "15", "Minutes an account stays locked"},
        {"billing.autocancel.days", "60", "Days overdue before non-payment cancellation"},
        {"billing.grace.days", "5", "Days after due date before an invoice is overdue"},
        {"billing.notice.days", "30", "Days overdue before a cancellation notice task"},
        {"billing.refund.approval.cents", "50000", "Refunds above this need billing approval"},
        {"claim.approval.cents", "1000000", "Claim payments above this need a second approver"},
        {"claims.stale.days", "30", "Days without activity before a claim diary is raised"},
        {"commission.rate.bp", "1200", "Agent commission in basis points"},
        {"fraud.review.score", "50", "Fraud score that places a claim on review"},
        {"policy.fee.cents", "2500", "Flat policy fee in cents"},
        {"purge.jobrun.days", "365", "Days of job history kept"},
        {"purge.notification.days", "90", "Days read notifications are kept"},
        {"renewal.window.days", "60", "Days before expiry that renewal quotes are created"},
        {"search.max.rows", "50", "Maximum rows returned by a search"},
        {"report.max.rows", "500", "Maximum rows in a report"},
        {"doc.max.bytes", "20000", "Maximum size of an uploaded document"},
        {"tax.bp", "300", "Premium tax in basis points"},
        {"uw.refer.value.cents", "75000000", "Replacement value above which a quote is referred"},
        {"uw.decline.value.cents", "200000000", "Replacement value above which a quote is declined"},
        {"uw.refer.before.year", "1940", "Buildings older than this year are referred"},
        {"uw.refer.claims3y", "2", "Claims in three years that trigger a referral"}
    };

    private static final String[][] LOOKUPS = {
        {"CANCEL_REASON", "INSURED", "Insured request"}, {"CANCEL_REASON", "SOLD", "Property sold"},
        {"CANCEL_REASON", "NONPAY", "Non-payment of premium"}, {"CANCEL_REASON", "UW", "Underwriting decision"},
        {"LOSS_TYPE", "FIRE", "Fire or smoke"}, {"LOSS_TYPE", "WIND", "Wind"}, {"LOSS_TYPE", "WATER", "Water damage"},
        {"LOSS_TYPE", "THEFT", "Theft or vandalism"}, {"LOSS_TYPE", "HAIL", "Hail"}, {"LOSS_TYPE", "LIABILITY", "Liability"},
        {"LOSS_TYPE", "OTHER", "Other"},
        {"PAY_METHOD", "CASH", "Cash"}, {"PAY_METHOD", "CHECK", "Check"}, {"PAY_METHOD", "CARD", "Card"},
        {"PAY_METHOD", "ACH", "Bank transfer"}
    };

    private static final String[][] TEMPLATES = {
        {"WELCOME", "Policy welcome letter", "POLICY",
            "Dear {customer},\n\nThank you for insuring {address} with us. Policy {policyNo} is {status} from {effective} to {expiry} "
            + "with a total premium of {premium}.\n\nThis is a synthetic training letter.\n"},
        {"RENEWAL", "Renewal notice", "POLICY",
            "Dear {customer},\n\nPolicy {policyNo} for {address} expires on {expiry}. A renewal quote has been prepared. "
            + "Please contact your agent before that date.\n"},
        {"CLAIM_ACK", "Claim acknowledgement", "CLAIM",
            "Dear {customer},\n\nWe have received your {lossType} claim {claimNo} for the loss on {lossDate} under policy {policyNo}. "
            + "Its status is {status}. An adjuster will contact you.\n"},
        {"CLAIM_DENIAL", "Claim denial", "CLAIM",
            "Dear {customer},\n\nAfter review, claim {claimNo} (policy {policyNo}) cannot be paid. You may ask for the decision to be reviewed.\n"},
        {"CUSTOMER_NOTE", "General customer letter", "CUSTOMER",
            "Dear {customer},\n\nYour customer number is {customerNo}. We hold this address for you: {address}.\n"}
    };

    private static final String[][] TREATIES = {};

    public static int configKeyCount() {
        return CONFIG.length;
    }

    public static void load(Connection c) throws SQLException {
        for (int i = 0; i < Perms.CATALOG.length; i++) {
            Jdbc.update(c, "INSERT INTO app_permission(perm_code, description) VALUES (?,?)", Perms.CATALOG[i][0], Perms.CATALOG[i][1]);
        }
        String[] roles = Perms.roles();
        for (int i = 0; i < roles.length; i++) {
            Jdbc.update(c, "INSERT INTO app_role(role_code, description) VALUES (?,?)", roles[i], Perms.roleDescription(roles[i]));
            String[] grants = Perms.grants(roles[i]);
            for (int g = 0; g < grants.length; g++) {
                Jdbc.update(c, "INSERT INTO role_permission(role_code, perm_code) VALUES (?,?)", roles[i], grants[g]);
            }
        }
        for (int i = 0; i < CONFIG.length; i++) {
            Jdbc.update(c, "INSERT INTO config(cfg_key, cfg_value, description) VALUES (?,?,?)", CONFIG[i][0], CONFIG[i][1], CONFIG[i][2]);
        }
        for (int i = 0; i < LOOKUPS.length; i++) {
            Jdbc.update(c, "INSERT INTO lookup(kind, code, label) VALUES (?,?,?)", LOOKUPS[i][0], LOOKUPS[i][1], LOOKUPS[i][2]);
        }
        for (int i = 0; i < TEMPLATES.length; i++) {
            Jdbc.update(c, "INSERT INTO template(template_code, name, entity_type, body) VALUES (?,?,?,?)", TEMPLATES[i][0], TEMPLATES[i][1],
                TEMPLATES[i][2], TEMPLATES[i][3]);
        }
        loadRating(c);
    }

    private static final String[][] COVERAGE_NAMES = {
        {"DWELLING", "Dwelling"}, {"OTHER_STRUCT", "Other structures"}, {"PERSONAL_PROP", "Personal property"},
        {"LOSS_OF_USE", "Loss of use"}, {"LIABILITY", "Personal liability"}, {"MED_PAY", "Medical payments"}
    };

    private static final String[] FACTOR_TYPES = {"CONSTRUCTION", "ROOF", "AGE", "PC", "ALARM", "FLOOD", "OCCUPANCY", "DEDUCT"};

    private static final String[][][] FACTOR_KEYS = {
        {{"FRAME"}, {"MASONRY"}, {"BRICK"}, {"STEEL"}}, {{"SHINGLE"}, {"TILE"}, {"METAL"}, {"WOOD"}}, {{"A0"}, {"A1"}, {"A2"}, {"A3"}},
        {{"1"}, {"2"}, {"3"}, {"4"}, {"5"}, {"6"}, {"7"}, {"8"}, {"9"}, {"10"}}, {{"Y"}, {"N"}}, {{"X"}, {"B"}, {"A"}, {"V"}},
        {{"OWNER"}, {"TENANT"}, {"VACANT"}, {"SEASONAL"}}, {{"50000"}, {"100000"}, {"250000"}, {"500000"}}
    };

    private static void loadRating(Connection c) throws SQLException {
        RatingTables t = RatingTables.standard();
        for (int i = 0; i < COVERAGE_NAMES.length; i++) {
            Jdbc.update(c, "INSERT INTO rating_base(cov_code, rate_per_1000, description) VALUES (?,?,?)", COVERAGE_NAMES[i][0],
                Long.valueOf(t.baseRate(COVERAGE_NAMES[i][0])), COVERAGE_NAMES[i][1]);
        }
        for (int i = 0; i < FACTOR_TYPES.length; i++) {
            for (int k = 0; k < FACTOR_KEYS[i].length; k++) {
                String key = FACTOR_KEYS[i][k][0];
                Jdbc.update(c, "INSERT INTO rating_factor(factor_type, factor_key, factor_bp) VALUES (?,?,?)", FACTOR_TYPES[i], key,
                    Integer.valueOf(t.factor(FACTOR_TYPES[i], key)));
            }
        }
    }
}
