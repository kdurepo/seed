package app.s.hub.seed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * memory.js Store for one owner on one device: an append-only, hash-linked ledger of AES-GCM sealed nodes.
 * node id = sha256(canonical({seq, prev, kind, box})); box = seal(HKDF(master, owner), {value, links}, "owner:seq:prev:kind").
 * Persisted as one JSON line per node (file may be null for an in-memory ledger). Accounts, quotas and billing of the
 * hosted server are not needed on a personal device and are left out.
 */
public final class Ledger {
    static final Pattern KIND = Pattern.compile("^[a-z_]{1,32}$");
    public final String owner;
    private final String master;
    private final byte[] key;
    private final File file;
    private final List<JSONObject> rows = new ArrayList<>();
    private final Map<String, JSONObject> byId = new HashMap<>();

    public Ledger(File file, String masterHex, String owner) throws Exception {
        if (masterHex == null || !masterHex.matches("(?i)^[a-f0-9]{64}$")) throw new IllegalArgumentException("MASTER_KEY must be 32-byte hex");
        this.file = file; this.master = masterHex.toLowerCase(); this.owner = owner; this.key = Crypt.derive(this.master, owner);
        if (file != null && file.exists())
            for (String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\n"))
                if (!line.trim().isEmpty()) { JSONObject r = new JSONObject(line); rows.add(r); byId.put(r.getString("id"), r); }
    }

    public static Ledger memory(String masterHex, String owner) throws Exception { return new Ledger(null, masterHex, owner); }

    public synchronized int size() { return rows.size(); }

    public synchronized JSONObject append(String kind, Object value, JSONArray links) throws Exception {
        if (kind == null || !KIND.matcher(kind).matches() || links == null || links.length() > 32 || Js.stringify(value).length() > 262144) throw new IllegalArgumentException("node limits");
        for (int i = 0; i < links.length(); i++) if (!byId.containsKey(links.optString(i, "\u0000"))) throw new IllegalArgumentException("unknown node link");
        int seq = rows.size() + 1;
        String prev = rows.isEmpty() ? "" : rows.get(rows.size() - 1).getString("id");
        JSONObject box = Crypt.seal(key, new JSONObject().put("value", value == null ? JSONObject.NULL : value).put("links", links), owner + ":" + seq + ":" + prev + ":" + kind);
        String id = Js.hash(new JSONObject().put("seq", seq).put("prev", prev).put("kind", kind).put("box", box));
        JSONObject row = new JSONObject().put("seq", seq).put("id", id).put("prev", prev).put("kind", kind).put("box", box);
        if (file != null) {
            File dir = file.getAbsoluteFile().getParentFile(); if (dir != null) dir.mkdirs();
            try (FileOutputStream out = new FileOutputStream(file, true)) { out.write((row.toString() + "\n").getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
        }
        rows.add(row); byId.put(id, row);
        return new JSONObject().put("id", id).put("seq", seq).put("prev", prev).put("kind", kind).put("links", links);
    }

    JSONObject decode(JSONObject r) throws Exception {
        JSONObject box = r.getJSONObject("box");
        if (!Js.hash(new JSONObject().put("seq", r.getInt("seq")).put("prev", r.getString("prev")).put("kind", r.getString("kind")).put("box", box)).equals(r.getString("id")))
            throw new IllegalStateException("node integrity failure");
        Object o = Crypt.open(key, box, owner + ":" + r.getInt("seq") + ":" + r.getString("prev") + ":" + r.getString("kind"));
        JSONObject out = new JSONObject().put("id", r.getString("id")).put("seq", r.getInt("seq")).put("prev", r.getString("prev")).put("kind", r.getString("kind"));
        if (o instanceof JSONObject) for (String k : Js.keys((JSONObject) o)) out.put(k, ((JSONObject) o).get(k));
        return out;
    }

    public synchronized JSONObject get(String id) throws Exception { JSONObject r = byId.get(id); return r == null ? null : decode(r); }

    public synchronized List<JSONObject> recall(String query, int limit, String kind) throws Exception {
        String q = (query == null ? "" : query).toLowerCase(); if (q.length() > 500) q = q.substring(0, 500);
        List<String> terms = new ArrayList<>(); for (String t : q.split("\\s+")) if (!t.isEmpty()) terms.add(t);
        List<JSONObject> recent = new ArrayList<>();
        for (int i = rows.size() - 1; i >= 0 && recent.size() < 200; i--) if (rows.get(i).getString("kind").equals(kind)) recent.add(decode(rows.get(i)));
        List<Object[]> scored = new ArrayList<>();
        for (JSONObject r : recent) {
            String text = Js.stringify(r.opt("value")).toLowerCase(); int score = 0;
            for (String t : terms) if (text.contains(t)) score++;
            if (terms.isEmpty() || score > 0) scored.add(new Object[]{r, score});
        }
        scored.sort((a, b) -> (int) b[1] != (int) a[1] ? (int) b[1] - (int) a[1] : ((JSONObject) b[0]).getInt("seq") - ((JSONObject) a[0]).getInt("seq"));
        List<JSONObject> out = new ArrayList<>();
        int n = Math.min(30, Math.max(1, limit));
        for (int i = 0; i < Math.min(n, scored.size()); i++) out.add((JSONObject) scored.get(i)[0]);
        return out;
    }

    public synchronized JSONObject verify() throws Exception {
        String prev = ""; int seq = 0;
        for (JSONObject r : rows) {
            seq++;
            if (!r.getString("prev").equals(prev) || r.getInt("seq") != seq) return new JSONObject().put("valid", false).put("seq", seq);
            try { decode(r); } catch (Exception e) { return new JSONObject().put("valid", false).put("seq", seq); }
            prev = r.getString("id");
        }
        return new JSONObject().put("valid", true).put("count", seq).put("head", prev);
    }

    // ---- seed.js: backup with a fresh random seed, restore into an empty ledger (ids are remapped) ----

    public synchronized JSONObject backup() throws Exception {
        if (rows.size() > 5000) throw new IllegalStateException("backup limit");
        String seed = Crypt.secret();
        JSONArray nodes = new JSONArray(); for (JSONObject r : rows) nodes.put(decode(r));
        JSONObject payload = new JSONObject().put("version", 1).put("owner", owner).put("nodes", nodes);
        return new JSONObject().put("seed", seed).put("backup", Crypt.seal(Crypt.derive(seed, owner), payload, "backup:" + owner));
    }

    public static JSONObject inspectBackup(String owner, String seed, JSONObject box) throws Exception {
        if (seed == null || !seed.matches("^[a-f0-9]{64}$")) throw new IllegalArgumentException("invalid seed");
        Object o = Crypt.open(Crypt.derive(seed, owner), box, "backup:" + owner);
        if (!(o instanceof JSONObject)) throw new IllegalArgumentException("backup identity mismatch");
        JSONObject p = (JSONObject) o;
        if (!owner.equals(p.opt("owner")) || !(p.opt("version") instanceof Number) || p.getInt("version") != 1 || !(p.opt("nodes") instanceof JSONArray)) throw new IllegalArgumentException("backup identity mismatch");
        return new JSONObject().put("count", p.getJSONArray("nodes").length()).put("digest", Js.hash(p)).put("nodes", p.getJSONArray("nodes"));
    }

    public synchronized JSONObject restore(String seed, JSONObject box) throws Exception {
        JSONObject p = inspectBackup(owner, seed, box);
        if (!rows.isEmpty()) throw new IllegalStateException("restore requires empty account ledger");
        JSONArray nodes = p.getJSONArray("nodes");
        // validate the whole chain first so a bad backup leaves the ledger empty
        Map<String, Integer> seen = new HashMap<>();
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.getJSONObject(i);
            if (n.optInt("seq") != i + 1 || !n.optString("prev").equals(i == 0 ? "" : nodes.getJSONObject(i - 1).optString("id")) || seen.containsKey(n.optString("id"))) throw new IllegalArgumentException("backup chain invalid");
            JSONArray l = n.optJSONArray("links"); for (int k = 0; l != null && k < l.length(); k++) if (!seen.containsKey(l.optString(k))) throw new IllegalArgumentException("backup link invalid");
            seen.put(n.optString("id"), i);
        }
        Map<String, String> ids = new HashMap<>();
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.getJSONObject(i); JSONArray l = n.optJSONArray("links"), links = new JSONArray();
            for (int k = 0; l != null && k < l.length(); k++) links.put(ids.get(l.getString(k)));
            ids.put(n.getString("id"), append(n.getString("kind"), n.opt("value"), links).getString("id"));
        }
        return new JSONObject().put("restored", ids.size()).put("originalDigest", p.getString("digest")).put("remappedIds", true);
    }
}
