package com.amm.pi.server.service;

import com.amm.pi.server.db.Database;
import com.amm.pi.server.db.Jdbc;
import com.amm.pi.server.security.Audit;
import com.amm.pi.server.security.Session;
import com.amm.pi.server.util.Clock;
import com.amm.pi.server.util.Dates;
import com.amm.pi.server.util.ServiceException;
import com.amm.pi.server.util.Validation;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

import java.sql.Connection;
import java.util.List;

/** Tasks, diaries and notifications. Everyone with the WORKFLOW permission sees only their own items. */
public final class WorkflowService extends ServiceBase {
    public WorkflowService(Database db) {
        super(db);
    }

    public String[] ops() {
        return new String[] {"task.list", "task.create", "task.done", "notify.list", "notify.read", "notify.count"};
    }

    public Response handle(Session s, Request r) throws ServiceException {
        need(s, "WORKFLOW");
        if (is(r, "task.list")) {
            return tasks(s, r);
        } else if (is(r, "task.create")) {
            return createTask(s, r);
        } else if (is(r, "task.done")) {
            return complete(s, r);
        } else if (is(r, "notify.list")) {
            return notifications(s, r);
        } else if (is(r, "notify.read")) {
            return markRead(s, r);
        } else if (is(r, "notify.count")) {
            return unread(s);
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    private Response tasks(final Session s, final Request r) throws ServiceException {
        final String status = get(r, "status").length() == 0 ? "OPEN" : Validation.oneOf("Status", r.get("status"), new String[] {"OPEN", "DONE"});
        final String kind = get(r, "kind").length() == 0 ? "" : Validation.oneOf("Kind", r.get("kind"), new String[] {"TASK", "DIARY"});
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                int limit = searchLimit(c, r);
                String sql = "SELECT task_id, kind, title, due_date, status, entity_type, entity_id, description FROM task "
                    + "WHERE assignee = ? AND status = ? " + (kind.length() == 0 ? "" : "AND kind = ? ") + "ORDER BY due_date, task_id";
                List<String[]> rows = kind.length() == 0 ? Jdbc.rows(c, limit, sql, s.getUsername(), status)
                    : Jdbc.rows(c, limit, sql, s.getUsername(), status, kind);
                Response out = rowsResponse("tasks", rows);
                out.put("overdue", Jdbc.num(c, "SELECT COUNT(*) FROM task WHERE assignee = ? AND status = 'OPEN' AND due_date < ?", s.getUsername(),
                    Clock.today()));
                return out;
            }
        });
    }

    private Response createTask(final Session s, final Request r) throws ServiceException {
        final String kind = Validation.oneOf("Kind", get(r, "kind").length() == 0 ? "TASK" : r.get("kind"), new String[] {"TASK", "DIARY"});
        final String title = Validation.required("Title", r.get("title"), 80);
        final String text = Validation.optional("Description", r.get("description"), 300);
        final java.sql.Date due = Dates.parse("Due date", r.get("due"));
        final String assignee = get(r, "assignee").length() == 0 ? s.getUsername() : Validation.required("Assignee", r.get("assignee"), 30);
        final String type = get(r, "entityType").length() == 0 ? "CUSTOMER" : Validation.oneOf("Entity type", r.get("entityType"), Names.ENTITY);
        final long entity = get(r, "entityId").length() == 0 ? 0L : Validation.id("entity id", r.get("entityId"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (Dates.daysBetween(Clock.today(), due) < 0) {
                    throw new ServiceException("BAD_DATE", "The due date cannot be in the past");
                }
                if (!Jdbc.exists(c, "SELECT 1 FROM app_user WHERE username = ? AND status = 'ACTIVE'", assignee)) {
                    throw new ServiceException("BAD_ASSIGNEE", "The assignee is not an active user");
                }
                long id = Jdbc.insert(c, "INSERT INTO task(kind, title, description, assignee, due_date, status, entity_type, entity_id, created_by, "
                    + "created_at) VALUES (?,?,?,?,?,'OPEN',?,?,?,?)", kind, title, text, assignee, due, type, Long.valueOf(entity), s.getUsername(),
                    Clock.now());
                if (!assignee.equals(s.getUsername())) {
                    Jdbc.update(c, "INSERT INTO notification(username, created_at, message, read_flag) VALUES (?,?,?,'N')", assignee, Clock.now(),
                        s.getUsername() + " assigned you: " + title);
                }
                Audit.ok(c, s, "TASK_CREATE", "TASK", Long.valueOf(id), kind + " for " + assignee);
                Response out = Response.ok();
                out.put("id", id);
                return out;
            }
        });
    }

    private Response complete(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("task id", r.get("id"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> t = Jdbc.rows(c, "SELECT assignee, created_by, status FROM task WHERE task_id = ?", Long.valueOf(id));
                if (t.isEmpty()) {
                    throw notFound("Task");
                }
                String[] x = t.get(0);
                if (!x[0].equals(s.getUsername()) && !x[1].equals(s.getUsername())) {
                    Audit.log(c, s.getUsername(), "TASK_DONE", "TASK", String.valueOf(id), "DENIED", "not assignee or creator");
                    c.commit();
                    throw new ServiceException("DENIED", "Only the assignee or the creator can complete this task");
                }
                if (!"OPEN".equals(x[2])) {
                    throw new ServiceException("ALREADY_DONE", "The task is already complete");
                }
                Jdbc.update(c, "UPDATE task SET status = 'DONE', completed_at = ? WHERE task_id = ?", Clock.now(), Long.valueOf(id));
                Audit.ok(c, s, "TASK_DONE", "TASK", Long.valueOf(id), "");
                return Response.ok();
            }
        });
    }

    private Response notifications(final Session s, final Request r) throws ServiceException {
        final boolean all = "Y".equals(get(r, "all"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                int limit = searchLimit(c, r);
                String sql = "SELECT notification_id, created_at, message, read_flag FROM notification WHERE username = ? "
                    + (all ? "" : "AND read_flag = 'N' ") + "ORDER BY notification_id DESC";
                return rowsResponse("notes", Jdbc.rows(c, limit, sql, s.getUsername()));
            }
        });
    }

    private Response markRead(final Session s, final Request r) throws ServiceException {
        final boolean everything = "ALL".equals(get(r, "id"));
        final long id = everything ? 0L : Validation.id("notification id", r.get("id"));
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                int n = everything ? Jdbc.update(c, "UPDATE notification SET read_flag = 'Y' WHERE username = ? AND read_flag = 'N'", s.getUsername())
                    : Jdbc.update(c, "UPDATE notification SET read_flag = 'Y' WHERE notification_id = ? AND username = ?", Long.valueOf(id), s.getUsername());
                if (n == 0 && !everything) {
                    throw notFound("Notification");
                }
                Response out = Response.ok();
                out.put("marked", n);
                return out;
            }
        });
    }

    private Response unread(final Session s) throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = Response.ok();
                out.put("unread", Jdbc.num(c, "SELECT COUNT(*) FROM notification WHERE username = ? AND read_flag = 'N'", s.getUsername()));
                return out;
            }
        });
    }
}
