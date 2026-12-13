package app.s.hub.seed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** chart.js: bar/line/pie/scatter from structured data or a spoken sentence → inline SVG, Vega-Lite spec, markdown table. */
public final class Chart {
    private Chart() {}
    static final List<String> TYPES = Arrays.asList("bar", "line", "pie", "scatter");
    static final String[] COLORS = {"#4f7cff", "#ff7a59", "#2fbf71", "#f5b301", "#9b5de5", "#00b4d8", "#ef476f", "#8ac926"};

    static final class Series { String name; List<Double> values = new ArrayList<>(); }
    static final class Spec { String type, title; List<String> labels = new ArrayList<>(); List<Series> series = new ArrayList<>(); }

    static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) switch (c) { case '&': b.append("&amp;"); break; case '<': b.append("&lt;"); break; case '>': b.append("&gt;"); break; case '"': b.append("&quot;"); break; case '\'': b.append("&#39;"); break; default: b.append(c); }
        return b.toString();
    }
    static String esc(double d) { return esc(Js.num(d)); }
    static String n(double d) { return Js.num(d); }

    static double num(Object v) {
        double d;
        if (v instanceof String) {
            String s = ((String) v).replace(",", "").trim();
            if (s.isEmpty()) d = 0;
            else try { d = s.matches("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?") ? Double.parseDouble(s) : Double.NaN; } catch (Exception e) { d = Double.NaN; }
        } else if (v instanceof Number) d = ((Number) v).doubleValue();
        else d = Double.NaN;
        if (Double.isNaN(d) || Double.isInfinite(d)) throw new IllegalArgumentException("chart values must be finite numbers");
        return d;
    }

    static String sl(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
    static Object coalesce(Object... v) { for (Object x : v) if (!Js.isNull(x)) return x; return null; }

    static Spec normalize(JSONObject a) {
        if (a == null) throw new IllegalArgumentException("chart object required");
        Spec sp = new Spec();
        sp.type = TYPES.contains(a.opt("type")) ? (String) a.opt("type") : "bar";
        Object t = a.opt("title");
        sp.title = t instanceof String && !((String) t).trim().isEmpty() ? sl(((String) t).trim(), 200) : "Chart";
        JSONArray series = a.optJSONArray("series");
        String defName = a.has("name") && !Js.isNull(a.opt("name")) ? Js.str(a.opt("name")) : "Value";
        if (series != null && series.length() > 0) {
            JSONArray ls = a.optJSONArray("labels"); if (ls != null) for (int i = 0; i < ls.length(); i++) sp.labels.add(Js.str(ls.opt(i)));
            for (int i = 0; i < Math.min(8, series.length()); i++) {
                Object so = series.opt(i); Series s = new Series();
                Object nm = so instanceof JSONObject ? ((JSONObject) so).opt("name") : null;
                s.name = sl(Js.isNull(nm) ? "Series " + (i + 1) : Js.str(nm), 80);
                JSONArray vs = so instanceof JSONObject ? ((JSONObject) so).optJSONArray("values") : null;
                for (int k = 0; vs != null && k < Math.min(200, vs.length()); k++) s.values.add(num(vs.opt(k)));
                sp.series.add(s);
            }
            int len = 0; for (Series s : sp.series) len = Math.max(len, s.values.size());
            if (len == 0) throw new IllegalArgumentException("chart series values required");
            while (sp.labels.size() < len) sp.labels.add(String.valueOf(sp.labels.size() + 1));
            sp.labels = new ArrayList<>(sp.labels.subList(0, len));
            for (Series s : sp.series) while (s.values.size() < len) s.values.add(0.0);
        } else {
            JSONArray raw = a.optJSONArray("data");
            if (raw != null) {
                for (int i = 0; i < Math.min(200, raw.length()); i++) {
                    Object d = raw.opt(i);
                    if (sp.series.isEmpty()) { Series s = new Series(); s.name = defName; sp.series.add(s); }
                    if (d instanceof JSONArray) { JSONArray da = (JSONArray) d; Object l = coalesce(da.opt(0)); sp.labels.add(l == null ? String.valueOf(i + 1) : Js.str(l)); sp.series.get(0).values.add(num(da.opt(1))); }
                    else if (d instanceof JSONObject) { JSONObject o = (JSONObject) d; Object l = coalesce(o.opt("label"), o.opt("name"), o.opt("x")); sp.labels.add(l == null ? String.valueOf(i + 1) : Js.str(l)); sp.series.get(0).values.add(num(coalesce(o.opt("value"), o.opt("y")))); }
                    else { sp.labels.add(String.valueOf(i + 1)); sp.series.get(0).values.add(num(d)); }
                }
            } else if (a.optJSONArray("values") != null) {
                JSONArray vs = a.getJSONArray("values"), ls = a.optJSONArray("labels");
                Object lraw = a.opt("labels");
                boolean truthyLabels = !Js.isNull(lraw) && !(lraw instanceof Boolean && !(Boolean) lraw) && !"".equals(lraw) && !(lraw instanceof Number && ((Number) lraw).doubleValue() == 0);
                if (truthyLabels) { if (ls == null) throw new IllegalArgumentException("chart labels must be an array"); for (int i = 0; i < Math.min(200, ls.length()); i++) sp.labels.add(Js.str(ls.opt(i))); }
                else for (int i = 0; i < Math.min(200, vs.length()); i++) sp.labels.add(String.valueOf(i + 1));
                Series s = new Series(); s.name = defName; for (int i = 0; i < Math.min(200, vs.length()); i++) s.values.add(num(vs.opt(i)));
                sp.series.add(s);
                while (sp.labels.size() < s.values.size()) sp.labels.add(String.valueOf(sp.labels.size() + 1));
                sp.labels = new ArrayList<>(sp.labels.subList(0, s.values.size()));
            }
            if (sp.series.isEmpty() || sp.series.get(0).values.isEmpty()) throw new IllegalArgumentException("chart data required: labels+values, data, or series");
        }
        if (sp.type.equals("pie")) for (double v : sp.series.get(0).values) if (v < 0) throw new IllegalArgumentException("pie chart values must be non-negative");
        List<String> ls = new ArrayList<>(); for (String l : sp.labels) ls.add(sl(l, 80)); sp.labels = ls;
        return sp;
    }

    static final Pattern NUM = Pattern.compile("^-?\\d+(?:,\\d{3})*(?:\\.\\d+)?$");
    static final Pattern SKIP = Pattern.compile("^(차트|그래프|chart|graph|막대|선|파이|그려줘|보여줘)$", Pattern.CASE_INSENSITIVE);

    public static Spec parseRequest(String text) {
        if (text == null || text.trim().isEmpty() || text.length() > 4000) throw new IllegalArgumentException("chart request text required");
        String type = Pattern.compile("파이|원형|pie", Pattern.CASE_INSENSITIVE).matcher(text).find() ? "pie"
                : Pattern.compile("선|꺾은선|추이|line|trend", Pattern.CASE_INSENSITIVE).matcher(text).find() ? "line"
                : Pattern.compile("산점|scatter", Pattern.CASE_INSENSITIVE).matcher(text).find() ? "scatter" : "bar";
        List<String> tokens = new ArrayList<>(); for (String t : text.replaceAll("[,;:]", " ").split("\\s+")) if (!t.isEmpty()) tokens.add(t);
        JSONArray pairs = new JSONArray();
        for (int i = 0; i + 1 < tokens.size() && pairs.length() < 200; i++) {
            String label = tokens.get(i).replaceAll("[:=]$", "").replaceAll("(은|는|이|가|을|를)$", "");
            String next = tokens.get(i + 1).replaceAll("[:=]$", "");
            if (!NUM.matcher(next).find() || NUM.matcher(label).find()) continue;
            if (SKIP.matcher(label).find()) continue;
            pairs.put(new JSONArray().put(label).put(num(next)));
            i++;
        }
        if (pairs.length() == 0) throw new IllegalArgumentException("no label/value pairs found in chart request");
        try { return normalize(new JSONObject().put("type", type).put("title", sl(text, 80)).put("data", pairs)); }
        catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }

    static String svgBarLine(Spec s) {
        int W = 720, H = 420, L = 64, R = 16, T = 48, B = 56; double iw = W - L - R, ih = H - T - B;
        double min = 0, max = 0; for (Series se : s.series) for (double v : se.values) { min = Math.min(min, v); max = Math.max(max, v); }
        if (min == max) max = min + 1;
        final double mn = min, mx = max;
        java.util.function.DoubleUnaryOperator y = v -> T + ih - ((v - mn) / (mx - mn)) * ih;
        StringBuilder p = new StringBuilder();
        p.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(W).append("\" height=\"").append(H).append("\" viewBox=\"0 0 ").append(W).append(' ').append(H).append("\" role=\"img\">");
        p.append("<rect width=\"").append(W).append("\" height=\"").append(H).append("\" fill=\"#ffffff\"/>");
        p.append("<text x=\"").append(n(W / 2.0)).append("\" y=\"28\" text-anchor=\"middle\" font-size=\"18\" font-family=\"sans-serif\" fill=\"#111\">").append(esc(s.title)).append("</text>");
        for (int i = 0; i <= 4; i++) {
            double v = min + (max - min) * i / 4, yy = y.applyAsDouble(v);
            p.append("<line x1=\"").append(L).append("\" y1=\"").append(n(yy)).append("\" x2=\"").append(W - R).append("\" y2=\"").append(n(yy)).append("\" stroke=\"#e5e7eb\"/><text x=\"").append(L - 8).append("\" y=\"").append(n(yy + 4))
                    .append("\" text-anchor=\"end\" font-size=\"11\" font-family=\"sans-serif\" fill=\"#555\">").append(esc(Math.round(v * 100) / 100.0)).append("</text>");
        }
        double slot = iw / s.labels.size();
        for (int i = 0; i < s.labels.size(); i++)
            p.append("<text x=\"").append(n(L + slot * (i + 0.5))).append("\" y=\"").append(H - B + 20).append("\" text-anchor=\"middle\" font-size=\"11\" font-family=\"sans-serif\" fill=\"#333\">").append(esc(s.labels.get(i))).append("</text>");
        for (int si = 0; si < s.series.size(); si++) {
            Series se = s.series.get(si); String color = COLORS[si % COLORS.length];
            if (s.type.equals("bar")) {
                double bw = Math.min(48, slot * 0.8 / s.series.size());
                for (int i = 0; i < se.values.size(); i++) {
                    double v = se.values.get(i), x = L + slot * i + slot / 2 - bw * s.series.size() / 2 + bw * si;
                    p.append("<rect x=\"").append(n(x)).append("\" y=\"").append(n(Math.min(y.applyAsDouble(v), y.applyAsDouble(0)))).append("\" width=\"").append(n(bw)).append("\" height=\"").append(n(Math.abs(y.applyAsDouble(0) - y.applyAsDouble(v))))
                            .append("\" fill=\"").append(color).append("\"><title>").append(esc(s.labels.get(i))).append(' ').append(esc(se.name)).append(": ").append(n(v)).append("</title></rect>");
                }
            } else {
                StringBuilder pts = new StringBuilder();
                for (int i = 0; i < se.values.size(); i++) { if (i > 0) pts.append(' '); pts.append(n(L + slot * (i + 0.5))).append(',').append(n(y.applyAsDouble(se.values.get(i)))); }
                if (s.type.equals("line")) p.append("<polyline points=\"").append(pts).append("\" fill=\"none\" stroke=\"").append(color).append("\" stroke-width=\"2.5\"/>");
                for (int i = 0; i < se.values.size(); i++) { double v = se.values.get(i);
                    p.append("<circle cx=\"").append(n(L + slot * (i + 0.5))).append("\" cy=\"").append(n(y.applyAsDouble(v))).append("\" r=\"4\" fill=\"").append(color).append("\"><title>").append(esc(s.labels.get(i))).append(' ').append(esc(se.name)).append(": ").append(n(v)).append("</title></circle>"); }
            }
            p.append("<text x=\"").append(L + si * 140).append("\" y=\"").append(H - 12).append("\" font-size=\"12\" font-family=\"sans-serif\" fill=\"").append(color).append("\">■ ").append(esc(se.name)).append("</text>");
        }
        return p.append("</svg>").toString();
    }

    static String svgPie(Spec s) {
        int W = 720, H = 420, cx = 260, cy = 220, r = 150;
        List<Double> values = s.series.get(0).values; double total = 0; for (double v : values) total += v;
        if (!(total > 0)) throw new IllegalArgumentException("pie chart total must be positive");
        StringBuilder p = new StringBuilder();
        p.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(W).append("\" height=\"").append(H).append("\" viewBox=\"0 0 ").append(W).append(' ').append(H).append("\" role=\"img\">");
        p.append("<rect width=\"").append(W).append("\" height=\"").append(H).append("\" fill=\"#ffffff\"/>");
        p.append("<text x=\"").append(n(W / 2.0)).append("\" y=\"28\" text-anchor=\"middle\" font-size=\"18\" font-family=\"sans-serif\" fill=\"#111\">").append(esc(s.title)).append("</text>");
        double angle = -Math.PI / 2;
        for (int i = 0; i < values.size(); i++) {
            double v = values.get(i), sweep = v / total * Math.PI * 2, a2 = angle + sweep; String color = COLORS[i % COLORS.length];
            if (values.size() == 1) p.append("<circle cx=\"").append(cx).append("\" cy=\"").append(cy).append("\" r=\"").append(r).append("\" fill=\"").append(color).append("\"/>");
            else {
                double x1 = cx + r * Math.cos(angle), y1 = cy + r * Math.sin(angle), x2 = cx + r * Math.cos(a2), y2 = cy + r * Math.sin(a2);
                p.append("<path d=\"M ").append(cx).append(' ').append(cy).append(" L ").append(n(x1)).append(' ').append(n(y1)).append(" A ").append(r).append(' ').append(r).append(" 0 ").append(sweep > Math.PI ? 1 : 0).append(" 1 ")
                        .append(n(x2)).append(' ').append(n(y2)).append(" Z\" fill=\"").append(color).append("\"><title>").append(esc(s.labels.get(i))).append(": ").append(n(v)).append("</title></path>");
            }
            double pct = Math.round(v / total * 1000) / 10.0;
            p.append("<text x=\"460\" y=\"").append(90 + i * 26).append("\" font-size=\"13\" font-family=\"sans-serif\" fill=\"").append(color).append("\">■</text><text x=\"482\" y=\"").append(90 + i * 26)
                    .append("\" font-size=\"13\" font-family=\"sans-serif\" fill=\"#222\">").append(esc(s.labels.get(i))).append(": ").append(n(v)).append(" (").append(n(pct)).append("%)</text>");
            angle = a2;
        }
        return p.append("</svg>").toString();
    }

    public static JSONObject chart(JSONObject a) throws Exception {
        Spec s = a != null && a.opt("request") instanceof String && !truthy(a.opt("data")) && !truthy(a.opt("values")) && !truthy(a.opt("series"))
                ? parseRequest(a.getString("request")) : normalize(a);
        String svg = s.type.equals("pie") ? svgPie(s) : svgBarLine(s);
        StringBuilder table = new StringBuilder("| label |");
        for (Series se : s.series) table.append(' ').append(se.name).append(" |");
        table.append("\n|"); for (int i = 0; i <= s.series.size(); i++) table.append("---|");
        for (int i = 0; i < s.labels.size(); i++) { table.append("\n| ").append(s.labels.get(i).replace("|", "\\|")).append(" |"); for (Series se : s.series) table.append(' ').append(n(se.values.get(i))).append(" |"); }
        JSONArray vals = new JSONArray();
        for (int i = 0; i < s.labels.size(); i++) for (Series se : s.series) vals.put(new JSONObject().put("label", s.labels.get(i)).put("series", se.name).put("value", se.values.get(i)));
        JSONObject enc = s.type.equals("pie")
                ? new JSONObject().put("theta", new JSONObject().put("field", "value").put("type", "quantitative")).put("color", new JSONObject().put("field", "label").put("type", "nominal"))
                : new JSONObject().put("x", new JSONObject().put("field", "label").put("type", "nominal")).put("y", new JSONObject().put("field", "value").put("type", "quantitative")).put("color", new JSONObject().put("field", "series").put("type", "nominal"));
        JSONArray series = new JSONArray();
        for (Series se : s.series) { JSONArray v = new JSONArray(); for (double d : se.values) v.put(d); series.put(new JSONObject().put("name", se.name).put("values", v)); }
        return new JSONObject().put("type", "chart").put("chartType", s.type).put("title", s.title).put("svg", svg)
                .put("vegaLite", new JSONObject().put("$schema", "https://vega.github.io/schema/vega-lite/v5.json").put("title", s.title).put("data", new JSONObject().put("values", vals))
                        .put("mark", s.type.equals("pie") ? "arc" : s.type.equals("line") ? "line" : s.type.equals("scatter") ? "point" : "bar").put("encoding", enc))
                .put("markdownTable", table.toString())
                .put("data", new JSONObject().put("labels", new JSONArray(s.labels)).put("series", series))
                .put("instruction", "Host renders the SVG or vegaLite spec inline; values are exactly the supplied data, nothing fabricated.");
    }

    static boolean truthy(Object v) {
        if (Js.isNull(v)) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) { double d = ((Number) v).doubleValue(); return d != 0 && !Double.isNaN(d); }
        if (v instanceof String) return !((String) v).isEmpty();
        return true;
    }
}
