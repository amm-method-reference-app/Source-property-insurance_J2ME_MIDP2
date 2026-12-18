package com.amm.pi.server.batch;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.util.Config;
import com.amm.pi.server.util.Log;
import com.amm.pi.server.util.ServiceException;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;

/**
 * A repeatable batch job. Jobs commit item by item so one bad record cannot block the rest, and re-running a job
 * never repeats an effect it already produced (it selects only work that is still outstanding).
 */
public abstract class Job {
    /** What a job reports back. */
    public static final class Result {
        public int processed;
        public int failed;
        private final StringBuilder notes = new StringBuilder();

        public void note(String text) {
            if (notes.length() < 250) {
                if (notes.length() > 0) {
                    notes.append("; ");
                }
                notes.append(text);
            }
        }

        public String message() {
            String head = processed + " processed, " + failed + " failed";
            return notes.length() == 0 ? head : head + ": " + notes;
        }
    }

    /** Services a job may use. */
    public static final class Context {
        public final Database db;
        public final String user;
        public final Config config;

        public Context(Database db, String user, Config config) {
            this.db = db;
            this.user = user;
            this.config = config;
        }
    }

    /** One item of work inside its own transaction. */
    public interface ItemWork {
        void run(Connection c, long id) throws Exception;
    }

    public abstract String name();

    public abstract String description();

    public abstract Result run(Context ctx) throws Exception;

    /** First column of every row of the query, as ids. */
    protected static List<Long> ids(Database db, final String sql, final Object... args) throws ServiceException {
        return db.read(new Database.Work<List<Long>>() {
            public List<Long> run(Connection c) throws Exception {
                List<String[]> rows = Jdbc.rows(c, sql, args);
                List<Long> out = new ArrayList<Long>();
                for (int i = 0; i < rows.size(); i++) {
                    out.add(Long.valueOf(Long.parseLong(rows.get(i)[0])));
                }
                return out;
            }
        });
    }

    /** Runs {@code work} for each id in its own transaction, counting successes and failures. */
    protected void each(final Context ctx, Result res, List<Long> ids, final ItemWork work) {
        for (int i = 0; i < ids.size(); i++) {
            final long id = ids.get(i).longValue();
            try {
                ctx.db.tx(new Database.Work<Object>() {
                    public Object run(Connection c) throws Exception {
                        work.run(c, id);
                        return null;
                    }
                });
                res.processed++;
            } catch (ServiceException e) {
                res.failed++;
                res.note("#" + id + " " + e.getCode());
                Log.warn("job " + name() + " item " + id + " failed: " + e.getCode() + " " + e.getMessage());
            }
        }
    }
}
