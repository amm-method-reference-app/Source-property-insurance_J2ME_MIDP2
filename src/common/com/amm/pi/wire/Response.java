package com.amm.pi.wire;

import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Vector;

/**
 * Server reply: status, error code/message, single-value fields and named row
 * sets (each row is a String[]). CLDC 1.1 compatible.
 */
public class Response {
    private boolean ok = true;
    private String code = "";
    private String message = "";
    private final Hashtable fields = new Hashtable();
    private final Hashtable rowsets = new Hashtable();
    private final Vector rowsetOrder = new Vector();

    public static Response ok() {
        return new Response();
    }

    public static Response error(String code, String message) {
        Response r = new Response();
        r.ok = false;
        r.code = code == null ? "ERROR" : code;
        r.message = message == null ? "" : message;
        return r;
    }

    public boolean isOk() {
        return ok;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public void setStatus(boolean ok, String code, String message) {
        this.ok = ok;
        this.code = code == null ? "" : code;
        this.message = message == null ? "" : message;
    }

    public Response put(String key, String value) {
        fields.put(key, value == null ? "" : value);
        return this;
    }

    public Response put(String key, long value) {
        fields.put(key, Long.toString(value));
        return this;
    }

    /** Field value, or empty string when absent. */
    public String get(String key) {
        String v = (String) fields.get(key);
        return v == null ? "" : v;
    }

    public long getLong(String key) {
        try {
            return Long.parseLong(get(key));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    public boolean has(String key) {
        return fields.containsKey(key);
    }

    public Enumeration fieldKeys() {
        return fields.keys();
    }

    public Response addRow(String set, String[] row) {
        Vector v = (Vector) rowsets.get(set);
        if (v == null) {
            v = new Vector();
            rowsets.put(set, v);
            rowsetOrder.addElement(set);
        }
        String[] copy = new String[row.length];
        for (int i = 0; i < row.length; i++) {
            copy[i] = row[i] == null ? "" : row[i];
        }
        v.addElement(copy);
        return this;
    }

    /** Rows of a named set; never null. */
    public Vector rows(String set) {
        Vector v = (Vector) rowsets.get(set);
        return v == null ? new Vector() : v;
    }

    public int rowCount(String set) {
        return rows(set).size();
    }

    public Vector rowsetNames() {
        return rowsetOrder;
    }
}
