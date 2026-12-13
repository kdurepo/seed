package app.s.hub.ui;

import org.json.JSONObject;

/**
 * Design tokens read from a theme node. The renderer holds no colour, size or spacing of its own:
 * a token the node does not define is reported and the part that needs it is not drawn.
 */
public final class Theme {
    private final JSONObject node, color, size;
    /** Sizes in the node are for a 450 px round screen; scale maps them to the real one. */
    public final float scale;

    public Theme(JSONObject node, float screenPx) {
        JSONObject n = node == null ? new JSONObject() : node;
        this.node = n;
        color = n.optJSONObject("color") == null ? new JSONObject() : n.optJSONObject("color");
        size = n.optJSONObject("size") == null ? new JSONObject() : n.optJSONObject("size");
        float base = (float) n.optDouble("basePx", 450);
        scale = screenPx / base;
    }

    /** ARGB colour for a token, or 0 (and a diagnostic) when the theme does not define it. */
    public int color(String key, java.util.List<String> diag) {
        String v = color.optString(key, "");
        if (v.isEmpty()) { diag.add("theme.color." + key); return 0; }
        return parse(v);
    }

    /** Scaled size for a token, or -1 (and a diagnostic) when the theme does not define it. */
    public float size(String key, java.util.List<String> diag) {
        if (!size.has(key)) { diag.add("theme.size." + key); return -1; }
        return (float) size.optDouble(key) * scale;
    }

    /** A plain number that is not scaled with the screen, such as line spacing. */
    public float ratio(String key, java.util.List<String> diag) {
        JSONObject r = node.optJSONObject("ratio");
        if (r == null || !r.has(key)) { diag.add("theme.ratio." + key); return -1; }
        return (float) r.optDouble(key);
    }

    public boolean hasSize(String key) { return size.has(key); }
    public boolean hasColor(String key) { return color.has(key); }

    /** Whether a text style is drawn bold: the theme lists those styles under "bold". */
    public boolean bold(String style) {
        org.json.JSONArray b = node.optJSONArray("bold");
        if (b == null) return false;
        for (int i = 0; i < b.length(); i++) if (style.equals(b.optString(i))) return true;
        return false;
    }

    /** An unscaled number such as a count, an angle or a share of something. */
    public float number(String key, java.util.List<String> diag) {
        JSONObject r = node.optJSONObject("number");
        if (r == null || !r.has(key)) { diag.add("theme.number." + key); return Float.NaN; }
        return (float) r.optDouble(key);
    }

    /** A named place on the screen: x and y as shares of the screen, optional sizes (scaled) and align. */
    public static final class Slot { public float x, y, w, h, r, ring; public int align; }

    public Slot slot(String name, float px, java.util.List<String> diag, String... sizes) {
        JSONObject all = node.optJSONObject("slot"), o = all == null ? null : all.optJSONObject(name);
        if (o == null) { diag.add("theme.slot." + name); return null; }
        Slot s = new Slot();
        if (!o.has("x") || !o.has("y")) { diag.add("theme.slot." + name + ".xy"); return null; }
        s.x = (float) o.optDouble("x") * px; s.y = (float) o.optDouble("y") * px;
        s.align = "left".equals(o.optString("align")) ? -1 : "right".equals(o.optString("align")) ? 1 : 0;
        for (String k : sizes) {
            if (!o.has(k)) { diag.add("theme.slot." + name + "." + k); return null; }
            float v = (float) o.optDouble(k) * scale;
            switch (k) { case "w": s.w = v; break; case "h": s.h = v; break; case "r": s.r = v; break; case "ring": s.ring = v; break; default: break; }
        }
        return s;
    }

    /** A text style: font face, weight, size (scaled), letter spacing and colour token. */
    public static final class Style { public String face; public boolean bold; public float size, tracking; public int color; }

    public Style style(String name, java.util.List<String> diag) {
        JSONObject all = node.optJSONObject("type"), o = all == null ? null : all.optJSONObject(name);
        if (o == null) { diag.add("theme.type." + name); return null; }
        int before = diag.size();
        Style s = new Style();
        s.face = o.optString("face", ""); if (s.face.isEmpty()) diag.add("theme.type." + name + ".face");
        if (!o.has("size")) diag.add("theme.type." + name + ".size");
        s.size = (float) o.optDouble("size", 0) * scale;
        s.bold = o.optBoolean("bold", false);
        s.tracking = (float) o.optDouble("tracking", 0);
        s.color = color(o.optString("color", "?"), diag);
        return diag.size() > before ? null : s;
    }

    /** Any other block of the theme, such as arc geometry, colour levels or icon shapes. */
    public JSONObject block(String group, String name, java.util.List<String> diag) {
        JSONObject all = node.optJSONObject(group), o = all == null ? null : all.optJSONObject(name);
        if (o == null) diag.add("theme." + group + "." + name);
        return o;
    }

    public org.json.JSONArray list(String group, String name, java.util.List<String> diag) {
        JSONObject all = node.optJSONObject(group); org.json.JSONArray a = all == null ? null : all.optJSONArray(name);
        if (a == null) diag.add("theme." + group + "." + name);
        return a;
    }

    /** "#RRGGBB" or "#RRGGBBAA" to ARGB. */
    static int parse(String hex) {
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        long v = Long.parseLong(h, 16);
        if (h.length() == 6) return (int) (0xff000000L | v);
        if (h.length() == 8) return (int) (((v & 0xff) << 24) | (v >>> 8));
        throw new IllegalArgumentException(hex);
    }

    /** Same colour with its alpha multiplied by a (0..1). */
    public static int alpha(int argb, float a) {
        int al = Math.round(((argb >>> 24) & 0xff) * Math.max(0, Math.min(1, a)));
        return (al << 24) | (argb & 0xffffff);
    }
}
