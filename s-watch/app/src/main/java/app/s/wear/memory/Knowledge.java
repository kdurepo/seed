package app.s.wear.memory;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Knowledge nodes: physics laws, learning methods and maths kept as JSON specs, never as code paths.
 * Built-in nodes ship in res/raw/knowledge.json; Jarvis adds new ones at run time (files/knowledge.json).
 */
public final class Knowledge {
    private final File userFile;
    private final List<JSONObject> nodes = new ArrayList<>();

    public Knowledge(Context c) {
        userFile = new File(c.getFilesDir(), "knowledge.json");
        try (InputStream in = c.getResources().openRawResource(app.s.wear.R.raw.knowledge)) { addAll(new JSONArray(read(in)), true); } catch (Exception ignored) {}
        try { if (userFile.exists()) addAll(new JSONArray(new String(Files.readAllBytes(userFile.toPath()), StandardCharsets.UTF_8)), false); } catch (Exception ignored) {}
    }

    /** For JVM tests. */
    public Knowledge(JSONArray builtIn, File userFile) {
        this.userFile = userFile;
        try { addAll(builtIn, true); } catch (Exception ignored) {}
        try { if (userFile != null && userFile.exists()) addAll(new JSONArray(new String(Files.readAllBytes(userFile.toPath()), StandardCharsets.UTF_8)), false); } catch (Exception ignored) {}
    }

    static String read(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        return out.toString("UTF-8");
    }

    private void addAll(JSONArray a, boolean builtIn) throws Exception {
        for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); o.put("source", builtIn ? "built-in" : "learned"); put(o); }
    }

    private void put(JSONObject o) {
        String name = o.optString("name");
        for (int i = 0; i < nodes.size(); i++) if (nodes.get(i).optString("name").equalsIgnoreCase(name)) { nodes.set(i, o); return; }
        nodes.add(o);
    }

    public synchronized JSONArray list() throws Exception {
        JSONArray out = new JSONArray();
        for (JSONObject o : nodes) out.put(new JSONObject().put("name", o.optString("name")).put("category", o.optString("category")));
        return out;
    }

    /** Ranks nodes by how many query words appear anywhere in the spec. */
    public synchronized JSONArray search(String query, int limit) throws Exception {
        String[] words = query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
        List<Object[]> scored = new ArrayList<>();
        for (JSONObject o : nodes) {
            String text = o.toString().toLowerCase(Locale.ROOT);
            int s = 0;
            for (String w0 : words) {
                // Korean words carry particles (위성으로, 주변의): also try the stem without the last one or two letters.
                String w = w0;
                for (int cut = 0; cut <= 2 && w0.length() - cut >= 2; cut++) { String t = w0.substring(0, w0.length() - cut); if (text.contains(t)) { w = t; break; } }
                if (w.length() > 1 && text.contains(w)) s += o.optString("name").toLowerCase(Locale.ROOT).contains(w) ? 3 : 1;
            }
            if (s > 0) scored.add(new Object[]{s, o});
        }
        Collections.sort(scored, (a, b) -> (Integer) b[0] - (Integer) a[0]);
        JSONArray out = new JSONArray();
        for (int i = 0; i < Math.min(limit, scored.size()); i++) out.put(scored.get(i)[1]);
        if (out.length() == 0) for (JSONObject o : nodes) if (out.length() < limit) out.put(o);
        return out;
    }

    /** Adds or replaces a node. A node needs a name and a category; everything else is free-form spec. */
    public synchronized JSONObject add(JSONObject node) throws Exception {
        if (node.optString("name").trim().isEmpty() || node.optString("category").trim().isEmpty()) throw new IllegalArgumentException("node needs name and category");
        if (node.toString().length() > 8000) throw new IllegalArgumentException("node too large");
        JSONObject n = new JSONObject(node.toString());
        String ref = n.optString("source");
        if (!ref.isEmpty() && !"learned".equals(ref) && !n.has("ref")) n.put("ref", ref);
        n.put("source", "learned");
        put(n);
        JSONArray learned = new JSONArray();
        for (JSONObject o : nodes) if ("learned".equals(o.optString("source"))) learned.put(o);
        if (userFile != null) Files.write(userFile.toPath(), learned.toString().getBytes(StandardCharsets.UTF_8));
        return new JSONObject().put("saved", n.optString("name")).put("total", nodes.size());
    }

    public synchronized int size() { return nodes.size(); }
}
