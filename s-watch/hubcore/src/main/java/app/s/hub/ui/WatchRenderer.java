package app.s.hub.ui;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws a watch screen from a view node, in the look of the S 2.x body-scan HUD: a host-drawn
 * backdrop (the live 3D body), an edge tick ring, glowing arcs, bracketed chips and cards, glass
 * buttons, a speech bubble and the mic.
 *
 * This class knows how each part is drawn and nothing else. Every word comes from the text node,
 * every colour, size, angle, place and icon from the theme node, every value from the data.
 * A part whose node leaves something out is not drawn, and what was missing is reported.
 */
public final class WatchRenderer {
    public static final class Result {
        public final List<String> missing = new ArrayList<>();
        public int placed;
    }

    private final Theme t;
    private final Texts x;

    public WatchRenderer(Theme theme, Texts texts) { t = theme; x = texts; }

    public Result draw(JSONObject view, JSONObject data, Painter p, float px) {
        Result r = new Result();
        JSONObject d = data == null ? new JSONObject() : data;
        if (view == null) { r.missing.add("view"); return r; }
        JSONObject back = view.optJSONObject("backdrop");
        if (back != null) backdrop(back, d, p, px, r);
        JSONArray parts = view.optJSONArray("parts");
        if (parts == null) { r.missing.add("view.parts"); return r; }
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.optJSONObject(i);
            if (part == null) { r.missing.add("part:" + i); continue; }
            List<String> l = new ArrayList<>();
            String type = part.optString("type");
            boolean ok;
            switch (type) {
                case "Ticks": ok = ticks(part, d, p, px, l); break;
                case "Arc": ok = arc(part, d, p, px, l); break;
                case "Scan": ok = scan(part, d, p, px, l); break;
                case "Text": ok = text(part, d, p, px, l); break;
                case "Chip": ok = chip(part, d, p, px, l); break;
                case "Button": ok = button(part, d, p, px, l); break;
                case "Card": ok = card(part, d, p, px, l); break;
                case "Dots": ok = dots(part, d, p, px, l); break;
                case "Bubble": ok = bubble(part, d, p, px, l); break;
                default: l.add("type:" + type); ok = false;
            }
            r.missing.addAll(l);
            if (ok) r.placed++;
        }
        return r;
    }

    // ---------------------------------------------------------------- parts

    private void backdrop(JSONObject b, JSONObject d, Painter p, float px, Result r) {
        List<String> l = new ArrayList<>();
        String kind = b.optString("kind");
        if (kind.isEmpty()) l.add("backdrop.kind");
        Map<String, Object> args = new LinkedHashMap<>();
        for (String k : b.keySet()) if (!k.equals("kind")) args.put(k, x.value(b.opt(k), d, l));
        if (l.isEmpty() && !p.backdrop(kind, args, px)) l.add("backdrop:" + kind);
        r.missing.addAll(l);
        if (l.isEmpty()) r.placed++;
    }

    /** The edge ring of ticks, every n-th one longer, and a marker that travels with "phase" (0..1). */
    private boolean ticks(JSONObject o, JSONObject d, Painter p, float px, List<String> l) {
        float rad = t.size("ticks.r", l), len = t.size("ticks.len", l), lenM = t.size("ticks.len.major", l);
        float w = t.size("ticks.w", l), wM = t.size("ticks.w.major", l);
        float n = t.number("ticks.count", l), every = t.number("ticks.every", l);
        int c = t.color("ticks", l), cM = t.color("ticks.major", l);
        double phase = o.has("phase") ? x.number(o.opt("phase"), d, l) : Double.NaN;
        float mr = 0, halo = 0, dot = 0; int cH = 0, cD = 0;
        if (o.has("phase")) {
            mr = t.size("marker.r", l); halo = t.size("marker.halo", l); dot = t.size("marker.dot", l);
            cH = t.color("marker.halo", l); cD = t.color("marker.dot", l);
        }
        if (!l.isEmpty()) return false;
        float cx = px / 2, cy = px / 2;
        for (int q = 0; q < (int) n; q++) {
            boolean major = q % (int) every == 0;
            double a = Math.toRadians(q * 360.0 / n);
            float sx = (float) Math.sin(a), sy = (float) -Math.cos(a), k = major ? lenM : len;
            p.line(cx + sx * rad, cy + sy * rad, cx + sx * (rad - k), cy + sy * (rad - k), major ? cM : c, major ? wM : w);
        }
        if (!Double.isNaN(phase)) {
            double a = Math.toRadians(clamp(phase) * 360);
            float mx = cx + (float) Math.sin(a) * mr, my = cy - (float) Math.cos(a) * mr;
            p.circle(mx, my, halo, cH, 0, 0);
            p.circle(mx, my, dot, cD, 0, 0);
        }
        return true;
    }

    /** A glowing arc filled to value/max over a track. Its colour is fixed or picked by level. */
    private boolean arc(JSONObject o, JSONObject d, Painter p, float px, List<String> l) {
        JSONObject a = t.block("arc", o.optString("arc"), l);
        double v = x.number(o.opt("value"), d, l), max = x.number(o.opt("max"), d, l);
        if (a == null || !l.isEmpty()) return false;
        float start = num(a, "start", l), sweep = num(a, "sweep", l), rad = sz(a, "r", l), w = sz(a, "w", l), glow = sz(a, "glow", l);
        int track = t.color(str(a, "track", l), l);
        float glowA = t.number("glow.alpha", l);
        double f = clamp(v / max);
        int color = a.has("levels") ? level(a.optString("levels"), f, l) : t.color(str(a, "color", l), l);
        if (!l.isEmpty()) return false;
        float cx = px / 2, cy = px / 2;
        p.arc(cx, cy, rad, start, sweep, track, w);
        if (f > 0) {
            p.arc(cx, cy, rad, start, (float) (sweep * f), Theme.alpha(color, glowA), glow);
            p.arc(cx, cy, rad, start, (float) (sweep * f), color, w);
        }
        return true;
    }

    /** A track with a short bright marker that moves along it with "phase" (0..1). */
    private boolean scan(JSONObject o, JSONObject d, Painter p, float px, List<String> l) {
        JSONObject a = t.block("arc", o.optString("arc"), l);
        double ph = x.number(o.opt("phase"), d, l);
        if (a == null || !l.isEmpty()) return false;
        float start = num(a, "start", l), sweep = num(a, "sweep", l), mark = num(a, "marker", l), rad = sz(a, "r", l), w = sz(a, "w", l);
        int track = t.color(str(a, "track", l), l), color = t.color(str(a, "color", l), l);
        if (!l.isEmpty()) return false;
        p.arc(px / 2, px / 2, rad, start, sweep, track, w);
        p.arc(px / 2, px / 2, rad, start + (float) ((sweep - mark) * clamp(ph)), mark, color, w);
        return true;
    }

    /** One line of text at a named place, in a named style. */
    private boolean text(JSONObject o, JSONObject d, Painter p, float px, List<String> l) {
        Theme.Slot s = t.slot(o.optString("slot"), px, l);
        Theme.Style st = t.style(o.optString("style"), l);
        String s1 = x.string(o.opt("text"), d, l);
        if (!l.isEmpty()) return false;
        p.text(s1, s.x, s.y, st.size, st.face, st.bold, st.tracking, s.align, st.color);
        return true;
    }

    /** The layer chip: a dark pill in HUD brackets with a coloured dot before its word. */
    private boolean chip(JSONObject o, JSONObject d, Painter p, float px, List<String> l) {
        Theme.Slot s = t.slot(o.optString("slot"), px, l, "h");
        Theme.Style st = t.style("chip", l);
        String word = x.string(o.opt("text"), d, l);
        String tone = x.string(o.opt("tone"), d, l);
        if (!l.isEmpty()) return false;
        int tc = t.color("tone." + tone, l), fill = t.color("chip.fill", l);
        float padX = t.size("chip.padX", l), rad = t.size("chip.radius", l), br = t.size("chip.bracket", l), bw = t.size("chip.bracket.w", l);
        float dot = t.size("chip.dot", l), dotX = t.size("chip.dot.x", l), dx = t.size("chip.text.dx", l), base = t.number("baseline", l);
        if (!l.isEmpty() || !bracketTokens(l)) return false;
        float w = p.textWidth(word, st.size, st.face, st.bold, st.tracking) + padX, left = s.x - w / 2;
        p.roundRect(left, s.y, w, s.h, rad, fill, 0, 0);
        brackets(p, left, s.y, left + w, s.y + s.h, br, tc, bw, l);
        p.circle(left + dotX, s.y + s.h / 2, dot, tc, 0, 0);
        p.text(word, s.x + dx, s.y + s.h / 2 + st.size * base, st.size, st.face, st.bold, st.tracking, 0, st.color);
        return true;
    }

    /**
     * A round glass button with an icon from the theme. "ring" names a state whose colour the ring
     * takes (the mic); "progress" (0..1) fills the ring like a hold-to-confirm.
     */
    private boolean button(JSONObject o, JSONObject d, Painter p, float px, List<String> l) {
        Theme.Slot s = t.slot(o.optString("slot"), px, l, "r", "ring");
        JSONArray icon = t.list("icon", o.optString("icon"), l);
        String state = o.has("ring") ? x.string(o.opt("ring"), d, l) : null;
        String tone = o.has("tone") ? x.string(o.opt("tone"), d, l) : null;
        double prog = o.has("progress") ? x.number(o.opt("progress"), d, l) : Double.NaN;
        if (!l.isEmpty()) return false;
        int fill = t.color("button.fill", l), ring = state != null ? t.color("state." + state, l) : t.color("button.ring", l);
        int tc = tone != null ? t.color("tone." + tone, l) : 0;
        float gw = t.size("button.glow.w", l), rw = t.size("button.ring.w", l), glowA = t.number("glow.alpha", l), lineA = t.number("button.ring.alpha", l);
        float unit = t.number("icon.scale", l);
        if (!l.isEmpty()) return false;
        p.circle(s.x, s.y, s.r, fill, 0, 0);
        p.circle(s.x, s.y, s.ring, 0, Theme.alpha(ring, glowA), gw);
        p.circle(s.x, s.y, s.ring, 0, Theme.alpha(ring, lineA), rw);
        if (!Double.isNaN(prog) && prog > 0) p.arc(s.x, s.y, s.ring, 0, (float) (360 * clamp(prog)), ring, gw);
        return drawIcon(icon, s.x, s.y, s.r * unit, tc, p, l);
    }

    /** The swipeable sensor card: title, a glowing value with its unit, and a meter or a live wave. */
    private boolean card(JSONObject o, JSONObject d, Painter p, float px, List<String> l) {
        Theme.Slot s = t.slot(o.optString("slot"), px, l, "w", "h");
        String tone = x.string(o.opt("tone"), d, l), title = x.string(o.opt("title"), d, l);
        String value = o.has("value") ? x.string(o.opt("value"), d, l) : null;
        String unit = o.has("unit") ? x.string(o.opt("unit"), d, l) : null;
        String body = o.has("body") ? x.string(o.opt("body"), d, l) : null;
        String sub = o.has("sub") ? x.string(o.opt("sub"), d, l) : null;
        double meter = o.has("meter") ? x.number(o.opt("meter"), d, l) : Double.NaN;
        Object waveV = o.has("wave") ? x.value(o.opt("wave"), d, l) : null;
        if (value == null && body == null && l.isEmpty()) l.add("card.value|body");
        if (!l.isEmpty()) return false;
        int tc = t.color("tone." + tone, l), fill = t.color("card.fill", l);
        float rad = t.size("card.radius", l), br = t.size("card.bracket", l), bw = t.size("card.bracket.w", l), bdw = t.size("card.border.w", l);
        float pad = t.size("card.pad", l), dot = t.size("card.dot", l), dotY = t.size("card.dot.y", l), tx = t.size("card.title.x", l), ty = t.size("card.title.y", l);
        float borderA = t.number("card.border.alpha", l), valueY = t.number("card.value.y", l), rightY = t.number("card.right.y", l);
        Theme.Style sTitle = t.style("card.title", l);
        Theme.Style sValue = value != null ? t.style("card.value", l) : null, sUnit = unit != null ? t.style("card.unit", l) : null;
        Theme.Style sBody = body != null ? t.style("card.body", l) : null, sSub = sub != null ? t.style("card.sub", l) : null;
        float unitGap = unit != null ? t.size("card.unit.gap", l) : 0, subY = sub != null ? t.size("card.sub.y", l) : 0;
        float rGap = t.size("card.right.gap", l), rPad = t.size("card.right.pad", l);
        if (!l.isEmpty() || !bracketTokens(l)) return false;
        float left = s.x - s.w / 2, right = s.x + s.w / 2, top = s.y, bottom = s.y + s.h;
        float x0 = s.x + rGap, ww = right - rPad - x0, y0 = top + s.h * rightY;
        float[] wave = null;
        if (waveV != null) {
            if (!(waveV instanceof JSONArray) || ((JSONArray) waveV).length() < 2) { l.add("card.wave"); return false; }
            JSONArray a = (JSONArray) waveV; wave = new float[a.length()];
            for (int i = 0; i < a.length(); i++) wave[i] = (float) a.optDouble(i, 0);
        }
        float waveH = 0, waveW = 0, waveGlow = 0, waveGlowA = 0, gridW = 0; int grid = 0, rows = 0, cols = 0;
        if (wave != null) {
            waveH = t.number("wave.h", l); waveW = t.size("wave.w", l); waveGlow = t.number("wave.glow", l); waveGlowA = t.number("wave.glow.alpha", l);
            gridW = t.size("wave.grid.w", l); grid = t.color("wave.grid", l); rows = (int) t.number("wave.grid.rows", l); cols = (int) t.number("wave.grid.cols", l);
        }
        float segGap = 0, segH = 0; int segN = 0, segOff = 0;
        if (wave == null && !Double.isNaN(meter)) {
            segGap = t.size("meter.gap", l); segH = t.size("meter.h", l); segN = (int) t.number("meter.count", l); segOff = t.color("meter.off", l);
        }
        float glowOff = 0, glowA = 0;
        if (value != null) { glowOff = t.size("text.glow", l); glowA = t.number("text.glow.alpha", l); }
        if (!l.isEmpty()) return false;

        p.roundRect(left, top, s.w, s.h, rad, fill, Theme.alpha(tc, borderA), bdw);
        brackets(p, left, top, right, bottom, br, tc, bw, l);
        p.circle(left + pad, top + dotY, dot, tc, 0, 0);
        p.text(title, left + tx, top + ty, sTitle.size, sTitle.face, sTitle.bold, sTitle.tracking, -1, sTitle.color);
        float vx = left + pad, vy = top + s.h * valueY;
        if (value != null) {
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
                if (dx == 0 && dy == 0) continue;
                p.text(value, vx + dx * glowOff, vy + dy * glowOff, sValue.size, sValue.face, sValue.bold, sValue.tracking, -1, Theme.alpha(tc, glowA));
            }
            p.text(value, vx, vy, sValue.size, sValue.face, sValue.bold, sValue.tracking, -1, sValue.color);
            if (unit != null) {
                float vw = p.textWidth(value, sValue.size, sValue.face, sValue.bold, sValue.tracking);
                p.text(unit, vx + vw + unitGap, vy, sUnit.size, sUnit.face, sUnit.bold, sUnit.tracking, -1, sUnit.color);
            }
        } else p.text(body, vx, vy, sBody.size, sBody.face, sBody.bold, sBody.tracking, -1, sBody.color);
        if (sub != null) p.text(sub, vx, bottom - subY, sSub.size, sSub.face, sSub.bold, sSub.tracking, -1, sSub.color);
        if (wave != null) {
            float hh = s.h * waveH, step = rows > 0 ? hh / rows : 0;
            for (int q = -rows; q <= rows; q++) p.line(x0, y0 + q * step, x0 + ww, y0 + q * step, grid, gridW);
            for (int q = 0; q <= cols; q++) p.line(x0 + ww * q / cols, y0 - hh, x0 + ww * q / cols, y0 + hh, grid, gridW);
            float[] xy = new float[wave.length * 2];
            for (int i = 0; i < wave.length; i++) { xy[2 * i] = x0 + ww * i / (wave.length - 1); xy[2 * i + 1] = y0 - wave[i] * hh; }
            p.path(xy, false, 0, Theme.alpha(tc, waveGlowA), waveW * waveGlow);
            p.path(xy, false, 0, tc, waveW);
        } else if (!Double.isNaN(meter)) {
            int on = Math.max(1, Math.round(segN * (float) clamp(meter)));
            float sw = (ww - segGap * (segN - 1)) / segN;
            for (int i = 0; i < segN; i++) p.roundRect(x0 + i * (sw + segGap), y0 - segH / 2, sw, segH, 0, i < on ? tc : segOff, 0, 0);
        }
        return true;
    }

    /** Page dots under the card. */
    private boolean dots(JSONObject o, JSONObject d, Painter p, float px, List<String> l) {
        Theme.Slot s = t.slot(o.optString("slot"), px, l);
        double n = x.number(o.opt("count"), d, l), at = x.number(o.opt("index"), d, l);
        float gap = t.size("dots.gap", l), on = t.size("dots.on", l), off = t.size("dots.off", l);
        int cOn = t.color("dots.on", l), cOff = t.color("dots.off", l);
        if (!l.isEmpty()) return false;
        float x0 = s.x - gap * ((int) n - 1) / 2;
        for (int k = 0; k < (int) n; k++) p.circle(x0 + gap * k, s.y, k == (int) at ? on : off, k == (int) at ? cOn : cOff, 0, 0);
        return true;
    }

    /** The speech bubble with a small tail pointing up at the body. Too long a line is cut to fit. */
    private boolean bubble(JSONObject o, JSONObject d, Painter p, float px, List<String> l) {
        Theme.Slot s = t.slot(o.optString("slot"), px, l, "w", "h");
        Theme.Style st = t.style("bubble", l);
        String line = x.string(o.opt("text"), d, l);
        if (!l.isEmpty()) return false;
        float padX = t.size("bubble.padX", l), tail = t.size("bubble.tail", l), tailH = t.size("bubble.tail.h", l), tailDx = t.size("bubble.tail.dx", l);
        float gw = t.size("bubble.glow.w", l), lw = t.size("bubble.line.w", l), base = t.number("baseline", l);
        int fill = t.color("bubble.fill", l), glow = t.color("bubble.glow", l), stroke = t.color("bubble.line", l);
        if (!l.isEmpty()) return false;
        String m = fit(line, s.w - padX, st, p, d, l);
        if (m == null) return false;
        float w = Math.min(s.w, p.textWidth(m, st.size, st.face, st.bold, st.tracking) + padX), left = s.x - w / 2;
        p.roundRect(left, s.y, w, s.h, s.h / 2, fill, glow, gw);
        p.path(new float[]{s.x - tail, s.y + 1, s.x + tailDx, s.y - tailH, s.x + tail, s.y + 1}, true, fill, 0, 0);
        p.roundRect(left, s.y, w, s.h, s.h / 2, 0, stroke, lw);
        p.text(m, s.x, s.y + s.h / 2 + st.size * base, st.size, st.face, st.bold, st.tracking, 0, st.color);
        return true;
    }

    // ---------------------------------------------------------------- helpers

    /** Icon shapes from the theme, in units of k around (cx, cy). */
    private boolean drawIcon(JSONArray shapes, float cx, float cy, float k, int tone, Painter p, List<String> l) {
        for (int i = 0; i < shapes.length(); i++) {
            JSONObject sh = shapes.optJSONObject(i);
            if (sh == null) { l.add("icon:" + i); return false; }
            String ck = sh.optString("color");
            int c = "tone".equals(ck) ? tone : t.color(ck, l);
            if ("tone".equals(ck) && tone == 0) l.add("icon.tone");
            float w = sz(sh, "sw", l);
            boolean filled = sh.optBoolean("fill", false);
            if (!l.isEmpty()) return false;
            switch (sh.optString("kind")) {
                case "circle": {
                    JSONArray cc = sh.optJSONArray("c");
                    p.circle(cx + k * (float) cc.optDouble(0), cy + k * (float) cc.optDouble(1), k * (float) sh.optDouble("r"), filled ? c : 0, filled ? 0 : c, w);
                    break;
                }
                case "lines": {
                    JSONArray pts = sh.optJSONArray("pts"); float[] xy = new float[pts.length()];
                    for (int j = 0; j < xy.length; j++) xy[j] = (j % 2 == 0 ? cx : cy) + k * (float) pts.optDouble(j);
                    p.path(xy, sh.optBoolean("closed", false), filled ? c : 0, filled ? 0 : c, w);
                    break;
                }
                case "rrect":
                    p.roundRect(cx + k * (float) sh.optDouble("x"), cy + k * (float) sh.optDouble("y"), k * (float) sh.optDouble("w"), k * (float) sh.optDouble("h"),
                            k * (float) sh.optDouble("r"), filled ? c : 0, filled ? 0 : c, w);
                    break;
                case "arc": {
                    JSONArray cc = sh.optJSONArray("c");
                    p.arc(cx + k * (float) cc.optDouble(0), cy + k * (float) cc.optDouble(1), k * (float) sh.optDouble("r"), (float) sh.optDouble("start"), (float) sh.optDouble("sweep"), c, w);
                    break;
                }
                default: l.add("icon.kind:" + sh.optString("kind")); return false;
            }
        }
        return true;
    }

    private boolean bracketTokens(List<String> l) {
        t.number("bracket.glow", l); t.number("bracket.glow.alpha", l);
        return l.isEmpty();
    }

    /** HUD corner brackets: a soft wide pass, then the sharp line. */
    private void brackets(Painter p, float lft, float top, float rt, float bot, float len, int c, float w, List<String> l) {
        float gm = t.number("bracket.glow", l), ga = t.number("bracket.glow.alpha", l);
        float[][] passes = {{w * gm, ga}, {w, 1}};
        for (float[] ps : passes) {
            int cc = Theme.alpha(c, ps[1]); float ww = ps[0];
            p.line(lft, top, lft + len, top, cc, ww); p.line(lft, top, lft, top + len, cc, ww);
            p.line(rt, top, rt - len, top, cc, ww); p.line(rt, top, rt, top + len, cc, ww);
            p.line(lft, bot, lft + len, bot, cc, ww); p.line(lft, bot, lft, bot - len, cc, ww);
            p.line(rt, bot, rt - len, bot, cc, ww); p.line(rt, bot, rt, bot - len, cc, ww);
        }
    }

    /** Cut a line to the width, ending it with the text node's ellipsis. */
    private String fit(String s, float max, Theme.Style st, Painter p, JSONObject d, List<String> l) {
        if (p.textWidth(s, st.size, st.face, st.bold, st.tracking) <= max) return s;
        String dots = x.string("@text.ellipsis", d, l);
        if (dots == null) return null;
        int n = s.codePointCount(0, s.length());
        while (n > 1) {
            n--;
            String c = s.substring(0, s.offsetByCodePoints(0, n)) + dots;
            if (p.textWidth(c, st.size, st.face, st.bold, st.tracking) <= max) return c;
        }
        return dots;
    }

    private int level(String name, double f, List<String> l) {
        JSONArray lv = t.list("levels", name, l);
        if (lv == null) return 0;
        for (int i = 0; i < lv.length(); i++) {
            JSONObject e = lv.optJSONObject(i);
            if (e != null && f >= e.optDouble("min", Double.NaN)) return t.color(e.optString("color"), l);
        }
        l.add("theme.levels." + name + ":" + f);
        return 0;
    }

    private float num(JSONObject o, String k, List<String> l) { if (!o.has(k)) { l.add("theme.." + k); return 0; } return (float) o.optDouble(k); }
    private float sz(JSONObject o, String k, List<String> l) { return num(o, k, l) * t.scale; }
    private String str(JSONObject o, String k, List<String> l) { String s = o.optString(k, ""); if (s.isEmpty()) l.add("theme.." + k); return s; }
    private static double clamp(double v) { return Double.isNaN(v) ? 0 : Math.max(0, Math.min(1, v)); }
}
