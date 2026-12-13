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
    /** The dynamic screen. {@link #show} returns null when every message was accepted, else the renderer's error for self-correction. */
    public interface Screen {
        String show(JSONArray a2uiMessages);
        String catalogSchema();
        void openBody(int layer);
    }

    private static Jarvis instance;
    public static synchronized Jarvis get(Context c) { if (instance == null) instance = new Jarvis(c.getApplicationContext()); return instance; }

    final Context ctx;
    final MasterHub hub;
    final Knowledge knowledge;
    final SensorHub sensors;
    final JSONArray history = new JSONArray();
    /** A2UI messages drawn in this session, replayed when the session is resumed. */
    final JSONArray screenLog = new JSONArray();
    volatile Screen screen;
    final java.io.File sessionDir;
    volatile String sessionId;
    volatile String sessionTitle = "";
    volatile long sessionCreated;

    private Jarvis(Context c) {
        ctx = c;
        hub = MasterHub.get(c);
        knowledge = new Knowledge(c);
        sensors = new SensorHub(c);
        Web.userAgent = c.getString(R.string.web_user_agent);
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


    JSONArray tools() throws Exception {
        JSONArray a = new JSONArray();
        JSONObject any = new JSONObject().put("type", "object");
        JSONObject strs = new JSONObject().put("type", "array").put("items", new JSONObject().put("type", "string"));
        JSONObject nums = new JSONObject().put("type", "array").put("items", new JSONObject().put("type", "number"));
        a.put(Hub.fn("show_ui", "Draw or update the watch screen with A2UI v0.9 messages (createSurface, updateComponents, updateDataModel, deleteSurface). Returns ok or the renderer error to fix.",
                new JSONObject().put("messages", new JSONObject().put("type", "array").put("items", any)), "messages"));
        a.put(Hub.fn("ui_catalog", "Full JSON schema of the components the screen can draw (basic A2UI catalog plus Chart and Body3D).", new JSONObject()));
        a.put(Hub.fn("knowledge_search", "Find knowledge nodes (laws, equations, learning methods, limits, matching sensors and libraries) for a problem.", new JSONObject().put("query", Hub.str("problem or topic words, English works best")), "query"));
        a.put(Hub.fn("knowledge_list", "List every knowledge node name and category.", new JSONObject()));
        a.put(Hub.fn("knowledge_add", "Store a new knowledge node spec (name, category, equation, assumptions, variables, limits, ...). Use it after learning something reusable.", new JSONObject().put("node", any), "node"));
        a.put(Hub.fn("sensors_list", "List the sensors this watch has right now, plus battery.", new JSONObject()));
        a.put(Hub.fn("sensors_read", "Sample chosen sensors together for a window and get per-axis statistics, dominant frequency and a short series.",
                new JSONObject().put("sensors", strs).put("seconds", new JSONObject().put("type", "number")), "sensors"));
        a.put(Hub.fn("open_body_hud", "Open the full-screen 3D body HUD with the measured ECG/PPG/IMU pipeline and whole-body reconstruction. layer: 0 body, 1 electric, 2 pulse, 3 confidence, 4 PINN.", new JSONObject().put("layer", new JSONObject().put("type", "integer"))));
        a.put(Hub.fn("web_search", "Search the web.", new JSONObject().put("query", Hub.str("search words")), "query"));
        a.put(Hub.fn("web_fetch", "Read the text of a web page (https).", new JSONObject().put("url", Hub.str("https URL")), "url"));
        a.put(Hub.fn("math_eval", "Evaluate maths expressions in order; 'name = expr' assigns. Functions: sin cos tan asin acos atan exp ln log log10 sqrt abs pow hypot min max floor ceil round, constants pi e.",
                new JSONObject().put("expressions", strs).put("variables", any), "expressions"));
        a.put(Hub.fn("series_analyze", "Mean, std, min, max and dominant frequency of a numeric series.", new JSONObject().put("values", nums).put("rate_hz", new JSONObject().put("type", "number")), "values"));
        JSONArray m = hub.masterTools();
        for (int i = 0; i < m.length(); i++) a.put(m.get(i));
        return a;
    }

    JSONObject run(String name, JSONObject args) throws Exception {
        Screen s = screen;
        switch (name) {
            case "show_ui": {
                if (s == null) return new JSONObject().put("error", "no screen");
                JSONArray msgs = args.getJSONArray("messages");
                String err = s.show(msgs);
                if (err == null) logScreen(msgs);
                return err == null ? new JSONObject().put("ok", true) : new JSONObject().put("error", err);
            }
            case "ui_catalog": return new JSONObject().put("schema", s == null ? "" : s.catalogSchema());
            case "knowledge_search": return new JSONObject().put("nodes", knowledge.search(args.getString("query"), 5));
            case "knowledge_list": return new JSONObject().put("nodes", knowledge.list());
            case "knowledge_add": return knowledge.add(args.getJSONObject("node"));
            case "sensors_list": return sensors.list();
            case "sensors_read": return sensors.read(args.getJSONArray("sensors"), args.optDouble("seconds", 5));
            case "open_body_hud": if (s != null) s.openBody(args.optInt("layer", 0)); return new JSONObject().put("opened", true);
            case "web_search": return Web.search(args.getString("query"), 6);
            case "web_fetch": return Web.fetch(args.getString("url"), 6000);
            case "math_eval": return MathTool.evalJson(args);
            case "series_analyze": return MathTool.series(args.getJSONArray("values"), args.optDouble("rate_hz", 0));
        }
        return hub.runTool(name, args, "Jarvis");
    }

    String system() {
        String now = new SimpleDateFormat(ctx.getString(R.string.memory_date_format), Locale.getDefault()).format(new Date());
        return ctx.getString(R.string.memory_system) + "\n" + ctx.getString(R.string.memory_context, now, knowledge.size(), sessionTitle);
    }

    /** One user turn (speech, typing or a UI event). Blocking; call from a worker thread. */
    public String ask(String text, Agent.Progress p) throws Exception {
        Llm l = hub.llm;
        if (l == null || !l.ready()) throw new IllegalStateException(ctx.getString(R.string.memory_need_llm));
        JSONArray hist = new JSONArray();
        synchronized (history) { for (int i = Math.max(0, history.length() - 16); i < history.length(); i++) hist.put(history.get(i)); }
        String answer = Agent.run(l::chat, system(), hist, text, new Agent.Tools() {
            public JSONArray specs() throws Exception { return tools(); }
            public JSONObject run(String name, JSONObject args) throws Exception { return Jarvis.this.run(name, args); }
        }, p, 12);
        synchronized (history) {
            history.put(new JSONObject().put("role", "user").put("content", text)).put(new JSONObject().put("role", "assistant").put("content", answer));
            while (history.length() > 40) history.remove(0);
        }
        if (sessionTitle.isEmpty() && !text.startsWith("[ui]")) sessionTitle = Hub.clip(text.trim(), 40);
        saveSession();
        return answer;
    }
}
