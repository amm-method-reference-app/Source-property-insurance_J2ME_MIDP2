package com.amm.pi.wire;

import java.util.Enumeration;
import java.util.Vector;

/**
 * Line oriented text codec shared by the MIDlet and the application server.
 *
 * Request  : OP\t&lt;op&gt;  TOKEN\t&lt;token&gt;  P\t&lt;key&gt;\t&lt;value&gt;
 * Response : S\tOK|ERR  C\t&lt;code&gt;  M\t&lt;message&gt;  F\t&lt;key&gt;\t&lt;value&gt;  R\t&lt;set&gt;\t&lt;v1&gt;\t&lt;v2&gt;...
 * Values escape backslash, tab, CR and LF.
 */
public final class WireCodec {
    private WireCodec() {
    }

    public static String escape(String s) {
        if (s == null) {
            return "";
        }
        StringBuffer sb = new StringBuffer(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String unescape(String s) {
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuffer sb = new StringBuffer(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 't':
                        sb.append('\t');
                        break;
                    case 'n':
                        sb.append('\n');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    default:
                        sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Splits on a separator keeping empty trailing tokens. */
    public static Vector split(String s, char sep) {
        Vector out = new Vector();
        int start = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == sep) {
                out.addElement(s.substring(start, i));
                start = i + 1;
            }
        }
        return out;
    }

    public static String encode(Request r) {
        StringBuffer sb = new StringBuffer();
        sb.append("OP\t").append(escape(r.getOp())).append('\n');
        if (r.getToken() != null) {
            sb.append("TOKEN\t").append(escape(r.getToken())).append('\n');
        }
        for (Enumeration e = r.keys(); e.hasMoreElements();) {
            String k = (String) e.nextElement();
            sb.append("P\t").append(escape(k)).append('\t').append(escape(r.get(k))).append('\n');
        }
        return sb.toString();
    }

    public static Request decodeRequest(String text) {
        Vector lines = split(text, '\n');
        Request r = null;
        String token = null;
        Vector pending = new Vector();
        for (int i = 0; i < lines.size(); i++) {
            String line = (String) lines.elementAt(i);
            if (line.length() == 0) {
                continue;
            }
            Vector parts = split(line, '\t');
            String tag = (String) parts.elementAt(0);
            if ("OP".equals(tag) && parts.size() >= 2) {
                r = new Request(unescape((String) parts.elementAt(1)));
            } else if ("TOKEN".equals(tag) && parts.size() >= 2) {
                token = unescape((String) parts.elementAt(1));
            } else if ("P".equals(tag) && parts.size() >= 3) {
                pending.addElement(new String[] {unescape((String) parts.elementAt(1)),
                    unescape((String) parts.elementAt(2))});
            }
        }
        if (r == null) {
            throw new IllegalArgumentException("missing OP line");
        }
        r.setToken(token);
        for (int i = 0; i < pending.size(); i++) {
            String[] kv = (String[]) pending.elementAt(i);
            r.put(kv[0], kv[1]);
        }
        return r;
    }

    public static String encode(Response r) {
        StringBuffer sb = new StringBuffer();
        sb.append("S\t").append(r.isOk() ? "OK" : "ERR").append('\n');
        sb.append("C\t").append(escape(r.getCode())).append('\n');
        sb.append("M\t").append(escape(r.getMessage())).append('\n');
        for (Enumeration e = r.fieldKeys(); e.hasMoreElements();) {
            String k = (String) e.nextElement();
            sb.append("F\t").append(escape(k)).append('\t').append(escape(r.get(k))).append('\n');
        }
        Vector names = r.rowsetNames();
        for (int n = 0; n < names.size(); n++) {
            String name = (String) names.elementAt(n);
            Vector rows = r.rows(name);
            for (int i = 0; i < rows.size(); i++) {
                String[] row = (String[]) rows.elementAt(i);
                sb.append("R\t").append(escape(name));
                for (int c = 0; c < row.length; c++) {
                    sb.append('\t').append(escape(row[c]));
                }
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    public static Response decodeResponse(String text) {
        Response r = new Response();
        boolean ok = false;
        String code = "";
        String msg = "";
        boolean sawStatus = false;
        Vector lines = split(text, '\n');
        for (int i = 0; i < lines.size(); i++) {
            String line = (String) lines.elementAt(i);
            if (line.length() == 0) {
                continue;
            }
            Vector p = split(line, '\t');
            String tag = (String) p.elementAt(0);
            if ("S".equals(tag) && p.size() >= 2) {
                ok = "OK".equals(p.elementAt(1));
                sawStatus = true;
            } else if ("C".equals(tag) && p.size() >= 2) {
                code = unescape((String) p.elementAt(1));
            } else if ("M".equals(tag) && p.size() >= 2) {
                msg = unescape((String) p.elementAt(1));
            } else if ("F".equals(tag) && p.size() >= 3) {
                r.put(unescape((String) p.elementAt(1)), unescape((String) p.elementAt(2)));
            } else if ("R".equals(tag) && p.size() >= 2) {
                String[] row = new String[p.size() - 2];
                for (int c = 2; c < p.size(); c++) {
                    row[c - 2] = unescape((String) p.elementAt(c));
                }
                r.addRow(unescape((String) p.elementAt(1)), row);
            }
        }
        if (!sawStatus) {
            throw new IllegalArgumentException("malformed response: no status line");
        }
        r.setStatus(ok, code, msg);
        return r;
    }
}
