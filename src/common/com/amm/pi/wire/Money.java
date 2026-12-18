package com.amm.pi.wire;

/**
 * Money helpers. All amounts travel as integer minor units (cents) in a long;
 * no floating point is used, so formatting and parsing are exact (CLDC 1.0 safe).
 */
public final class Money {
    private Money() {
    }

    /** 123456 -> "1,234.56"; negatives keep a leading minus. */
    public static String format(long cents) {
        boolean neg = cents < 0;
        long abs = neg ? -cents : cents;
        long whole = abs / 100;
        long frac = abs % 100;
        String w = Long.toString(whole);
        StringBuffer sb = new StringBuffer();
        int lead = w.length() % 3;
        if (lead > 0) {
            sb.append(w.substring(0, lead));
        }
        for (int i = lead; i < w.length(); i += 3) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(w.substring(i, i + 3));
        }
        if (sb.length() == 0) {
            sb.append('0');
        }
        sb.append('.');
        if (frac < 10) {
            sb.append('0');
        }
        sb.append(frac);
        return neg ? "-" + sb.toString() : sb.toString();
    }

    public static String format(String centsText) {
        try {
            return format(Long.parseLong(centsText));
        } catch (NumberFormatException e) {
            return centsText == null ? "" : centsText;
        }
    }

    /**
     * Parses "1234", "1,234.5" or "1234.56" into cents. At most two decimals.
     * @throws NumberFormatException when the text is not a valid amount
     */
    public static long parse(String text) {
        if (text == null) {
            throw new NumberFormatException("empty amount");
        }
        String t = text.trim();
        if (t.length() == 0) {
            throw new NumberFormatException("empty amount");
        }
        boolean neg = false;
        if (t.charAt(0) == '-') {
            neg = true;
            t = t.substring(1);
        }
        StringBuffer clean = new StringBuffer();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c != ',') {
                clean.append(c);
            }
        }
        t = clean.toString();
        int dot = t.indexOf('.');
        String whole = dot < 0 ? t : t.substring(0, dot);
        String frac = dot < 0 ? "" : t.substring(dot + 1);
        if (whole.length() == 0 && frac.length() == 0) {
            throw new NumberFormatException("bad amount: " + text);
        }
        if (frac.length() > 2) {
            throw new NumberFormatException("more than two decimals: " + text);
        }
        for (int i = 0; i < whole.length(); i++) {
            if (!isDigit(whole.charAt(i))) {
                throw new NumberFormatException("bad amount: " + text);
            }
        }
        for (int i = 0; i < frac.length(); i++) {
            if (!isDigit(frac.charAt(i))) {
                throw new NumberFormatException("bad amount: " + text);
            }
        }
        if (whole.length() > 13) {
            throw new NumberFormatException("amount too large: " + text);
        }
        while (frac.length() < 2) {
            frac = frac + "0";
        }
        long w = whole.length() == 0 ? 0 : Long.parseLong(whole);
        long cents = w * 100 + Long.parseLong(frac);
        return neg ? -cents : cents;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
