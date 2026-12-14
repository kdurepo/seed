package app.s.wear.memory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Web search (DuckDuckGo HTML, Wikipedia fallback) and page reading. https only, no credentials. */
public final class Web {
    private Web() {}
    /** Set from strings.xml (web_user_agent). */
    public static volatile String userAgent = "";

    static String get(String url, int max) throws Exception {
        URI u = new URI(url);
        if (!"https".equals(u.getScheme()) || u.getHost() == null || u.getUserInfo() != null) throw new IllegalArgumentException("only https URLs");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            if (!userAgent.isEmpty()) c.setRequestProperty("User-Agent", userAgent);
            c.setRequestProperty("Accept-Language", "ko,en;q=0.8");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) return get(new URL(new URL(url), c.getHeaderField("Location")).toString(), max);
            if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0 && out.size() < max) out.write(b, 0, n); }
            return out.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    /** Search endpoints (set from resources at start; %1$s = encoded query, %2$s = language, %3$d = limit). */
    public static String searchUrl = "", wikiApiUrl = "", wikiPageUrl = "";

    public static JSONObject search(String q, int limit) throws Exception {
        JSONArray results = new JSONArray();
        if (!searchUrl.isEmpty()) try {
            String html = get(String.format(searchUrl, URLEncoder.encode(q, "UTF-8")), 600_000);
            Matcher m = Pattern.compile("class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>.*?class=\"result__snippet\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
            while (m.find() && results.length() < limit) {
                String href = m.group(1);
                int uddg = href.indexOf("uddg=");
                if (uddg >= 0) { href = URLDecoder.decode(href.substring(uddg + 5).split("&")[0], "UTF-8"); }
                if (href.startsWith("//")) href = "https:" + href;
                results.put(new JSONObject().put("title", text(m.group(2))).put("url", href).put("snippet", text(m.group(3))));
            }
        } catch (Exception ignored) {}
        if (results.length() == 0 && !wikiApiUrl.isEmpty()) {
            String lang = q.matches(".*[\\uAC00-\\uD7A3].*") ? "ko" : "en";
            JSONObject w = new JSONObject(get(String.format(java.util.Locale.ROOT, wikiApiUrl, URLEncoder.encode(q, "UTF-8"), lang, limit), 400_000));
            JSONArray a = w.getJSONObject("query").getJSONArray("search");
            for (int i = 0; i < a.length(); i++) {
                JSONObject r = a.getJSONObject(i);
                results.put(new JSONObject().put("title", r.optString("title")).put("url", String.format(wikiPageUrl, URLEncoder.encode(r.optString("title").replace(' ', '_'), "UTF-8"), lang)).put("snippet", text(r.optString("snippet"))));
            }
        }
        return new JSONObject().put("query", q).put("results", results);
    }

    public static JSONObject fetch(String url, int maxChars) throws Exception {
        String html = get(url, 2_000_000);
        Matcher t = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(html);
        String title = t.find() ? text(t.group(1)) : "";
        String body = html.replaceAll("(?is)<(script|style|noscript|svg|head|nav|footer)[^>]*>.*?</\\1>", " ");
        String s = text(body);
        if (s.length() > maxChars) s = s.substring(0, maxChars) + " …";
        return new JSONObject().put("url", url).put("title", title).put("text", s);
    }

    static String text(String html) {
        return html.replaceAll("(?s)<[^>]+>", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'").replace("&nbsp;", " ").replaceAll("\\s+", " ").trim();
    }

}
