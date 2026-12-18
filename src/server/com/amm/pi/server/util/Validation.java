package com.amm.pi.server.util;

import java.sql.Date;

/** Input validation used at the trusted service boundary (never only in the UI). */
public final class Validation {
    private static final String STATES =
        "AL AK AZ AR CA CO CT DE FL GA HI ID IL IN IA KS KY LA ME MD MA MI MN MS MO MT NE NV NH NJ NM NY "
        + "NC ND OH OK OR PA RI SC SD TN TX UT VT VA WA WV WI WY DC";

    private Validation() {
    }

    public static String required(String field, String v, int max) throws ServiceException {
        String t = v == null ? "" : v.trim();
        if (t.length() == 0) {
            throw new ServiceException("REQUIRED", field + " is required");
        }
        return text(field, t, max);
    }

    public static String optional(String field, String v, int max) throws ServiceException {
        String t = v == null ? "" : v.trim();
        return t.length() == 0 ? "" : text(field, t, max);
    }

    private static String text(String field, String t, int max) throws ServiceException {
        if (t.length() > max) {
            throw new ServiceException("TOO_LONG", field + " must be at most " + max + " characters");
        }
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < 32 && c != '\n') {
                throw new ServiceException("BAD_CHARS", field + " contains control characters");
            }
        }
        return t;
    }

    public static String email(String field, String v) throws ServiceException {
        String t = required(field, v, 80);
        int at = t.indexOf('@');
        int dot = t.lastIndexOf('.');
        if (at < 1 || at != t.lastIndexOf('@') || dot < at + 2 || dot >= t.length() - 1 || t.indexOf(' ') >= 0) {
            throw new ServiceException("BAD_EMAIL", field + " is not a valid email address");
        }
        return t;
    }

    public static String phone(String field, String v) throws ServiceException {
        String t = required(field, v, 20);
        int digits = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= '0' && c <= '9') {
                digits++;
            } else if ("+-() .".indexOf(c) < 0) {
                throw new ServiceException("BAD_PHONE", field + " contains invalid characters");
            }
        }
        if (digits < 10 || digits > 15) {
            throw new ServiceException("BAD_PHONE", field + " must contain 10 to 15 digits");
        }
        return t;
    }

    public static String state(String field, String v) throws ServiceException {
        String t = required(field, v, 2).toUpperCase();
        if (t.length() != 2 || (" " + STATES + " ").indexOf(" " + t + " ") < 0) {
            throw new ServiceException("BAD_STATE", field + " is not a valid two-letter state code");
        }
        return t;
    }

    public static String zip(String field, String v) throws ServiceException {
        String t = required(field, v, 10);
        boolean ok = t.length() == 5 && allDigits(t);
        if (t.length() == 10 && t.charAt(5) == '-' && allDigits(t.substring(0, 5)) && allDigits(t.substring(6))) {
            ok = true;
        }
        if (!ok) {
            throw new ServiceException("BAD_ZIP", field + " must be 5 digits or ZIP+4");
        }
        return t;
    }

    public static boolean allDigits(String s) {
        if (s.length() == 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    public static Date adultDob(String field, String v, int minAge) throws ServiceException {
        Date d = Dates.parse(field, v);
        Date today = Clock.today();
        if (Dates.daysBetween(d, today) <= 0) {
            throw new ServiceException("BAD_DOB", field + " must be in the past");
        }
        if (Dates.yearsBetween(d, today) < minAge) {
            throw new ServiceException("UNDERAGE", "Customer must be at least " + minAge + " years old");
        }
        if (Dates.yearsBetween(d, today) > 120) {
            throw new ServiceException("BAD_DOB", field + " is implausible");
        }
        return d;
    }

    public static long positiveCents(String field, String v, long max) throws ServiceException {
        long c = cents(field, v);
        if (c <= 0) {
            throw new ServiceException("BAD_AMOUNT", field + " must be greater than zero");
        }
        if (c > max) {
            throw new ServiceException("BAD_AMOUNT", field + " exceeds the maximum allowed amount");
        }
        return c;
    }

    /** Wire amounts are plain integer cents ("12345" is $123.45); no decimals are accepted. */
    public static long cents(String field, String v) throws ServiceException {
        String t = v == null ? "" : v.trim();
        boolean ok = t.length() > 0 && t.length() <= 15;
        for (int i = 0; ok && i < t.length(); i++) {
            char c = t.charAt(i);
            ok = (c >= '0' && c <= '9') || (i == 0 && c == '-' && t.length() > 1);
        }
        if (!ok) {
            throw new ServiceException("BAD_AMOUNT", field + " is not a valid amount");
        }
        return Long.parseLong(t);
    }

    public static int intRange(String field, String v, int min, int max) throws ServiceException {
        try {
            int i = Integer.parseInt(v == null ? "" : v.trim());
            if (i < min || i > max) {
                throw new ServiceException("OUT_OF_RANGE", field + " must be between " + min + " and " + max);
            }
            return i;
        } catch (NumberFormatException e) {
            throw new ServiceException("BAD_NUMBER", field + " must be a whole number");
        }
    }

    public static long id(String field, String v) throws ServiceException {
        try {
            long l = Long.parseLong(v == null ? "" : v.trim());
            if (l <= 0) {
                throw new NumberFormatException();
            }
            return l;
        } catch (NumberFormatException e) {
            throw new ServiceException("BAD_ID", field + " is not a valid identifier");
        }
    }

    public static String oneOf(String field, String v, String[] allowed) throws ServiceException {
        String t = v == null ? "" : v.trim().toUpperCase();
        for (int i = 0; i < allowed.length; i++) {
            if (allowed[i].equals(t)) {
                return t;
            }
        }
        throw new ServiceException("BAD_VALUE", field + " must be one of: " + join(allowed));
    }

    public static String join(String[] a) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < a.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(a[i]);
        }
        return sb.toString();
    }

    /** Escapes a user search term for use in a LIKE pattern with ESCAPE '!'. */
    public static String likeTerm(String v) {
        String t = v == null ? "" : v.trim().toUpperCase();
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '%' || c == '_' || c == '!') {
                sb.append('!');
            }
            sb.append(c);
        }
        return sb.append('%').toString();
    }
}
