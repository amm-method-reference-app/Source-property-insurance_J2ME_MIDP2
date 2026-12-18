package com.amm.pi.server.web;

import com.amm.pi.server.batch.JobRunner;
import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.security.Audit;
import com.amm.pi.server.security.Authenticator;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.security.Sessions;
import com.amm.pi.server.service.AdminService;
import com.amm.pi.server.service.BillingService;
import com.amm.pi.server.service.ClaimService;
import com.amm.pi.server.service.CustomerService;
import com.amm.pi.server.service.DocumentService;
import com.amm.pi.server.service.PolicyService;
import com.amm.pi.server.service.ReportService;
import com.amm.pi.server.service.ServiceBase;
import com.amm.pi.server.service.SystemService;
import com.amm.pi.server.service.UnderwritingService;
import com.amm.pi.server.service.WorkflowService;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Config;
import com.amm.pi.server.util.Log;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;
import com.amm.pi.wire.WireCodec;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Trusted boundary: validates the request envelope, resolves the session (expiry, forced password change), routes to a
 * service and turns every failure into an explicit wire error. Authorisation itself is enforced inside the services.
 */
public final class Dispatcher {
    private static final int MAX_PARAMS = 60;
    private static final int MAX_OP = 40;
    private static final String[] OPEN_WHEN_MUST_CHANGE = {"auth.password", "auth.logout", "system.ping"};

    private final Database db;
    private final Sessions sessions;
    private final Authenticator auth;
    private final Map<String, ServiceBase> routes = new HashMap<String, ServiceBase>();

    public Dispatcher(Database db, Config config, Sessions sessions, JobRunner jobs) {
        this.db = db;
        this.sessions = sessions;
        this.auth = new Authenticator(db, sessions);
        ServiceBase[] all = {new CustomerService(db), new PolicyService(db), new UnderwritingService(db), new ClaimService(db),
            new BillingService(db), new DocumentService(db, config), new WorkflowService(db), new ReportService(db),
            new AdminService(db, sessions, jobs), new SystemService(db, sessions)};
        for (int i = 0; i < all.length; i++) {
            String[] ops = all[i].ops();
            for (int k = 0; k < ops.length; k++) {
                if (routes.put(ops[k], all[i]) != null) {
                    throw new IllegalStateException("Operation registered twice: " + ops[k]);
                }
            }
        }
    }

    /** Sorted operation names, including the authentication operations (used by tests and the operations guide). */
    public List<String> operations() {
        TreeSet<String> names = new TreeSet<String>(routes.keySet());
        names.add("auth.login");
        names.add("auth.logout");
        names.add("auth.password");
        return new ArrayList<String>(names);
    }

    /** Decodes, dispatches and re-encodes one wire message. */
    public String handleText(String wire) {
        Response out;
        try {
            out = dispatch(WireCodec.decodeRequest(wire));
        } catch (IllegalArgumentException e) {
            out = Response.error("BAD_REQUEST", "The request could not be understood");
        }
        return WireCodec.encode(out);
    }

    public Response dispatch(Request r) {
        String op = r.getOp();
        try {
            if (op == null || op.length() == 0 || op.length() > MAX_OP || r.size() > MAX_PARAMS || !validOp(op)) {
                return Response.error("BAD_REQUEST", "The request could not be understood");
            }
            if ("auth.login".equals(op)) {
                return login(r);
            }
            Session s = sessionFor(r);
            if ("auth.logout".equals(op)) {
                auth.logout(s);
                return Response.ok();
            }
            if (s.isMustChange() && !allowedWhenMustChange(op)) {
                return Response.error("PASSWORD_CHANGE_REQUIRED", "You must change your password before continuing");
            }
            if ("auth.password".equals(op)) {
                auth.changePassword(s, r.get("oldPassword"), r.get("newPassword"));
                return Response.ok();
            }
            ServiceBase svc = routes.get(op);
            if (svc == null) {
                return Response.error("UNKNOWN_OP", "Unknown operation");
            }
            try {
                return svc.handle(s, r);
            } catch (ServiceException e) {
                if ("DENIED".equals(e.getCode())) {
                    auditDenied(s, op);
                }
                throw e;
            }
        } catch (ServiceException e) {
            return Response.error(e.getCode(), e.getMessage());
        } catch (RuntimeException e) {
            ServiceException safe = Database.unexpected(e);
            return Response.error(safe.getCode(), safe.getMessage());
        }
    }

    private static boolean validOp(String op) {
        for (int i = 0; i < op.length(); i++) {
            char c = op.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c == '.')) {
                return false;
            }
        }
        return true;
    }

    private static boolean allowedWhenMustChange(String op) {
        for (int i = 0; i < OPEN_WHEN_MUST_CHANGE.length; i++) {
            if (OPEN_WHEN_MUST_CHANGE[i].equals(op)) {
                return true;
            }
        }
        return false;
    }

    private Session sessionFor(Request r) throws ServiceException {
        long now = Clock.nowMillis();
        Session s = sessions.find(r.getToken(), now);
        if (s == null) {
            throw new ServiceException("NOT_LOGGED_IN", "Please sign in");
        }
        if (sessions.expired(s, now)) {
            sessions.remove(s.getToken());
            throw new ServiceException("SESSION_EXPIRED", "Your session expired. Please sign in again.");
        }
        s.touch(now);
        return s;
    }

    private Response login(Request r) throws ServiceException {
        final Session s = auth.login(r.get("username"), r.get("password"));
        Response out = Response.ok();
        out.put("token", s.getToken());
        out.put("username", s.getUsername());
        out.put("role", s.getRole());
        out.put("mustChange", s.isMustChange() ? "Y" : "N");
        List<String> perms = new ArrayList<String>(new TreeSet<String>(s.getPerms()));
        StringBuffer sb = new StringBuffer();
        for (Iterator<String> it = perms.iterator(); it.hasNext();) {
            sb.append(it.next());
            if (it.hasNext()) {
                sb.append(',');
            }
        }
        out.put("perms", sb.toString());
        String full = db.read(new Database.Work<String>() {
            public String run(Connection c) throws Exception {
                return Jdbc.one(c, "SELECT full_name FROM app_user WHERE user_id = ?", Long.valueOf(s.getUserId()));
            }
        });
        out.put("fullName", full == null ? s.getUsername() : full);
        return out;
    }

    private void auditDenied(final Session s, final String op) {
        try {
            db.tx(new Database.Work<Object>() {
                public Object run(Connection c) throws Exception {
                    Audit.log(c, s.getUsername(), "ACCESS", "OPERATION", op, "DENIED", "permission denied for role " + s.getRole());
                    return null;
                }
            });
        } catch (ServiceException e) {
            Log.warn("could not audit denied access: " + e.getMessage());
        }
    }
}
