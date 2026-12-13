package app.s.wear;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import app.s.hub.Agent;
import app.s.hub.Hub;
import app.s.hub.Llm;
import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.wearable.Wearable;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.*;

/**
 * The watch is the master node. It keeps the registry of worker nodes (phone, PC), approves them,
 * dispatches tasks and direct controls, collects progress, and runs the Jarvis agent that can use
 * every approved node by voice. Worker nodes never talk to each other directly.
 */
final class MasterHub {
    private static MasterHub instance;
    static synchronized MasterHub get(Context c) { if (instance == null) instance = new MasterHub(c.getApplicationContext()); return instance; }

    final Context ctx;
    final SharedPreferences prefs;
    final LinkedHashMap<String, JSONObject> nodes = new LinkedHashMap<>();
    final LinkedHashMap<String, JSONObject> tasks = new LinkedHashMap<>();
    final ArrayList<JSONObject> feed = new ArrayList<>();
    final ConcurrentHashMap<String, CompletableFuture<JSONObject>> calls = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, CompletableFuture<JSONObject>> taskWaits = new ConcurrentHashMap<>();
    final ExecutorService work = Executors.newSingleThreadExecutor(), io = Executors.newCachedThreadPool();
    final Handler main = new Handler(Looper.getMainLooper());
    final JSONArray jarvisHistory = new JSONArray();
    volatile Llm llm;
    volatile Runnable listener;
    private volatile app.s.hub.seed.Seed seed;

    /** Embedded Seed (kdurepo/seed_mcp port): encrypted hash-linked memory, skills, task graphs, charts, SAT. Works with no phone or PC. */
    app.s.hub.seed.Seed seed() throws Exception {
        app.s.hub.seed.Seed s = seed;
        if (s != null) return s;
        synchronized (this) {
            if (seed != null) return seed;
            String master = unseal(prefs.getString("seedMaster", ""));
            if (master == null) master = prefs.getString("seedMasterPlain", null); // device without a usable Keystore
            if (master == null) {
                master = app.s.hub.seed.Crypt.secret();
                String sealed = seal(master);
                if (sealed.isEmpty()) prefs.edit().putString("seedMasterPlain", master).commit(); else prefs.edit().putString("seedMaster", sealed).commit();
            }
            app.s.hub.seed.Ledger ledger = new app.s.hub.seed.Ledger(new java.io.File(ctx.getFilesDir(), "seed/ledger.jsonl"), master, "watch");
            seed = new app.s.hub.seed.Seed(ledger, (system, user) -> {
                Llm l = llm;
                if (l == null || !l.ready()) throw new IllegalStateException(ctx.getString(R.string.hub_need_llm));
                JSONObject reply = l.chat(new JSONArray().put(new JSONObject().put("role", "system").put("content", system)).put(new JSONObject().put("role", "user").put("content", user)), null);
                return reply.optString("content", "");
            });
            return seed;
        }
    }

    private MasterHub(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("s_hub", 0);
        Agent.limitText = c.getString(R.string.hub_limit);
        app.s.hub.Llm.badUrlText = c.getString(R.string.bad_url);
        try {
            JSONObject saved = new JSONObject(prefs.getString("nodes", "{}"));
            for (Iterator<String> it = saved.keys(); it.hasNext(); ) { String k = it.next(); JSONObject n = saved.getJSONObject(k); n.put("online", false).put("busy", false); nodes.put(k, n); }
            JSONArray f = new JSONArray(prefs.getString("feed", "[]"));
            for (int i = 0; i < f.length(); i++) feed.add(f.getJSONObject(i));
            JSONArray t = new JSONArray(prefs.getString("tasks", "[]"));
            for (int i = 0; i < t.length(); i++) { JSONObject x = t.getJSONObject(i); if ("running".equals(x.optString("state"))) x.put("state", "unknown"); tasks.put(x.getString("id"), x); }
        } catch (Exception ignored) {}
        String base = prefs.getString("llmBase", ""), model = prefs.getString("llmModel", "");
        String key = unseal(prefs.getString("llmKey", ""));
        if (!base.isEmpty()) llm = new Llm(base, model, key == null ? "" : key);
    }

    /** Seed answers to a node's seed_* call. */
    void seedCall(JSONObject n, JSONObject m) {
        io.execute(() -> {
            JSONObject out = new JSONObject();
            try {
                out.put("id", m.optString("id"));
                try { out.put("result", seed().call(m.optString("tool"), m.optJSONObject("args") == null ? new JSONObject() : m.getJSONObject("args"))); }
                catch (Exception e) { out.put("error", String.valueOf(e.getMessage())); }
                String text = out.toString();
                if (text.getBytes(StandardCharsets.UTF_8).length > Hub.MAX_BYTES) out = new JSONObject().put("id", m.optString("id")).put("result", new JSONObject().put("clipped", Hub.clip(text, 60000)));
                send(n, Hub.SEED_RESULT, out);
            } catch (JSONException ignored) {}
        });
    }

    // ---------- state & persistence ----------

    synchronized void save() {
        try {
            JSONObject n = new JSONObject();
            for (Map.Entry<String, JSONObject> e : nodes.entrySet()) n.put(e.getKey(), e.getValue());
            JSONArray t = new JSONArray();
            for (JSONObject x : tasks.values()) t.put(x);
            JSONArray f = new JSONArray();
            for (int i = Math.max(0, feed.size() - 120); i < feed.size(); i++) f.put(feed.get(i));
            prefs.edit().putString("nodes", n.toString()).putString("tasks", t.toString()).putString("feed", f.toString()).apply();
        } catch (Exception ignored) {}
    }

    void changed() { save(); Runnable l = listener; if (l != null) main.post(l); }

    synchronized JSONObject state() {
        try {
            JSONArray n = new JSONArray();
            for (JSONObject x : nodes.values()) n.put(publicNode(x));
            JSONArray t = new JSONArray();
            List<JSONObject> ts = new ArrayList<>(tasks.values());
            for (int i = ts.size() - 1; i >= 0 && t.length() < 20; i--) t.put(ts.get(i));
            Llm l = llm;
            return new JSONObject().put("nodes", n).put("tasks", t)
                    .put("ai", new JSONObject().put("ready", l != null && l.ready()).put("model", l == null ? "" : l.model).put("remember", prefs.getBoolean("remember", false)));
        } catch (JSONException e) { return new JSONObject(); }
    }

    static JSONObject publicNode(JSONObject n) throws JSONException {
        JSONObject o = new JSONObject(n.toString());
        o.remove("wear");
        return o;
    }

    synchronized JSONObject node(String ref) {
        if (ref == null) return null;
        JSONObject n = nodes.get(ref);
        if (n != null) return n;
        String r = ref.toLowerCase(Locale.ROOT).trim();
        for (JSONObject x : nodes.values()) if (x.optString("name").toLowerCase(Locale.ROOT).equals(r)) return x;
        for (JSONObject x : nodes.values()) if (x.optString("name").toLowerCase(Locale.ROOT).contains(r) || x.optString("kind").equals(r)
                || (r.matches(".*(" + ctx.getString(R.string.alias_phone) + ").*") && x.optString("kind").equals("phone")) || (r.matches(".*(" + ctx.getString(R.string.alias_pc) + ").*") && x.optString("kind").equals("pc"))) return x;
        return null;
    }

    // ---------- messages ----------

    JSONObject post(String ch, String role, String who, String text, String task) {
        JSONObject m = new JSONObject();
        try {
            m.put("id", UUID.randomUUID().toString().substring(0, 12)).put("ch", ch).put("role", role).put("who", who).put("text", Hub.clip(text, 4000)).put("ts", System.currentTimeMillis());
            if (task != null) m.put("task", task);
        } catch (JSONException ignored) {}
        synchronized (this) { feed.add(m); while (feed.size() > 150) feed.remove(0); }
        broadcast(new JSONArray().put(m));
        changed();
        return m;
    }

    void broadcast(JSONArray msgs) {
        List<JSONObject> targets = new ArrayList<>();
        synchronized (this) { for (JSONObject n : nodes.values()) if ("approved".equals(n.optString("status")) && n.optBoolean("online")) targets.add(n); }
        JSONObject st = state();
        for (JSONObject n : targets) try { send(n, Hub.FEED, new JSONObject().put("state", st).put("msgs", msgs)); } catch (Exception ignored) {}
    }

    void send(JSONObject n, String path, JSONObject body) {
        String wear = n.optString("wear");
        if (wear.isEmpty()) return;
        try { body.put("to", n.getString("id")); } catch (JSONException ignored) {}
        byte[] data = Hub.encode(body);
        io.execute(() -> { try { Tasks.await(Wearable.getMessageClient(ctx).sendMessage(wear, path, data), 8, TimeUnit.SECONDS); } catch (Exception ignored) {} });
    }

    /** Called by NodeService for every /s/hub/* message that reaches the watch. */
    void onMessage(String sourceWearNode, String path, byte[] data) {
        try {
            if (data.length > 200_000) return;
            JSONObject m = new JSONObject(new String(data, StandardCharsets.UTF_8));
            if (Hub.HELLO.equals(path)) { hello(sourceWearNode, m.getJSONObject("node")); return; }
            String from = m.optString("from");
            JSONObject n;
            synchronized (this) { n = nodes.get(from); }
            // A node may only speak through the Wear node it registered from, and only once approved.
            if (n == null || !sourceWearNode.equals(n.optString("wear")) || !"approved".equals(n.optString("status"))) return;
            synchronized (this) { n.put("seen", System.currentTimeMillis()).put("online", true); }
            switch (path) {
                case Hub.RESULT: { CompletableFuture<JSONObject> f = calls.remove(m.optString("id")); if (f != null) f.complete(m); break; }
                case Hub.STATUS: synchronized (this) { if (m.has("battery")) n.put("battery", m.optInt("battery")); n.put("busy", m.optBoolean("busy")); } changed(); break;
                case Hub.PROGRESS: progress(n, m); break;
                case Hub.SAY: say(n, m.optString("ch", "jarvis"), m.optString("text")); break;
                case Hub.SEED: seedCall(n, m); break;
            }
        } catch (Exception ignored) {}
    }

    void hello(String wear, JSONObject info) throws JSONException {
        String id = info.optString("id");
        if (id.isEmpty() || id.length() > 64) return;
        JSONObject n;
        boolean fresh;
        synchronized (this) {
            n = nodes.get(id);
            fresh = n == null;
            if (fresh) { n = new JSONObject().put("id", id).put("status", "pending").put("shareAi", false).put("added", System.currentTimeMillis()); nodes.put(id, n); }
            n.put("name", Hub.clip(info.optString("name", id), 40)).put("kind", info.optString("kind", "node")).put("wear", wear)
                    .put("tools", info.optJSONArray("tools") == null ? new JSONArray() : info.getJSONArray("tools"))
                    .put("mcp", info.optJSONArray("mcp") == null ? new JSONArray() : info.getJSONArray("mcp"))
                    .put("workspace", info.optString("workspace")).put("agent", info.optBoolean("agent", true))
                    .put("online", true).put("seen", System.currentTimeMillis());
            if (info.has("battery")) n.put("battery", info.optInt("battery"));
        }
        if (fresh) post("jarvis", "system", "S", ctx.getString(R.string.hub_node_request, n.optString("name")), null);
        welcome(n);
        changed();
    }

    void welcome(JSONObject n) {
        try {
            JSONObject w = new JSONObject().put("status", n.optString("status")).put("master", "S watch");
            Llm l = llm;
            if ("approved".equals(n.optString("status")) && n.optBoolean("shareAi") && l != null && l.ready()) w.put("llm", l.toJson());
            if ("approved".equals(n.optString("status"))) {
                w.put("seedTools", app.s.hub.seed.Seed.functionSpecs());
                JSONArray recent = new JSONArray();
                synchronized (this) { for (int i = Math.max(0, feed.size() - 60); i < feed.size(); i++) recent.put(feed.get(i)); }
                w.put("state", state()).put("msgs", recent);
            }
            send(n, Hub.WELCOME, w);
        } catch (JSONException ignored) {}
    }

    // ---------- management (watch UI) ----------

    void setStatus(String id, String status) {
        JSONObject n;
        synchronized (this) { n = nodes.get(id); if (n == null) return; try { n.put("status", status); } catch (JSONException ignored) {} }
        welcome(n);
        post("jarvis", "system", "S", ctx.getString(status.equals("approved") ? R.string.hub_node_approved : R.string.hub_node_blocked, n.optString("name")), null);
    }

    void forget(String id) { JSONObject n; synchronized (this) { n = nodes.remove(id); } if (n != null) { try { n.put("status", "blocked"); } catch (JSONException ignored) {} welcome(n); } changed(); }

    void shareAi(String id, boolean on) { JSONObject n; synchronized (this) { n = nodes.get(id); if (n == null) return; try { n.put("shareAi", on); } catch (JSONException ignored) {} } welcome(n); changed(); }

    void setLlm(String base, String model, String key) {
        llm = new Llm(base, model, key);
        SharedPreferences.Editor e = prefs.edit().putString("llmBase", base).putString("llmModel", model);
        if (prefs.getBoolean("remember", false)) e.putString("llmKey", seal(key)); else e.remove("llmKey");
        e.apply();
        List<JSONObject> share = new ArrayList<>();
        synchronized (this) { for (JSONObject n : nodes.values()) if (n.optBoolean("shareAi")) share.add(n); }
        for (JSONObject n : share) welcome(n);
        changed();
    }

    void remember(boolean on) { prefs.edit().putBoolean("remember", on).apply(); Llm l = llm; if (l != null) setLlm(l.base, l.model, l.key); else changed(); }

    // ---------- dispatch ----------

    String sendTask(String ref, String text, String from) throws Exception {
        JSONObject n = node(ref);
        if (n == null) throw new IllegalArgumentException(ctx.getString(R.string.hub_no_node, ref));
        if (!"approved".equals(n.optString("status"))) throw new SecurityException(ctx.getString(R.string.hub_not_approved, n.optString("name")));
        String id = "t" + Long.toString(System.currentTimeMillis(), 36) + Integer.toString(new Random().nextInt(1296), 36);
        JSONObject t = new JSONObject().put("id", id).put("node", n.getString("id")).put("nodeName", n.optString("name")).put("text", Hub.clip(text, 4000))
                .put("from", from).put("state", "running").put("steps", new JSONArray()).put("ts", System.currentTimeMillis());
        synchronized (this) { tasks.put(id, t); while (tasks.size() > 30) tasks.remove(tasks.keySet().iterator().next()); }
        send(n, Hub.TASK, new JSONObject().put("task", new JSONObject().put("id", id).put("text", text).put("from", from)));
        post("node:" + n.getString("id"), "user", from, text, id);
        return id;
    }

    void stop(String ref) {
        JSONObject n = node(ref);
        if (n == null) return;
        try { send(n, Hub.STOP, new JSONObject().put("task", "*")); } catch (JSONException ignored) {}
    }

    JSONObject call(String ref, String tool, JSONObject args, long timeoutMs) throws Exception {
        JSONObject n = node(ref);
        if (n == null) throw new IllegalArgumentException(ctx.getString(R.string.hub_no_node, ref));
        if (!"approved".equals(n.optString("status"))) throw new SecurityException(ctx.getString(R.string.hub_not_approved, n.optString("name")));
        String id = UUID.randomUUID().toString();
        CompletableFuture<JSONObject> f = new CompletableFuture<>();
        calls.put(id, f);
        try {
            send(n, Hub.CALL, new JSONObject().put("id", id).put("tool", tool).put("args", args == null ? new JSONObject() : args));
            JSONObject r = f.get(timeoutMs, TimeUnit.MILLISECONDS);
            r.remove("from"); r.remove("id"); r.remove("to");
            return r;
        } catch (TimeoutException e) {
            throw new java.io.IOException(ctx.getString(R.string.hub_no_reply, n.optString("name")));
        } finally { calls.remove(id); }
    }

    void progress(JSONObject n, JSONObject m) throws JSONException {
        String id = m.optString("task"), kind = m.optString("kind"), text = m.optString("text");
        JSONObject t;
        synchronized (this) {
            t = tasks.get(id);
            if (t == null) { // a task the person started on the node itself
                t = new JSONObject().put("id", id).put("node", n.getString("id")).put("nodeName", n.optString("name")).put("text", m.optString("title", text))
                        .put("from", n.optString("name")).put("state", "running").put("steps", new JSONArray()).put("ts", System.currentTimeMillis());
                tasks.put(id, t);
            }
            JSONArray steps = t.getJSONArray("steps");
            steps.put(new JSONObject().put("kind", kind).put("text", Hub.clip(text, 600)).put("ts", System.currentTimeMillis()));
            while (steps.length() > 30) steps.remove(0);
            if (kind.equals("done") || kind.equals("error") || kind.equals("stopped")) { t.put("state", kind).put("result", Hub.clip(text, 4000)); n.put("busy", false); }
            else n.put("busy", true);
        }
        if (kind.equals("done") || kind.equals("error") || kind.equals("stopped") || kind.equals("ask")) {
            post("node:" + n.getString("id"), "node", n.optString("name"), text, id);
            CompletableFuture<JSONObject> w = taskWaits.remove(id);
            if (w != null && !kind.equals("ask")) w.complete(t);
        } else {
            broadcastProgress(t);
            changed();
        }
    }

    void broadcastProgress(JSONObject t) { broadcast(new JSONArray()); }

    // ---------- Jarvis (master agent) ----------


    JSONArray masterTools() throws JSONException {
        JSONArray a = new JSONArray();
        a.put(Hub.fn("list_nodes", "List registered worker nodes (phone, PC) with status, battery, busy flag, workspace, MCP servers and their direct-control tools.", new JSONObject()));
        a.put(Hub.fn("send_task", "Send a natural-language task to a node. The node runs its own agent (PC: coding agent in its workspace with files, shell and MCP; phone: phone controls). Set wait=true to wait up to 90 s for the result.",
                new JSONObject().put("node", Hub.str("node id or name")).put("task", Hub.str("what the node should do")).put("wait", new JSONObject().put("type", "boolean")), "node", "task"));
        a.put(Hub.fn("node_tool", "Call one direct-control tool on a node, e.g. phone flashlight or alarm. Use list_nodes to see tool names and parameters.",
                new JSONObject().put("node", Hub.str("node id or name")).put("tool", Hub.str("tool name")).put("arguments", new JSONObject().put("type", "object")), "node", "tool"));
        a.put(Hub.fn("task_status", "Get the status, steps and result of a task (latest task of a node when task is omitted).", new JSONObject().put("task", Hub.str("task id")).put("node", Hub.str("node id or name"))));
        a.put(Hub.fn("stop_task", "Stop what a node is doing.", new JSONObject().put("node", Hub.str("node id or name")), "node"));
        JSONArray s = app.s.hub.seed.Seed.functionSpecs();
        for (int i = 0; i < s.length(); i++) a.put(s.get(i));
        return a;
    }

    boolean hasNodes() { synchronized (this) { for (JSONObject n : nodes.values()) if ("approved".equals(n.optString("status"))) return true; } return false; }

    JSONObject runTool(String name, JSONObject args, String from) throws Exception {
        if (app.s.hub.seed.Seed.handles(name)) try { return seed().call(name, args); } catch (Exception e) { return new JSONObject().put("error", String.valueOf(e.getMessage())); }
        switch (name) {
            case "list_nodes": {
                JSONArray out = new JSONArray();
                synchronized (this) {
                    for (JSONObject n : nodes.values()) {
                        JSONObject o = new JSONObject().put("id", n.optString("id")).put("name", n.optString("name")).put("kind", n.optString("kind"))
                                .put("status", n.optString("status")).put("online", n.optBoolean("online")).put("busy", n.optBoolean("busy"))
                                .put("workspace", n.optString("workspace")).put("mcp", n.optJSONArray("mcp"));
                        if (n.has("battery")) o.put("battery", n.optInt("battery"));
                        JSONArray tools = new JSONArray(), src = n.optJSONArray("tools");
                        for (int i = 0; src != null && i < src.length(); i++) { JSONObject t = src.getJSONObject(i); tools.put(new JSONObject().put("name", t.optString("name")).put("description", Hub.clip(t.optString("description"), 120)).put("parameters", t.optJSONObject("parameters"))); }
                        out.put(o.put("tools", tools));
                    }
                }
                return new JSONObject().put("nodes", out);
            }
            case "send_task": {
                String id = sendTask(args.getString("node"), args.getString("task"), from);
                if (!args.optBoolean("wait")) return new JSONObject().put("task", id).put("status", "sent");
                CompletableFuture<JSONObject> f = new CompletableFuture<>();
                taskWaits.put(id, f);
                try { JSONObject t = f.get(90, TimeUnit.SECONDS); return new JSONObject().put("task", id).put("state", t.optString("state")).put("result", t.optString("result")); }
                catch (TimeoutException e) { return new JSONObject().put("task", id).put("state", "running").put("note", "still running; check later with task_status"); }
                finally { taskWaits.remove(id); }
            }
            case "node_tool": return call(args.getString("node"), args.getString("tool"), args.optJSONObject("arguments"), 20000);
            case "task_status": {
                synchronized (this) {
                    JSONObject t = tasks.get(args.optString("task"));
                    if (t == null) { JSONObject n = node(args.optString("node")); for (JSONObject x : tasks.values()) if (n == null || x.optString("node").equals(n.optString("id"))) t = x; }
                    return t == null ? new JSONObject().put("error", "no task") : new JSONObject(t.toString());
                }
            }
            case "stop_task": stop(args.getString("node")); return new JSONObject().put("status", "stop sent");
        }
        throw new IllegalArgumentException("unsupported tool " + name);
    }

    /** Text typed on a phone/PC: #jarvis goes to the master agent, a node channel becomes a task for that node. */
    void say(JSONObject from, String ch, String text) {
        if (text.trim().isEmpty()) return;
        String who = from.optString("name");
        if (ch.startsWith("node:")) {
            try { sendTask(ch.substring(5), text, who); } catch (Exception e) { post(ch, "system", "S", String.valueOf(e.getMessage()), null); }
            return;
        }
        post("jarvis", "user", who, text, null);
        work.execute(() -> {
            try { post("jarvis", "bot", ctx.getString(R.string.hub_jarvis), ask(text, who, null), null); }
            catch (Exception e) { post("jarvis", "system", "S", ctx.getString(R.string.hub_jarvis_error, String.valueOf(e.getMessage())), null); }
        });
    }

    /** Master agent turn. Blocking; call from a worker thread. */
    String ask(String text, String from, Agent.Progress p) throws Exception {
        Llm l = llm;
        if (l == null || !l.ready()) throw new IllegalStateException(ctx.getString(R.string.hub_need_llm));
        JSONArray hist = new JSONArray();
        synchronized (jarvisHistory) { for (int i = Math.max(0, jarvisHistory.length() - 12); i < jarvisHistory.length(); i++) hist.put(jarvisHistory.get(i)); }
        String answer = Agent.run(l::chat, ctx.getString(R.string.jarvis_system), hist, text, new Agent.Tools() {
            public JSONArray specs() throws Exception { return masterTools(); }
            public JSONObject run(String name, JSONObject args) throws Exception { return runTool(name, args, from); }
        }, p, 6);
        synchronized (jarvisHistory) {
            jarvisHistory.put(new JSONObject().put("role", "user").put("content", text)).put(new JSONObject().put("role", "assistant").put("content", answer));
            while (jarvisHistory.length() > 24) jarvisHistory.remove(0);
        }
        return answer;
    }

    // ---------- optional encrypted key storage (Android Keystore) ----------

    static SecretKey keystoreKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias("s_hub_llm")) return ((KeyStore.SecretKeyEntry) ks.getEntry("s_hub_llm", null)).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("s_hub_llm", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }

    static String seal(String s) {
        if (s == null || s.isEmpty()) return "";
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, keystoreKey());
            byte[] iv = c.getIV(), ct = c.doFinal(s.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
    }

    static String unseal(String s) {
        if (s == null || !s.contains(":")) return null;
        try {
            String[] p = s.split(":");
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, keystoreKey(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }
}
