package app.s.hub;

import static org.junit.Assert.*;

import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public class LlmStreamTest {
    private static HttpServer serve(String type, String body) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/v1/chat/completions", ex -> {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", type);
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream o = ex.getResponseBody()) { o.write(b); }
        });
        s.start();
        return s;
    }

    @Test public void assemblesStreamedTextAndToolCalls() throws Exception {
        String sse = "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"안녕\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"하세요.\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"function\":{\"name\":\"sensors_read\",\"arguments\":\"{\\\"id\\\":\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"hr\\\"}\"}}]}}]}\n\n"
                + "data: [DONE]\n\n";
        HttpServer s = serve("text/event-stream", sse);
        try {
            Llm l = new Llm("http://127.0.0.1:" + s.getAddress().getPort() + "/v1", "m", "k");
            StringBuilder seen = new StringBuilder();
            JSONObject m = l.chatStream(new JSONArray(), new JSONArray(), 100, seen::append);
            assertEquals("안녕하세요.", m.getString("content"));
            assertEquals("안녕하세요.", seen.toString());
            JSONObject call = m.getJSONArray("tool_calls").getJSONObject(0);
            assertEquals("c1", call.getString("id"));
            assertEquals("sensors_read", call.getJSONObject("function").getString("name"));
            assertEquals("hr", new JSONObject(call.getJSONObject("function").getString("arguments")).getString("id"));
        } finally { s.stop(0); }
    }

    @Test public void fallsBackToPlainJson() throws Exception {
        HttpServer s = serve("application/json", "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"네.\"}}]}");
        try {
            StringBuilder seen = new StringBuilder();
            JSONObject m = new Llm("http://localhost:" + s.getAddress().getPort() + "/v1", "m", "").chatStream(new JSONArray(), null, 0, seen::append);
            assertEquals("네.", m.getString("content"));
            assertEquals("네.", seen.toString());
        } finally { s.stop(0); }
    }
}
