package app.s.hub.seed;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** rr.js: the "3-stage" research solver (contradiction check, 2-clause synthesis, unit-propagating branch search). */
final class Rr {
    private Rr() {}
    static final class Out { boolean sat; Map<Integer, Boolean> model = new HashMap<>(); int ops; String stage; }
    private int ops;

    static boolean eval3(boolean[] c1, boolean[] c2, boolean v1, boolean v2, boolean v3) {
        boolean a = (c1[0] && v1) || (c1[1] && v2) || (c1[2] && v3) || (c1[3] && !v1) || (c1[4] && !v2) || (c1[5] && !v3);
        boolean b = (c2[0] && v1) || (c2[1] && v2) || (c2[2] && v3) || (c2[3] && !v1) || (c2[4] && !v2) || (c2[5] && !v3);
        return a && b;
    }

    /** synth_3sat_solver: two clauses over ≤3 variables are unsatisfiable only if empty or opposite single literals. */
    static boolean synth(boolean[] c1, boolean[] c2) {
        if (!any(c1)) return false;
        if (!any(c2)) return false;
        for (int v = 0; v < 3; v++) {
            boolean c1pos = only(c1, v), c1neg = only(c1, v + 3), c2pos = only(c2, v), c2neg = only(c2, v + 3);
            if ((c1pos && c2neg) || (c1neg && c2pos)) return false;
        }
        return true;
    }
    static boolean any(boolean[] c) { for (boolean x : c) if (x) return true; return false; }
    static boolean only(boolean[] c, int k) { if (!c[k]) return false; for (int i = 0; i < 6; i++) if (i != k && c[i]) return false; return true; }

    static Out solve(List<int[]> clauses) {
        Rr r = new Rr(); Out o = new Out();
        Set<Integer> unitPos = new HashSet<>(), unitNeg = new HashSet<>();
        for (int[] cl : clauses) {
            r.ops++;
            if (cl.length == 0) { o.ops = r.ops; o.stage = "1단계(빈 절 모순 즉시 검출)"; return o; }
            if (cl.length == 1) {
                int lit = cl[0];
                if (lit > 0) { if (unitNeg.contains(lit)) { o.ops = r.ops; o.stage = "1단계(정면 모순 즉시 검출)"; return o; } unitPos.add(lit); }
                else { int v = -lit; if (unitPos.contains(v)) { o.ops = r.ops; o.stage = "1단계(정면 모순 즉시 검출)"; return o; } unitNeg.add(v); }
            }
        }
        TreeSet<Integer> vars = new TreeSet<>(); for (int[] c : clauses) for (int l : c) vars.add(Math.abs(l));
        List<Integer> all = new ArrayList<>(vars);
        if (clauses.size() == 2 && all.size() <= 3) {
            Map<Integer, Integer> idx = new HashMap<>(); for (int i = 0; i < all.size(); i++) idx.put(all.get(i), i);
            boolean[][] bits = {new boolean[6], new boolean[6]};
            for (int ci = 0; ci < 2; ci++) for (int lit : clauses.get(ci)) { int vi = idx.get(Math.abs(lit)); if (lit > 0) bits[ci][vi] = true; else bits[ci][vi + 3] = true; }
            r.ops += 1;
            String stage = "1~2단계(synth_3sat_solver 즉시 판정)";
            if (!synth(bits[0], bits[1])) { o.ops = r.ops; o.stage = stage; return o; }
            boolean[] tf = {false, true};
            for (boolean v1 : tf) for (boolean v2 : tf) for (boolean v3 : tf)
                if (eval3(bits[0], bits[1], v1, v2, v3)) {
                    boolean[] vals = {v1, v2, v3};
                    for (int v : all) o.model.put(v, vals[idx.get(v)]);
                    o.sat = true; o.ops = r.ops; o.stage = stage; return o;
                }
        }
        Map<Integer, Boolean> assign = new HashMap<>();
        o.sat = r.search(new ArrayList<>(clauses), assign);
        o.model = assign; o.ops = r.ops; o.stage = o.sat ? "2~3단계(도미노·분기 탐색)" : "2~3단계(탐색 모순 확정)";
        return o;
    }

    private List<int[]> simplify(List<int[]> cls, int variable, boolean val) {
        int t = val ? variable : -variable, f = -t; List<int[]> out = new ArrayList<>();
        for (int[] c : cls) {
            ops++;
            boolean has = false; for (int l : c) if (l == t) { has = true; break; }
            if (has) continue;
            int k = 0; int[] red = new int[c.length]; for (int l : c) if (l != f) red[k++] = l;
            if (k == 0) return null;
            out.add(java.util.Arrays.copyOf(red, k));
        }
        return out;
    }

    private boolean search(List<int[]> cls, Map<Integer, Boolean> assign) {
        while (true) {
            Set<Integer> units = new LinkedHashSet<>();
            for (int[] c : cls) if (c.length == 1) { int lit = c[0]; if (units.contains(-lit)) return false; units.add(lit); }
            if (units.isEmpty()) break;
            for (int lit : units) { int v = Math.abs(lit); boolean val = lit > 0; assign.put(v, val); cls = simplify(cls, v, val); if (cls == null) return false; }
        }
        if (cls.isEmpty()) return true;
        int[] shortest = cls.get(0); for (int[] c : cls) if (c.length < shortest.length) shortest = c;
        int variable = Math.abs(shortest[0]);
        for (boolean val : new boolean[]{true, false}) {
            Map<Integer, Boolean> next = new HashMap<>(assign); next.put(variable, val);
            List<int[]> nc = simplify(cls, variable, val);
            if (nc != null && search(nc, next)) { assign.clear(); assign.putAll(next); return true; }
        }
        return false;
    }
}
