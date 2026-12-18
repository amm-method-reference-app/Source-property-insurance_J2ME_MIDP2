package com.amm.pi.server.batch;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.service.BillingOps;
import com.amm.pi.server.service.ServiceBase;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Log;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.server.util.Validation;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.sql.Connection;

/**
 * Applies an inbound ACH-style payment file and then marks invoices past their grace period overdue.
 * Files named *.csv in the inbox hold lines "invoice_no,amount_cents,reference"; each is moved to the processed
 * folder when finished. A line that fails is counted and reported, and never blocks the lines after it.
 */
public final class PaymentBatchJob extends Job {
    public String name() {
        return "PAYMENT_BATCH";
    }

    public String description() {
        return "Apply inbound payment files and mark overdue invoices";
    }

    public Result run(final Context ctx) throws Exception {
        Result res = new Result();
        File inbox = ctx.config.path("batch.payments.inbox", "data/inbox");
        File done = ctx.config.path("batch.payments.processed", "data/processed");
        File[] files = inbox.isDirectory() ? inbox.listFiles() : null;
        if (files != null) {
            java.util.Arrays.sort(files);
            for (int i = 0; i < files.length; i++) {
                if (files[i].isFile() && files[i].getName().toLowerCase().endsWith(".csv")) {
                    applyFile(ctx, res, files[i]);
                    if (!done.isDirectory() && !done.mkdirs()) {
                        throw new java.io.IOException("Cannot create " + done);
                    }
                    File target = new File(done, files[i].getName() + "." + System.currentTimeMillis());
                    if (!files[i].renameTo(target)) {
                        throw new java.io.IOException("Cannot move " + files[i] + " to " + target);
                    }
                }
            }
        }
        final int[] marked = new int[1];
        ctx.db.tx(new Database.Work<Object>() {
            public Object run(Connection c) throws Exception {
                marked[0] = BillingOps.markOverdue(c, Clock.today(), (int) ServiceBase.setting(c, "billing.grace.days", 5));
                return null;
            }
        });
        res.processed += marked[0];
        if (marked[0] > 0) {
            res.note(marked[0] + " invoice(s) marked overdue");
        }
        return res;
    }

    private void applyFile(final Context ctx, Result res, File f) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
        try {
            String line;
            int n = 0;
            while ((line = in.readLine()) != null) {
                n++;
                if (line.trim().length() == 0 || line.startsWith("#")) {
                    continue;
                }
                final String[] p = line.split(",", -1);
                try {
                    if (p.length != 3) {
                        throw new ServiceException("BAD_LINE", "Expected three fields");
                    }
                    final long cents = Validation.positiveCents("Amount", p[1].trim(), 5000000000L);
                    final String invoiceNo = p[0].trim();
                    final String ref = p[2].trim();
                    ctx.db.tx(new Database.Work<Object>() {
                        public Object run(Connection c) throws Exception {
                            String id = Jdbc.one(c, "SELECT invoice_id FROM invoice WHERE invoice_no = ?", invoiceNo);
                            if (id == null) {
                                throw new ServiceException("NO_INVOICE", "Unknown invoice " + invoiceNo);
                            }
                            BillingOps.pay(c, ctx.user, Long.parseLong(id), cents, "ACH", ref.length() == 0 ? "BATCH" : ref, "Payment file");
                            return null;
                        }
                    });
                    res.processed++;
                } catch (ServiceException e) {
                    res.failed++;
                    res.note(f.getName() + ":" + n + " " + e.getCode());
                    Log.warn("payment file " + f.getName() + " line " + n + ": " + e.getCode() + " " + e.getMessage());
                }
            }
        } finally {
            in.close();
        }
    }
}
