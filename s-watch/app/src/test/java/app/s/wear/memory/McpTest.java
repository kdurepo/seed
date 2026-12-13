package app.s.wear.memory;

import static org.junit.Assert.*;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Talks to a minimal Streamable-HTTP MCP server (JSON responses) through the official SDK client. */
public class McpTest {
    MockWebServer server;
    final List<String> auth = java.util.Collections.synchronizedList(new ArrayList<>());
    String base;

    @Before public void start() throws Exception {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest rq) {
                auth.add(String.valueOf(rq.getHeader("Authorization")));
                if (!"POST".equals(rq.getMethod())) return new MockResponse().setResponseCode(405);
                try {
                    JSONObject req = new JSONObject(rq.getBody().readUtf8());
                    if (!req.has("id")) return new MockResponse().setResponseCode(202);
                    String m = req.getString("method");
                    JSONObject result;
                    if (m.equals("initialize")) {
                        result = new JSONObject().put("protocolVersion", req.getJSONObject("params").getString("protocolVersion"))
                                .put("capabilities", new JSONObject().put("tools", new JSONObject()))
                                .put("serverInfo", new JSONObject().put("name", "fake").put("version", "1"));
                    } else if (m.equals("tools/list")) {
                        result = new JSONObject().put("tools", new JSONArray().put(new JSONObject().put("name", "add").put("description", "Add two numbers")
                                .put("inputSchema", new JSONObject().put("type", "object").put("properties", new JSONObject()
                                        .put("a", new JSONObject().put("type", "number")).put("b", new JSONObject().put("type", "number"))).put("required", new JSONArray().put("a").put("b")))));
                    } else if (m.equals("tools/call")) {
                        JSONObject a = req.getJSONObject("params").getJSONObject("arguments");
                        double sum = a.getDouble("a") + a.getDouble("b");
                        result = new JSONObject().put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "sum=" + sum)));
                    } else result = new JSONObject();
                    return new MockResponse().setHeader("Content-Type", "application/json").setHeader("Mcp-Session-Id", "s1")
                            .setBody(new JSONObject().put("jsonrpc", "2.0").put("id", req.get("id")).put("result", result).toString());
                } catch (Exception e) { return new MockResponse().setResponseCode(500); }
            }
        });
        server.start();
        base = server.url("/mcp").toString();
    }

    @After public void stop() throws Exception { server.shutdown(); }

    @Test public void listsAndCallsToolsAndPersists() throws Exception {
        File f = Files.createTempFile("mcp", ".json").toFile();
        f.delete();
        Mcp mcp = new Mcp(f, "test", "1");
        assertEquals(1, mcp.add("My Server", base, "tok123"));
        assertTrue(auth.contains("Bearer tok123"));
        JSONArray specs = mcp.specs();
        assertEquals(1, specs.length());
        JSONObject fn = specs.getJSONObject(0).getJSONObject("function");
        assertEquals("mcp_my_server_add", fn.getString("name"));
        assertEquals("number", fn.getJSONObject("parameters").getJSONObject("properties").getJSONObject("a").getString("type"));
        assertTrue(mcp.owns("mcp_my_server_add"));
        JSONObject r = mcp.call("mcp_my_server_add", new JSONObject().put("a", 2).put("b", 3.5));
        assertEquals("sum=5.5", r.getString("text"));
        // the token is stored but never listed
        JSONObject listed = mcp.list().getJSONObject(0);
        assertTrue(listed.getBoolean("hasToken"));
        assertFalse(listed.toString().contains("tok123"));
        // reload from disk and reconnect
        Mcp again = new Mcp(f, "test", "1");
        again.refreshAll();
        assertTrue(again.owns("mcp_my_server_add"));
        again.remove("my_server");
        assertFalse(again.owns("mcp_my_server_add"));
        assertEquals(0, again.specs().length());
    }

    @Test public void badServerReportsError() throws Exception {
        File f = Files.createTempFile("mcp", ".json").toFile();
        Files.write(f.toPath(), "[]".getBytes());
        Mcp mcp = new Mcp(f, "test", "1");
        try { mcp.add("x", "http://127.0.0.1:1/mcp", ""); fail(); } catch (IllegalStateException expected) {}
        assertFalse(mcp.list().getJSONObject(0).getString("error").isEmpty());
    }
}
