package app.s.hub.ui;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Resolves values in a view node.
 * "@text.key" reads the text node (one per language), "$.a.b" reads the data the view is bound to,
 * anything else is used as written. A key that is missing is reported and resolves to null.
 */
public final class Texts {
    private final JSONObject text;

    public Texts(JSONObject node) {
        JSONObject n = node == null ? new JSONObject() : node;
        text = n.optJSONObject("text") == null ? new JSONObject() : n.optJSONObject("text");
    }

    public Object value(Object v, JSONObject data, java.util.List<String> diag) {
        if (!(v instanceof String)) return v;
        String s = (String) v;
        if (s.startsWith("@text.")) {
            String k = s.substring(6);
            if (!text.has(k)) { diag.add(s); return null; }
            return text.optString(k);
        }
        if (s.startsWith("$.")) {
            Object cur = data;
            for (String part : s.substring(2).split("\\.")) {
                if (!(cur instanceof JSONObject) || !((JSONObject) cur).has(part)) { diag.add(s); return null; }
                cur = ((JSONObject) cur).opt(part);
            }
            return value(cur, data, diag);
        }
        return s;
    }

    /** A list here is joined: ["$.hr", " ", "@text.unit"] reads as one string; any missing part makes it null. */
    public String string(Object v, JSONObject data, java.util.List<String> diag) {
        Object r = value(v, data, diag);
        if (r instanceof JSONArray) {
            StringBuilder b = new StringBuilder(); JSONArray a = (JSONArray) r;
            for (int i = 0; i < a.length(); i++) { String s = string(a.opt(i), data, diag); if (s == null) return null; b.append(s); }
            return b.toString();
        }
        return r == null || r == JSONObject.NULL ? null : String.valueOf(r);
    }

    public double number(Object v, JSONObject data, java.util.List<String> diag) {
        Object r = value(v, data, diag);
        if (r instanceof Number) return ((Number) r).doubleValue();
        if (r instanceof String) try { return Double.parseDouble((String) r); } catch (NumberFormatException e) { diag.add("number:" + v); }
        return Double.NaN;
    }

    /** A list value: each item resolved on its own, so a list may mix "@text." keys and plain words. */
    public java.util.List<String> strings(Object v, JSONObject data, java.util.List<String> diag) {
        Object r = value(v, data, diag);
        java.util.List<String> out = new java.util.ArrayList<>();
        if (r instanceof JSONArray) {
            JSONArray a = (JSONArray) r;
            for (int i = 0; i < a.length(); i++) { String s = string(a.opt(i), data, diag); if (s != null) out.add(s); }
        }
        return out;
    }
}
