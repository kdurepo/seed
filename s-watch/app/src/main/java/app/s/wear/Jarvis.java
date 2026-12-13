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
    volatile Screen screen;

    private Jarvis(Context c) {
        ctx = c;
        hub = MasterHub.get(c);
        knowledge = new Knowledge(c);
        sensors = new SensorHub(c);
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

    public void forget() { synchronized (history) { while (history.length() > 0) history.remove(0); } }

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
                String err = s.show(args.getJSONArray("messages"));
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
        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm EEE", Locale.KOREA).format(new Date());
        return ctx.getString(R.string.memory_system) + "\nNow: " + now + ". Knowledge nodes stored: " + knowledge.size() + ".";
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
            while (history.length() > 32) history.remove(0);
        }
        return answer;
    }
}
