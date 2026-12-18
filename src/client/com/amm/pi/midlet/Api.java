package com.amm.pi.midlet;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import javax.microedition.io.Connector;
import javax.microedition.io.HttpConnection;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Gauge;

import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;
import com.amm.pi.wire.WireCodec;

/**
 * Sends one wire request at a time to the application server over HTTP POST and delivers the reply
 * on the UI thread. A second call while one is running is ignored (duplicate-submission guard).
 */
final class Api {
    static final int MAX_REPLY = 256 * 1024;
    static String url = "http://127.0.0.1:8085/pi";

    private static boolean busy;
    private static int generation;

    private Api() {
    }

    static boolean isBusy() {
        return busy;
    }

    static void call(Request req, Reply reply) {
        if (busy) {
            return;
        }
        busy = true;
        final int gen = ++generation;
        if (Who.token != null && req.getToken() == null) {
            req.setToken(Who.token);
        }
        final Request sent = req;
        final Reply cb = reply;
        showBusy();
        new Thread(new Runnable() {
            public void run() {
                final Response r = exchange(sent);
                Ui.display.callSerially(new Runnable() {
                    public void run() {
                        finish(gen, r, cb);
                    }
                });
            }
        }).start();
    }

    /** Fire-and-forget on a worker thread, with no busy screen and no callback (used for best-effort logout). */
    static void exchangeQuietly(final Request req) {
        new Thread(new Runnable() {
            public void run() {
                exchange(req);
            }
        }).start();
    }

    private static void showBusy() {
        Form f = new Form(Ui.APP);
        f.append(new Gauge("Contacting server...", false, Gauge.INDEFINITE, Gauge.CONTINUOUS_RUNNING));
        final Command cancel = new Command("Cancel", Command.CANCEL, 1);
        f.addCommand(cancel);
        f.setCommandListener(new CommandListener() {
            public void commandAction(Command c, Displayable d) {
                generation++;
                busy = false;
                Ui.show(Ui.last);
            }
        });
        Ui.display.setCurrent(f);
    }

    private static void finish(int gen, Response r, Reply cb) {
        if (gen != generation) {
            return;
        }
        busy = false;
        if (r.isOk()) {
            cb.ok(r);
            return;
        }
        String code = r.getCode();
        if ("NOT_LOGGED_IN".equals(code) || "SESSION_EXPIRED".equals(code)) {
            PropertyInsuranceMidlet.signedOut(r.getMessage());
            return;
        }
        if ("PASSWORD_CHANGE_REQUIRED".equals(code)) {
            PropertyInsuranceMidlet.mustChangePassword();
            return;
        }
        if (cb.failed(r)) {
            return;
        }
        Ui.alert("Not completed", r.getMessage(), true, Ui.last);
    }

    /** Runs on the worker thread. Never throws: transport problems become an error Response. */
    static Response exchange(Request req) {
        HttpConnection hc = null;
        OutputStream out = null;
        InputStream in = null;
        try {
            byte[] body = WireCodec.encode(req).getBytes("UTF-8");
            hc = (HttpConnection) Connector.open(url);
            hc.setRequestMethod(HttpConnection.POST);
            hc.setRequestProperty("Content-Type", "text/plain; charset=UTF-8");
            hc.setRequestProperty("Content-Length", Integer.toString(body.length));
            out = hc.openOutputStream();
            out.write(body);
            out.flush();
            int status = hc.getResponseCode();
            in = hc.openInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[1024];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > MAX_REPLY) {
                    return Response.error("TOO_BIG", "The server reply was too large");
                }
            }
            String text = new String(buf.toByteArray(), "UTF-8");
            try {
                return WireCodec.decodeResponse(text);
            } catch (IllegalArgumentException e) {
                return Response.error("BAD_REPLY", "Unexpected reply from the server (HTTP " + status + ")");
            }
        } catch (java.io.IOException e) {
            return Response.error("NO_CONNECTION", "Cannot reach the server at " + url + ". Check that it is running.");
        } catch (SecurityException e) {
            return Response.error("NOT_PERMITTED", "The device did not allow the network connection");
        } catch (RuntimeException e) {
            return Response.error("CLIENT_ERROR", "The request could not be sent");
        } finally {
            close(in);
            close(out);
            if (hc != null) {
                try {
                    hc.close();
                } catch (java.io.IOException e) {
                    // nothing useful to do
                }
            }
        }
    }

    private static void close(InputStream s) {
        if (s != null) {
            try {
                s.close();
            } catch (java.io.IOException e) {
                // ignored
            }
        }
    }

    private static void close(OutputStream s) {
        if (s != null) {
            try {
                s.close();
            } catch (java.io.IOException e) {
                // ignored
            }
        }
    }
}
