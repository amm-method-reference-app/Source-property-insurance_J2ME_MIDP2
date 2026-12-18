package com.amm.pi.server.integration;

import com.amm.pi.server.support.IntegrationCase;
import com.amm.pi.server.web.HttpGateway;
import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;
import com.amm.pi.wire.WireCodec;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** The HTTP boundary the handset talks to: real sockets on a loopback ephemeral port. */
public class GatewayTest extends IntegrationCase {
    private HttpGateway gateway;
    private int port;

    protected void setUp() throws Exception {
        super.setUp();
        gateway = new HttpGateway(dispatcher, "127.0.0.1", 0);
        port = gateway.start();
    }

    protected void tearDown() throws Exception {
        gateway.stop();
        super.tearDown();
    }

    private static String read(HttpURLConnection c) throws Exception {
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while (in != null && (n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), "UTF-8");
    }

    private HttpURLConnection open(String path, String method) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(5000);
        c.setReadTimeout(20000);
        return c;
    }

    private HttpURLConnection post(byte[] body) throws Exception {
        HttpURLConnection c = open("/pi", "POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "text/plain; charset=UTF-8");
        OutputStream os = c.getOutputStream();
        os.write(body);
        os.close();
        return c;
    }

    private Response call(Request r) throws Exception {
        HttpURLConnection c = post(WireCodec.encode(r).getBytes("UTF-8"));
        assertEquals(200, c.getResponseCode());
        return WireCodec.decodeResponse(read(c));
    }

    public void testHealthEndpoint() throws Exception {
        HttpURLConnection c = open("/health", "GET");
        assertEquals(200, c.getResponseCode());
        assertEquals("OK\n", read(c));
    }

    public void testGetOnTheServiceEndpointIsRefused() throws Exception {
        HttpURLConnection c = open("/pi", "GET");
        assertEquals(405, c.getResponseCode());
        assertTrue(read(c).indexOf("BAD_METHOD") >= 0);
    }

    public void testLoginAndBusinessCallOverHttp() throws Exception {
        Request login = new Request("auth.login");
        login.put("username", "t_agent");
        login.put("password", passwords.get("t_agent"));
        Response lr = call(login);
        assertTrue(lr.getMessage(), lr.isOk());
        Request search = new Request("customer.search");
        search.setToken(lr.get("token"));
        search.put("q", "zzz");
        search.put("limit", "5");
        Response sr = call(search);
        assertTrue(sr.isOk());
        assertEquals(0, sr.rowCount("customers"));
        Request denied = new Request("user.list");
        denied.setToken(lr.get("token"));
        assertEquals("DENIED", call(denied).getCode());
    }

    public void testBadLoginIsAnApplicationErrorNotAnHttpError() throws Exception {
        Request login = new Request("auth.login");
        login.put("username", "t_agent");
        login.put("password", "wrong-password-1");
        assertEquals("LOGIN_FAILED", call(login).getCode());
    }

    public void testMalformedBodyGetsAnErrorReply() throws Exception {
        HttpURLConnection c = post("complete nonsense".getBytes("UTF-8"));
        String body = read(c);
        assertTrue(body, body.startsWith("S\tERR"));
    }

    public void testOversizeBodyIsRefused() throws Exception {
        byte[] big = new byte[HttpGateway.MAX_BODY + 10];
        java.util.Arrays.fill(big, (byte) 'a');
        HttpURLConnection c = open("/pi", "POST");
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(big.length);
        try {
            OutputStream os = c.getOutputStream();
            os.write(big);
            os.close();
        } catch (java.io.IOException serverClosedEarly) {
            return;
        }
        assertEquals(413, c.getResponseCode());
    }

    public void testUnicodeSurvivesTheRoundTrip() throws Exception {
        Request login = new Request("auth.login");
        login.put("username", "t_agent");
        login.put("password", passwords.get("t_agent"));
        String token = call(login).get("token");
        Request create = new Request("customer.create");
        create.setToken(token);
        create.put("first", "Zo\u00eb");
        create.put("last", "M\u00fcller");
        create.put("dob", "1985-05-05");
        create.put("email", "zoe@example.test");
        create.put("phone", "555-010-1212");
        create.put("address", "5 Stra\u00dfe");
        create.put("city", "Austin");
        create.put("state", "TX");
        create.put("zip", "78701");
        Response r = call(create);
        assertTrue(r.getMessage(), r.isOk());
        assertEquals("M\u00fcller", text("SELECT last_name FROM customer WHERE customer_id = ?", Long.valueOf(r.get("id"))));
    }
}
