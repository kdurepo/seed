package app.s.hub;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;

/** OpenAI-compatible chat endpoint (base ends with /v1). The same server the watch already uses. */
public final class Llm {
    public final String base, model, key;
    /** Shown when a base URL is rejected; apps set it from their string resources. */
    public static volatile String badUrlText = "The server address must be https://…/v1";
    static final ConcurrentHashMap<Thread, HttpURLConnection> OPEN = new ConcurrentHashMap<>();

    public Llm(String base, String model, String key) {
        this.base = base == null ? "" : base.trim().replaceAll("/+$", "");
        this.model = model == null ? "" : model.trim();
        this.key = key == null ? "" : key;
    }

    public boolean ready() { return !base.isEmpty() && !model.isEmpty(); }

    public static Llm from(JSONObject o) { return o == null ? null : new Llm(o.optString("base"), o.optString("model"), o.optString("key")); }
    public JSONObject toJson() { try { return new JSONObject().put("base", base).put("model", model).put("key", key); } catch (Exception e) { return new JSONObject(); } }

    /** Only https, no credentials in the URL, path ends with /v1. Plain http is allowed for localhost (local model servers on a PC). */
    public static String validate(String base) throws IOException {
        try {
            String u = base.trim().replaceAll("/+$", "");
            URI p = new URI(u);
            boolean local = "http".equals(p.getScheme()) && ("localhost".equals(p.getHost()) || "127.0.0.1".equals(p.getHost()));
            if (!("https".equals(p.getScheme()) || local) || p.getHost() == null || p.getUserInfo() != null || p.getQuery() != null || !u.endsWith("/v1"))
                throw new IOException(badUrlText);
            return u;
        } catch (java.net.URISyntaxException e) { throw new IOException(badUrlText); }
    }

    public static void cancel(Thread t) {
        if (t == null) return;
        HttpURLConnection c = OPEN.get(t);
        if (c != null) c.disconnect();
        t.interrupt();
    }

    /** One chat completion. Returns choices[0].message. Retries once without tools on 400/422 (servers without tool support). */
    public JSONObject chat(JSONArray messages, JSONArray tools) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject().put("model", model).put("messages", messages).put("stream", false);
            if (tools != null && tools.length() > 0) body.put("tools", tools);
            c = (HttpURLConnection) new URL(validate(base) + "/chat/completions").openConnection();
            OPEN.put(Thread.currentThread(), c);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(120000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            if (!key.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + key);
            try (OutputStream out = c.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = c.getResponseCode();
            if ((code == 400 || code == 422) && tools != null) { c.disconnect(); return chat(messages, null); }
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) { if (out.size() + n > 4_000_000) throw new IOException("Response limit"); out.write(buf, 0, n); }
            }
            return new JSONObject(out.toString("UTF-8")).getJSONArray("choices").getJSONObject(0).getJSONObject("message");
        } finally {
            if (c != null) { OPEN.remove(Thread.currentThread(), c); c.disconnect(); }
        }
    }

    /** Receives text as it streams in. */
    public interface Delta { void text(String piece); }

    /**
     * Streaming chat completion (SSE, "stream": true). Calls d for every content piece and returns the assembled
     * message (content and tool_calls) in the same shape as chat(). Falls back to chat() when the server does not stream.
     */
    public JSONObject chatStream(JSONArray messages, JSONArray tools, int maxTokens, Delta d) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject().put("model", model).put("messages", messages).put("stream", true);
            if (maxTokens > 0) body.put("max_tokens", maxTokens);
            if (tools != null && tools.length() > 0) body.put("tools", tools);
            c = (HttpURLConnection) new URL(validate(base) + "/chat/completions").openConnection();
            OPEN.put(Thread.currentThread(), c);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Accept", "text/event-stream");
            if (!key.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + key);
            try (OutputStream out = c.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = c.getResponseCode();
            if (code == 400 || code == 422) { c.disconnect(); return chat(messages, tools); }
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            String type = String.valueOf(c.getContentType());
            if (!type.contains("event-stream")) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) { byte[] buf = new byte[8192]; int n; while ((n = in.read(buf)) != -1) out.write(buf, 0, n); }
                JSONObject ch0 = new JSONObject(out.toString("UTF-8")).getJSONArray("choices").getJSONObject(0);
                JSONObject m = ch0.getJSONObject("message");
                String fr0 = ch0.optString("finish_reason", "");
                if (!fr0.isEmpty() && !"null".equals(fr0)) m.put("finish_reason", fr0);
                String t = m.optString("content", "");
                if (d != null && !t.isEmpty() && !"null".equals(t)) d.text(t);
                return m;
            }
            StringBuilder content = new StringBuilder();
            String finish = "";
            java.util.TreeMap<Integer, JSONObject> calls = new java.util.TreeMap<>();
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if (data.equals("[DONE]")) break;
                    if (data.isEmpty()) continue;
                    JSONObject ev;
                    try { ev = new JSONObject(data); } catch (Exception e) { continue; }
                    JSONArray ch = ev.optJSONArray("choices");
                    if (ch == null || ch.length() == 0) continue;
                    String fr = ch.getJSONObject(0).optString("finish_reason", "");
                    if (!fr.isEmpty() && !"null".equals(fr)) finish = fr;
                    JSONObject delta = ch.getJSONObject(0).optJSONObject("delta");
                    if (delta == null) continue;
                    Object t = delta.opt("content");
                    if (t instanceof String && !((String) t).isEmpty()) { content.append((String) t); if (d != null) d.text((String) t); }
                    JSONArray tc = delta.optJSONArray("tool_calls");
                    if (tc != null) for (int i = 0; i < tc.length(); i++) {
                        JSONObject part = tc.getJSONObject(i);
                        int idx = part.optInt("index", i);
                        JSONObject call = calls.get(idx);
                        if (call == null) { call = new JSONObject().put("id", "").put("type", "function").put("function", new JSONObject().put("name", "").put("arguments", "")); calls.put(idx, call); }
                        if (part.has("id") && !part.isNull("id")) call.put("id", part.getString("id"));
                        JSONObject fn = part.optJSONObject("function");
                        if (fn != null) {
                            JSONObject f = call.getJSONObject("function");
                            if (fn.has("name") && !fn.isNull("name")) f.put("name", f.getString("name") + fn.getString("name"));
                            if (fn.has("arguments") && !fn.isNull("arguments")) f.put("arguments", f.getString("arguments") + fn.getString("arguments"));
                        }
                    }
                }
            }
            JSONObject m = new JSONObject().put("role", "assistant").put("content", content.toString());
            if (!finish.isEmpty()) m.put("finish_reason", finish);   // read and removed by the caller before reuse
            if (!calls.isEmpty()) {
                JSONArray a = new JSONArray();
                int k = 0;
                for (JSONObject call : calls.values()) { if (call.getString("id").isEmpty()) call.put("id", "call_" + k); k++; a.put(call); }
                m.put("tool_calls", a);
            }
            return m;
        } finally {
            if (c != null) { OPEN.remove(Thread.currentThread(), c); c.disconnect(); }
        }
    }
}
