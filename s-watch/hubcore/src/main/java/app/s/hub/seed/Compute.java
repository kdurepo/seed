package app.s.hub.seed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** compute.js: bounded SAT ("cnf") with witness check, optional RR engine cross-checked by the core solver; verify. */
final class Compute {
    private Compute() {}

    static List<int[]> clauses(Object cs, int n, String error) {
        if (!(cs instanceof JSONArray)) throw new IllegalArgumentException(error);
        JSONArray a = (JSONArray) cs; List<int[]> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            Object c = a.opt(i);
            if (!(c instanceof JSONArray) || ((JSONArray) c).length() > 128) throw new IllegalArgumentException(error);
            JSONArray ca = (JSONArray) c; int[] lits = new int[ca.length()];
            for (int k = 0; k < ca.length(); k++) { Object l = ca.opt(k); if (!Js.isInt(l) || Js.intv(l) == 0 || Math.abs(((Number) l).doubleValue()) > n) throw new IllegalArgumentException(error); lits[k] = Js.intv(l); }
            out.add(lits);
        }
        return out;
    }

    static JSONObject execute(JSONObject a) throws Exception {
        if (a == null || Js.stringify(a).length() > 262144) throw new IllegalArgumentException("Invalid input or input too large");
        JSONObject p = a.optJSONObject("problem"); if (p == null) p = new JSONObject();
        Object k = a.opt("kind"); long start = System.currentTimeMillis();
        JSONObject r; String engine;
        if (!"cnf".equals(k)) throw new IllegalArgumentException("unsupported core operation");
        String bad = "CNF requires n 0..128 and valid signed literal arrays";
        Object nv = p.opt("n");
        if (!Js.isInt(nv) || ((Number) nv).doubleValue() < 0 || ((Number) nv).doubleValue() > 128 || !(p.opt("clauses") instanceof JSONArray) || p.getJSONArray("clauses").length() > 2048) throw new IllegalArgumentException(bad);
        int n = Js.intv(nv);
        List<int[]> clauses = clauses(p.get("clauses"), n, bad);
        Object as = p.opt("assumptions"); if (as == null) as = new JSONArray();
        if (!(as instanceof JSONArray) || ((JSONArray) as).length() > 128) throw new IllegalArgumentException("Invalid assumptions");
        for (int i = 0; i < ((JSONArray) as).length(); i++) { Object l = ((JSONArray) as).opt(i); if (!Js.isInt(l) || Js.intv(l) == 0 || Math.abs(((Number) l).doubleValue()) > n) throw new IllegalArgumentException("Invalid assumptions"); clauses.add(new int[]{Js.intv(l)}); }
        if (n == 0) {
            boolean empty = false; for (int[] c : clauses) if (c.length == 0) empty = true;
            r = new JSONObject().put("status", empty ? "unsat" : "sat").put("assignment", new JSONArray()).put("metrics", new JSONObject().put("branches", 0)); engine = "empty-domain";
        } else if ("rr".equals(p.opt("engine"))) {
            if (n > 16 || clauses.size() > 256) throw new IllegalArgumentException("RR research engine limited to 16 variables and 256 clauses");
            Rr.Out o = Rr.solve(clauses);
            JSONArray model = new JSONArray(); for (int i = 0; i < n; i++) { Boolean b = o.model.get(i + 1); model.put(b != null && b); }
            r = new JSONObject().put("status", o.sat ? "sat" : "unsat").put("assignment", model).put("ops", o.ops).put("stage", o.stage);
            JSONObject ref = Sat.solve(n, clauses, 100000);
            if ("unknown".equals(ref.getString("status")) || !ref.getString("status").equals(r.getString("status")))
                r = new JSONObject().put("status", "unknown").put("reason", "RR verdict not independently confirmed").put("candidate", r).put("reference", ref);
            engine = "RR + Core SAT cross-check";
        } else {
            Object lim = a.opt("limit");
            r = Sat.solve(n, clauses, Math.max(1, Math.min(100000, Js.isInt(lim) ? Js.intv(lim) : 20000))); engine = "Core SAT bounded SAT";
        }
        if ("sat".equals(r.getString("status"))) {
            JSONArray m = r.getJSONArray("assignment"); boolean ok = true;
            for (int[] c : clauses) { boolean any = false; for (int l : c) if (m.optBoolean(Math.abs(l) - 1) == (l > 0)) { any = true; break; } if (!any) { ok = false; break; } }
            r.put("witnessVerified", ok); if (!ok) r.put("status", "unknown");
        }
        return new JSONObject().put("kind", k).put("engine", engine).put("status", r.optString("status", "computed")).put("elapsed_ms", System.currentTimeMillis() - start).put("result", r);
    }

    static boolean truthy(Object v) { if (v instanceof Boolean) return (Boolean) v; if (v instanceof Number) return ((Number) v).doubleValue() != 0; return false; }

    static JSONObject verify(JSONObject a) throws Exception {
        Object k = a.opt("kind");
        if ("hash".equals(k)) { if (!a.has("payload")) throw new IllegalArgumentException("JSON value required"); return new JSONObject().put("valid", Js.hash(a.opt("payload")).equals(a.opt("expected"))); }
        if ("cnf".equals(k)) {
            JSONObject p = a.optJSONObject("problem"); if (p == null) p = new JSONObject();
            Object nv = p.opt("n"), m = a.opt("assignment");
            if (!Js.isInt(nv) || Js.intv(nv) < 0 || Js.intv(nv) > 128 || !(p.opt("clauses") instanceof JSONArray) || !(m instanceof JSONArray) || ((JSONArray) m).length() != Js.intv(nv)) throw new IllegalArgumentException("Invalid witness");
            JSONArray ma = (JSONArray) m;
            for (int i = 0; i < ma.length(); i++) { Object v = ma.opt(i); if (!(v instanceof Boolean) && !(v instanceof Number && (((Number) v).doubleValue() == 0 || ((Number) v).doubleValue() == 1))) throw new IllegalArgumentException("Invalid witness"); }
            int n = Js.intv(nv);
            JSONArray cs = p.getJSONArray("clauses");
            for (int i = 0; i < cs.length(); i++) { Object c = cs.opt(i); if (!(c instanceof JSONArray)) throw new IllegalArgumentException("Invalid witness"); JSONArray ca = (JSONArray) c; for (int j = 0; j < ca.length(); j++) { Object l = ca.opt(j); if (!Js.isInt(l) || Js.intv(l) == 0 || Math.abs(Js.intv(l)) > n) throw new IllegalArgumentException("Invalid witness"); } }
            JSONArray badList = new JSONArray();
            for (int i = 0; i < cs.length(); i++) { JSONArray c = cs.getJSONArray(i); boolean any = false; for (int j = 0; j < c.length(); j++) { int l = c.getInt(j); if (truthy(ma.opt(Math.abs(l) - 1)) == (l > 0)) { any = true; break; } } if (!any) badList.put(i); }
            return new JSONObject().put("valid", badList.length() == 0).put("failedClauses", badList);
        }
        return new JSONObject().put("status", "unsupported").put("reason", "A formal proof requires an external trusted checker");
    }
}
