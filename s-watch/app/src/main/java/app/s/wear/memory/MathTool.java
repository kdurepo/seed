package app.s.wear.memory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/** Small numeric runtime on the watch: expression evaluation and series analysis. Heavy work goes to a PC node. */
public final class MathTool {
    private MathTool() {}

    public static double eval(String expr, Map<String, Double> vars) {
        P p = new P(expr, vars);
        double v = p.sum();
        p.ws();
        if (p.i < p.s.length()) throw new IllegalArgumentException("unexpected '" + p.s.charAt(p.i) + "' at " + p.i);
        return v;
    }

    public static JSONObject evalJson(JSONObject a) throws Exception {
        Map<String, Double> vars = new HashMap<>();
        JSONObject v = a.optJSONObject("variables");
        if (v != null) for (Iterator<String> it = v.keys(); it.hasNext(); ) { String k = it.next(); vars.put(k, v.getDouble(k)); }
        JSONArray exprs = a.optJSONArray("expressions");
        JSONObject out = new JSONObject();
        if (exprs == null) exprs = new JSONArray().put(a.getString("expression"));
        for (int i = 0; i < exprs.length(); i++) {
            String e = exprs.getString(i);
            int eq = e.indexOf('=');
            String name = eq > 0 && e.substring(0, eq).trim().matches("[A-Za-z_][A-Za-z0-9_]*") ? e.substring(0, eq).trim() : null;
            double r = eval(name == null ? e : e.substring(eq + 1), vars);
            if (name != null) vars.put(name, r);
            out.put(name == null ? e : name, r);
        }
        return new JSONObject().put("results", out);
    }

    /** Mean, spread, range and the strongest frequency of a sampled series. */
    public static JSONObject series(JSONArray values, double rateHz) throws Exception {
        int n = values.length();
        if (n == 0) throw new IllegalArgumentException("empty series");
        double[] x = new double[n];
        double mean = 0, min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) { x[i] = values.getDouble(i); mean += x[i]; min = Math.min(min, x[i]); max = Math.max(max, x[i]); }
        mean /= n;
        double var = 0;
        for (double d : x) var += (d - mean) * (d - mean);
        JSONObject o = new JSONObject().put("n", n).put("mean", mean).put("std", Math.sqrt(var / n)).put("min", min).put("max", max);
        if (rateHz > 0 && n >= 8) {
            int best = 0;
            double bestP = 0;
            for (int k = 1; k < n / 2; k++) {
                double re = 0, im = 0;
                for (int t = 0; t < n; t++) { double w = -2 * Math.PI * k * t / n; re += (x[t] - mean) * Math.cos(w); im += (x[t] - mean) * Math.sin(w); }
                double p = re * re + im * im;
                if (p > bestP) { bestP = p; best = k; }
            }
            double f = best * rateHz / n;
            o.put("dominant_hz", f).put("dominant_per_min", f * 60);
        }
        return o;
    }

    static final class P {
        final String s; final Map<String, Double> vars; int i;
        P(String s, Map<String, Double> vars) { this.s = s; this.vars = vars; }
        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        boolean eat(char c) { ws(); if (i < s.length() && s.charAt(i) == c) { i++; return true; } return false; }
        double sum() { double v = prod(); while (true) { if (eat('+')) v += prod(); else if (eat('-')) v -= prod(); else return v; } }
        double prod() { double v = unary(); while (true) { if (eat('*')) v *= unary(); else if (eat('/')) v /= unary(); else if (eat('%')) v %= unary(); else return v; } }
        double unary() { if (eat('-')) return -unary(); if (eat('+')) return unary(); return pow(); }
        double pow() { double b = atom(); if (eat('^')) return Math.pow(b, unary()); return b; }
        double atom() {
            ws();
            if (eat('(')) { double v = sum(); if (!eat(')')) throw new IllegalArgumentException("missing )"); return v; }
            int st = i;
            if (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) {
                while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
                if (i < s.length() && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) { i++; if (i < s.length() && (s.charAt(i) == '-' || s.charAt(i) == '+')) i++; while (i < s.length() && Character.isDigit(s.charAt(i))) i++; }
                return Double.parseDouble(s.substring(st, i));
            }
            while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
            String id = s.substring(st, i);
            if (id.isEmpty()) throw new IllegalArgumentException("expected value at " + i);
            if (eat('(')) {
                java.util.List<Double> args = new java.util.ArrayList<>();
                if (!eat(')')) { do args.add(sum()); while (eat(',')); if (!eat(')')) throw new IllegalArgumentException("missing )"); }
                return fn(id.toLowerCase(Locale.ROOT), args);
            }
            switch (id) { case "pi": return Math.PI; case "e": return Math.E; }
            Double v = vars.get(id);
            if (v == null) throw new IllegalArgumentException("unknown variable " + id);
            return v;
        }
        static double fn(String f, java.util.List<Double> a) {
            double x = a.isEmpty() ? 0 : a.get(0);
            switch (f) {
                case "sin": return Math.sin(x); case "cos": return Math.cos(x); case "tan": return Math.tan(x);
                case "asin": return Math.asin(x); case "acos": return Math.acos(x); case "atan": return a.size() > 1 ? Math.atan2(x, a.get(1)) : Math.atan(x);
                case "exp": return Math.exp(x); case "ln": case "log": return a.size() > 1 ? Math.log(x) / Math.log(a.get(1)) : Math.log(x);
                case "log10": return Math.log10(x); case "sqrt": return Math.sqrt(x); case "abs": return Math.abs(x);
                case "floor": return Math.floor(x); case "ceil": return Math.ceil(x); case "round": return Math.round(x);
                case "min": { double m = x; for (double d : a) m = Math.min(m, d); return m; }
                case "max": { double m = x; for (double d : a) m = Math.max(m, d); return m; }
                case "pow": return Math.pow(x, a.get(1)); case "hypot": return Math.hypot(x, a.get(1));
            }
            throw new IllegalArgumentException("unknown function " + f);
        }
    }
}
