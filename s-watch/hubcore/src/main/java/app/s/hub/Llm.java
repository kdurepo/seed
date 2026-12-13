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
}
