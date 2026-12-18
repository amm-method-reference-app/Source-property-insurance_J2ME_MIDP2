package com.amm.pi.server.util;

import java.sql.Date;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/** Strict yyyy-MM-dd parsing and calendar arithmetic without DST pitfalls. */
public final class Dates {
    private Dates() {
    }

    /** @throws ServiceException BAD_DATE when text is not a real calendar date */
    public static Date parse(String field, String text) throws ServiceException {
        if (text == null || text.length() != 10 || text.charAt(4) != '-' || text.charAt(7) != '-') {
            throw new ServiceException("BAD_DATE", field + " must be a date as yyyy-mm-dd");
        }
        try {
            int y = Integer.parseInt(text.substring(0, 4));
            int m = Integer.parseInt(text.substring(5, 7));
            int d = Integer.parseInt(text.substring(8, 10));
            Calendar c = new GregorianCalendar();
            c.setLenient(false);
            c.clear();
            c.set(y, m - 1, d);
            return new Date(c.getTimeInMillis());
        } catch (RuntimeException e) {
            throw new ServiceException("BAD_DATE", field + " is not a valid calendar date");
        }
    }

    public static String format(java.util.Date d) {
        if (d == null) {
            return "";
        }
        Calendar c = new GregorianCalendar();
        c.setTime(d);
        return pad(c.get(Calendar.YEAR), 4) + "-" + pad(c.get(Calendar.MONTH) + 1, 2) + "-"
            + pad(c.get(Calendar.DAY_OF_MONTH), 2);
    }

    public static String formatTs(java.util.Date d) {
        if (d == null) {
            return "";
        }
        Calendar c = new GregorianCalendar();
        c.setTime(d);
        return format(d) + " " + pad(c.get(Calendar.HOUR_OF_DAY), 2) + ":" + pad(c.get(Calendar.MINUTE), 2);
    }

    private static String pad(int v, int w) {
        String s = Integer.toString(v);
        while (s.length() < w) {
            s = "0" + s;
        }
        return s;
    }

    public static Date addDays(Date d, int days) {
        Calendar c = new GregorianCalendar();
        c.setTime(d);
        c.add(Calendar.DAY_OF_MONTH, days);
        return new Date(c.getTimeInMillis());
    }

    public static Date addMonths(Date d, int months) {
        Calendar c = new GregorianCalendar();
        c.setTime(d);
        c.add(Calendar.MONTH, months);
        return new Date(c.getTimeInMillis());
    }

    /** Whole days from a to b (negative when b is before a). */
    public static int daysBetween(Date a, Date b) {
        return (int) (epochDay(b) - epochDay(a));
    }

    private static long epochDay(Date d) {
        Calendar l = new GregorianCalendar();
        l.setTime(d);
        Calendar u = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        u.clear();
        u.set(l.get(Calendar.YEAR), l.get(Calendar.MONTH), l.get(Calendar.DAY_OF_MONTH));
        return u.getTimeInMillis() / 86400000L;
    }

    public static boolean before(Date a, Date b) {
        return daysBetween(a, b) > 0;
    }

    public static int yearsBetween(Date from, Date to) {
        Calendar a = new GregorianCalendar();
        a.setTime(from);
        Calendar b = new GregorianCalendar();
        b.setTime(to);
        int y = b.get(Calendar.YEAR) - a.get(Calendar.YEAR);
        if (b.get(Calendar.DAY_OF_YEAR) < a.get(Calendar.DAY_OF_YEAR)) {
            y--;
        }
        return y;
    }

    public static int year(Date d) {
        Calendar a = new GregorianCalendar();
        a.setTime(d);
        return a.get(Calendar.YEAR);
    }
}
