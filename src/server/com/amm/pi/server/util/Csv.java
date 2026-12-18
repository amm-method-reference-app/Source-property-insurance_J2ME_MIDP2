package com.amm.pi.server.util;

import java.util.Iterator;
import java.util.List;

/** RFC 4180 style CSV output with protection against spreadsheet formula injection. */
public final class Csv {
    private Csv() {
    }

    public static String field(String v) {
        if (v == null) {
            return "";
        }
        String s = v;
        if (s.length() > 0 && "=+-@".indexOf(s.charAt(0)) >= 0 && !isPlainNumber(s)) {
            s = "'" + s;
        }
        boolean quote = s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0
            || s.indexOf('\r') >= 0 || s.startsWith(" ") || s.endsWith(" ");
        if (!quote) {
            return s;
        }
        StringBuffer sb = new StringBuffer("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                sb.append('"');
            }
            sb.append(c);
        }
        return sb.append('"').toString();
    }

    private static boolean isPlainNumber(String s) {
        int start = (s.charAt(0) == '-' || s.charAt(0) == '+') ? 1 : 0;
        if (start >= s.length()) {
            return false;
        }
        boolean dot = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '.' && !dot) {
                dot = true;
            } else if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    public static String line(String[] cells) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(field(cells[i]));
        }
        return sb.append("\r\n").toString();
    }

    public static String table(String[] header, List<String[]> rows) {
        StringBuffer sb = new StringBuffer(line(header));
        for (Iterator<String[]> it = rows.iterator(); it.hasNext();) {
            sb.append(line(it.next()));
        }
        return sb.toString();
    }
}
