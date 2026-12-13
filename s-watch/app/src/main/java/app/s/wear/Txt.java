package app.s.wear;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Text lookup from res/values/strings.xml, usable from plain classes without a Context. */
final class Txt {
    private Txt() {}
    private static volatile android.content.res.Resources res;
    private static Map<String, String> file;

    static void init(android.content.Context c) { if (c != null) res = c.getApplicationContext().getResources(); }

    static String s(int id) {
        android.content.res.Resources r = res;
        if (r == null) {
            try {
                Object app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
                if (app instanceof android.content.Context) { r = ((android.content.Context) app).getResources(); res = r; }
            } catch (Throwable ignored) {}
        }
        if (r != null) { try { return r.getString(id); } catch (Throwable ignored) {} }
        return fromFile(id); // JVM unit tests: read the same strings.xml
    }

    private static synchronized String fromFile(int id) {
        String name = null;
        for (Field f : R.string.class.getFields()) {
            try { if (f.getInt(null) == id) { name = f.getName(); break; } } catch (Exception ignored) {}
        }
        if (name == null) return "";
        if (file == null) {
            file = new HashMap<>();
            for (String p : new String[]{"src/main/res/values/strings.xml", "app/src/main/res/values/strings.xml"}) {
                File f = new File(p);
                if (!f.exists()) continue;
                try {
                    String xml = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                    Matcher m = Pattern.compile("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL).matcher(xml);
                    while (m.find()) file.put(m.group(1), unescape(m.group(2)));
                } catch (Exception ignored) {}
                break;
            }
        }
        String v = file.get(name);
        return v == null ? "" : v;
    }

    static String unescape(String x) {
        x = x.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
        if (x.length() >= 2 && x.startsWith("\"") && x.endsWith("\"") && !x.endsWith("\\\"")) x = x.substring(1, x.length() - 1);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < x.length(); i++) {
            char c = x.charAt(i);
            if (c == '\\' && i + 1 < x.length()) { char n = x.charAt(++i); b.append(n == 'n' ? '\n' : n == 't' ? '\t' : n); }
            else b.append(c);
        }
        return b.toString();
    }
}
