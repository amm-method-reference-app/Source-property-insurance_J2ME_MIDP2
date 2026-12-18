package com.amm.pi.server.web;

import com.amm.pi.server.batch.JobRunner;
import com.amm.pi.server.db.Connect;
import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.SchemaTool;
import com.amm.pi.server.security.Sessions;
import com.amm.pi.server.util.Config;
import com.amm.pi.server.util.Log;

import java.io.File;

/**
 * Application server entry point. Usage: {@code java com.amm.pi.server.web.Main [baseDir]}.
 * Refuses to start unless the database is the labelled local demo store. Stops cleanly on Ctrl+C or when the
 * file named by server.stop.file appears (used by the scripts to stop the server it started).
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        File base = new File(args.length > 0 ? args[0] : ".").getCanonicalFile();
        Config config = Connect.loadConfig(base);
        Log.configure(config.path("log.file", "logs/server.log"));
        String host = config.get("server.host", "127.0.0.1");
        if (!isLoopback(host) && !config.getBool("server.allow.remote", false)) {
            Log.error("Refusing to bind " + host + ": this is a training system and listens on loopback only", null);
            System.exit(2);
        }
        final Database db = Connect.open(config);
        try {
            SchemaTool.requireDemo(db);
        } catch (Exception e) {
            Log.error("Startup refused: " + e.getMessage() + " (run the init and seed tools first)", null);
            System.exit(3);
        }
        Connect.durable(db);
        final Sessions sessions = new Sessions(config.getLong("session.idle.minutes", 20) * 60000L);
        final JobRunner jobs = new JobRunner(db, config);
        int stale = jobs.recoverStale();
        if (stale > 0) {
            Log.warn("marked " + stale + " interrupted job run(s) as FAILED");
        }
        final HttpGateway gateway = new HttpGateway(new Dispatcher(db, config, sessions, jobs), host, config.getInt("server.port", 8085));
        gateway.start();
        jobs.startScheduler();
        final File stopFile = config.path("server.stop.file", "data/stop.signal");
        if (stopFile.exists() && !stopFile.delete()) {
            Log.warn("could not remove stale stop file " + stopFile);
        }
        final Object done = new Object();
        final boolean[] stopped = new boolean[1];
        Runtime.getRuntime().addShutdownHook(new Thread() {
            public void run() {
                synchronized (stopped) {
                    if (stopped[0]) {
                        return;
                    }
                    stopped[0] = true;
                }
                Log.info("shutting down");
                jobs.stopScheduler();
                gateway.stop();
                db.shutdown();
            }
        });
        Log.info("Property Insurance training server ready (synthetic data, non-production)");
        while (!stopFile.exists()) {
            synchronized (done) {
                done.wait(500);
            }
        }
        if (!stopFile.delete()) {
            Log.warn("could not delete stop file " + stopFile);
        }
        System.exit(0);
    }

    static boolean isLoopback(String host) {
        return "127.0.0.1".equals(host) || "localhost".equals(host) || "::1".equals(host);
    }
}
