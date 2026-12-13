package app.s.hub.ui;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws one watch screen from nodes: a view node (what to show), a data node (the values),
 * a text node (every word, per language) and a theme node (every colour and size).
 * The code holds the drawing parts and the round-screen layout only; it holds no words, colours or sizes.
 *
 * View node:
 * {"type":"Screen","ring":"$.progress","children":[ {"type":"Core","state":"$.state"}, {"type":"Text","style":"title","text":"@text.hello"}, ... ]}
 *
 * Parts: Core, Text, Chips, Body, Gauge, Note, Hold. The screen's "ring" is an edge arc for background progress.
 * Anything missing (a token, a word, a value) is listed in the result and that part is skipped, never replaced by a default.
 */
public final class WatchRenderer {
    /** What one render did: the parts it skipped and why. Empty means everything resolved. */
    public static final class Result {
        public final List<String> missing = new ArrayList<>();
        public final List<String> placed = new ArrayList<>();
    }

    private final Theme theme;
    private final Texts texts;

    public WatchRenderer(Theme theme, Texts texts) { this.theme = theme; this.texts = texts; }

    private interface Block { float height(float width); void draw(Painter p, float top, float width); }

    private Result render(JSONObject view, JSONObject data, Painter p, float screenPx) {
        Result r = new Result();
        List<String> d = r.missing;
        JSONObject v = view == null ? new JSONObject() : view;
        JSONObject dt = data == null ? new JSONObject() : data;
        float c = screenPx / 2f, R = screenPx / 2f;

        int bg = theme.color("bg", d);
        if (bg != 0) p.circle(c, c, R, bg, 0, 0);

        if (v.has("ring")) ring(p, texts.number(v.opt("ring"), dt, d), c, R, d);

        List<Block> blocks = new ArrayList<>();
        JSONArray kids = v.optJSONArray("children");
        if (kids != null) for (int i = 0; i < kids.length(); i++) {
            JSONObject k = kids.optJSONObject(i);
            if (k == null) continue;
            Block b = block(k, dt, d);
            if (b != null) { blocks.add(b); r.placed.add(k.optString("type")); }
        }
        if (blocks.isEmpty()) return r;

        float inset = Math.max(0, theme.size("inset", d));
        float gap = Math.max(0, theme.size("gap", d));
        // Lay the stack out twice: the first pass finds where each block sits, the second
        // narrows each block to the chord of the circle at that height.
        float[] heights = new float[blocks.size()], widths = new float[blocks.size()];
        java.util.Arrays.fill(widths, 2 * (R - inset));
        float top = 0;
        for (int pass = 0; pass < 3; pass++) {
            float total = 0;
            for (int i = 0; i < blocks.size(); i++) { heights[i] = blocks.get(i).height(widths[i]); total += heights[i]; }
            total += gap * (blocks.size() - 1);
            top = c - total / 2;
            float y = top;
            for (int i = 0; i < blocks.size(); i++) {
                widths[i] = Math.max(0, 2 * Math.min(chord(R, y - c), chord(R, y + heights[i] - c)) - 2 * inset);
                y += heights[i] + gap;
            }
        }
        float y = top;
        for (int i = 0; i < blocks.size(); i++) { blocks.get(i).draw(p, y, widths[i]); y += heights[i] + gap; }
        return r;
    }

    private static float chord(float R, float dy) { float q = R * R - dy * dy; return q <= 0 ? 0 : (float) Math.sqrt(q); }

    private void ring(Painter p, double progress, float c, float R, List<String> d) {
        if (Double.isNaN(progress)) return;
        float w = theme.size("ring.w", d), in = theme.size("ring.inset", d);
        int accent = theme.color("accent", d);
        if (w <= 0 || in < 0 || accent == 0) return;
        float rr = R - in - w / 2;
        if (theme.hasColor("ring.track")) p.arc(c, c, rr, 0, 360, theme.color("ring.track", d), w);
        p.arc(c, c, rr, 0, (float) (360 * Math.max(0, Math.min(1, progress))), accent, w);
    }

    private Block block(JSONObject k, JSONObject dt, List<String> d) {
        switch (k.optString("type")) {
            case "Core": return core(k, dt, d);
            case "Text": return text(texts.string(k.opt("text"), dt, d), k.optString("style", "body"), d);
            case "Note": return text(texts.string(k.opt("text"), dt, d), "note", d);
            case "Chips": return chips(texts.strings(k.opt("items"), dt, d), d);
            case "Body": return body(k, dt, d);
            case "Gauge": return gauge(k, dt, d);
            case "Hold": return hold(texts.string(k.opt("label"), dt, d), d);
            default: d.add("type:" + k.optString("type")); return null;
        }
    }

    private Block core(JSONObject k, JSONObject dt, List<String> d) {
        float rad = theme.size("core", d), eye = theme.size("core.eye", d), sw = theme.size("stroke", d);
        String state = k.has("state") ? texts.string(k.opt("state"), dt, d) : null;
        int col = state != null && theme.hasColor("state." + state) ? theme.color("state." + state, d) : theme.color("accent", d);
        int ink = theme.color("ink", d);
        float tint = theme.ratio("tint", d);
        if (rad <= 0 || col == 0 || tint < 0) return null;
        boolean eyes = k.optBoolean("eyes", true) && eye > 0 && ink != 0;
        return new Block() {
            public float height(float w) { return 2 * rad; }
            public void draw(Painter p, float top, float w) {
                float cx = centre, cy = top + rad;
                p.circle(cx, cy, rad, Theme.alpha(col, tint), col, Math.max(1, sw));
                if (eyes) { p.circle(cx - rad * .35f, cy - rad * .12f, eye, ink, 0, 0); p.circle(cx + rad * .35f, cy - rad * .12f, eye, ink, 0, 0); }
            }
        };
    }

    // Blocks are drawn centred on the screen; draw() sets the centre before laying out.
    private float centre;

    private Block text(String s, String style, List<String> d) {
        if (s == null) return null;
        float size = theme.size("text." + style, d);
        int col = theme.color("text." + style, d);
        float lead = size * theme.ratio("leading", d);
        boolean bold = theme.bold(style);
        if (size <= 0 || col == 0 || lead <= 0) return null;
        return new Block() {
            List<String> lines;
            public float height(float w) { lines = wrap(s, w, size, bold); return lines.size() * lead; }
            public void draw(Painter p, float top, float w) {
                float y = top + lead / 2 + size * .36f;
                for (String line : lines) { p.text(line, centre, y, size, bold, col); y += lead; }
            }
        };
    }

    private Block chips(List<String> items, List<String> d) {
        if (items.isEmpty()) return null;
        float h = theme.size("chip.h", d), gap = theme.size("chip.gap", d), ts = theme.size("chip.text", d), pad = theme.size("chip.padX", d);
        int fill = theme.color("chip.fill", d), line = theme.color("line", d), ink = theme.color("ink", d);
        if (h <= 0 || ts <= 0 || ink == 0) return null;
        return new Block() {
            public float height(float w) { return items.size() * h + (items.size() - 1) * Math.max(0, gap); }
            public void draw(Painter p, float top, float w) {
                float cw = 0;
                for (String s : items) cw = Math.max(cw, measure(s, ts, false) + 2 * pad);
                cw = Math.min(cw, w);
                float y = top;
                for (String s : items) {
                    p.roundRect(centre - cw / 2, y, cw, h, h / 2, fill, line, 1);
                    p.text(s, centre, y + h / 2 + ts * .36f, ts, false, ink);
                    y += h + Math.max(0, gap);
                }
            }
        };
    }

    private Block body(JSONObject k, JSONObject dt, List<String> d) {
        float h = theme.size("body", d), sw = theme.size("stroke", d);
        int col = theme.color("accent", d);
        double conf = k.has("confidence") ? texts.number(k.opt("confidence"), dt, d) : 1;
        if (h <= 0 || col == 0) return null;
        float a = Double.isNaN(conf) ? .15f : (float) (.1 + .35 * Math.max(0, Math.min(1, conf)));
        return new Block() {
            public float height(float w) { return h; }
            public void draw(Painter p, float top, float w) {
                float head = h * .16f, tw = h * .5f;
                p.circle(centre, top + head, head, 0, col, Math.max(1, sw));
                p.roundRect(centre - tw / 2, top + 2 * head + h * .05f, tw, h - 2 * head - h * .05f, tw * .35f, Theme.alpha(col, a), col, Math.max(1, sw));
            }
        };
    }

    private Block gauge(JSONObject k, JSONObject dt, List<String> d) {
        double v = texts.number(k.opt("bind"), dt, d);
        String label = k.has("label") ? texts.string(k.opt("label"), dt, d) : null;
        String unit = k.has("unit") ? texts.string(k.opt("unit"), dt, d) : null;
        double lo = k.has("min") ? texts.number(k.opt("min"), dt, d) : Double.NaN, hi = k.has("max") ? texts.number(k.opt("max"), dt, d) : Double.NaN;
        float vs = theme.size("gauge.value", d), ls = theme.size("text.note", d), bh = theme.size("gauge.bar", d), bw = theme.size("gauge.w", d);
        int ink = theme.color("ink", d), quiet = theme.color("text.note", d), accent = theme.color("accent", d), line = theme.color("line", d);
        if (Double.isNaN(v) || vs <= 0 || ink == 0) return null;
        boolean bar = !Double.isNaN(lo) && !Double.isNaN(hi) && hi > lo && bh > 0 && bw > 0;
        return new Block() {
            public float height(float w) { return vs * 1.2f + (label != null ? ls * 1.4f : 0) + (bar ? bh * 3 : 0); }
            public void draw(Painter p, float top, float w) {
                float y = top;
                if (label != null) { p.text(label, centre, y + ls, ls, false, quiet); y += ls * 1.4f; }
                String num = v == Math.rint(v) ? String.valueOf((long) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
                String s = unit == null ? num : num + " " + unit;
                p.text(s, centre, y + vs, vs, true, ink); y += vs * 1.2f;
                if (bar) {
                    float ww = Math.min(bw, w), x = centre - ww / 2, f = (float) Math.max(0, Math.min(1, (v - lo) / (hi - lo)));
                    p.roundRect(x, y + bh, ww, bh, bh / 2, line, 0, 0);
                    p.roundRect(x, y + bh, Math.max(bh, ww * f), bh, bh / 2, accent, 0, 0);
                }
            }
        };
    }

    private Block hold(String label, List<String> d) {
        if (label == null) return null;
        float h = theme.size("hold.h", d), ts = theme.size("hold.text", d), pad = theme.size("hold.padX", d), sw = theme.size("stroke", d);
        int accent = theme.color("accent", d), ink = theme.color("ink", d);
        float tint = theme.ratio("tint", d);
        if (h <= 0 || ts <= 0 || accent == 0 || ink == 0 || tint < 0) return null;
        return new Block() {
            public float height(float w) { return h; }
            public void draw(Painter p, float top, float w) {
                float pw = Math.min(w, measure(label, ts, true) + 2 * pad);
                p.roundRect(centre - pw / 2, top, pw, h, h / 2, Theme.alpha(accent, tint), accent, Math.max(1, sw));
                p.text(label, centre, top + h / 2 + ts * .36f, ts, true, ink);
            }
        };
    }

    // Text measuring needs the painter; render() sets it before laying out.
    private Painter measurer;
    private float measure(String s, float size, boolean bold) { return measurer == null ? s.length() * size * .6f : measurer.textWidth(s, size, bold); }

    /** Breaks a string into lines that fit a width, at spaces first, then between characters (Korean has long words). */
    private List<String> wrap(String s, float w, float size, boolean bold) {
        List<String> out = new ArrayList<>();
        for (String para : s.split("\n")) {
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ")) {
                String tryLine = line.length() == 0 ? word : line + " " + word;
                if (measure(tryLine, size, bold) <= w || line.length() == 0 && measure(word, size, bold) <= w) { line.setLength(0); line.append(tryLine); continue; }
                if (line.length() > 0) { out.add(line.toString()); line.setLength(0); }
                for (int i = 0; i < word.length(); i++) {
                    String next = line.toString() + word.charAt(i);
                    if (line.length() > 0 && measure(next, size, bold) > w) { out.add(line.toString()); line.setLength(0); }
                    line.append(word.charAt(i));
                }
            }
            out.add(line.toString());
        }
        return out;
    }

    /** Entry point used by both the watch and the preview. */
    public Result draw(JSONObject view, JSONObject data, Painter p, float screenPx) {
        measurer = p;
        centre = screenPx / 2f;
        return render(view, data, p, screenPx);
    }
}
