package com.amm.pi.server.batch;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Config;
import com.amm.pi.server.util.Log;
import com.amm.pi.server.util.ServiceException;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/** Registers jobs, runs them with run-history rows, and optionally schedules them on a timer. */
public final class JobRunner {
    private final Database db;
    private final Config config;
    private final Map<String, Job> jobs = new LinkedHashMap<String, Job>();
    private ScheduledExecutorService timer;

    public JobRunner(Database db, Config config) {
        this.db = db;
        this.config = config;
        Job[] all = {new RenewalJob(), new ExpirationJob(), new PaymentBatchJob(), new CancellationNoticeJob(), new FraudScoringJob(),
            new ReserveRecalcJob(), new ReinsuranceAllocationJob(), new ClaimsAgingJob(), new PurgeJob()};
        for (int i = 0; i < all.length; i++) {
            jobs.put(all[i].name(), all[i]);
        }
    }

    public List<String> names() {
        return new ArrayList<String>(jobs.keySet());
    }

    public String describe(String name) {
        Job j = jobs.get(name);
        return j == null ? "" : j.description();
    }

    /** Runs one job, writing a RUNNING row first and its final state afterwards. Returns the stored result message. */
    public String run(final String name, final String triggeredBy) throws ServiceException {
        final Job job = jobs.get(name);
        if (job == null) {
            throw new ServiceException("UNKNOWN_JOB", "There is no job named " + name);
        }
        synchronized (job) {
            final long runId = db.tx(new Database.Work<Long>() {
                public Long run(Connection c) throws Exception {
                    if (Jdbc.exists(c, "SELECT 1 FROM job_run WHERE job_name = ? AND status = 'RUNNING'", name)) {
                        throw new ServiceException("ALREADY_RUNNING", "Job " + name + " is already running");
                    }
                    return Long.valueOf(Jdbc.insert(c, "INSERT INTO job_run(job_name, started_at, status, processed, message, triggered_by) "
                        + "VALUES (?,?,'RUNNING',0,'',?)", name, Clock.now(), triggeredBy));
                }
            }).longValue();
            Log.info("job " + name + " started by " + triggeredBy + " run " + runId);
            String status;
            String message;
            int processed = 0;
            try {
                Job.Result r = job.run(new Job.Context(db, "job:" + name, config));
                processed = r.processed;
                message = r.message();
                status = r.failed > 0 && r.processed == 0 ? "FAILED" : "SUCCESS";
            } catch (Exception e) {
                Log.error("job " + name + " failed", e);
                status = "FAILED";
                message = e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage());
            }
            final String fStatus = status;
            final String fMessage = message.length() > 290 ? message.substring(0, 290) : message;
            final int fProcessed = processed;
            db.tx(new Database.Work<Object>() {
                public Object run(Connection c) throws Exception {
                    Jdbc.update(c, "UPDATE job_run SET finished_at = ?, status = ?, processed = ?, message = ? WHERE run_id = ?", Clock.now(),
                        fStatus, Integer.valueOf(fProcessed), fMessage, Long.valueOf(runId));
                    return null;
                }
            });
            Log.info("job " + name + " finished " + status + " - " + message);
            return status + ": " + message;
        }
    }

    /** Runs every job once, in registration order. Returns one line per job. */
    public List<String> runAll(String triggeredBy) {
        List<String> out = new ArrayList<String>();
        for (String n : jobs.keySet()) {
            try {
                out.add(n + " " + run(n, triggeredBy));
            } catch (ServiceException e) {
                out.add(n + " NOT RUN: " + e.getMessage());
            }
        }
        return out;
    }

    /** Marks any job left RUNNING by a crashed process as FAILED. Call once at startup. */
    public int recoverStale() throws ServiceException {
        return db.tx(new Database.Work<Integer>() {
            public Integer run(Connection c) throws Exception {
                return Integer.valueOf(Jdbc.update(c, "UPDATE job_run SET status = 'FAILED', finished_at = ?, message = 'Interrupted by shutdown' "
                    + "WHERE status = 'RUNNING'", Clock.now()));
            }
        });
    }

    /** Starts the timer for jobs whose config key job.NAME.minutes is above zero. */
    public synchronized void startScheduler() {
        if (timer != null) {
            return;
        }
        timer = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "pi-scheduler");
                t.setDaemon(true);
                return t;
            }
        });
        for (final String n : jobs.keySet()) {
            int minutes = config.getInt("job." + n.toLowerCase() + ".minutes", 0);
            if (minutes > 0) {
                Log.info("scheduling " + n + " every " + minutes + " minute(s)");
                timer.scheduleWithFixedDelay(new Runnable() {
                    public void run() {
                        try {
                            JobRunner.this.run(n, "scheduler");
                        } catch (Exception e) {
                            Log.warn("scheduled job " + n + " not run: " + e.getMessage());
                        }
                    }
                }, minutes, minutes, TimeUnit.MINUTES);
            }
        }
    }

    public synchronized void stopScheduler() {
        if (timer != null) {
            timer.shutdownNow();
            timer = null;
        }
    }
}
