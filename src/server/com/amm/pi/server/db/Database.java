package com.amm.pi.server.db;

import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Log;
import com.amm.pi.server.util.ServiceException;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Connection and transaction boundary (HSQLDB 1.8, file mode, in-process).
 *
 * HSQLDB 1.8 only offers read-uncommitted isolation, so all units of work are
 * serialised through one lock. Each unit of work runs on its own connection
 * with autocommit off and is committed only when it returns normally; any
 * exception rolls everything back. Database CHECK/UNIQUE/FK constraints remain
 * the last line of defence.
 */
public final class Database {
    public interface Work<T> {
        T run(Connection c) throws Exception;
    }

    private static final AtomicLong CORRELATION = new AtomicLong(1000);

    private final String url;
    private final String user;
    private final String password;
    private final ReentrantLock lock = new ReentrantLock();

    public Database(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
        try {
            Class.forName("org.hsqldb.jdbcDriver");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("HSQLDB driver (hsqldb.jar) is not on the classpath", e);
        }
    }

    public String getUrl() {
        return url;
    }

    public Connection open() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    public <T> T tx(Work<T> work) throws ServiceException {
        lock.lock();
        Connection c = null;
        try {
            c = open();
            c.setAutoCommit(false);
            T result = work.run(c);
            c.commit();
            return result;
        } catch (ServiceException e) {
            rollback(c);
            throw e;
        } catch (SQLException e) {
            rollback(c);
            throw translate(e);
        } catch (RuntimeException e) {
            rollback(c);
            throw internal(e);
        } catch (Exception e) {
            rollback(c);
            throw internal(e);
        } finally {
            close(c);
            lock.unlock();
        }
    }

    /** Read-only unit of work (same lock, so readers never see half-written data). */
    public <T> T read(Work<T> work) throws ServiceException {
        lock.lock();
        Connection c = null;
        try {
            c = open();
            c.setReadOnly(false);
            return work.run(c);
        } catch (ServiceException e) {
            throw e;
        } catch (SQLException e) {
            throw translate(e);
        } catch (Exception e) {
            throw internal(e);
        } finally {
            close(c);
            lock.unlock();
        }
    }

    public void shutdown() {
        lock.lock();
        Connection c = null;
        try {
            c = open();
            c.createStatement().execute("SHUTDOWN");
        } catch (SQLException e) {
            Log.warn("shutdown: " + e.getMessage());
        } finally {
            close(c);
            lock.unlock();
        }
    }

    private static void rollback(Connection c) {
        if (c != null) {
            try {
                c.rollback();
            } catch (SQLException e) {
                Log.warn("rollback failed: " + e.getMessage());
            }
        }
    }

    private static void close(Connection c) {
        if (c != null) {
            try {
                c.close();
            } catch (SQLException e) {
                Log.warn("close failed: " + e.getMessage());
            }
        }
    }

    private static String correlation() {
        return "E" + CORRELATION.incrementAndGet();
    }

    static ServiceException translate(SQLException e) {
        String m = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
        if (m.indexOf("unique constraint") >= 0 || m.indexOf("violation of unique") >= 0) {
            return new ServiceException("DUPLICATE", "A record with the same unique value already exists");
        }
        if (m.indexOf("integrity constraint violation") >= 0 && m.indexOf("foreign key") >= 0
            || m.indexOf("foreign key no parent") >= 0) {
            return new ServiceException("REFERENCE", "The record refers to data that does not exist");
        }
        if (m.indexOf("check constraint") >= 0) {
            return new ServiceException("CONSTRAINT", "The change violates a database integrity rule");
        }
        return internal(e);
    }

    /** For callers outside a unit of work (the dispatcher): logs, records to error_log and returns the safe INTERNAL error. */
    public static ServiceException unexpected(Exception e) {
        return internal(e);
    }

    private static ServiceException internal(Exception e) {
        String id = correlation();
        Log.error("internal error " + id, e);
        ErrorSink.record(id, e);
        return new ServiceException("INTERNAL", "The operation failed (reference " + id + "). Nothing was changed.");
    }

    /** Records unexpected failures to error_log on a separate connection (best effort). */
    public static final class ErrorSink {
        private static volatile Database target;

        private ErrorSink() {
        }

        public static void bind(Database d) {
            target = d;
        }

        static void record(String id, Exception e) {
            Database d = target;
            if (d == null) {
                return;
            }
            Connection c = null;
            try {
                c = d.open();
                String msg = e.getClass().getName() + ": " + e.getMessage();
                if (msg.length() > 290) {
                    msg = msg.substring(0, 290);
                }
                Jdbc.update(c, "INSERT INTO error_log(ts, correlation, source, message) VALUES (?,?,?,?)",
                    Clock.now(), id, "server", msg);
                c.commit();
            } catch (Exception ignore) {
                Log.warn("could not write error_log: " + ignore.getMessage());
            } finally {
                close(c);
            }
        }
    }
}
