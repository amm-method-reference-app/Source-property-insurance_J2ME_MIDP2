package com.amm.pi.server.util;

import java.io.File;
import java.io.IOException;
import java.util.logging.FileHandler;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** Thin wrapper over java.util.logging. Never pass secrets to these methods. */
public final class Log {
    private static final Logger LOGGER = Logger.getLogger("pi.server");
    private static boolean configured;

    private Log() {
    }

    public static synchronized void configure(File logFile) {
        if (configured) {
            return;
        }
        configured = true;
        LOGGER.setUseParentHandlers(false);
        Handler console = new java.util.logging.StreamHandler(System.out, new Fmt()) {
            public synchronized void publish(LogRecord r) {
                super.publish(r);
                flush();
            }
        };
        LOGGER.addHandler(console);
        if (logFile != null) {
            try {
                logFile.getParentFile().mkdirs();
                FileHandler fh = new FileHandler(logFile.getPath(), 1000000, 5, true);
                fh.setFormatter(new Fmt());
                LOGGER.addHandler(fh);
            } catch (IOException e) {
                LOGGER.warning("cannot open log file: " + e.getMessage());
            }
        }
        LOGGER.setLevel(Level.INFO);
    }

    public static void info(String msg) {
        LOGGER.info(msg);
    }

    public static void warn(String msg) {
        LOGGER.warning(msg);
    }

    public static void error(String msg, Throwable t) {
        LOGGER.log(Level.SEVERE, msg, t);
    }

    private static final class Fmt extends Formatter {
        public String format(LogRecord r) {
            StringBuffer sb = new StringBuffer();
            sb.append(Dates.formatTs(new java.util.Date(r.getMillis()))).append(' ');
            sb.append(r.getLevel().getName()).append(' ').append(formatMessage(r)).append('\n');
            if (r.getThrown() != null) {
                java.io.StringWriter sw = new java.io.StringWriter();
                r.getThrown().printStackTrace(new java.io.PrintWriter(sw));
                sb.append(sw.toString());
            }
            return sb.toString();
        }
    }
}
