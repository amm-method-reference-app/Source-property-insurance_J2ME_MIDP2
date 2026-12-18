package com.amm.pi.wire;

import java.util.Enumeration;
import java.util.Hashtable;

/**
 * One client request: an operation name, an optional session token and a flat
 * map of string parameters. CLDC 1.1 compatible (no generics, no collections).
 */
public class Request {
    private final String op;
    private String token;
    private final Hashtable params = new Hashtable();

    public Request(String op) {
        this.op = op;
    }

    public String getOp() {
        return op;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public Request put(String key, String value) {
        if (value != null) {
            params.put(key, value);
        }
        return this;
    }

    public Request put(String key, long value) {
        params.put(key, Long.toString(value));
        return this;
    }

    public String get(String key) {
        return (String) params.get(key);
    }

    public Enumeration keys() {
        return params.keys();
    }

    public int size() {
        return params.size();
    }
}
