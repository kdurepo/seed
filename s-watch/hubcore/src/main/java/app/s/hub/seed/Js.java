package app.s.hub.seed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * JavaScript value semantics the original seed_mcp relies on, so hashes, node ids and texts match the Node.js server:
 * JSON.stringify string quoting and number formatting, the sorted-key canonical form, String(x), and sha256 hex.
 */
public final class Js {
    private Js() {}

    public static boolean isNull(Object v) { return v == null || v == JSONObject.NULL; }
    public static boolean record(Object v) { return v instanceof JSONObject; }

    /** Number → text exactly like JavaScript's Number.prototype.toString / JSON.stringify. */
    public static String num(double d) {
        if (Double.isNaN(d)) return "NaN";
        if (Double.isInfinite(d)) return d > 0 ? "Infinity" : "-Infinity";
        if (d == 0) return "0";
        double a = Math.abs(d);
        if (d == Math.rint(d) && a < 1e21) return new BigDecimal(d).toPlainString();
        String s = Double.toString(d); // shortest repr digits; Java switches to E notation at different thresholds than JS
        if (a >= 1e-6 && a < 1e21) {
            if (s.indexOf('E') >= 0) s = new BigDecimal(s).stripTrailingZeros().toPlainString();
            return s;
        }
        // JS exponent form: 1.5e-7, 1e+21
        int e = s.indexOf('E');
        String mant = s.substring(0, e), exp = s.substring(e + 1);
        if (mant.endsWith(".0")) mant = mant.substring(0, mant.length() - 2);
        return mant + "e" + (exp.startsWith("-") ? exp : "+" + exp);
    }

    public static String num(Number n) { return num(n.doubleValue()); }

    /** JSON.stringify for a string. */
    public static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\b': b.append("\\b"); break;
                case '\f': b.append("\\f"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    boolean lone = Character.isSurrogate(c) && !(Character.isHighSurrogate(c) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1)))
                            && !(Character.isLowSurrogate(c) && i > 0 && Character.isHighSurrogate(s.charAt(i - 1)));
                    if (c < 0x20 || lone) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    /** canonical(v) from hash.js: JSON with object keys sorted (UTF-16 order); throws on non-JSON values. */
    public static String canonical(Object v) {
        StringBuilder b = new StringBuilder();
        canon(v, b);
        return b.toString();
    }

    private static void canon(Object v, StringBuilder b) {
        if (isNull(v)) { b.append("null"); return; }
        if (v instanceof String) { b.append(quote((String) v)); return; }
        if (v instanceof Boolean) { b.append(v.toString()); return; }
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) throw new IllegalArgumentException("JSON value required");
            b.append(num(d)); return;
        }
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v; b.append('[');
            for (int i = 0; i < a.length(); i++) { if (i > 0) b.append(','); canon(a.opt(i), b); }
            b.append(']'); return;
        }
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v; List<String> keys = keys(o); Collections.sort(keys);
            b.append('{');
            for (int i = 0; i < keys.size(); i++) { if (i > 0) b.append(','); b.append(quote(keys.get(i))).append(':'); canon(o.opt(keys.get(i)), b); }
            b.append('}'); return;
        }
        throw new IllegalArgumentException("JSON value required");
    }

    /** JSON.stringify (key order as stored). Used for size limits and text search, never for hashes. */
    public static String stringify(Object v) {
        if (isNull(v)) return "null";
        if (v instanceof String) return quote((String) v);
        if (v instanceof Boolean) return v.toString();
        if (v instanceof Number) { double d = ((Number) v).doubleValue(); return Double.isNaN(d) || Double.isInfinite(d) ? "null" : num(d); }
        if (v instanceof JSONArray) { JSONArray a = (JSONArray) v; StringBuilder b = new StringBuilder("["); for (int i = 0; i < a.length(); i++) { if (i > 0) b.append(','); b.append(stringify(a.opt(i))); } return b.append(']').toString(); }
        if (v instanceof JSONObject) { JSONObject o = (JSONObject) v; StringBuilder b = new StringBuilder("{"); boolean first = true; for (String k : keys(o)) { if (!first) b.append(','); first = false; b.append(quote(k)).append(':').append(stringify(o.opt(k))); } return b.append('}').toString(); }
        return quote(String.valueOf(v));
    }

    /** String(x) */
    public static String str(Object v) {
        if (v == null) return "undefined";
        if (v == JSONObject.NULL) return "null";
        if (v instanceof Number) return num((Number) v);
        if (v instanceof JSONArray) { JSONArray a = (JSONArray) v; StringBuilder b = new StringBuilder(); for (int i = 0; i < a.length(); i++) { if (i > 0) b.append(','); Object x = a.opt(i); b.append(isNull(x) ? "" : str(x)); } return b.toString(); }
        if (v instanceof JSONObject) return "[object Object]";
        return v.toString();
    }

    public static List<String> keys(JSONObject o) { List<String> k = new ArrayList<>(); Iterator<String> it = o.keys(); while (it.hasNext()) k.add(it.next()); return k; }

    public static String sha256(String s) {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** hash(v) = sha256(canonical(v)) */
    public static String hash(Object v) { return sha256(canonical(v)); }

    public static String hex(byte[] b) { StringBuilder s = new StringBuilder(b.length * 2); for (byte x : b) s.append(String.format("%02x", x & 0xff)); return s.toString(); }
    public static byte[] unhex(String h) {
        if (h.length() % 2 != 0) throw new IllegalArgumentException("hex");
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    /** Deep copy through JSON text (JSON.parse(JSON.stringify(x))). */
    public static Object copy(Object v) {
        try {
            if (v instanceof JSONObject) return new JSONObject(v.toString());
            if (v instanceof JSONArray) return new JSONArray(v.toString());
            return v;
        } catch (Exception e) { throw new IllegalArgumentException("JSON value required"); }
    }

    static boolean isInt(Object v) {
        if (!(v instanceof Number)) return false;
        double d = ((Number) v).doubleValue();
        return !Double.isInfinite(d) && d == Math.rint(d) && Math.abs(d) <= 9007199254740991.0;
    }
    static int intv(Object v) { return (int) ((Number) v).doubleValue(); }
}
