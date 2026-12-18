package com.amm.pi.server.security;

import java.util.Set;

/** An authenticated caller. System sessions are used only by in-process batch jobs and tools. */
public final class Session {
    private final String token;
    private final long userId;
    private final String username;
    private final String role;
    private final Set<String> perms;
    private final boolean system;
    private volatile long lastUsed;
    private volatile boolean mustChange;

    public Session(String token, long userId, String username, String role, Set<String> perms, boolean mustChange,
                   boolean system, long now) {
        this.token = token;
        this.userId = userId;
        this.username = username;
        this.role = role;
        this.perms = perms;
        this.mustChange = mustChange;
        this.system = system;
        this.lastUsed = now;
    }

    public String getToken() {
        return token;
    }

    public long getUserId() {
        return userId;
    }

    public String getUsername() {
        return username;
    }

    public String getRole() {
        return role;
    }

    public boolean isSystem() {
        return system;
    }

    public boolean has(String perm) {
        return system || perms.contains(perm);
    }

    public boolean isMustChange() {
        return mustChange;
    }

    public void setMustChange(boolean v) {
        mustChange = v;
    }

    public long getLastUsed() {
        return lastUsed;
    }

    public void touch(long now) {
        lastUsed = now;
    }

    public Set<String> getPerms() {
        return perms;
    }
}
