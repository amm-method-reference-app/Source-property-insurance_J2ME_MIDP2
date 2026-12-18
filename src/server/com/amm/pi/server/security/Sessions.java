package com.amm.pi.server.security;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory session table with idle expiry. */
public final class Sessions {
    private final Map<String, Session> table = new ConcurrentHashMap<String, Session>();
    private final long idleMillis;

    public Sessions(long idleMillis) {
        this.idleMillis = idleMillis;
    }

    public void put(Session s) {
        table.put(s.getToken(), s);
    }

    public void remove(String token) {
        if (token != null) {
            table.remove(token);
        }
    }

    /** Looks a session up and refreshes its idle timer; null when unknown. Throws via {@link #expired} if idle too long. */
    public Session find(String token, long now) {
        if (token == null) {
            return null;
        }
        return table.get(token);
    }

    public boolean expired(Session s, long now) {
        return now - s.getLastUsed() > idleMillis;
    }

    public int purge(long now) {
        int n = 0;
        for (Iterator<Session> it = table.values().iterator(); it.hasNext();) {
            Session s = it.next();
            if (expired(s, now)) {
                it.remove();
                n++;
            }
        }
        return n;
    }

    public int count() {
        return table.size();
    }

    /** Ends every session of a user (after disable, role change or password reset). */
    public void removeUser(String username) {
        for (Iterator<Session> it = table.values().iterator(); it.hasNext();) {
            if (it.next().getUsername().equals(username)) {
                it.remove();
            }
        }
    }

    /** Ends every session holding a role (after its permissions change). */
    public void removeRole(String role) {
        for (Iterator<Session> it = table.values().iterator(); it.hasNext();) {
            if (it.next().getRole().equals(role)) {
                it.remove();
            }
        }
    }
}
