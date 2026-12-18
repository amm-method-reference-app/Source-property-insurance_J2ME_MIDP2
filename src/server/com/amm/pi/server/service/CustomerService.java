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
import java.util.Calendar;
import java.util.List;

/** Customers and the properties they own. */
public final class CustomerService extends ServiceBase {
    static final String CUST_COLS = "customer_id, customer_no, first_name, last_name, dob, email, phone, address, city, state, zip, status";
    static final String[] CUST_FIELDS = {"id", "no", "first", "last", "dob", "email", "phone", "address", "city", "state", "zip", "status"};
    static final String PROP_COLS = "property_id, customer_id, address, city, state, zip, construction, year_built, square_feet, "
        + "roof_type, occupancy, protection_class, alarm, flood_zone, replacement_value, status";
    static final String[] PROP_FIELDS = {"id", "customerId", "address", "city", "state", "zip", "construction", "yearBuilt",
        "squareFeet", "roof", "occupancy", "protectionClass", "alarm", "floodZone", "value", "status"};

    public CustomerService(Database db) {
        super(db);
    }

    public String[] ops() {
        return new String[] {"customer.search", "customer.get", "customer.create", "customer.update", "property.get",
            "property.create", "property.update", "property.history"};
    }

    public Response handle(final Session s, final Request r) throws ServiceException {
        if (is(r, "customer.search")) {
            need(s, "CUSTOMER_VIEW");
            return search(r);
        } else if (is(r, "customer.get")) {
            need(s, "CUSTOMER_VIEW");
            return getCustomer(r);
        } else if (is(r, "customer.create")) {
            need(s, "CUSTOMER_EDIT");
            return create(s, r);
        } else if (is(r, "customer.update")) {
            need(s, "CUSTOMER_EDIT");
            return update(s, r);
        } else if (is(r, "property.get")) {
            need(s, "CUSTOMER_VIEW");
            return getProperty(r);
        } else if (is(r, "property.create")) {
            need(s, "CUSTOMER_EDIT");
            return createProperty(s, r);
        } else if (is(r, "property.update")) {
            need(s, "CUSTOMER_EDIT");
            return updateProperty(s, r);
        } else if (is(r, "property.history")) {
            need(s, "POLICY_VIEW");
            return propertyHistory(r);
        }
        throw new ServiceException("UNKNOWN_OP", "Unknown operation");
    }

    private Response search(final Request r) throws ServiceException {
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                String q = get(r, "q").trim();
                int limit = searchLimit(c, r);
                List<String[]> rows;
                if (q.length() == 0) {
                    rows = Jdbc.rows(c, limit, "SELECT customer_id, customer_no, last_name, first_name, city, state, status "
                        + "FROM customer ORDER BY last_name, first_name, customer_id");
                } else {
                    String like = Validation.likeTerm(q);
                    rows = Jdbc.rows(c, limit, "SELECT customer_id, customer_no, last_name, first_name, city, state, status "
                        + "FROM customer WHERE UPPER(last_name) LIKE ? ESCAPE '!' OR UPPER(first_name) LIKE ? ESCAPE '!' "
                        + "OR UPPER(customer_no) LIKE ? ESCAPE '!' OR zip LIKE ? ESCAPE '!' OR UPPER(email) LIKE ? ESCAPE '!' "
                        + "ORDER BY last_name, first_name, customer_id", like, like, like, like, like);
                }
                Response out = rowsResponse("customers", rows);
                out.put("limit", limit);
                out.put("truncated", rows.size() >= limit ? "Y" : "N");
                return out;
            }
        });
    }

    private Response getCustomer(final Request r) throws ServiceException {
        final long id = Validation.id("customer id", r.get("id"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> rows = Jdbc.rows(c, "SELECT " + CUST_COLS + " FROM customer WHERE customer_id = ?", Long.valueOf(id));
                if (rows.isEmpty()) {
                    throw notFound("Customer");
                }
                Response out = Response.ok();
                fields(out, CUST_FIELDS, rows.get(0));
                addRows(out, "properties", Jdbc.rows(c, "SELECT property_id, address, city, state, zip, replacement_value, status "
                    + "FROM property WHERE customer_id = ? ORDER BY property_id", Long.valueOf(id)));
                addRows(out, "policies", Jdbc.rows(c, "SELECT policy_id, policy_no, status, effective_date, expiry_date, total_premium "
                    + "FROM policy WHERE customer_id = ? ORDER BY policy_id DESC", Long.valueOf(id)));
                out.put("claimCount", Jdbc.num(c, "SELECT COUNT(*) FROM claim cl JOIN policy p ON p.policy_id = cl.policy_id "
                    + "WHERE p.customer_id = ?", Long.valueOf(id)));
                return out;
            }
        });
    }

    private static Object[] customerArgs(Request r, Calendar unused) throws ServiceException {
        return new Object[] {
            Validation.required("First name", r.get("first"), 40), Validation.required("Last name", r.get("last"), 40),
            Validation.adultDob("Date of birth", r.get("dob"), 18), Validation.email("Email", r.get("email")),
            Validation.phone("Phone", r.get("phone")), Validation.required("Address", r.get("address"), 80),
            Validation.required("City", r.get("city"), 40), Validation.state("State", r.get("state")),
            Validation.zip("ZIP", r.get("zip"))
        };
    }

    private Response create(final Session s, final Request r) throws ServiceException {
        final Object[] a = customerArgs(r, null);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                String dup = Jdbc.one(c, "SELECT customer_no FROM customer WHERE (UPPER(first_name) = ? AND UPPER(last_name) = ? "
                    + "AND dob = ?) OR UPPER(email) = ?", ((String) a[0]).toUpperCase(), ((String) a[1]).toUpperCase(), a[2],
                    ((String) a[3]).toUpperCase());
                if (dup != null) {
                    Audit.log(c, s.getUsername(), "CUSTOMER_CREATE", "CUSTOMER", dup, "DENIED", "duplicate");
                    c.commit();
                    throw new ServiceException("DUPLICATE_CUSTOMER", "A matching customer already exists: " + dup);
                }
                String no = Jdbc.nextNumber(c, "CUSTOMER", "C", 7);
                long id = Jdbc.insert(c, "INSERT INTO customer(customer_no, first_name, last_name, dob, email, phone, address, city, "
                    + "state, zip, status, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,'ACTIVE',?)", no, a[0], a[1], a[2], a[3], a[4],
                    a[5], a[6], a[7], a[8], Clock.now());
                Audit.ok(c, s, "CUSTOMER_CREATE", "CUSTOMER", Long.valueOf(id), no);
                return Response.ok().put("id", id).put("no", no);
            }
        });
    }

    private Response update(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("customer id", r.get("id"));
        final Object[] a = customerArgs(r, null);
        final String status = Validation.oneOf("Status", r.get("status") == null ? "ACTIVE" : r.get("status"),
            new String[] {"ACTIVE", "INACTIVE"});
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (!Jdbc.exists(c, "SELECT 1 FROM customer WHERE customer_id = ?", Long.valueOf(id))) {
                    throw notFound("Customer");
                }
                if (Jdbc.exists(c, "SELECT 1 FROM customer WHERE UPPER(email) = ? AND customer_id <> ?", ((String) a[3]).toUpperCase(),
                    Long.valueOf(id))) {
                    throw new ServiceException("DUPLICATE_CUSTOMER", "Another customer already uses that email address");
                }
                if ("INACTIVE".equals(status) && Jdbc.exists(c, "SELECT 1 FROM policy WHERE customer_id = ? AND status = 'ACTIVE'",
                    Long.valueOf(id))) {
                    throw new ServiceException("HAS_ACTIVE_POLICY", "Customer has active policies and cannot be made inactive");
                }
                Jdbc.update(c, "UPDATE customer SET first_name=?, last_name=?, dob=?, email=?, phone=?, address=?, city=?, state=?, "
                    + "zip=?, status=? WHERE customer_id=?", a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], status, Long.valueOf(id));
                Audit.ok(c, s, "CUSTOMER_UPDATE", "CUSTOMER", Long.valueOf(id), "status " + status);
                return Response.ok().put("id", id);
            }
        });
    }

    private Response getProperty(final Request r) throws ServiceException {
        final long id = Validation.id("property id", r.get("id"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                List<String[]> rows = Jdbc.rows(c, "SELECT " + PROP_COLS + " FROM property WHERE property_id = ?", Long.valueOf(id));
                if (rows.isEmpty()) {
                    throw notFound("Property");
                }
                Response out = Response.ok();
                fields(out, PROP_FIELDS, rows.get(0));
                return out;
            }
        });
    }

    private static Object[] propertyArgs(Request r) throws ServiceException {
        int thisYear = Dates.yearsBetween(Dates.parse("x", "2000-01-01"), Clock.today()) + 2000;
        return new Object[] {
            Validation.required("Address", r.get("address"), 80), Validation.required("City", r.get("city"), 40),
            Validation.state("State", r.get("state")), Validation.zip("ZIP", r.get("zip")),
            Validation.oneOf("Construction", r.get("construction"), Names.CONSTRUCTION),
            Integer.valueOf(Validation.intRange("Year built", r.get("yearBuilt"), 1800, thisYear + 1)),
            Integer.valueOf(Validation.intRange("Square feet", r.get("squareFeet"), 200, 50000)),
            Validation.oneOf("Roof", r.get("roof"), Names.ROOF), Validation.oneOf("Occupancy", r.get("occupancy"), Names.OCCUPANCY),
            Integer.valueOf(Validation.intRange("Protection class", r.get("protectionClass"), 1, 10)),
            Validation.oneOf("Alarm", r.get("alarm"), Names.YN), Validation.oneOf("Flood zone", r.get("floodZone"), Names.FLOOD),
            Long.valueOf(Validation.positiveCents("Replacement value", r.get("value"), 5000000000L))
        };
    }

    private Response createProperty(final Session s, final Request r) throws ServiceException {
        final long cust = Validation.id("customer id", r.get("customerId"));
        final Object[] a = propertyArgs(r);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (!Jdbc.exists(c, "SELECT 1 FROM customer WHERE customer_id = ? AND status = 'ACTIVE'", Long.valueOf(cust))) {
                    throw new ServiceException("NOT_FOUND", "Active customer was not found");
                }
                if (Jdbc.exists(c, "SELECT 1 FROM property WHERE UPPER(address) = ? AND zip = ? AND status = 'ACTIVE'",
                    ((String) a[0]).toUpperCase(), a[3])) {
                    throw new ServiceException("DUPLICATE_PROPERTY", "A property with this address already exists");
                }
                long id = Jdbc.insert(c, "INSERT INTO property(customer_id, address, city, state, zip, construction, year_built, "
                    + "square_feet, roof_type, occupancy, protection_class, alarm, flood_zone, replacement_value, status, created_at) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,'ACTIVE',?)", Long.valueOf(cust), a[0], a[1], a[2], a[3], a[4], a[5], a[6],
                    a[7], a[8], a[9], a[10], a[11], a[12], Clock.now());
                Audit.ok(c, s, "PROPERTY_CREATE", "PROPERTY", Long.valueOf(id), "customer " + cust);
                return Response.ok().put("id", id);
            }
        });
    }

    private Response updateProperty(final Session s, final Request r) throws ServiceException {
        final long id = Validation.id("property id", r.get("id"));
        final Object[] a = propertyArgs(r);
        return db.tx(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                if (!Jdbc.exists(c, "SELECT 1 FROM property WHERE property_id = ?", Long.valueOf(id))) {
                    throw notFound("Property");
                }
                Jdbc.update(c, "UPDATE property SET address=?, city=?, state=?, zip=?, construction=?, year_built=?, square_feet=?, "
                    + "roof_type=?, occupancy=?, protection_class=?, alarm=?, flood_zone=?, replacement_value=? WHERE property_id=?",
                    a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10], a[11], a[12], Long.valueOf(id));
                Audit.ok(c, s, "PROPERTY_UPDATE", "PROPERTY", Long.valueOf(id), "");
                return Response.ok().put("id", id);
            }
        });
    }

    private Response propertyHistory(final Request r) throws ServiceException {
        final long id = Validation.id("property id", r.get("id"));
        return db.read(new Database.Work<Response>() {
            public Response run(Connection c) throws Exception {
                Response out = Response.ok();
                addRows(out, "policies", Jdbc.rows(c, "SELECT policy_id, policy_no, status, effective_date, expiry_date, total_premium "
                    + "FROM policy WHERE property_id = ? ORDER BY effective_date DESC", Long.valueOf(id)));
                addRows(out, "claims", Jdbc.rows(c, "SELECT cl.claim_id, cl.claim_no, cl.loss_type, cl.loss_date, cl.status, cl.paid_total "
                    + "FROM claim cl JOIN policy p ON p.policy_id = cl.policy_id WHERE p.property_id = ? ORDER BY cl.loss_date DESC",
                    Long.valueOf(id)));
                return out;
            }
        });
    }
}
