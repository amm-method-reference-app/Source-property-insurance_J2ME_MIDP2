package com.amm.pi.server.service;

import com.amm.pi.server.batch.JobRunner;
import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.security.Audit;
import com.amm.pi.server.security.Authenticator;
import com.amm.pi.server.security.PasswordHasher;
import com.amm.pi.server.security.Perms;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.security.Sessions;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.server.util.Validation;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.sql.Connection;
import java.sql.Date;
import java.util.List;

/** Users, roles, configuration, lookups, audit and error logs, and batch job control. */
public final class AdminService extends ServiceBase {
    private final Sessions sessions;
    private final JobRunner jobs;

    public AdminService(Database db, Sessions sessions, JobRunner jobs) {
        super(db);
        this.sessions = sessions;
        this.jobs = jobs;
    }

    public String[] ops() {
        return new String[] {"user.list", "user.create", "user.update", "user.reset", "role.list", "role.perms", "role.save",
            "config.list", "config.set", "lookup.list", "lookup.save", "audit.search", "error.list", "job.list", "job.run", "job.history"};
    }

    public Response handle(Session s, Request r) throws ServiceException {
        if (is(r, "user.list")) {
            need(s, "ADMIN_USERS");
            return users(r);
        } else if (is(r, "user.create")) {
            need(s, "ADMIN_USERS");
            return createUser(s, r);
        } else if (is(r, "user.update")) {
            need(s, "ADMIN_USERS");
            return updateUser(s, r);
        } else if (is(r, "user.reset")) {
            need(s, "ADMIN_USERS");
            return resetPassword(s, r);
        } else if (is(r, "role.list")) {
            need(s, "ADMIN_USERS");
            return roles();
        } else if (is(r, "role.perms")) {
            need(s, "ADMIN_USERS");
            return rolePerms(r);
        } else if (is(r, "role.save")) {
            need(s, "ADMIN_USERS");
            return saveRole(s, r);
        } else if (is(r, "config.list")) {
            need(s, "ADMIN_CONFIG");
            return config();
        } else if (is(r, "config.set")) {
            need(s, "ADMIN_CONFIG");
            return setConfig(s, r);
        } else if (is(r, "lookup.list")) {
            return lookups(r);
        } else if (is(r, "lookup.save")) {
            need(s, "ADMIN_CONFIG");
            return saveLookup(s, r);
        } else if (is(r, "audit.search")) {
            need(s, "AUDIT_VIEW");
            return audit(r);
        } else if (is(r, "error.list")) {
            need(s, "AUDIT_VIEW");
            return errors(r);
        } else if (is(r, "job.list")) {
            need(s, "JOB_VIEW");
            return jobList();
        } else if (is(r, "job.run")) {
            need(s, "JOB_RUN");
            return runJob(s, r);
        } else if (is(r, "job.history")) {
            need(s, "JOB_VIEW");
            return history(r);
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    // ------------------------------------------------------------------ users

    private Response users(final Request r) throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                String like = Validation.likeTerm(get(r, "q"));
                return rowsResponse("users", Jdbc.rows(c, searchLimit(c, r), "SELECT user_id, username, full_name, role_code, status, failed_logins, "
                    + "locked_until, must_change, last_login FROM app_user WHERE UPPER(username) LIKE ? ESCAPE '!' OR UPPER(full_name) LIKE ? ESCAPE '!' "
                    + "ORDER BY username", like, like));
            }
        });
    }

    private static String userName(String v) throws ServiceException {
        String n = Validation.required("Username", v, 30).toLowerCase();
        if (n.length() < 3) {
            throw new ServiceException("BAD_USERNAME", "Username needs at least 3 characters");
        }
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            if (!(ch >= 'a' && ch <= 'z' || ch >= '0' && ch <= '9' || ch == '.' || ch == '_')) {
                throw new ServiceException("BAD_USERNAME", "Username may use letters, digits, dot and underscore only");
            }
        }
        return n;
    }

    private Response createUser(final Session s, final Request r) throws ServiceException {
        final String name = userName(r.get("username"));
        final String full = Validation.required("Full name", r.get("fullName"), 80);
        final String role = Validation.oneOf("Role", r.get("role"), Perms.roles());
        final String supplied = get(r, "password");
        final String pw = supplied.length() == 0 ? PasswordHasher.randomPassword() : supplied;
        PasswordHasher.checkPolicy(pw);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (Jdbc.exists(c, "SELECT 1 FROM app_user WHERE username = ?", name)) {
                    throw new ServiceException("DUPLICATE", "That username is already taken");
                }
                long id = Authenticator.createUser(c, name, full, role, pw, true);
                Audit.ok(c, s, "USER_CREATE", "USER", Long.valueOf(id), name + " as " + role);
                Response out = Response.ok();
                out.put("id", id);
                if (supplied.length() == 0) {
                    out.put("temporaryPassword", pw);
                }
                return out;
            }
        });
    }

    private Response updateUser(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("user id", r.get("id"));
        final String role = get(r, "role").length() == 0 ? "" : Validation.oneOf("Role", r.get("role"), Perms.roles());
        final String status = get(r, "status").length() == 0 ? "" : Validation.oneOf("Status", r.get("status"), new String[] {"ACTIVE", "DISABLED"});
        final String full = get(r, "fullName").length() == 0 ? "" : Validation.required("Full name", r.get("fullName"), 80);
        final boolean unlock = "Y".equals(get(r, "unlock"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> u = Jdbc.rows(c, "SELECT username, role_code, status FROM app_user WHERE user_id = ?", Long.valueOf(id));
                if (u.isEmpty()) {
                    throw notFound("User");
                }
                String name = u.get(0)[0];
                boolean losesAdmin = "ADMIN".equals(u.get(0)[1]) && "ACTIVE".equals(u.get(0)[2])
                    && (role.length() > 0 && !"ADMIN".equals(role) || "DISABLED".equals(status));
                if (losesAdmin && Jdbc.num(c, "SELECT COUNT(*) FROM app_user WHERE role_code = 'ADMIN' AND status = 'ACTIVE'") <= 1) {
                    throw new ServiceException("LAST_ADMIN", "At least one active administrator must remain");
                }
                if (name.equals(s.getUsername()) && (role.length() > 0 && !role.equals(u.get(0)[1]) || "DISABLED".equals(status))) {
                    throw new ServiceException("SELF_CHANGE", "You cannot change your own role or disable yourself");
                }
                if (role.length() > 0) {
                    Jdbc.update(c, "UPDATE app_user SET role_code = ? WHERE user_id = ?", role, Long.valueOf(id));
                }
                if (status.length() > 0) {
                    Jdbc.update(c, "UPDATE app_user SET status = ? WHERE user_id = ?", status, Long.valueOf(id));
                }
                if (full.length() > 0) {
                    Jdbc.update(c, "UPDATE app_user SET full_name = ? WHERE user_id = ?", full, Long.valueOf(id));
                }
                if (unlock) {
                    Jdbc.update(c, "UPDATE app_user SET failed_logins = 0, locked_until = NULL WHERE user_id = ?", Long.valueOf(id));
                }
                Audit.ok(c, s, "USER_UPDATE", "USER", Long.valueOf(id), name + " role=" + role + " status=" + status + (unlock ? " unlock" : ""));
                if (role.length() > 0 || "DISABLED".equals(status)) {
                    sessions.removeUser(name);
                }
                return Response.ok();
            }
        });
    }

    private Response resetPassword(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("user id", r.get("id"));
        final String pw = PasswordHasher.randomPassword();
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                String name = Jdbc.one(c, "SELECT username FROM app_user WHERE user_id = ?", Long.valueOf(id));
                if (name == null) {
                    throw notFound("User");
                }
                Authenticator.setPassword(c, id, pw, true);
                Audit.ok(c, s, "PASSWORD_RESET", "USER", Long.valueOf(id), name);
                sessions.removeUser(name);
                Response out = Response.ok();
                out.put("temporaryPassword", pw);
                return out;
            }
        });
    }

    // ------------------------------------------------------------------ roles

    private Response roles() throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                return rowsResponse("roles", Jdbc.rows(c, "SELECT r.role_code, r.description, (SELECT COUNT(*) FROM role_permission rp "
                    + "WHERE rp.role_code = r.role_code), (SELECT COUNT(*) FROM app_user u WHERE u.role_code = r.role_code) "
                    + "FROM app_role r ORDER BY r.role_code"));
            }
        });
    }

    private Response rolePerms(final Request r) throws ServiceException {
        final String role = Validation.required("Role", r.get("role"), 30).toUpperCase();
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (!Jdbc.exists(c, "SELECT 1 FROM app_role WHERE role_code = ?", role)) {
                    throw notFound("Role");
                }
                return rowsResponse("perms", Jdbc.rows(c, "SELECT p.perm_code, p.description, "
                    + "CASE WHEN rp.perm_code IS NULL THEN 'N' ELSE 'Y' END FROM app_permission p LEFT JOIN role_permission rp "
                    + "ON rp.perm_code = p.perm_code AND rp.role_code = ? ORDER BY p.perm_code", role));
            }
        });
    }

    /** Replaces a role's permission set. The ADMIN role must keep the permissions needed to administer. */
    private Response saveRole(final Session s, final Request r) throws ServiceException {
        final String role = Validation.required("Role", r.get("role"), 30).toUpperCase();
        final String csv = get(r, "perms");
        final String[] wanted = csv.length() == 0 ? new String[0] : csv.split(",");
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (!Jdbc.exists(c, "SELECT 1 FROM app_role WHERE role_code = ?", role)) {
                    throw notFound("Role");
                }
                boolean admin = false;
                boolean users = false;
                for (int i = 0; i < wanted.length; i++) {
                    wanted[i] = wanted[i].trim();
                    if (!Jdbc.exists(c, "SELECT 1 FROM app_permission WHERE perm_code = ?", wanted[i])) {
                        throw new ServiceException("BAD_PERMISSION", "Unknown permission " + wanted[i]);
                    }
                    admin |= "ADMIN_CONFIG".equals(wanted[i]);
                    users |= "ADMIN_USERS".equals(wanted[i]);
                }
                if ("ADMIN".equals(role) && !(admin && users)) {
                    throw new ServiceException("ADMIN_LOCKOUT", "The ADMIN role must keep ADMIN_USERS and ADMIN_CONFIG");
                }
                Jdbc.update(c, "DELETE FROM role_permission WHERE role_code = ?", role);
                for (int i = 0; i < wanted.length; i++) {
                    Jdbc.update(c, "INSERT INTO role_permission(role_code, perm_code) VALUES (?,?)", role, wanted[i]);
                }
                Audit.ok(c, s, "ROLE_SAVE", "ROLE", role, wanted.length + " permissions");
                sessions.removeRole(role);
                return Response.ok();
            }
        });
    }

    // ----------------------------------------------------------------- config

    private Response config() throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                return rowsResponse("config", Jdbc.rows(c, "SELECT cfg_key, cfg_value, description FROM config ORDER BY cfg_key"));
            }
        });
    }

    /** Only existing keys can be changed, and every shipped key is numeric. */
    private Response setConfig(final Session s, final Request r) throws ServiceException {
        final String key = Validation.required("Key", r.get("key"), 60);
        final String value = Validation.required("Value", r.get("value"), 20);
        if (!Validation.allDigits(value) || value.length() > 12) {
            throw new ServiceException("BAD_VALUE", "Configuration values are whole non-negative numbers");
        }
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                String old = Jdbc.one(c, "SELECT cfg_value FROM config WHERE cfg_key = ?", key);
                if (old == null) {
                    throw new ServiceException("UNKNOWN_KEY", "There is no setting named " + key);
                }
                if (key.endsWith(".bp") && Long.parseLong(value) > 10000) {
                    throw new ServiceException("BAD_VALUE", "Basis point settings cannot exceed 10000");
                }
                Jdbc.update(c, "UPDATE config SET cfg_value = ? WHERE cfg_key = ?", value, key);
                Audit.ok(c, s, "CONFIG_SET", "CONFIG", key, old + " -> " + value);
                return Response.ok();
            }
        });
    }

    private Response lookups(final Request r) throws ServiceException {
        final String kind = get(r, "kind").trim().toUpperCase();
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (kind.length() == 0) {
                    return rowsResponse("lookups", Jdbc.rows(c, "SELECT kind, code, label FROM lookup ORDER BY kind, code"));
                }
                return rowsResponse("lookups", Jdbc.rows(c, "SELECT kind, code, label FROM lookup WHERE kind = ? ORDER BY code", kind));
            }
        });
    }

    private Response saveLookup(final Session s, final Request r) throws ServiceException {
        final String kind = Validation.required("Kind", r.get("kind"), 30).toUpperCase();
        final String code = Validation.required("Code", r.get("code"), 30).toUpperCase();
        final String label = Validation.required("Label", r.get("label"), 80);
        final boolean remove = "Y".equals(get(r, "delete"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (remove) {
                    if (Jdbc.update(c, "DELETE FROM lookup WHERE kind = ? AND code = ?", kind, code) == 0) {
                        throw notFound("Lookup value");
                    }
                } else if (Jdbc.update(c, "UPDATE lookup SET label = ? WHERE kind = ? AND code = ?", label, kind, code) == 0) {
                    Jdbc.update(c, "INSERT INTO lookup(kind, code, label) VALUES (?,?,?)", kind, code, label);
                }
                Audit.ok(c, s, remove ? "LOOKUP_DELETE" : "LOOKUP_SAVE", "LOOKUP", kind + "/" + code, label);
                return Response.ok();
            }
        });
    }

    // --------------------------------------------------------- audit and logs

    private Response audit(final Request r) throws ServiceException {
        final String user = get(r, "user").trim();
        final String action = get(r, "action").trim().toUpperCase();
        final String entity = get(r, "entity").trim().toUpperCase();
        final String outcome = get(r, "outcome").length() == 0 ? "" : Validation.oneOf("Outcome", r.get("outcome"), new String[] {"OK", "DENIED", "FAILED"});
        final Date from = get(r, "from").length() == 0 ? Date.valueOf("1900-01-01") : Dates.parse("From date", r.get("from"));
        final Date to = get(r, "to").length() == 0 ? Date.valueOf("2999-12-31") : Dates.parse("To date", r.get("to"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                int limit = searchLimit(c, r);
                List<String[]> rows = Jdbc.rows(c, limit, "SELECT audit_id, ts, username, action, entity, entity_id, outcome, detail FROM audit_log "
                    + "WHERE (? = '' OR username = ?) AND (? = '' OR action = ?) AND (? = '' OR entity = ?) AND (? = '' OR outcome = ?) "
                    + "AND CAST(ts AS DATE) >= ? AND CAST(ts AS DATE) <= ? ORDER BY audit_id DESC", user, user, action, action, entity, entity,
                    outcome, outcome, from, to);
                Response out = rowsResponse("audit", rows);
                out.put("truncated", rows.size() >= limit ? "Y" : "N");
                return out;
            }
        });
    }

    private Response errors(final Request r) throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                return rowsResponse("errors", Jdbc.rows(c, searchLimit(c, r), "SELECT error_id, ts, correlation, source, message FROM error_log "
                    + "ORDER BY error_id DESC"));
            }
        });
    }

    // ------------------------------------------------------------------- jobs

    private Response jobList() throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = Response.ok();
                List<String> names = jobs.names();
                for (int i = 0; i < names.size(); i++) {
                    String n = names.get(i);
                    List<String[]> last = Jdbc.rows(c, 1, "SELECT started_at, status, processed, message FROM job_run WHERE job_name = ? "
                        + "ORDER BY run_id DESC", n);
                    String[] l = last.isEmpty() ? new String[] {"", "NEVER", "0", ""} : last.get(0);
                    out.addRow("jobs", new String[] {n, jobs.describe(n), l[0], l[1], l[2], l[3]});
                }
                out.put("count", names.size());
                return out;
            }
        });
    }

    private Response runJob(Session s, Request r) throws ServiceException {
        String name = Validation.oneOf("Job", r.get("job"), jobs.names().toArray(new String[0]));
        String result = jobs.run(name, s.getUsername());
        final String jobName = name;
        final String detail = result;
        final Session who = s;
        db.tx(new Database.Work<Object>() {
            public Object run(Connection c) throws Exception {
                Audit.ok(c, who, "JOB_RUN", "JOB", jobName, detail);
                return null;
            }
        });
        Response out = Response.ok();
        out.put("result", result);
        return out;
    }

    private Response history(final Request r) throws ServiceException {
        final String job = get(r, "job").trim().toUpperCase();
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                int limit = searchLimit(c, r);
                String sql = "SELECT run_id, job_name, started_at, finished_at, status, processed, message, triggered_by FROM job_run "
                    + (job.length() == 0 ? "" : "WHERE job_name = ? ") + "ORDER BY run_id DESC";
                return rowsResponse("runs", job.length() == 0 ? Jdbc.rows(c, limit, sql) : Jdbc.rows(c, limit, sql, job));
            }
        });
    }
}
