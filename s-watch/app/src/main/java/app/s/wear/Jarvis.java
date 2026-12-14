package app.s.wear;

import android.content.Context;

import app.s.hub.Agent;
import app.s.hub.Hub;
import app.s.hub.Llm;
import app.s.wear.memory.Knowledge;
import app.s.wear.memory.MathTool;
import app.s.wear.memory.SensorHub;
import app.s.wear.memory.Web;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Memory / Jarvis engine. Nothing here is a feature: it is a fixed set of general tools
 * (knowledge nodes, sensors, web, numeric runtime, memory and skills, worker nodes, dynamic screen),
 * and the LLM composes a method for each request, checks it, and draws the result as an A2UI screen.
 */
public final class Jarvis {
    static final int MAX_ROUNDS = 6;
    static final int MAX_TOKENS = 4000;
    static final int TOOL_TIMEOUT_S = 40;
    /** The dynamic screen. {@link #show} returns null when every message was accepted, else the renderer's error for self-correction. */
    public interface Screen {
        String show(JSONArray a2uiMessages);
        String catalogSchema();
        void openBody(int layer);
        /** Asks the user for location access on the UI thread. */
        void requestLocation();
        /** Renders a map style around a point to a JPEG (blocking, off the UI thread); null if it cannot. */
        byte[] mapSnapshot(String style, double lat, double lon, double zoom, double pitch, double bearing);
    }

    private static Jarvis instance;
    public static synchronized Jarvis get(Context c) { if (instance == null) instance = new Jarvis(c.getApplicationContext()); return instance; }

    final Context ctx;
    final MasterHub hub;
    final Knowledge knowledge;
    final SensorHub sensors;
    /** MCP servers the user added; their tools join the model's tool list. */
    final app.s.wear.memory.Mcp mcp;
    final JSONArray history = new JSONArray();
    /** A2UI messages drawn in this session, replayed when the session is resumed. */
    final JSONArray screenLog = new JSONArray();
    volatile Screen screen;
    /** Whether the last ask() drew a screen (an empty spoken answer is fine then). */
    volatile boolean lastShown;
    final java.io.File sessionDir;
    volatile String sessionId;
    volatile String sessionTitle = "";
    volatile long sessionCreated;

    private Jarvis(Context c) {
        ctx = c;
        hub = MasterHub.get(c);
        knowledge = new Knowledge(c);
        sensors = new SensorHub(c);
        String ver = "";
        try { ver = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception ignored) {}
        mcp = new app.s.wear.memory.Mcp(new java.io.File(c.getFilesDir(), "mcp_servers.json"), c.getString(R.string.mcp_client_name), ver == null ? "" : ver);
        new Thread(mcp::refreshAll, "mcp-init").start();
        Web.userAgent = c.getString(R.string.web_user_agent);
        Web.searchUrl = c.getString(R.string.web_search_url);
        Web.wikiApiUrl = c.getString(R.string.web_wiki_api_url);
        Web.wikiPageUrl = c.getString(R.string.web_wiki_page_url);
        sessionDir = new java.io.File(c.getFilesDir(), "sessions");
        sessionDir.mkdirs();
        String last = hub.prefs.getString("jarvisSession", "");
        if (last.isEmpty() || !open(last)) newSession();
    }

    // ---------- sessions: each conversation keeps its history and its last screens ----------

    static final java.util.regex.Pattern SAFE_ID = java.util.regex.Pattern.compile("^[a-z0-9-]{6,40}$");

    java.io.File file(String id) { return new java.io.File(sessionDir, id + ".json"); }

    /** Starts an empty session and makes it current. */
    public synchronized String newSession() {
        sessionId = Long.toString(System.currentTimeMillis(), 36) + "-" + Integer.toString((int) (Math.random() * 1e6), 36);
        sessionTitle = "";
        sessionCreated = System.currentTimeMillis();
        synchronized (history) { while (history.length() > 0) history.remove(0); }
        synchronized (screenLog) { while (screenLog.length() > 0) screenLog.remove(0); }
        hub.prefs.edit().putString("jarvisSession", sessionId).apply();
        return sessionId;
    }

    /** Loads a saved session as current. */
    public synchronized boolean open(String id) {
        if (id == null || !SAFE_ID.matcher(id).matches()) return false;
        try {
            JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(file(id).toPath()), java.nio.charset.StandardCharsets.UTF_8));
            sessionId = id;
            sessionTitle = o.optString("title");
            sessionCreated = o.optLong("created");
            JSONArray h = o.optJSONArray("history"), sc = o.optJSONArray("screen");
            synchronized (history) { while (history.length() > 0) history.remove(0); for (int i = 0; h != null && i < h.length(); i++) history.put(h.get(i)); }
            synchronized (screenLog) { while (screenLog.length() > 0) screenLog.remove(0); for (int i = 0; sc != null && i < sc.length(); i++) screenLog.put(sc.get(i)); }
            hub.prefs.edit().putString("jarvisSession", id).apply();
            return true;
        } catch (Exception e) { return false; }
    }

    public synchronized void delete(String id) {
        if (id == null || !SAFE_ID.matcher(id).matches()) return;
        file(id).delete();
        if (id.equals(sessionId)) newSession();
    }

    synchronized void saveSession() {
        if (sessionTitle.isEmpty() && history.length() == 0) return;
        try {
            JSONObject o = new JSONObject().put("id", sessionId).put("title", sessionTitle).put("created", sessionCreated).put("updated", System.currentTimeMillis());
            synchronized (history) { o.put("history", new JSONArray(history.toString())); }
            synchronized (screenLog) { o.put("screen", new JSONArray(screenLog.toString())); }
            java.nio.file.Files.write(file(sessionId).toPath(), o.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    /** Newest first: id, title, updated, turns, current. */
    public JSONArray sessions() {
        java.util.List<JSONObject> out = new java.util.ArrayList<>();
        java.io.File[] fs = sessionDir.listFiles((d, n) -> n.endsWith(".json"));
        for (int i = 0; fs != null && i < fs.length; i++) {
            try {
                JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(fs[i].toPath()), java.nio.charset.StandardCharsets.UTF_8));
                JSONArray h = o.optJSONArray("history");
                out.add(new JSONObject().put("id", o.optString("id")).put("title", o.optString("title")).put("updated", o.optLong("updated"))
                        .put("turns", h == null ? 0 : h.length() / 2).put("current", o.optString("id").equals(sessionId)));
            } catch (Exception ignored) {}
        }
        out.sort((a, b) -> Long.compare(b.optLong("updated"), a.optLong("updated")));
        return new JSONArray(out);
    }

    /** Screens of the current session, to redraw on resume. */
    public JSONArray screens() { synchronized (screenLog) { try { return new JSONArray(screenLog.toString()); } catch (Exception e) { return new JSONArray(); } } }

    /** Last spoken answer of the current session. */
    public String lastAnswer() {
        synchronized (history) { for (int i = history.length() - 1; i >= 0; i--) { JSONObject m = history.optJSONObject(i); if (m != null && "assistant".equals(m.optString("role"))) return m.optString("content"); } }
        return "";
    }

    void logScreen(JSONArray msgs) {
        synchronized (screenLog) {
            for (int i = 0; i < msgs.length(); i++) {
                JSONObject m = msgs.optJSONObject(i);
                if (m != null && m.has("deleteSurface")) { while (screenLog.length() > 0) screenLog.remove(0); continue; }
                if (m != null) screenLog.put(m);
            }
            while (screenLog.length() > 24) screenLog.remove(0);
        }
    }

    public boolean ready() { Llm l = hub.llm; return l != null && l.ready(); }
    public String base() { Llm l = hub.llm; return l == null ? "" : l.base; }
    public String model() { Llm l = hub.llm; return l == null ? "" : l.model; }
    public boolean hasKey() { Llm l = hub.llm; return l != null && !l.key.isEmpty(); }

    /** Saves the LLM connection. The key is kept sealed by the Android Keystore. */
    public void configure(String base, String model, String key) throws Exception {
        String b = Llm.validate(base);
        hub.prefs.edit().putBoolean("remember", true).apply();
        String k = key == null || key.isEmpty() ? (hub.llm == null ? "" : hub.llm.key) : key;
        hub.setLlm(b, model.trim(), k);
    }


    static final java.util.Set<String> SEED_FAST = new java.util.HashSet<>(java.util.Arrays.asList("seed_remember", "seed_recall", "seed_skill_list", "seed_skill_run", "seed_skill_register", "seed_compute"));
    static final java.util.Set<String> NODE_TOOLS = new java.util.HashSet<>(java.util.Arrays.asList("list_nodes", "send_task", "node_tool", "task_status", "stop_task"));
    private volatile JSONArray toolCache;
    private volatile boolean toolCacheNodes;
    private volatile int toolCacheMcp = -1;

    /** Compact tool list: the screen is part of the reply, so no show_ui round trip; node tools only when a node is approved. */
    /** Gets the picture (an https image, or a map view rendered from tiles the model found) and asks the same model about it. */
    JSONObject imageAnalyze(Screen s, JSONObject args) throws Exception {
        byte[] img;
        String mime = "image/jpeg";
        JSONObject out = new JSONObject();
        String url = args.optString("url", ""), tiles = args.optString("tiles", "");
        if (!url.isEmpty()) {
            if (!url.startsWith("https://")) return new JSONObject().put("error", "url must be https");
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", Web.userAgent);
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return new JSONObject().put("error", "HTTP " + code);
            String type = String.valueOf(c.getContentType());
            if (!type.startsWith("image/")) return new JSONObject().put("error", "not an image: " + type);
            mime = type.split(";")[0];
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = c.getInputStream()) { byte[] buf = new byte[16384]; int n; while ((n = in.read(buf)) != -1) { if (bos.size() + n > 4_000_000) return new JSONObject().put("error", "image over 4 MB"); bos.write(buf, 0, n); } }
            img = bos.toByteArray();
            out.put("source", url);
        } else if (!tiles.isEmpty()) {
            if (s == null) return new JSONObject().put("error", "no_screen");
            double lat = args.getDouble("lat"), lon = args.getDouble("lon");
            double zoom = Math.max(0, Math.min(20, args.optDouble("zoom", 16))), pitch = Math.max(0, Math.min(60, args.optDouble("pitch", 0)));
            String style = app.s.wear.memory.MapStyle.build(tiles, args.optInt("tileSize", 256), "", null, null, null, null, "#000000", "#000000");
            img = s.mapSnapshot(style, lat, lon, zoom, pitch, args.optDouble("bearing", 0));
            if (img == null) return new JSONObject().put("error", "render_failed");
            out.put("source", tiles).put("lat", lat).put("lon", lon).put("zoom", zoom).put("width_px", 512);
        } else return new JSONObject().put("error", "give url or tiles");
        String b64 = android.util.Base64.encodeToString(img, android.util.Base64.NO_WRAP);
        JSONArray content = new JSONArray()
                .put(new JSONObject().put("type", "text").put("text", ctx.getString(R.string.image_analyze_prompt, args.optString("question"))))
                .put(new JSONObject().put("type", "image_url").put("image_url", new JSONObject().put("url", "data:" + mime + ";base64," + b64)));
        JSONObject r = hub.llm.chat(new JSONArray().put(new JSONObject().put("role", "user").put("content", content)), null);
        return out.put("analysis", clean(r.optString("content", "")));
    }

    /** One short line about a tool call for the plan list: the first plain argument (query, id, expression...). */
    static String brief(JSONObject args) {
        if (args == null) return "";
        for (String k : new String[]{"query", "q", "url", "id", "expr", "expression", "place", "text"}) {
            Object v = args.opt(k);
            if (v instanceof String && !((String) v).isEmpty()) return Hub.clip(clean((String) v), 40);
        }
        return "";
    }

    /** Names of the tools offered to the model, plus the ones run() handles directly. */
    java.util.Set<String> toolNames() {
        java.util.Set<String> n = new java.util.HashSet<>(java.util.Arrays.asList("web_search", "web_fetch", "knowledge_search", "knowledge_add",
                "knowledge_list", "sensors_list", "sensors_read", "math_eval", "series_analyze", "open_body_hud", "show_ui", "ui_catalog", "location_get", "image_analyze", "knowledge_import"));
        try { JSONArray t = tools(); for (int i = 0; i < t.length(); i++) n.add(t.getJSONObject(i).getJSONObject("function").getString("name")); } catch (Exception ignored) {}
        return n;
    }

    JSONArray tools() throws Exception {
        boolean nodes = hub.hasNodes();
        JSONArray cached = toolCache;
        if (cached != null && toolCacheNodes == nodes && toolCacheMcp == mcp.getVersion()) return cached;
        int mcpVersion = mcp.getVersion();
        JSONArray a = new JSONArray();
        JSONObject any = new JSONObject().put("type", "object");
        JSONObject strs = new JSONObject().put("type", "array").put("items", new JSONObject().put("type", "string"));
        JSONObject nums = new JSONObject().put("type", "array").put("items", new JSONObject().put("type", "number"));
        a.put(Hub.fn("knowledge_search", "More knowledge nodes for a problem (the best ones are already in the context).", new JSONObject().put("query", Hub.str("topic words")), "query"));
        a.put(Hub.fn("knowledge_add", "Store a new reusable knowledge node spec (name, category, equation, assumptions, variables, limits).", new JSONObject().put("node", any), "node"));
        a.put(Hub.fn("sensors_read", "Sample sensors together for a window (ids from the context). Returns statistics, dominant frequency and a short series.",
                new JSONObject().put("sensors", strs).put("seconds", new JSONObject().put("type", "number")), "sensors"));
        a.put(Hub.fn("open_body_hud", "Open the full-screen 3D body HUD with the ECG/PPG/IMU pipeline. layer 0 body, 1 electric, 2 pulse, 3 confidence, 4 PINN.", new JSONObject().put("layer", new JSONObject().put("type", "integer"))));
        a.put(Hub.fn("location_get", "The watch's current position: lat, lon, accuracy_m and a place name when known.", new JSONObject()));
        a.put(Hub.fn("image_analyze", "Look at any picture with the vision model and answer a question about it. Give url (an https image you found), or tiles (an https raster tile template with {z} {x} {y} you found) with lat, lon, zoom (and pitch) to render that map view first.",
                new JSONObject().put("question", Hub.str("what to look for")).put("url", Hub.str("https image URL"))
                        .put("tiles", Hub.str("https tile URL template")).put("lat", new JSONObject().put("type", "number")).put("lon", new JSONObject().put("type", "number"))
                        .put("zoom", new JSONObject().put("type", "number")).put("pitch", new JSONObject().put("type", "number")), "question"));
        a.put(Hub.fn("knowledge_import", "Load a pack of knowledge nodes (a JSON array, or {nodes:[...]}) from an https URL and store them.", new JSONObject().put("url", Hub.str("https URL")), "url"));
        a.put(Hub.fn("web_search", "Search the web.", new JSONObject().put("query", Hub.str("search words")), "query"));
        a.put(Hub.fn("web_fetch", "Read a web page (https).", new JSONObject().put("url", Hub.str("https URL")), "url"));
        a.put(Hub.fn("math_eval", "Evaluate expressions in order; 'name = expr' assigns. sin cos tan asin acos atan exp ln log log10 sqrt abs pow hypot min max floor ceil round, pi e.",
                new JSONObject().put("expressions", strs).put("variables", any), "expressions"));
        a.put(Hub.fn("series_analyze", "Mean, std, min, max and dominant frequency of a series.", new JSONObject().put("values", nums).put("rate_hz", new JSONObject().put("type", "number")), "values"));
        JSONArray m = hub.masterTools();
        for (int i = 0; i < m.length(); i++) {
            JSONObject t = m.getJSONObject(i);
            String n = t.getJSONObject("function").getString("name");
            if (SEED_FAST.contains(n) || (nodes && NODE_TOOLS.contains(n))) a.put(t);
        }
        JSONArray x = mcp.specs();
        for (int i = 0; i < x.length(); i++) a.put(x.get(i));
        toolCache = a; toolCacheNodes = nodes; toolCacheMcp = mcpVersion;
        return a;
    }

    JSONObject run(String name, JSONObject args) throws Exception {
        Screen s = screen;
        switch (name) {
            case "show_ui": {
                if (s == null) return new JSONObject().put("error", "no screen");
                JSONArray msgs = args.getJSONArray("messages");
                String err = s.show(msgs);
                if (err == null) { logScreen(msgs); lastShown = true; }
                return err == null ? new JSONObject().put("ok", true) : new JSONObject().put("error", err);
            }
            case "ui_catalog": return new JSONObject().put("schema", s == null ? "" : s.catalogSchema());
            case "knowledge_search": return new JSONObject().put("nodes", knowledge.search(args.getString("query"), 5));
            case "knowledge_list": return new JSONObject().put("nodes", knowledge.list());
            case "knowledge_add": return knowledge.add(args.getJSONObject("node"));
            case "knowledge_import": return knowledgeImport(args.getString("url"));
            case "sensors_list": return sensors.list();
            case "sensors_read": return sensors.read(args.getJSONArray("sensors"), args.optDouble("seconds", 5));
            case "open_body_hud": if (s != null) s.openBody(args.optInt("layer", 0)); return new JSONObject().put("opened", true);
            case "location_get": {
                JSONObject g = app.s.wear.memory.Geo.current(ctx);
                if ("location_permission".equals(g.optString("error")) && s != null) s.requestLocation();
                return g;
            }
            case "image_analyze": return imageAnalyze(s, args);
            case "web_search": return Web.search(args.getString("query"), 6);
            case "web_fetch": return Web.fetch(args.getString("url"), 6000);
            case "math_eval": return MathTool.evalJson(args);
            case "series_analyze": return MathTool.series(args.getJSONArray("values"), args.optDouble("rate_hz", 0));
        }
        if (mcp.owns(name)) return mcp.call(name, args);
        return hub.runTool(name, args, "Jarvis");
    }

    static final int PACK_MAX_BYTES = 1 << 20;

    /** Downloads a knowledge pack and stores every node in it (same checks as knowledge_add). */
    JSONObject knowledgeImport(String url) throws Exception {
        if (!url.startsWith("https://")) return new JSONObject().put("error", "https only");
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(10000); c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", Web.userAgent);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream in = c.getInputStream()) {
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) { out.write(b, 0, n); if (out.size() > PACK_MAX_BYTES) return new JSONObject().put("error", "too large"); }
        } finally { c.disconnect(); }
        return importNodes(new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
    }

    JSONObject importNodes(String body) throws Exception {
        String t = body.trim();
        JSONArray nodes = t.startsWith("[") ? new JSONArray(t) : new JSONObject(t).getJSONArray("nodes");
        JSONArray added = new JSONArray(), failed = new JSONArray();
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            try { knowledge.add(n); added.put(n.optString("name")); }
            catch (Exception e) { failed.put(new JSONObject().put("name", n.optString("name")).put("error", String.valueOf(e.getMessage()))); }
        }
        return new JSONObject().put("added", added).put("failed", failed).put("total", knowledge.size());
    }

    String system() {
        String now = new SimpleDateFormat(ctx.getString(R.string.memory_date_format), Locale.getDefault()).format(new Date());
        return ctx.getString(R.string.memory_system) + "\n" + ctx.getString(R.string.memory_context, now, knowledge.size(), sessionTitle);
    }

    private volatile String sensorBrief;

    /** Sensor ids, fetched once per process: saves a sensors_list round trip on every request. */
    String sensorBrief() {
        String b = sensorBrief;
        if (b != null) return b;
        try {
            JSONObject l = sensors.list();
            StringBuilder sb = new StringBuilder();
            JSONArray a = l.getJSONArray("sensors");
            for (int i = 0; i < a.length(); i++) { if (i > 0) sb.append(", "); sb.append(a.getJSONObject(i).optString("id")); }
            sb.append(" | battery ").append(l.optInt("battery_percent", -1)).append('%');
            b = sb.toString();
        } catch (Exception e) { b = ""; }
        sensorBrief = b;
        return b;
    }

    /** Spoken text and the A2UI messages of one reply. */
    public static final class Reply {
        public final String say; public final JSONArray ui;
        Reply(String say, JSONArray ui) { this.say = say; this.ui = ui; }
    }

    static final java.util.regex.Pattern FENCE = java.util.regex.Pattern.compile("```[a-zA-Z0-9_-]*\\s*([\\s\\S]*?)(```|$)");

    /** The part of a (possibly still streaming) reply that may be spoken: everything before the first code fence or JSON. */
    public static String speakable(String raw) {
        if (raw == null) return "";
        int cut = raw.length();
        for (String mark : new String[]{"```", "[{", "{\"", "[\n", "{\n", "<tool", "<function", "<|", "<invoke", "<arg"}) { int i = raw.indexOf(mark); if (i >= 0 && i < cut) cut = i; }
        return clean(raw.substring(0, cut));
    }

    /** Last line of defence for screen and speech: no tags, no JSON, no markdown. */
    static String clean(String t) {
        return t.replaceAll("[*#`]", "").replaceAll("<[^>]{0,200}>", " ").replaceAll("[<>|{}\\[\\]]", " ")
                .replaceAll("\\s+", " ").replaceAll(" ([.,!?])", "$1").trim();
    }

    /** Reads A2UI messages from a block: an array, one object, {"messages":[...]}, or one object per line. */
    static JSONArray readMessages(String body) {
        String b = body.trim();
        try { return new JSONArray(b); } catch (Exception ignored) {}
        try {
            JSONObject o = new JSONObject(b);
            if (o.optJSONArray("messages") != null) return o.getJSONArray("messages");
            if (o.optJSONArray("components") != null) return new JSONArray().put(o);
            return new JSONArray().put(o);
        } catch (Exception ignored) {}
        JSONArray a = new JSONArray();
        for (String line : b.split("\n")) { line = line.trim().replaceAll(",$", ""); if (line.startsWith("{")) try { a.put(new JSONObject(line)); } catch (Exception ignored) {} }
        return a.length() > 0 ? a : null;
    }

    /** Makes a sloppy reply renderable: bare component lists get a surface, a missing createSurface or root is added. */
    static JSONArray normalize(JSONArray in) {
        try {
            if (in == null || in.length() == 0) return null;
            JSONArray out = new JSONArray();
            boolean created = false;
            JSONArray bare = new JSONArray();
            for (int i = 0; i < in.length(); i++) {
                JSONObject m = in.optJSONObject(i);
                if (m == null) continue;
                if (m.has("component") && m.has("id")) { bare.put(m); continue; }
                if (m.has("components") && !m.has("updateComponents") && !m.has("createSurface")) {
                    m = new JSONObject().put("updateComponents", new JSONObject().put("surfaceId", "main").put("components", m.getJSONArray("components")));
                }
                if (m.has("createSurface")) created = true;
                out.put(m);
            }
            if (bare.length() > 0) out.put(new JSONObject().put("updateComponents", new JSONObject().put("surfaceId", "main").put("components", bare)));
            if (out.length() == 0) return null;
            for (int i = 0; i < out.length(); i++) {
                JSONObject m = out.getJSONObject(i);
                if (!m.has("version")) m.put("version", "v0.9");
                JSONObject u = m.optJSONObject("updateComponents");
                if (u == null) continue;
                if (!u.has("surfaceId")) u.put("surfaceId", "main");
                JSONArray cs = u.optJSONArray("components");
                if (cs == null) continue;
                java.util.Set<String> ids = new java.util.LinkedHashSet<>(), used = new java.util.HashSet<>();
                for (int k = 0; k < cs.length(); k++) {
                    JSONObject c = cs.optJSONObject(k); if (c == null) continue;
                    fixTypes(c);
                    ids.add(c.optString("id"));
                    if (c.has("child")) used.add(c.optString("child"));
                    JSONArray ch = c.optJSONArray("children");
                    if (ch != null) for (int j = 0; j < ch.length(); j++) used.add(ch.optString(j));
                }
                if (!ids.contains("root")) {
                    JSONArray top = new JSONArray();
                    for (String id : ids) if (!used.contains(id)) top.put(id);
                    cs.put(new JSONObject().put("id", "root").put("component", "Column").put("children", top).put("align", "center"));
                }
            }
            if (!created) {
                JSONArray w = new JSONArray().put(new JSONObject().put("version", "v0.9").put("createSurface", new JSONObject().put("surfaceId", "main").put("catalogId", "s://jarvis/catalog/v1")));
                for (int i = 0; i < out.length(); i++) w.put(out.get(i));
                out = w;
            }
            return out;
        } catch (Exception e) { return null; }
    }

    static final java.util.Set<String> TEXT_KEYS = new java.util.HashSet<>(java.util.Arrays.asList("text", "label", "unit", "title", "xLabel", "trend", "tone", "description"));

    /** Models often send numbers where the catalog wants text (Stat 72, Text 3.5): turn them into strings. */
    /**
     * Round-screen layout rule: two or more buttons side by side do not fit a 1.2-inch circle, so a Row made only of
     * Buttons is stacked as a centred Column (the Wear OS chip pattern).
     */
    public static void stackButtonRows(JSONArray cs) {
        java.util.Map<String, String> type = new java.util.HashMap<>();
        for (int k = 0; k < cs.length(); k++) { JSONObject c = cs.optJSONObject(k); if (c != null) type.put(c.optString("id"), c.optString("component")); }
        for (int k = 0; k < cs.length(); k++) {
            JSONObject c = cs.optJSONObject(k);
            if (c == null || !"Row".equals(c.optString("component"))) continue;
            JSONArray ch = c.optJSONArray("children");
            if (ch == null || ch.length() < 2) continue;
            boolean allButtons = true;
            for (int j = 0; j < ch.length(); j++) if (!"Button".equals(type.get(ch.optString(j)))) { allButtons = false; break; }
            if (!allButtons) continue;
            try { c.put("component", "Column").put("align", "center"); c.remove("justify"); } catch (org.json.JSONException ignored) {}
        }
    }

    static void fixTypes(JSONObject c) throws org.json.JSONException {
        String type = c.optString("component");
        // round screen: columns are centred unless the model chose otherwise
        if ("Column".equals(type) && !c.has("align")) c.put("align", "center");
        // charts: accept the common ways a model names and writes the series
        if ("Chart".equals(type)) {
            if (!c.has("values")) for (String alt : new String[]{"data", "series", "points", "y"}) if (c.has(alt)) { c.put("values", c.get(alt)); break; }
            Object v = c.opt("values");
            if (v instanceof String) {
                String t = ((String) v).trim();
                try {
                    if (t.startsWith("[")) c.put("values", new JSONArray(t));
                    else c.put("values", new JSONArray("[" + t.replaceAll("[^0-9.eE+-]+", ",").replaceAll("^,+|,+$", "") + "]"));
                } catch (Exception ignored) {}
                catch (Exception ignored) {}
            }
            if (c.optJSONArray("values") != null && c.optJSONArray("values").length() == 0 && !c.has("path")) c.put("values", new JSONArray().put(0));
        }
        java.util.Iterator<String> it = c.keys();
        java.util.List<String> keys = new java.util.ArrayList<>();
        while (it.hasNext()) keys.add(it.next());
        for (String k : keys) {
            Object v = c.opt(k);
            if (!(v instanceof Number)) continue;
            boolean text = TEXT_KEYS.contains(k) || ("value".equals(k) && ("Stat".equals(type) || "Text".equals(type) || "TextField".equals(type)));
            if (text) c.put(k, fmtNumber(((Number) v).doubleValue()));
        }
    }

    static String fmtNumber(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d) : String.valueOf(Math.round(d * 100) / 100.0);
    }

    static final java.util.regex.Pattern TC_TAGGED = java.util.regex.Pattern.compile(
            "<tool_?call:start\\s+name=\"([^\"]+)\"\\s*>([\\s\\S]*?)(?:<tool_?call:end>|$)");
    static final java.util.regex.Pattern TC_ARG = java.util.regex.Pattern.compile(
            "<tool_?arg:start\\s+name=\"([^\"]+)\"([^>]*)>\\s*(?:<tool_?arg:value>)?([\\s\\S]*?)<tool_?arg:end>");
    static final java.util.regex.Pattern TC_JSON_TAG = java.util.regex.Pattern.compile(
            "<(?:tool_call|function_call|tool)>\\s*([\\s\\S]*?)\\s*</(?:tool_call|function_call|tool)>");
    static final java.util.regex.Pattern TC_FUNCTION = java.util.regex.Pattern.compile(
            "<function=([A-Za-z0-9_.-]+)>\\s*([\\s\\S]*?)\\s*</function>");

    /**
     * Some models (or servers without native tool support) write tool calls as text. Reads the common shapes:
     * {@code <tool_call:start name="x"><tool_arg:start name="k"><tool_arg:value>v<tool_arg:end><tool_call:end>},
     * {@code <tool_call>{"name":..,"arguments":{..}}</tool_call>}, {@code <function=x>{..}</function>}, and a bare
     * {"name": known tool, "arguments": {..}} object. Returns OpenAI-shaped tool_calls, or null.
     */
    public static JSONArray textToolCalls(String text, java.util.Set<String> known) {
        if (text == null || text.isEmpty()) return null;
        JSONArray out = new JSONArray();
        try {
            java.util.regex.Matcher m = TC_TAGGED.matcher(text);
            while (m.find()) {
                JSONObject args = new JSONObject();
                java.util.regex.Matcher a = TC_ARG.matcher(m.group(2));
                while (a.find()) {
                    String v = a.group(3).trim();
                    Object val = v;
                    if (!a.group(2).contains("string=\"true\"")) { try { val = new JSONObject("{\"v\":" + v + "}").get("v"); } catch (Exception ignored) {} }
                    else if (v.length() > 1 && v.startsWith("\"") && v.endsWith("\"") && v.indexOf('"', 1) == v.length() - 1) val = v.substring(1, v.length() - 1);
                    args.put(a.group(1), val);
                }
                out.put(call(out.length(), m.group(1), args));
            }
            m = TC_JSON_TAG.matcher(text);
            while (m.find()) { JSONObject c = jsonCall(m.group(1), out.length(), null); if (c != null) out.put(c); }
            m = TC_FUNCTION.matcher(text);
            while (m.find()) {
                JSONObject args; try { args = new JSONObject(m.group(2).isEmpty() ? "{}" : m.group(2)); } catch (Exception e) { args = new JSONObject(); }
                out.put(call(out.length(), m.group(1), args));
            }
            if (out.length() == 0) {
                String t = text.trim();
                java.util.regex.Matcher f = FENCE.matcher(t);
                if (f.find()) t = f.group(1).trim();
                if (t.startsWith("{")) { JSONObject c = jsonCall(t, 0, known); if (c != null) out.put(c); }
            }
        } catch (Exception ignored) {}
        return out.length() == 0 ? null : out;
    }

    private static JSONObject call(int i, String name, JSONObject args) throws org.json.JSONException {
        return new JSONObject().put("id", "text_call_" + i).put("type", "function")
                .put("function", new JSONObject().put("name", name.trim()).put("arguments", args.toString()));
    }

    private static JSONObject jsonCall(String body, int i, java.util.Set<String> known) {
        try {
            JSONObject o = new JSONObject(body.trim());
            if (o.optJSONObject("function") != null) o = o.getJSONObject("function");
            String name = o.optString("name", o.optString("tool", o.optString("tool_name", "")));
            if (name.isEmpty() || (known != null && !known.contains(name))) return null;
            Object a = o.has("arguments") ? o.get("arguments") : o.has("parameters") ? o.get("parameters") : o.opt("args");
            JSONObject args = a instanceof JSONObject ? (JSONObject) a : a instanceof String ? new JSONObject((String) a) : new JSONObject();
            return call(i, name, args);
        } catch (Exception e) { return null; }
    }

    /** Splits a model reply into the spoken part and the A2UI messages, wherever the model put them. */
    public static Reply parse(String text) {
        if (text == null) return new Reply("", null);
        JSONArray ui = null;
        int start = -1, end = -1;
        java.util.regex.Matcher m = FENCE.matcher(text);
        while (m.find()) {
            JSONArray a = readMessages(m.group(1));
            if (a != null) { ui = a; start = m.start(); end = m.end(); break; }
        }
        if (ui == null) {
            int i = -1;
            for (String mark : new String[]{"[{", "{\"", "[\n", "{\n"}) { int j = text.indexOf(mark); if (j >= 0 && (i < 0 || j < i)) i = j; }
            if (i >= 0) {
                int j = Math.max(text.lastIndexOf(']'), text.lastIndexOf('}'));
                if (j > i) { JSONArray a = readMessages(text.substring(i, j + 1)); if (a != null) { ui = a; start = i; end = j + 1; } }
            }
        }
        String say = start >= 0 ? text.substring(0, start) + " " + text.substring(end) : text;
        return new Reply(speakable(say), normalize(ui));
    }

    /**
     * One user turn (speech, typing or a UI event). Blocking; call from a worker thread.
     * Fast path: relevant knowledge and the sensor list go into the first request, tool calls of one round run
     * in parallel, and the screen arrives inside the final reply, so a plain question is a single round trip.
     */
    public String ask(String text, Agent.Progress p) throws Exception {
        Llm l = hub.llm;
        if (l == null || !l.ready()) throw new IllegalStateException(ctx.getString(R.string.memory_need_llm));
        JSONArray messages = new JSONArray();
        StringBuilder sys = new StringBuilder(system());
        sys.append("\nSensors: ").append(sensorBrief());
        try {
            JSONArray kn = knowledge.search(text, 3);
            sys.append("\nRelevant knowledge nodes: ");
            for (int i = 0; i < kn.length(); i++) { JSONObject k = new JSONObject(kn.getJSONObject(i).toString()); k.remove("source"); sys.append(k.toString()); }
        } catch (Exception ignored) {}
        messages.put(new JSONObject().put("role", "system").put("content", sys.toString()));
        synchronized (history) { for (int i = Math.max(0, history.length() - 12); i < history.length(); i++) messages.put(history.get(i)); }
        messages.put(new JSONObject().put("role", "user").put("content", text));
        JSONArray specs = tools();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        String answer = null;
        boolean uiRetried = false, emptyRetried = false;
        lastShown = false;
        try {
            // the last tool round and any retry after it answer without tools; retries get their own extra rounds
            for (int round = 0; round < MAX_ROUNDS + 2 && answer == null; round++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                final StringBuilder live = new StringBuilder();
                boolean finalRound = round >= MAX_ROUNDS - 1;
                if (finalRound && round == MAX_ROUNDS - 1)
                    messages.put(new JSONObject().put("role", "user").put("content", "Stop calling tools. Give the final answer now from what you have: one or two Korean sentences, then the a2ui block if a screen helps."));
                JSONObject reply = l.chatStream(messages, finalRound ? null : specs, MAX_TOKENS, piece -> {
                    live.append(piece);
                    if (p != null) p.step("say", speakable(live.toString()));
                });
                String finish = reply.optString("finish_reason", "");
                reply.remove("finish_reason");
                JSONArray calls = reply.optJSONArray("tool_calls");
                String content = reply.optString("content", "");
                if (content.equals("null")) content = "";
                boolean textCalls = false;
                if (calls == null || calls.length() == 0) {
                    JSONArray tc = textToolCalls(content, toolNames());
                    if (tc != null) { calls = tc; textCalls = true; }
                }
                if (calls == null || calls.length() == 0) {
                    Reply r = parse(content);
                    Screen s = screen;
                    boolean shown = false;
                    if (r.ui != null && s != null) {
                        if (p != null) p.step("tool", "show_ui");
                        String err = s.show(r.ui);
                        if (p != null) p.step("done", "show_ui");
                        if (err == null) { logScreen(r.ui); shown = true; lastShown = true; }
                        else if (!uiRetried) {
                            uiRetried = true;
                            messages.put(new JSONObject().put("role", "assistant").put("content", content));
                            messages.put(new JSONObject().put("role", "user").put("content", "Renderer error, send the corrected reply: " + err));
                            continue;
                        }
                    }
                    boolean screenLost = r.ui == null && (content.contains("```") || content.contains("createSurface") || content.contains("updateComponents"));
                    if (!shown && !emptyRetried && (r.say.isEmpty() || "length".equals(finish) || screenLost)) {
                        // cut off by the length limit, or nothing readable: ask once more for a short, complete reply
                        emptyRetried = true;
                        messages.put(new JSONObject().put("role", "assistant").put("content", Hub.clip(content, 2000)));
                        messages.put(new JSONObject().put("role", "user").put("content", ("length".equals(finish) ? "Your reply was cut off at the length limit. " : "Your reply had no readable answer. ")
                                + "Reply again, complete and short: one or two Korean sentences with the answer, then a small a2ui block (one Card, at most 3 values, at most 24 chart points)."));
                        continue;
                    }
                    answer = r.say;
                    break;
                }
                if (textCalls) messages.put(new JSONObject().put("role", "assistant").put("content", content));
                else messages.put(reply);
                java.util.List<java.util.concurrent.Future<JSONObject>> futures = new java.util.ArrayList<>();
                int n = calls.length(); // every call needs a tool result, or the next request is rejected
                for (int i = 0; i < n; i++) {
                    JSONObject fn = calls.getJSONObject(i).getJSONObject("function");
                    final String name = fn.getString("name");
                    JSONObject a0;
                    try { a0 = new JSONObject(fn.optString("arguments", "{}").isEmpty() ? "{}" : fn.optString("arguments", "{}")); } catch (Exception e) { a0 = new JSONObject(); }
                    final JSONObject args = a0;
                    if (p != null) p.step("tool", name + " " + brief(args));
                    futures.add(pool.submit(() -> {
                        try { return run(name, args); }
                        catch (Exception e) { return new JSONObject().put("error", String.valueOf(e.getMessage())); }
                    }));
                }
                StringBuilder textResults = new StringBuilder();
                for (int i = 0; i < n; i++) {
                    JSONObject result;
                    try { result = futures.get(i).get(TOOL_TIMEOUT_S, java.util.concurrent.TimeUnit.SECONDS); }
                    catch (java.util.concurrent.TimeoutException e) { futures.get(i).cancel(true); result = new JSONObject().put("error", "timeout"); }
                    JSONObject call = calls.getJSONObject(i);
                    if (p != null) p.step("done", call.getJSONObject("function").optString("name"));
                    if (textCalls) {
                        textResults.append("Result of ").append(call.getJSONObject("function").getString("name")).append(": ")
                                .append(Hub.clip(result.toString(), 6000)).append('\n');
                        continue;
                    }
                    messages.put(new JSONObject().put("role", "tool").put("tool_call_id", call.optString("id", "call" + i)).put("content", Hub.clip(result.toString(), 6000)));
                }
                if (textCalls) messages.put(new JSONObject().put("role", "user").put("content",
                        textResults + "Now give the final reply in the required format: Korean spoken sentences, then the a2ui block. Do not write tool calls as text."));
            }
        } finally { pool.shutdownNow(); }
        if (answer == null) answer = Agent.limitText;
        synchronized (history) {
            history.put(new JSONObject().put("role", "user").put("content", text)).put(new JSONObject().put("role", "assistant").put("content", answer));
            while (history.length() > 40) history.remove(0);
        }
        if (sessionTitle.isEmpty() && !text.startsWith("[ui]")) sessionTitle = Hub.clip(text.trim(), 40);
        saveSession();
        return answer;
    }
}
