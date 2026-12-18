package com.amm.pi.server.security;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.service.ServiceBase;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.ServiceException;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Login, lockout and password lifecycle. Verifies against the stored per-user salt and iteration count. */
public final class Authenticator {
    private static final String DUMMY_SALT = "00112233445566778899aabbccddeeff";
    private final Database db;
    private final Sessions sessions;

    public Authenticator(Database db, Sessions sessions) {
        this.db = db;
        this.sessions = sessions;
    }

    public Session login(final String username, final String password) throws ServiceException {
        if (username == null || password == null || username.length() == 0 || username.length() > 30
            || password.length() == 0 || password.length() > 200) {
            throw new ServiceException("LOGIN_FAILED", "Invalid user name or password");
        }
        final ServiceException[] failure = new ServiceException[1];
        final Session[] result = new Session[1];
        db.tx(new Database.Work<Object>() {
            public Object run(Connection c) throws Exception {
                List<String[]> rows = Jdbc.rows(c, "SELECT user_id, salt, pw_hash, iterations, status, failed_logins, "
                    + "locked_until, role_code, must_change FROM app_user WHERE username = ?", username);
                if (rows.isEmpty()) {
                    PasswordHasher.hash(password, DUMMY_SALT, PasswordHasher.DEFAULT_ITERATIONS);
                    Audit.log(c, username, "LOGIN", "USER", "?", "FAILED", "unknown user");
                    failure[0] = new ServiceException("LOGIN_FAILED", "Invalid user name or password");
                    return null;
                }
                String[] u = rows.get(0);
                long userId = Long.parseLong(u[0]);
                if (!"ACTIVE".equals(u[4])) {
                    Audit.log(c, username, "LOGIN", "USER", u[0], "DENIED", "account disabled");
                    failure[0] = new ServiceException("LOGIN_FAILED", "Invalid user name or password");
                    return null;
                }
                Timestamp lockedUntil = u[6].length() == 0 ? null : lockedTs(c, userId);
                if (lockedUntil != null && lockedUntil.getTime() > Clock.nowMillis()) {
                    Audit.log(c, username, "LOGIN", "USER", u[0], "DENIED", "account locked");
                    failure[0] = new ServiceException("LOCKED", "Account is temporarily locked. Try again later.");
                    return null;
                }
                boolean good = PasswordHasher.verify(password, u[1], Integer.parseInt(u[3]), u[2]);
                if (!good) {
                    int max = (int) ServiceBase.setting(c, "auth.max.failed", 5);
                    int minutes = (int) ServiceBase.setting(c, "auth.lock.minutes", 15);
                    int failed = Integer.parseInt(u[5]) + 1;
                    if (failed >= max) {
                        Jdbc.update(c, "UPDATE app_user SET failed_logins = 0, locked_until = ? WHERE user_id = ?",
                            new Timestamp(Clock.nowMillis() + minutes * 60000L), Long.valueOf(userId));
                        Audit.log(c, username, "LOGIN", "USER", u[0], "FAILED", "locked after " + failed + " failures");
                    } else {
                        Jdbc.update(c, "UPDATE app_user SET failed_logins = ? WHERE user_id = ?", Integer.valueOf(failed),
                            Long.valueOf(userId));
                        Audit.log(c, username, "LOGIN", "USER", u[0], "FAILED", "bad password (" + failed + ")");
                    }
                    failure[0] = new ServiceException("LOGIN_FAILED", "Invalid user name or password");
                    return null;
                }
                Jdbc.update(c, "UPDATE app_user SET failed_logins = 0, locked_until = NULL, last_login = ? WHERE user_id = ?",
                    Clock.now(), Long.valueOf(userId));
                Set<String> perms = new HashSet<String>();
                List<String[]> pr = Jdbc.rows(c, "SELECT perm_code FROM role_permission WHERE role_code = ?", u[7]);
                for (int i = 0; i < pr.size(); i++) {
                    perms.add(pr.get(i)[0]);
                }
                Session s = new Session(PasswordHasher.randomToken(), userId, username, u[7], perms, "Y".equals(u[8]), false,
                    Clock.nowMillis());
                Audit.log(c, username, "LOGIN", "USER", u[0], "OK", "role " + u[7]);
                result[0] = s;
                return null;
            }
        });
        if (failure[0] != null) {
            throw failure[0];
        }
        sessions.put(result[0]);
        return result[0];
    }

    private static Timestamp lockedTs(Connection c, long userId) throws SQLException {
        java.sql.PreparedStatement ps = c.prepareStatement("SELECT locked_until FROM app_user WHERE user_id = ?");
        try {
            ps.setLong(1, userId);
            java.sql.ResultSet rs = ps.executeQuery();
            try {
                return rs.next() ? rs.getTimestamp(1) : null;
            } finally {
                rs.close();
            }
        } finally {
            ps.close();
        }
    }

    public void logout(final Session s) throws ServiceException {
        sessions.remove(s.getToken());
        db.tx(new Database.Work<Object>() {
            public Object run(Connection c) throws Exception {
                Audit.log(c, s.getUsername(), "LOGOUT", "USER", String.valueOf(s.getUserId()), "OK", "");
                return null;
            }
        });
    }

    public void changePassword(final Session s, final String oldPw, final String newPw) throws ServiceException {
        PasswordHasher.checkPolicy(newPw);
        db.tx(new Database.Work<Object>() {
            public Object run(Connection c) throws Exception {
                String[] u = Jdbc.rows(c, "SELECT salt, pw_hash, iterations FROM app_user WHERE user_id = ?",
                    Long.valueOf(s.getUserId())).get(0);
                if (oldPw == null || !PasswordHasher.verify(oldPw, u[0], Integer.parseInt(u[2]), u[1])) {
                    Audit.log(c, s.getUsername(), "PASSWORD_CHANGE", "USER", String.valueOf(s.getUserId()), "FAILED", "wrong current password");
                    c.commit();
                    throw new ServiceException("BAD_PASSWORD", "Current password is incorrect");
                }
                if (PasswordHasher.verify(newPw, u[0], Integer.parseInt(u[2]), u[1])) {
                    throw new ServiceException("WEAK_PASSWORD", "New password must differ from the current one");
                }
                setPassword(c, s.getUserId(), newPw, false);
                Audit.ok(c, s, "PASSWORD_CHANGE", "USER", Long.valueOf(s.getUserId()), "");
                return null;
            }
        });
        s.setMustChange(false);
    }

    /** Stores a fresh salt and hash; callers pass mustChange=true for administrator resets. */
    public static void setPassword(Connection c, long userId, String password, boolean mustChange) throws SQLException {
        String salt = PasswordHasher.newSalt();
        int it = PasswordHasher.DEFAULT_ITERATIONS;
        Jdbc.update(c, "UPDATE app_user SET salt = ?, pw_hash = ?, iterations = ?, must_change = ?, failed_logins = 0, "
            + "locked_until = NULL WHERE user_id = ?", salt, PasswordHasher.hash(password, salt, it), Integer.valueOf(it),
            mustChange ? "Y" : "N", Long.valueOf(userId));
    }

    /** Creates a user with a freshly salted hash. Returns the new user id. */
    public static long createUser(Connection c, String username, String fullName, String role, String password,
                                  boolean mustChange) throws SQLException {
        String salt = PasswordHasher.newSalt();
        int it = PasswordHasher.DEFAULT_ITERATIONS;
        return Jdbc.insert(c, "INSERT INTO app_user(username, full_name, role_code, salt, pw_hash, iterations, status, "
            + "failed_logins, must_change, created_at) VALUES (?,?,?,?,?,?,'ACTIVE',0,?,?)", username, fullName, role, salt,
            PasswordHasher.hash(password, salt, it), Integer.valueOf(it), mustChange ? "Y" : "N", Clock.now());
    }
}
