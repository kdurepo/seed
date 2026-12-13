package app.s.hub;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Wire protocol between the master watch and its worker nodes (phone, PC).
 *
 * Every message is a small JSON object sent on a Wear OS MessageClient path. A PC reaches the
 * watch through the phone gateway, which forwards the same JSON unchanged ("via" relay).
 * The watch is the only place that approves nodes and dispatches work.
 */
public final class Hub {
    private Hub() {}
    public static final String PREFIX = "/s/hub/";
    /** node → watch: register / refresh {node:{id,name,kind,tools,mcp,workspace,agent}} */
    public static final String HELLO = PREFIX + "hello";
    /** watch → node: {to,status:pending|approved|blocked, llm?} */
    public static final String WELCOME = PREFIX + "welcome";
    /** watch → node: {to, task:{id,text,from}} — node runs its own agent on it */
    public static final String TASK = PREFIX + "task";
    /** watch → node: {to, id, tool, args} — direct device control */
    public static final String CALL = PREFIX + "call";
    /** watch → node: {to, task} */
    public static final String STOP = PREFIX + "stop";
    /** node → watch: {from, id, result | error} */
    public static final String RESULT = PREFIX + "result";
    /** node → watch: {from, task, kind:start|step|tool|ask|done|error, text} */
    public static final String PROGRESS = PREFIX + "progress";
    /** node → watch: {from, battery, busy, task} */
    public static final String STATUS = PREFIX + "status";
    /** node → watch: {from, ch, text} — a person typed to Jarvis or a node channel on the phone/PC */
    public static final String SAY = PREFIX + "say";
    /** watch → node: {to, state:{nodes,tasks}, msgs:[...]} — channel feed for the bot UI */
    public static final String FEED = PREFIX + "feed";
    /** node → watch: {from, id, tool, args} — call an embedded Seed tool (memory, skills, charts…) on the master */
    public static final String SEED = PREFIX + "seed";
    /** watch → node: {to, id, result | error} */
    public static final String SEED_RESULT = PREFIX + "seed_result";

    public static final int MAX_BYTES = 90_000; // MessageClient payload ceiling is ~100 KB

    public static String clip(String s, int n) { if (s == null) return ""; return s.length() <= n ? s : s.substring(0, n) + "…"; }

    /** Function name usable by OpenAI-style tool calling: [a-zA-Z0-9_-]{1,64}. */
    public static String slug(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) b.append(Character.isLetterOrDigit(c) && c < 128 ? Character.toLowerCase(c) : '_');
        String x = b.toString().replaceAll("_+", "_").replaceAll("^_|_$", "");
        if (x.isEmpty()) x = "x";
        return x.length() > 40 ? x.substring(0, 40) : x;
    }

    public static JSONObject fn(String name, String desc, JSONObject props, String... required) throws JSONException {
        JSONArray req = new JSONArray();
        for (String r : required) req.put(r);
        return new JSONObject().put("type", "function").put("function", new JSONObject().put("name", name).put("description", desc)
                .put("parameters", new JSONObject().put("type", "object").put("properties", props).put("required", req)));
    }

    public static JSONObject str(String desc) throws JSONException { return new JSONObject().put("type", "string").put("description", desc); }

    /** Trim a message so it fits one MessageClient payload. Long text fields are shortened, not dropped. */
    public static byte[] encode(JSONObject o) {
        byte[] b = o.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (b.length <= MAX_BYTES) return b;
        try {
            JSONObject c = new JSONObject(o.toString());
            shrink(c, 2000);
            b = c.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if (b.length > MAX_BYTES) { shrink(c, 300); b = c.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8); }
        } catch (JSONException ignored) {}
        return b;
    }

    static void shrink(Object o, int n) throws JSONException {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            for (String k : j.keySet().toArray(new String[0])) {
                Object v = j.get(k);
                if (v instanceof String && ((String) v).length() > n) j.put(k, clip((String) v, n));
                else shrink(v, n);
            }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            while (a.length() > 80) a.remove(0);
            for (int i = 0; i < a.length(); i++) {
                Object v = a.get(i);
                if (v instanceof String && ((String) v).length() > n) a.put(i, clip((String) v, n));
                else shrink(v, n);
            }
        }
    }
}
