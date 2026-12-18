package com.amm.pi.server.service;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.security.Audit;
import com.amm.pi.server.security.PasswordHasher;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Config;
import com.amm.pi.server.util.Log;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.server.util.Validation;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.sql.Connection;
import java.util.List;

/**
 * Documents and correspondence. Files are stored under a server-chosen random name inside one directory, never under the
 * name the caller supplied; the original name is kept only as a sanitised label. Content is verified against its SHA-256 on
 * every read. Only plain text and CSV are accepted (the training client is a handset with no document viewer).
 */
public final class DocumentService extends ServiceBase {
    private static final String[] MIME = {"text/plain", "text/csv"};
    private static final long DEFAULT_MAX_BYTES = 20000L;
    private final File dir;

    public DocumentService(Database db, Config config) {
        super(db);
        this.dir = config.path("documents.dir", "data/documents");
    }

    public String[] ops() {
        return new String[] {"doc.list", "doc.upload", "doc.get", "template.list", "corr.generate", "corr.list", "corr.get"};
    }

    public Response handle(Session s, Request r) throws ServiceException {
        if (is(r, "doc.list")) {
            need(s, "DOC_VIEW");
            return list(r);
        } else if (is(r, "doc.upload")) {
            need(s, "DOC_EDIT");
            return upload(s, r);
        } else if (is(r, "doc.get")) {
            need(s, "DOC_VIEW");
            return download(s, r);
        } else if (is(r, "template.list")) {
            need(s, "DOC_VIEW");
            return templates(r);
        } else if (is(r, "corr.generate")) {
            need(s, "DOC_EDIT");
            return generate(s, r);
        } else if (is(r, "corr.list")) {
            need(s, "DOC_VIEW");
            return correspondence(r);
        } else if (is(r, "corr.get")) {
            need(s, "DOC_VIEW");
            return correspondenceBody(r);
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    private static String table(String type) {
        if ("CUSTOMER".equals(type)) {
            return "SELECT 1 FROM customer WHERE customer_id = ?";
        } else if ("POLICY".equals(type)) {
            return "SELECT 1 FROM policy WHERE policy_id = ?";
        }
        return "SELECT 1 FROM claim WHERE claim_id = ?";
    }

    private static void requireEntity(Connection c, String type, long id) throws Exception {
        if (!Jdbc.exists(c, table(type), Long.valueOf(id))) {
            throw notFound(type.substring(0, 1) + type.substring(1).toLowerCase());
        }
    }

    private Response list(final Request r) throws ServiceException {
        final String type = Validation.oneOf("Entity type", r.get("entityType"), Names.ENTITY);
        final long id = Validation.id("entity id", r.get("entityId"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                return rowsResponse("documents", Jdbc.rows(c, "SELECT doc_id, filename, mime, size_bytes, uploaded_by, uploaded_at FROM document "
                    + "WHERE entity_type = ? AND entity_id = ? ORDER BY doc_id DESC", type, Long.valueOf(id)));
            }
        });
    }

    /** Keeps only the last path segment and the characters letters, digits, dot, dash, underscore and space. */
    static String safeName(String raw) throws ServiceException {
        String n = raw == null ? "" : raw.trim();
        int cut = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        n = n.substring(cut + 1);
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            boolean ok = ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9' || ch == '.' || ch == '-' || ch == '_' || ch == ' ';
            sb.append(ok ? ch : '_');
        }
        String out = sb.toString();
        while (out.startsWith(".")) {
            out = out.substring(1);
        }
        if (out.length() == 0) {
            throw new ServiceException("BAD_FILENAME", "File name is required");
        }
        return out.length() > 80 ? out.substring(out.length() - 80) : out;
    }

    static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuffer sb = new StringBuffer();
            for (int i = 0; i < d.length; i++) {
                int v = d[i] & 0xff;
                sb.append(v < 16 ? "0" : "").append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private Response upload(final Session s, final Request r) throws ServiceException {
        final String type = Validation.oneOf("Entity type", r.get("entityType"), Names.ENTITY);
        final long id = Validation.id("entity id", r.get("entityId"));
        final String name = safeName(r.get("filename"));
        final String mime = Validation.oneOf("Type", get(r, "mime").length() == 0 ? "text/plain" : get(r, "mime").toUpperCase(),
            new String[] {"TEXT/PLAIN", "TEXT/CSV"}).toLowerCase();
        final String content = r.get("content");
        if (content == null || content.length() == 0) {
            throw new ServiceException("REQUIRED", "Document content is required");
        }
        if (content.indexOf('\u0000') >= 0) {
            throw new ServiceException("BAD_CONTENT", "Binary content is not accepted");
        }
        final byte[] data;
        try {
            data = content.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        final String storage = PasswordHasher.randomToken() + ".dat";
        final File target = new File(dir, storage);
        final boolean[] written = new boolean[1];
        try {
            return db.tx(new Database.Work<Response>() {
                public Response run(Connection c) throws Exception {
                    long max = setting(c, "doc.max.bytes", DEFAULT_MAX_BYTES);
                    if (data.length > max) {
                        throw new ServiceException("TOO_BIG", "Documents are limited to " + max + " bytes");
                    }
                    requireEntity(c, type, id);
                    if (!dir.isDirectory() && !dir.mkdirs()) {
                        throw new IOException("Cannot create the document directory");
                    }
                    FileOutputStream out = new FileOutputStream(target);
                    written[0] = true;
                    try {
                        out.write(data);
                    } finally {
                        out.close();
                    }
                    long docId = Jdbc.insert(c, "INSERT INTO document(entity_type, entity_id, filename, mime, size_bytes, sha256, storage_name, "
                        + "uploaded_by, uploaded_at) VALUES (?,?,?,?,?,?,?,?,?)", type, Long.valueOf(id), name, mime, Integer.valueOf(data.length),
                        sha256(data), storage, s.getUsername(), Clock.now());
                    Audit.ok(c, s, "DOC_UPLOAD", "DOCUMENT", Long.valueOf(docId), type + " " + id + " " + name + " " + data.length + " bytes");
                    Response out2 = Response.ok();
                    out2.put("id", docId);
                    return out2;
                }
            });
        } catch (ServiceException e) {
            if (written[0] && !target.delete()) {
                Log.warn("could not remove orphan document file " + storage);
            }
            throw e;
        }
    }

    private Response download(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("document id", r.get("id"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> d = Jdbc.rows(c, "SELECT filename, mime, size_bytes, sha256, storage_name, uploaded_by, uploaded_at FROM document "
                    + "WHERE doc_id = ?", Long.valueOf(id));
                if (d.isEmpty()) {
                    throw notFound("Document");
                }
                String[] x = d.get(0);
                File f = new File(dir, x[4]);
                if (!f.isFile() || !f.getCanonicalPath().startsWith(dir.getCanonicalPath())) {
                    throw new ServiceException("MISSING_FILE", "The stored file is missing");
                }
                byte[] data = readAll(f);
                if (!sha256(data).equals(x[3])) {
                    Audit.log(c, s.getUsername(), "DOC_VIEW", "DOCUMENT", String.valueOf(id), "FAILED", "checksum mismatch");
                    c.commit();
                    throw new ServiceException("INTEGRITY", "The stored file does not match its checksum");
                }
                Audit.ok(c, s, "DOC_VIEW", "DOCUMENT", Long.valueOf(id), x[0]);
                Response out = Response.ok();
                fields(out, new String[] {"filename", "mime", "size", "sha256", "storage", "uploadedBy", "uploadedAt"}, x);
                out.put("content", new String(data, "UTF-8"));
                return out;
            }
        });
    }

    private static byte[] readAll(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
            }
            return buf.toByteArray();
        } finally {
            in.close();
        }
    }

    private Response templates(final Request r) throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                String type = get(r, "entityType");
                if (type.length() == 0) {
                    return rowsResponse("templates", Jdbc.rows(c, "SELECT template_code, name, entity_type FROM template ORDER BY template_code"));
                }
                return rowsResponse("templates", Jdbc.rows(c, "SELECT template_code, name, entity_type FROM template WHERE entity_type = ? "
                    + "ORDER BY template_code", Validation.oneOf("Entity type", type, Names.ENTITY)));
            }
        });
    }

    /** Merge values for a template: {customer}, {customerNo}, {policyNo}, {claimNo} and so on. */
    private static String[][] mergeValues(Connection c, String type, long id) throws Exception {
        List<String[]> rows;
        if ("CUSTOMER".equals(type)) {
            rows = Jdbc.rows(c, "SELECT first_name || ' ' || last_name, customer_no, address || ', ' || city || ' ' || state || ' ' || zip "
                + "FROM customer WHERE customer_id = ?", Long.valueOf(id));
            if (rows.isEmpty()) {
                throw notFound("Customer");
            }
            return new String[][] {{"customer", rows.get(0)[0]}, {"customerNo", rows.get(0)[1]}, {"address", rows.get(0)[2]}};
        } else if ("POLICY".equals(type)) {
            rows = Jdbc.rows(c, "SELECT cu.first_name || ' ' || cu.last_name, p.policy_no, p.status, p.effective_date, p.expiry_date, p.total_premium, "
                + "pr.address || ', ' || pr.city || ' ' || pr.state FROM policy p JOIN customer cu ON cu.customer_id = p.customer_id "
                + "JOIN property pr ON pr.property_id = p.property_id WHERE p.policy_id = ?", Long.valueOf(id));
            if (rows.isEmpty()) {
                throw notFound("Policy");
            }
            String[] x = rows.get(0);
            return new String[][] {{"customer", x[0]}, {"policyNo", x[1]}, {"status", x[2]}, {"effective", x[3]}, {"expiry", x[4]},
                {"premium", com.amm.pi.wire.Money.format(x[5])}, {"address", x[6]}};
        }
        rows = Jdbc.rows(c, "SELECT cu.first_name || ' ' || cu.last_name, cl.claim_no, cl.status, cl.loss_date, cl.loss_type, p.policy_no "
            + "FROM claim cl JOIN policy p ON p.policy_id = cl.policy_id JOIN customer cu ON cu.customer_id = p.customer_id "
            + "WHERE cl.claim_id = ?", Long.valueOf(id));
        if (rows.isEmpty()) {
            throw notFound("Claim");
        }
        String[] x = rows.get(0);
        return new String[][] {{"customer", x[0]}, {"claimNo", x[1]}, {"status", x[2]}, {"lossDate", x[3]}, {"lossType", x[4]}, {"policyNo", x[5]}};
    }

    static String merge(String body, String[][] values) {
        String out = body;
        for (int i = 0; i < values.length; i++) {
            out = replaceAll(out, "{" + values[i][0] + "}", values[i][1]);
        }
        return out;
    }

    private static String replaceAll(String s, String what, String with) {
        StringBuffer sb = new StringBuffer();
        int from = 0;
        int at;
        while ((at = s.indexOf(what, from)) >= 0) {
            sb.append(s.substring(from, at)).append(with);
            from = at + what.length();
        }
        return sb.append(s.substring(from)).toString();
    }

    private Response generate(final Session s, final Request r) throws ServiceException {
        final String code = Validation.required("Template", r.get("template"), 20);
        final long id = Validation.id("entity id", r.get("entityId"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> t = Jdbc.rows(c, "SELECT entity_type, body FROM template WHERE template_code = ?", code);
                if (t.isEmpty()) {
                    throw notFound("Template");
                }
                String body = merge(t.get(0)[1], mergeValues(c, t.get(0)[0], id));
                body = body.replace("{date}", Clock.today().toString());
                long cid = Jdbc.insert(c, "INSERT INTO correspondence(template_code, entity_type, entity_id, body, created_by, created_at) "
                    + "VALUES (?,?,?,?,?,?)", code, t.get(0)[0], Long.valueOf(id), body, s.getUsername(), Clock.now());
                Audit.ok(c, s, "CORR_CREATE", "CORRESPONDENCE", Long.valueOf(cid), code + " for " + t.get(0)[0] + " " + id);
                Response out = Response.ok();
                out.put("id", cid);
                out.put("body", body);
                return out;
            }
        });
    }

    private Response correspondence(final Request r) throws ServiceException {
        final String type = Validation.oneOf("Entity type", r.get("entityType"), Names.ENTITY);
        final long id = Validation.id("entity id", r.get("entityId"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                return rowsResponse("letters", Jdbc.rows(c, "SELECT corr_id, template_code, created_by, created_at FROM correspondence "
                    + "WHERE entity_type = ? AND entity_id = ? ORDER BY corr_id DESC", type, Long.valueOf(id)));
            }
        });
    }

    private Response correspondenceBody(final Request r) throws ServiceException {
        final long id = Validation.id("letter id", r.get("id"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> x = Jdbc.rows(c, "SELECT template_code, body, created_by, created_at FROM correspondence WHERE corr_id = ?", Long.valueOf(id));
                if (x.isEmpty()) {
                    throw notFound("Letter");
                }
                Response out = Response.ok();
                fields(out, new String[] {"template", "body", "createdBy", "createdAt"}, x.get(0));
                return out;
            }
        });
    }
}
