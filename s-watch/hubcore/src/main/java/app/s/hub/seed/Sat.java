package app.s.hub.seed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** sat.js: bounded DPLL with unit propagation (n ≤ 128, ≤ 2048 clauses, step budget ≤ 100000). */
final class Sat {
    private Sat() {}
    private int steps, branches, propagations, budget;
    private List<int[]> cs;

    static JSONObject solve(int n, List<int[]> clauses, int budget) throws Exception {
        if (n < 1 || n > 128 || clauses.size() > 2048 || budget < 1 || budget > 100000) throw new IllegalArgumentException("invalid SAT limits");
        Sat s = new Sat(); s.budget = budget; s.cs = new ArrayList<>();
        Set<String> seen = new HashSet<>(); int duplicates = 0, tautologies = 0;
        for (int[] c : clauses) {
            if (c.length > 128) throw new IllegalArgumentException("invalid literal");
            for (int x : c) if (x == 0 || Math.abs(x) > n) throw new IllegalArgumentException("invalid literal");
            TreeSet<Integer> t = new TreeSet<>(); for (int x : c) t.add(x);
            boolean taut = false; for (int x : t) if (t.contains(-x)) taut = true;
            if (taut) { tautologies++; continue; }
            int[] sorted = t.stream().mapToInt(Integer::intValue).toArray();
            StringBuilder k = new StringBuilder(); for (int i = 0; i < sorted.length; i++) { if (i > 0) k.append(','); k.append(sorted[i]); }
            if (!seen.add(k.toString())) { duplicates++; continue; }
            s.cs.add(sorted);
        }
        JSONObject r = s.search(new byte[n + 1]);
        return r.put("metrics", new JSONObject().put("inputClauses", clauses.size()).put("uniqueClauses", s.cs.size()).put("duplicates", duplicates)
                .put("tautologies", tautologies).put("steps", s.steps).put("branches", s.branches).put("propagations", s.propagations).put("budget", budget));
    }

    private JSONObject search(byte[] a) throws Exception {
        while (true) {
            boolean changed = false; int choice = 0, open = 0;
            for (int[] c : cs) {
                if (++steps > budget) return new JSONObject().put("status", "unknown");
                boolean sat = false; int count = 0, last = 0;
                for (int l : c) { byte v = a[Math.abs(l)]; if (v == Integer.signum(l)) { sat = true; break; } if (v == 0) { count++; last = l; } }
                if (sat) continue;
                if (count == 0) return new JSONObject().put("status", "unsat");
                open++;
                if (count == 1) { a[Math.abs(last)] = (byte) Integer.signum(last); propagations++; changed = true; }
                else if (choice == 0) choice = Math.abs(last);
            }
            if (changed) continue;
            if (open == 0) { JSONArray as = new JSONArray(); for (int i = 1; i < a.length; i++) as.put(a[i] == 1); return new JSONObject().put("status", "sat").put("assignment", as); }
            branches++;
            byte[] b = Arrays.copyOf(a, a.length); b[choice] = 1;
            JSONObject r = search(b);
            if (!"unsat".equals(r.getString("status"))) return r;
            b = Arrays.copyOf(a, a.length); b[choice] = -1;
            return search(b);
        }
    }
}
