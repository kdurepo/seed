package app.s.hub.seed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

/** task.js: validated dependency graphs (≤16 tasks, acyclic) run in waves of up to 3 parallel tasks with {"$ref":"id.path"} wiring. */
final class Tasks {
    private Tasks() {}
    static final List<String> OPS = Arrays.asList("compute", "verify", "agent", "render", "chart", "data", "hash");
    static final Pattern ID = Pattern.compile("^[a-zA-Z0-9_-]{1,48}$");
    static final List<String> PENDING = Arrays.asList("needs_host", "unknown", "needs_model", "unsupported");

    interface Op { Object run(String op, Object input) throws Exception; }

    static JSONArray validate(Object v) {
        if (!(v instanceof JSONArray) || ((JSONArray) v).length() == 0 || ((JSONArray) v).length() > 16) throw new IllegalArgumentException("1..16 tasks required");
        JSONArray tasks = (JSONArray) v; Set<String> ids = new HashSet<>();
        for (int i = 0; i < tasks.length(); i++) {
            Object o = tasks.opt(i);
            if (!(o instanceof JSONObject)) throw new IllegalArgumentException("invalid task");
            JSONObject t = (JSONObject) o; Object id = t.opt("id"), in = t.opt("input");
            if (!(id instanceof String) || !ID.matcher((String) id).matches() || ids.contains(id) || !OPS.contains(t.opt("op")) || !(t.opt("deps") instanceof JSONArray)
                    || t.getJSONArray("deps").length() > 16 || !(in instanceof JSONObject || in instanceof JSONArray)) throw new IllegalArgumentException("invalid task");
            ids.add((String) id);
        }
        for (int i = 0; i < tasks.length(); i++) { JSONArray d = tasks.getJSONObject(i).getJSONArray("deps"); for (int k = 0; k < d.length(); k++) { Object x = d.opt(k); if (!ids.contains(x) || x.equals(tasks.getJSONObject(i).getString("id"))) throw new IllegalArgumentException("invalid dependency"); } }
        Set<String> done = new HashSet<>();
        while (done.size() < ids.size()) {
            List<String> ready = new ArrayList<>();
            for (int i = 0; i < tasks.length(); i++) { JSONObject t = tasks.getJSONObject(i); if (!done.contains(t.getString("id")) && depsIn(t, done)) ready.add(t.getString("id")); }
            if (ready.isEmpty()) throw new IllegalArgumentException("cyclic graph");
            done.addAll(ready);
        }
        return tasks;
    }

    static boolean depsIn(JSONObject t, Set<String> done) { JSONArray d = t.getJSONArray("deps"); for (int k = 0; k < d.length(); k++) if (!done.contains(d.getString(k))) return false; return true; }

    static Object resolve(Object v, JSONArray allowed, Map<String, JSONObject> results) throws Exception {
        if (v instanceof JSONArray) { JSONArray a = (JSONArray) v, o = new JSONArray(); for (int i = 0; i < a.length(); i++) o.put(resolve(a.opt(i), allowed, results)); return o; }
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            if (o.length() == 1 && o.opt("$ref") instanceof String) {
                String[] parts = o.getString("$ref").split("\\.", -1);
                boolean ok = false; for (int i = 0; i < allowed.length(); i++) if (parts[0].equals(allowed.optString(i))) ok = true;
                if (!ok) throw new IllegalArgumentException("undeclared dependency");
                Object x = results.get(parts[0]).opt("value");
                for (int i = 1; i < parts.length; i++) x = child(x, parts[i]);
                return x;
            }
            JSONObject out = new JSONObject(); for (String k : Js.keys(o)) out.put(k, resolve(o.opt(k), allowed, results)); return out;
        }
        return v;
    }

    /** Object.hasOwn on an object or array, as task.js and skill.js walk paths. */
    static Object child(Object x, String k) {
        if (x instanceof JSONObject && ((JSONObject) x).has(k)) return ((JSONObject) x).opt(k);
        if (x instanceof JSONArray && k.matches("0|[1-9]\\d*") && Integer.parseInt(k) < ((JSONArray) x).length()) return ((JSONArray) x).opt(Integer.parseInt(k));
        if (x instanceof JSONArray && k.equals("length")) return ((JSONArray) x).length();
        throw new IllegalArgumentException("invalid reference");
    }

    static JSONObject runGraph(JSONArray tasks, Op op, ExecutorService pool) throws Exception {
        validate(tasks);
        Map<String, JSONObject> results = new LinkedHashMap<>();
        while (results.size() < tasks.length()) {
            List<JSONObject> ready = new ArrayList<>();
            for (int i = 0; i < tasks.length() && ready.size() < 3; i++) { JSONObject t = tasks.getJSONObject(i); if (!results.containsKey(t.getString("id")) && depsIn(t, results.keySet())) ready.add(t); }
            List<Future<JSONObject>> fs = new ArrayList<>();
            for (JSONObject t : ready) fs.add(pool.submit(() -> {
                JSONArray deps = t.getJSONArray("deps");
                for (int k = 0; k < deps.length(); k++) if (!"done".equals(results.get(deps.getString(k)).optString("status"))) return new JSONObject().put("status", "blocked");
                try {
                    Object value = op.run(t.getString("op"), resolve(t.get("input"), deps, results));
                    Object st = value instanceof JSONObject ? ((JSONObject) value).opt("status") : null;
                    return new JSONObject().put("status", PENDING.contains(st) ? "pending" : "done").put("value", value == null ? JSONObject.NULL : value);
                } catch (Exception e) { String m = String.valueOf(e.getMessage()); return new JSONObject().put("status", "error").put("error", m.length() > 300 ? m.substring(0, 300) : m); }
            }));
            List<JSONObject> outs = new ArrayList<>(); for (Future<JSONObject> f : fs) outs.add(f.get());
            for (int i = 0; i < ready.size(); i++) results.put(ready.get(i).getString("id"), outs.get(i)); // results of a wave become visible together, like Promise.all
        }
        JSONObject out = new JSONObject(); for (Map.Entry<String, JSONObject> e : results.entrySet()) out.put(e.getKey(), e.getValue()); return out;
    }
}
