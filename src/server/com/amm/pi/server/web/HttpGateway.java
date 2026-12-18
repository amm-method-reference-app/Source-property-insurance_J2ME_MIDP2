package com.amm.pi.server.web;

import com.amm.pi.server.util.Log;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * HTTP/1.1 front for the wire protocol. POST /pi carries one text-encoded request and returns one text-encoded response
 * (always HTTP 200 for application results, so a handset sees the explicit error code in the body). Binds to loopback
 * unless the configuration names another address; request bodies are size-limited.
 */
public final class HttpGateway {
    public static final int MAX_BODY = 64 * 1024;
    private final Dispatcher dispatcher;
    private final String host;
    private final int port;
    private HttpServer server;
    private ExecutorService pool;

    public HttpGateway(Dispatcher dispatcher, String host, int port) {
        this.dispatcher = dispatcher;
        this.host = host;
        this.port = port;
    }

    /** Starts listening and returns the bound port (useful when port 0 was requested). */
    public synchronized int start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName(host), port), 32);
        pool = Executors.newFixedThreadPool(8);
        server.setExecutor(pool);
        server.createContext("/pi", new HttpHandler() {
            public void handle(HttpExchange x) throws IOException {
                try {
                    process(x);
                } catch (RuntimeException e) {
                    Log.error("gateway failure", e);
                    reply(x, 500, "S\tERR\nC\tINTERNAL\nM\tThe server could not process the request\n");
                } finally {
                    x.close();
                }
            }
        });
        server.createContext("/health", new HttpHandler() {
            public void handle(HttpExchange x) throws IOException {
                try {
                    reply(x, 200, "OK\n");
                } finally {
                    x.close();
                }
            }
        });
        server.start();
        int bound = server.getAddress().getPort();
        Log.info("HTTP gateway listening on " + host + ":" + bound);
        return bound;
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(1);
            pool.shutdown();
            server = null;
            Log.info("HTTP gateway stopped");
        }
    }

    private void process(HttpExchange x) throws IOException {
        if (!"POST".equals(x.getRequestMethod())) {
            reply(x, 405, "S\tERR\nC\tBAD_METHOD\nM\tUse POST\n");
            return;
        }
        String len = x.getRequestHeaders().getFirst("Content-Length");
        if (len != null) {
            try {
                if (Long.parseLong(len.trim()) > MAX_BODY) {
                    reply(x, 413, "S\tERR\nC\tTOO_BIG\nM\tThe request is too large\n");
                    return;
                }
            } catch (NumberFormatException e) {
                reply(x, 400, "S\tERR\nC\tBAD_REQUEST\nM\tBad length\n");
                return;
            }
        }
        byte[] body = readLimited(x.getRequestBody());
        if (body == null) {
            reply(x, 413, "S\tERR\nC\tTOO_BIG\nM\tThe request is too large\n");
            return;
        }
        reply(x, 200, dispatcher.handleText(new String(body, "UTF-8")));
    }

    private static byte[] readLimited(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) {
            buf.write(chunk, 0, n);
            if (buf.size() > MAX_BODY) {
                return null;
            }
        }
        return buf.toByteArray();
    }

    private static void reply(HttpExchange x, int status, String text) throws IOException {
        byte[] out = text.getBytes("UTF-8");
        x.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(status, out.length);
        OutputStream os = x.getResponseBody();
        try {
            os.write(out);
        } finally {
            os.close();
        }
    }
}
