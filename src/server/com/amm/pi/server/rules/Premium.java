package com.amm.pi.server.rules;

import java.util.ArrayList;
import java.util.List;

/** Result of a rating run: per-coverage term premium plus fee and tax. All money in cents. */
public final class Premium {
    public final List<String> coverages = new ArrayList<String>();
    public final List<Long> limits = new ArrayList<Long>();
    public final List<Long> premiums = new ArrayList<Long>();
    public long subtotal;
    public long fee;
    public long tax;
    public long total;
    public int combinedFactorBp;
    public int termMonths;
}
