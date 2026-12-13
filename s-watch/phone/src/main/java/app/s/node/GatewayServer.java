package app.s.node;

import app.s.hub.Gateway;
import app.s.hub.Hub;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Local-network door for PC nodes. A PC connects to phone:47800, proves it knows the pairing code (every
 * frame is AES-GCM sealed with a key derived from it), registers, and from then on its messages are relayed
 * to the watch unchanged. Only the watch can approve the PC.
 */
final class GatewayServer {
    final PhoneNode node;
    final ConcurrentHashMap<String, Conn> conns = new ConcurrentHashMap<>();
    volatile ServerSocket server;
    volatile Gateway crypto;

    GatewayServer(PhoneNode n) { node = n; }

    String code() {
        String c = node.prefs.getString("gwCode", "");
        if (c.isEmpty()) { c = Gateway.newCode(); node.prefs.edit().putString("gwCode", c).apply(); }
        return c;
    }

    void newCode() { node.prefs.edit().putString("gwCode", Gateway.newCode()).apply(); crypto = null; for (Conn c : conns.values()) c.close(); node.changed(); }

    boolean on() { return server != null && !server.isClosed(); }

    JSONObject state() throws JSONException {
        JSONArray clients = new JSONArray();
        for (Conn c : conns.values()) clients.put(new JSONObject().put("id", c.id).put("name", c.name));
        return new JSONObject().put("on", on()).put("addr", address() + ":" + Gateway.PORT).put("code", code()).put("clients", clients);
    }

    static String address() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
            }
        } catch (Exception ignored) {}
        return "?";
    }

    synchronized void start() {
        if (on()) return;
        try {
            crypto = new Gateway(code());
            server = new ServerSocket(Gateway.PORT);
            Thread t = new Thread(this::accept, "s-gateway");
            t.setDaemon(true);
            t.start();
        } catch (Exception e) { node.local("jarvis", "system", "S", node.ctx.getString(R.string.gw_open_failed, String.valueOf(e.getMessage()))); }
        node.changed();
    }

    synchronized void stop() {
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        server = null;
        for (Conn c : conns.values()) c.close();
        conns.clear();
        node.changed();
    }

    void accept() {
        ServerSocket s = server;
        while (s != null && !s.isClosed()) {
            try { Socket sock = s.accept(); sock.setSoTimeout(90000); new Thread(() -> serve(sock), "s-gw-client").start(); }
            catch (IOException e) { break; }
        }
    }

    void serve(Socket sock) {
        Conn c = new Conn(sock);
        try {
            if (crypto == null) crypto = new Gateway(code());
            BufferedReader in = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8), 65536);
            String line;
            while ((line = in.readLine()) != null) {
                if (line.length() > 400_000) break;
                JSONObject frame;
                try { frame = new JSONObject(crypto.open(line)); } catch (Exception e) { break; } // wrong code or tampering: drop the connection
                String path = frame.optString("path");
                JSONObject body = frame.optJSONObject("body");
                if (path.equals("ping")) { c.send("pong", new JSONObject().put("watch", node.status).put("phone", node.name())); continue; }
                if (body == null || !path.startsWith(Hub.PREFIX)) continue;
                if (c.id == null) {
                    if (!path.equals(Hub.HELLO)) continue;
                    JSONObject info = body.getJSONObject("node");
                    String id = info.optString("id");
                    if (id.isEmpty() || id.equals(node.id) || id.length() > 64) break;
                    c.id = id; c.name = info.optString("name", id);
                    Conn old = conns.put(id, c);
                    if (old != null && old != c) old.close();
                    node.changed();
                    c.send("gateway", new JSONObject().put("phone", node.name()).put("watch", node.status));
                } else if (path.equals(Hub.HELLO)) {
                    if (!c.id.equals(body.getJSONObject("node").optString("id"))) continue;
                } else body.put("from", c.id); // a PC may only speak as itself
                node.relayToWatch(path, Hub.encode(body));
            }
        } catch (Exception ignored) {
        } finally {
            if (c.id != null) conns.remove(c.id, c);
            c.close();
            node.changed();
        }
    }

    /** Watch → PC. */
    void forward(String to, String path, JSONObject body) {
        Conn c = conns.get(to);
        if (c != null) try { c.send(path, body); } catch (Exception e) { c.close(); }
    }

    final class Conn {
        final Socket sock;
        volatile String id, name;
        Conn(Socket s) { sock = s; }
        synchronized void send(String path, JSONObject body) throws Exception {
            String line = crypto.seal(new JSONObject().put("path", path).put("body", body).toString()) + "\n";
            OutputStream o = sock.getOutputStream();
            o.write(line.getBytes(StandardCharsets.UTF_8));
            o.flush();
        }
        void close() { try { sock.close(); } catch (IOException ignored) {} }
    }
}
