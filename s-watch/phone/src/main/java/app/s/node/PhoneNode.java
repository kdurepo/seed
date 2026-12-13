package app.s.node;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import app.s.hub.Agent;
import app.s.hub.Hub;
import app.s.hub.Llm;
import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.Wearable;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/**
 * The phone as a worker node. It registers with the master watch, runs tasks the watch sends with its own
 * agent and phone tools, answers direct control calls, and relays PCs on the local network to the watch.
 */
final class PhoneNode {
    private static PhoneNode instance;
    static synchronized PhoneNode get(Context c) { if (instance == null) instance = new PhoneNode(c.getApplicationContext()); return instance; }

    final Context ctx;
    final SharedPreferences prefs;
    final String id;
    final PhoneTools tools;
    final GatewayServer gateway;
    final ExecutorService io = Executors.newCachedThreadPool(), agentPool = Executors.newSingleThreadExecutor();
    final Handler main = new Handler(Looper.getMainLooper());
    final ArrayList<JSONObject> msgs = new ArrayList<>();
    volatile JSONObject master = new JSONObject();
    volatile String status = "offline", watchNode = "";
    volatile Llm shared;
    /** seed_* tools the watch master offers (embedded Seed memory, skills, charts); empty until approved. */
    volatile JSONArray seedTools = new JSONArray();
    final ConcurrentHashMap<String, CompletableFuture<JSONObject>> seedWaits = new ConcurrentHashMap<>();

    /** Calls a Seed tool on the watch and waits for its answer. */
    JSONObject seedCall(String tool, JSONObject args) throws Exception {
        if (!"approved".equals(status) || watchNode.isEmpty()) throw new IllegalStateException(ctx.getString(R.string.seed_needs_watch));
        String cid = "s" + System.nanoTime();
        CompletableFuture<JSONObject> f = new CompletableFuture<>();
        seedWaits.put(cid, f);
        try {
            toWatch(Hub.SEED, new JSONObject().put("id", cid).put("tool", tool).put("args", args));
            JSONObject r = f.get(60, TimeUnit.SECONDS);
            if (r.has("error")) return new JSONObject().put("error", r.optString("error"));
            JSONObject res = r.optJSONObject("result");
            return res == null ? new JSONObject() : res;
        } finally { seedWaits.remove(cid); }
    }
    volatile Thread running;
    volatile String runningTask;
    volatile Runnable listener;

    private PhoneNode(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("s_phone_node", 0);
        app.s.hub.Agent.limitText = c.getString(R.string.limit);
        app.s.hub.Llm.badUrlText = c.getString(R.string.bad_url);
        String i = prefs.getString("id", "");
        if (i.isEmpty()) { i = "phone-" + UUID.randomUUID().toString().substring(0, 6); prefs.edit().putString("id", i).apply(); }
        id = i;
        tools = new PhoneTools(c);
        gateway = new GatewayServer(this);
        try {
            JSONArray m = new JSONArray(prefs.getString("msgs", "[]"));
            for (int k = 0; k < m.length(); k++) msgs.add(m.getJSONObject(k));
            master = new JSONObject(prefs.getString("master", "{}"));
        } catch (Exception ignored) {}
    }

    String name() { return prefs.getString("name", Build.MODEL); }

    Llm llm() {
        Llm s = shared;
        if (s != null && s.ready()) return s;
        Llm l = new Llm(prefs.getString("base", ""), prefs.getString("model", ""), prefs.getString("key", ""));
        return l.ready() ? l : null;
    }

    JSONObject state() {
        try {
            JSONArray m = new JSONArray();
            synchronized (msgs) { for (JSONObject x : msgs) m.put(x); }
            Llm s = shared;
            return new JSONObject()
                    .put("self", new JSONObject().put("id", id).put("name", name()).put("kind", "phone").put("status", status)
                            .put("llm", s != null && s.ready() ? "shared" : llm() != null ? "local" : "none")
                            .put("busy", running != null).put("base", prefs.getString("base", "")).put("model", prefs.getString("model", "")))
                    .put("master", master).put("msgs", m).put("gateway", gateway.state()).put("approvals", new JSONArray());
        } catch (JSONException e) { return new JSONObject(); }
    }

    void changed() {
        try {
            JSONArray m = new JSONArray();
            synchronized (msgs) { for (int i = Math.max(0, msgs.size() - 150); i < msgs.size(); i++) m.put(msgs.get(i)); }
            prefs.edit().putString("msgs", m.toString()).putString("master", master.toString()).apply();
        } catch (Exception ignored) {}
        Runnable l = listener;
        if (l != null) main.post(l);
    }

    void addMsgs(JSONArray a) {
        if (a == null) return;
        synchronized (msgs) {
            HashSet<String> seen = new HashSet<>();
            for (JSONObject x : msgs) seen.add(x.optString("id"));
            for (int i = 0; i < a.length(); i++) { JSONObject x = a.optJSONObject(i); if (x != null && seen.add(x.optString("id"))) msgs.add(x); }
            while (msgs.size() > 200) msgs.remove(0);
        }
    }

    void local(String ch, String role, String who, String text) {
        try { addMsgs(new JSONArray().put(new JSONObject().put("id", "l" + System.nanoTime()).put("ch", ch).put("role", role).put("who", who).put("text", text).put("ts", System.currentTimeMillis()))); } catch (JSONException ignored) {}
        changed();
    }

    // ---------- talking to the watch ----------

    JSONObject helloInfo() throws JSONException {
        return new JSONObject().put("id", id).put("name", name()).put("kind", "phone").put("agent", true).put("tools", tools.specsForWatch()).put("battery", tools.battery());
    }

    /** Find the watch and register. Safe to call often. */
    void hello() {
        io.execute(() -> {
            try {
                List<Node> nodes = Tasks.await(Wearable.getNodeClient(ctx).getConnectedNodes(), 8, TimeUnit.SECONDS);
                if (nodes.isEmpty()) { status = "offline"; changed(); return; }
                byte[] data = Hub.encode(new JSONObject().put("node", helloInfo()));
                for (Node n : nodes) Tasks.await(Wearable.getMessageClient(ctx).sendMessage(n.getId(), Hub.HELLO, data), 8, TimeUnit.SECONDS);
                if (status.equals("offline")) status = "pending";
                changed();
            } catch (Exception e) { status = "offline"; changed(); }
        });
    }

    void toWatch(String path, JSONObject body) {
        String w = watchNode;
        if (w.isEmpty()) return;
        try { if (!body.has("from")) body.put("from", id); } catch (JSONException ignored) {}
        byte[] data = Hub.encode(body);
        io.execute(() -> { try { Tasks.await(Wearable.getMessageClient(ctx).sendMessage(w, path, data), 8, TimeUnit.SECONDS); } catch (Exception ignored) {} });
    }

    /** Relay a message that a PC sent through the gateway. */
    void relayToWatch(String path, byte[] data) {
        String w = watchNode;
        io.execute(() -> {
            try {
                String target = w;
                if (target.isEmpty()) { List<Node> nodes = Tasks.await(Wearable.getNodeClient(ctx).getConnectedNodes(), 8, TimeUnit.SECONDS); if (nodes.isEmpty()) return; target = nodes.get(0).getId(); }
                Tasks.await(Wearable.getMessageClient(ctx).sendMessage(target, path, data), 8, TimeUnit.SECONDS);
            } catch (Exception ignored) {}
        });
    }

    void onWatch(String source, String path, byte[] data) {
        try {
            JSONObject m = new JSONObject(new String(data, StandardCharsets.UTF_8));
            String to = m.optString("to");
            if (!to.isEmpty() && !to.equals(id)) { gateway.forward(to, path, m); return; } // for a PC behind this phone
            watchNode = source;
            switch (path) {
                case Hub.WELCOME:
                    status = m.optString("status", "pending");
                    shared = "approved".equals(status) && m.has("llm") ? Llm.from(m.optJSONObject("llm")) : null;
                    seedTools = "approved".equals(status) && m.optJSONArray("seedTools") != null ? m.getJSONArray("seedTools") : new JSONArray();
                    if (m.has("state")) master = m.getJSONObject("state");
                    addMsgs(m.optJSONArray("msgs"));
                    if ("blocked".equals(status)) stopTask();
                    changed();
                    break;
                case Hub.FEED:
                    if (m.has("state")) master = m.getJSONObject("state");
                    addMsgs(m.optJSONArray("msgs"));
                    changed();
                    break;
                case Hub.CALL: {
                    String callId = m.optString("id");
                    JSONObject out;
                    try { out = tools.run(m.optString("tool"), m.optJSONObject("args") == null ? new JSONObject() : m.getJSONObject("args")); }
                    catch (Exception e) { out = new JSONObject().put("error", String.valueOf(e.getMessage())); }
                    toWatch(Hub.RESULT, out.put("id", callId));
                    break;
                }
                case Hub.TASK: runTask(m.getJSONObject("task"), true); break;
                case Hub.STOP: stopTask(); break;
                case Hub.SEED_RESULT: { CompletableFuture<JSONObject> f = seedWaits.get(m.optString("id")); if (f != null) f.complete(m); break; }
            }
        } catch (Exception ignored) {}
    }

    // ---------- the node's own agent ----------


    void runTask(JSONObject task, boolean fromWatch) {
        String tid = task.optString("id", "p" + System.currentTimeMillis());
        String text = task.optString("text");
        if (running != null) { progress(tid, "error", ctx.getString(R.string.busy_other), text); return; }
        Llm l = llm();
        if (l == null) { progress(tid, "error", ctx.getString(R.string.no_ai), text); return; }
        agentPool.execute(() -> {
            running = Thread.currentThread();
            runningTask = tid;
            changed();
            progress(tid, "start", text, text);
            try {
                String answer = Agent.run(l::chat, ctx.getString(R.string.node_system), null, text, new Agent.Tools() {
                    public JSONArray specs() throws Exception { JSONArray a = tools.specs(), s = seedTools; for (int i = 0; i < s.length(); i++) a.put(s.get(i)); return a; }
                    public JSONObject run(String name, JSONObject args) throws Exception { return app.s.hub.seed.Seed.handles(name) ? seedCall(name, args) : tools.run(name, args); }
                }, (k, t) -> progress(tid, k, t, text), 8);
                progress(tid, "done", answer.isEmpty() ? ctx.getString(R.string.done_default) : answer, text);
            } catch (InterruptedException e) {
                progress(tid, "stopped", ctx.getString(R.string.stopped), text);
            } catch (Exception e) {
                progress(tid, Thread.currentThread().isInterrupted() ? "stopped" : "error", String.valueOf(e.getMessage()), text);
            } finally { running = null; runningTask = null; Thread.interrupted(); changed(); }
        });
    }

    void progress(String tid, String kind, String text, String title) {
        try { toWatch(Hub.PROGRESS, new JSONObject().put("task", tid).put("kind", kind).put("text", Hub.clip(text, 3000)).put("title", Hub.clip(title, 200))); } catch (JSONException ignored) {}
        if (!"approved".equals(status) && (kind.equals("done") || kind.equals("error"))) local("node:" + id, "node", name(), text);
    }

    void stopTask() { Thread t = running; if (t != null) Llm.cancel(t); }

    /** The person typed in the phone UI. */
    void say(String ch, String text) {
        if (text.trim().isEmpty()) return;
        if ("approved".equals(status)) { try { toWatch(Hub.SAY, new JSONObject().put("ch", ch).put("text", text)); } catch (JSONException ignored) {} return; }
        // Watch not reachable: the phone can still work on its own channel.
        local(ch, "user", name(), text);
        if (ch.equals("node:" + id)) { try { runTask(new JSONObject().put("text", text), false); } catch (JSONException ignored) {} }
        else local(ch, "system", "S", ctx.getString(R.string.no_master));
    }

    void setLlm(String base, String model, String key) throws Exception {
        String b = base.trim().isEmpty() ? "" : Llm.validate(base);
        prefs.edit().putString("base", b).putString("model", model.trim()).putString("key", key).apply();
        changed();
    }

    void rename(String n) { if (!n.trim().isEmpty()) { prefs.edit().putString("name", Hub.clip(n.trim(), 40)).apply(); hello(); } }
}
