package com.amm.pi.server.service;

import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.rules.RatingTables;
import com.amm.pi.server.rules.UwRules;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/** Loads the rating tables and underwriting thresholds from the database. */
public final class RatingStore {
    private RatingStore() {
    }

    public static RatingTables load(Connection c) throws SQLException {
        RatingTables t = new RatingTables();
        List<String[]> base = Jdbc.rows(c, "SELECT cov_code, rate_per_1000 FROM rating_base");
        for (int i = 0; i < base.size(); i++) {
            t.baseRate(base.get(i)[0], Long.parseLong(base.get(i)[1]));
        }
        List<String[]> f = Jdbc.rows(c, "SELECT factor_type, factor_key, factor_bp FROM rating_factor");
        for (int i = 0; i < f.size(); i++) {
            t.factor(f.get(i)[0], f.get(i)[1], Integer.parseInt(f.get(i)[2]));
        }
        t.fee(ServiceBase.setting(c, "policy.fee.cents", 2500), (int) ServiceBase.setting(c, "tax.bp", 300));
        return t;
    }

    public static UwRules.Thresholds thresholds(Connection c) throws SQLException {
        UwRules.Thresholds t = new UwRules.Thresholds();
        t.referValue = ServiceBase.setting(c, "uw.refer.value.cents", t.referValue);
        t.declineValue = ServiceBase.setting(c, "uw.decline.value.cents", t.declineValue);
        t.referBeforeYear = (int) ServiceBase.setting(c, "uw.refer.before.year", t.referBeforeYear);
        t.referClaims3y = (int) ServiceBase.setting(c, "uw.refer.claims3y", t.referClaims3y);
        return t;
    }
}
