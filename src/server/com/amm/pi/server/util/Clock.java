package com.amm.pi.server.util;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.Calendar;

/**
 * Single time source for business logic. It can be pinned so that the demo
 * seeder and the tests can create historically consistent data through the
 * real services. In normal server operation it is never pinned.
 */
public final class Clock {
    private static volatile long fixedMillis = -1L;

    private Clock() {
    }

    public static long nowMillis() {
        long f = fixedMillis;
        return f >= 0 ? f : System.currentTimeMillis();
    }

    public static Timestamp now() {
        return new Timestamp(nowMillis());
    }

    public static Date today() {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nowMillis());
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return new Date(c.getTimeInMillis());
    }

    /** Pins the clock to noon of the given day. */
    public static void fix(Date day) {
        Calendar c = Calendar.getInstance();
        c.setTime(day);
        c.set(Calendar.HOUR_OF_DAY, 12);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        fixedMillis = c.getTimeInMillis();
    }

    public static void unfix() {
        fixedMillis = -1L;
    }

    public static boolean isFixed() {
        return fixedMillis >= 0;
    }
}
