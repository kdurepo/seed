package app.s.wear.memory;

import static org.junit.Assert.*;

import app.s.hub.Llm;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.OutputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/** The official SDK against a local OpenAI-compatible server: streaming text, native tool calls, request shape. */
public class SdkChatTest {
    @Test public void streamsTextAndNativeToolCalls() throws Exception {
        String sse = "data: {\"id\":\"1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"찾아볼게요.\"},\"finish_reason\":null}]}\n\n"
                + "data: {\"id\":\"1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"web_search\",\"arguments\":\"{\\\"query\\\":\"}}]},\"finish_reason\":null}]}\n\n"
                + "data: {\"id\":\"1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"서울 날씨\\\"}\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\n"
                + "data: [DONE]\n\n";
        AtomicReference<String> request = new AtomicReference<>();
        ServerSocket server = new ServerSocket(0);
        Thread t = new Thread(() -> {
            try (Socket sock = server.accept()) {
                java.io.InputStream in = sock.getInputStream();
                java.io.ByteArrayOutputStream head = new java.io.ByteArrayOutputStream();
                while (!head.toString("UTF-8").endsWith("\r\n\r\n")) { int c = in.read(); if (c < 0) break; head.write(c); }
                int len = 0;
                for (String line : head.toString("UTF-8").split("\r\n")) if (line.toLowerCase().startsWith("content-length:")) len = Integer.parseInt(line.substring(15).trim());
                byte[] body = new byte[len]; int got = 0;
                while (got < len) { int n = in.read(body, got, len - got); if (n < 0) break; got += n; }
                request.set(new String(body, 0, got, StandardCharsets.UTF_8));
                byte[] b = sse.getBytes(StandardCharsets.UTF_8);
                OutputStream o = sock.getOutputStream();
                o.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                o.write(b); o.flush();
            } catch (Exception ignored) {}
        });
        t.start();
        try {
            Llm l = new Llm("http://127.0.0.1:" + server.getLocalPort() + "/v1", "m", "k");
            JSONArray msgs = new JSONArray()
                    .put(new JSONObject().put("role", "system").put("content", "sys"))
                    .put(new JSONObject().put("role", "user").put("content", "서울 날씨"));
            JSONArray tools = new JSONArray().put(new JSONObject().put("type", "function").put("function", new JSONObject()
                    .put("name", "web_search").put("description", "search")
                    .put("parameters", new JSONObject().put("type", "object").put("properties", new JSONObject().put("query", new JSONObject().put("type", "string"))))));
            StringBuilder seen = new StringBuilder();
            JSONObject m = SdkChat.chat(l, msgs, tools, 500, seen::append);
            assertEquals("찾아볼게요.", seen.toString());
            JSONObject call = m.getJSONArray("tool_calls").getJSONObject(0);
            assertEquals("web_search", call.getJSONObject("function").getString("name"));
            assertEquals("서울 날씨", new JSONObject(call.getJSONObject("function").getString("arguments")).getString("query"));
            JSONObject req = new JSONObject(request.get());
            assertTrue(req.getBoolean("stream"));
            assertEquals("web_search", req.getJSONArray("tools").getJSONObject(0).getJSONObject("function").getString("name"));
            assertEquals(500, req.getInt("max_tokens"));
        } finally { server.close(); }
    }
}
