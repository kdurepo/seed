package app.s.wear.memory;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;

public class MemoryToolsTest {
    @Test public void evaluatesExpressionsInOrder() throws Exception {
        JSONObject r = MathTool.evalJson(new JSONObject().put("expressions", new JSONArray().put("I1 = 2.5").put("I2 = 1.5").put("Iout = I1 + I2").put("sqrt(2)^2")).put("variables", new JSONObject()));
        assertEquals(4.0, r.getJSONObject("results").getDouble("Iout"), 1e-12);
        assertEquals(2.0, r.getJSONObject("results").getDouble("sqrt(2)^2"), 1e-12);
        assertEquals(-8.0, MathTool.eval("-2^3", new HashMap<>()), 1e-12);
        assertEquals(1.0, MathTool.eval("sin(pi/2)", new HashMap<>()), 1e-12);
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsUnknownVariable() { MathTool.eval("x + 1", new HashMap<>()); }

    @Test public void findsDominantFrequency() throws Exception {
        JSONArray v = new JSONArray();
        for (int i = 0; i < 100; i++) v.put(Math.sin(2 * Math.PI * 1.2 * i / 25.0));
        JSONObject s = MathTool.series(v, 25);
        assertEquals(1.25, s.getDouble("dominant_hz"), 0.01);
        assertEquals(0, s.getDouble("mean"), 0.05);
    }

    @Test public void knowledgeSearchAndLearn() throws Exception {
        File f = File.createTempFile("knowledge", ".json");
        Knowledge k = new Knowledge(new JSONArray(), f);
        k.add(new JSONObject().put("name", "Faraday Law").put("category", "physics").put("equation", "emf = -dPhi/dt"));
        k.add(new JSONObject().put("name", "Ohm Law").put("category", "physics").put("equation", "V = I R"));
        assertEquals("Faraday Law", k.search("faraday", 1).getJSONObject(0).getString("name"));
        assertTrue(new String(Files.readAllBytes(f.toPath()), "UTF-8").contains("Faraday"));
        f.delete();
    }

    @Test public void splitsSpokenAnswerFromScreenBlock() throws Exception {
        String t = "심박은 **72** bpm이에요.\n```a2ui\n[{\"version\":\"v0.9\",\"createSurface\":{\"surfaceId\":\"main\",\"catalogId\":\"s://jarvis/catalog/v1\"}}]\n```";
        app.s.wear.Jarvis.Reply r = app.s.wear.Jarvis.parse(t);
        assertEquals("심박은 72 bpm이에요.", r.say);
        assertEquals(1, r.ui.length());
        assertNull(app.s.wear.Jarvis.parse("안녕하세요").ui);
    }

    @Test public void readsSloppyScreenReplies() throws Exception {
        // json fence with one object per line, no createSurface, no root
        String t = "지금 심박은 72예요.\n```json\n{\"id\":\"g\",\"component\":\"Gauge\",\"label\":\"심박\",\"value\":72,\"min\":40,\"max\":180}\n{\"id\":\"s\",\"component\":\"Stat\",\"label\":\"산소\",\"value\":98,\"unit\":\"%\"}\n```";
        app.s.wear.Jarvis.Reply r = app.s.wear.Jarvis.parse(t);
        assertEquals("지금 심박은 72예요.", r.say);
        assertTrue(r.ui.getJSONObject(0).has("createSurface"));
        String all = r.ui.toString();
        assertTrue(all.contains("\"id\":\"root\""));
        assertTrue(all.contains("Gauge"));
        // bare JSON without a fence must never be spoken
        r = app.s.wear.Jarvis.parse("비가 와요. [{\"version\":\"v0.9\",\"createSurface\":{\"surfaceId\":\"main\",\"catalogId\":\"s://jarvis/catalog/v1\"}}]");
        assertEquals("비가 와요.", r.say);
        assertNotNull(r.ui);
        // a still-streaming reply speaks only the sentence part
        assertEquals("오늘은 맑아요.", app.s.wear.Jarvis.speakable("오늘은 **맑아요**.\n```a2ui\n[{\"vers"));
    }

    @Test public void runsToolCallsWrittenAsText() throws Exception {
        java.util.Set<String> known = new java.util.HashSet<>(java.util.Arrays.asList("web_search"));
        // the exact text the watch showed
        String t = "<tool_call:start name=\"web_search\"><tool_arg:start name=\"query\" string=\"true\"><tool_arg:value>\"2026년 12월 13일\" 전국 날씨 오늘<tool_arg:end><tool_call:end>";
        JSONArray c = app.s.wear.Jarvis.textToolCalls(t, known);
        assertEquals(1, c.length());
        JSONObject fn = c.getJSONObject(0).getJSONObject("function");
        assertEquals("web_search", fn.getString("name"));
        assertEquals("\"2026년 12월 13일\" 전국 날씨 오늘", new JSONObject(fn.getString("arguments")).getString("query"));
        assertEquals("", app.s.wear.Jarvis.parse(t).say);
        assertEquals("", app.s.wear.Jarvis.speakable(t));
        // Hermes / Qwen style
        c = app.s.wear.Jarvis.textToolCalls("<tool_call>{\"name\":\"web_search\",\"arguments\":{\"query\":\"서울 날씨\"}}</tool_call>", known);
        assertEquals("서울 날씨", new JSONObject(c.getJSONObject(0).getJSONObject("function").getString("arguments")).getString("query"));
        // <function=...> style
        c = app.s.wear.Jarvis.textToolCalls("<function=web_search>{\"query\":\"비\"}</function>", known);
        assertEquals("web_search", c.getJSONObject(0).getJSONObject("function").getString("name"));
        // bare JSON in a fence, only for known tools
        assertNotNull(app.s.wear.Jarvis.textToolCalls("```json\n{\"name\":\"web_search\",\"arguments\":{\"query\":\"x\"}}\n```", known));
        assertNull(app.s.wear.Jarvis.textToolCalls("{\"name\":\"홍길동\"}", known));
        assertNull(app.s.wear.Jarvis.textToolCalls("오늘은 맑아요.", known));
        // numeric args without string="true"
        c = app.s.wear.Jarvis.textToolCalls("<tool_call:start name=\"sensors_read\"><tool_arg:start name=\"seconds\"><tool_arg:value>5<tool_arg:end><tool_call:end>", null);
        assertEquals(5, new JSONObject(c.getJSONObject(0).getJSONObject("function").getString("arguments")).getInt("seconds"));
        // sanitizer: tags never reach the screen
        assertEquals("맑아요.", app.s.wear.Jarvis.parse("맑아요. <tool_result>x</tool_result>").say);
    }

    /** Nothing domain-specific ships in the app: the built-in knowledge is empty, and a learned formula runs through math_eval. */
    @Test public void knowledgeStartsEmptyAndLearnedFormulasRun() throws Exception {
        JSONArray builtIn = new JSONArray(new String(Files.readAllBytes(Paths.get("src/main/res/raw/knowledge.json")), "UTF-8"));
        assertEquals(0, builtIn.length());
        File f = File.createTempFile("learned", ".json");
        f.delete();
        Knowledge k = new Knowledge(builtIn, f);
        // what Jarvis would save after finding a formula on the web
        JSONObject node = new JSONObject("{\"name\":\"Ground resolution\",\"category\":\"geodesy\",\"keywords\":[\"위성\",\"해상도\"],"
                + "\"compute\":[\"mpp = 40075016.686*cos(lat*pi/180)/(256*pow(2,zoom))\"],\"outputs\":[\"mpp\"]}");
        k.add(node);
        JSONArray hit = k.search("위성으로 확대", 3);
        assertEquals(1, hit.length());
        JSONObject out = MathTool.evalJson(new JSONObject().put("expressions", hit.getJSONObject(0).getJSONArray("compute"))
                .put("variables", new JSONObject().put("lat", 37.556).put("zoom", 17)));
        assertEquals(0.947, out.getJSONObject("results").getDouble("mpp"), 0.005);
        assertEquals(1, new Knowledge(builtIn, f).size());   // persisted for the next request
        f.delete();
    }

    /** The physics/sensing pack (knowledge-packs/, loaded at run time with knowledge_import): every node stores and its example computes. */
    @Test public void knowledgePackNodesStoreAndCompute() throws Exception {
        JSONObject pack = new JSONObject(new String(Files.readAllBytes(Paths.get("../knowledge-packs/physics-sensing.json")), "UTF-8"));
        File f = File.createTempFile("learned", ".json");
        f.delete();
        Knowledge k = new Knowledge(new JSONArray(), f);
        JSONArray nodes = pack.getJSONArray("nodes");
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.getJSONObject(i);
            k.add(n);
            JSONObject ex = n.getJSONObject("example");
            JSONObject r = MathTool.evalJson(new JSONObject().put("expressions", n.getJSONArray("compute")).put("variables", ex.getJSONObject("variables"))).getJSONObject("results");
            JSONObject want = ex.getJSONObject("expect");
            for (java.util.Iterator<String> it = want.keys(); it.hasNext(); ) {
                String key = it.next();
                assertEquals(n.getString("name") + " " + key, want.getDouble(key), r.getDouble(key), Math.max(1e-6, Math.abs(want.getDouble(key)) * 1e-3));
            }
        }
        assertEquals(nodes.length(), k.size());
        assertTrue(k.search("키르히호프 전류", 3).getJSONObject(0).getString("name").contains("키르히호프"));
        assertTrue(k.search("가상 센서", 3).getJSONObject(0).getString("category").equals("virtual-sensor"));
        assertTrue(k.search("키르히호프", 1).getJSONObject(0).optString("ref").startsWith("https://"));
        f.delete();
    }

    /** The map style comes only from sources the model passes; nothing is built in. */
    @Test public void mapStyleUsesOnlyGivenSources() throws Exception {
        String st = MapStyle.build("https://example.org/t/{z}/{y}/{x}.jpg", 256, "Example", "https://example.org/v.json", "building", "render_height", null, "#5EE6FF", "#070B14");
        JSONObject o = new JSONObject(st);
        assertEquals("https://example.org/t/{z}/{y}/{x}.jpg", o.getJSONObject("sources").getJSONObject("img").getJSONArray("tiles").getString(0));
        assertEquals("https://example.org/v.json", o.getJSONObject("sources").getJSONObject("bld").getString("url"));
        assertEquals("fill-extrusion", o.getJSONArray("layers").getJSONObject(2).getString("type"));
        assertEquals(2, new JSONObject(MapStyle.build("https://example.org/{z}/{x}/{y}.png", 256, "", null, null, null, null, "#fff", "#000")).getJSONArray("layers").length());
        try { MapStyle.build("http://plain/{z}", 256, "", null, null, null, null, "#fff", "#000"); fail(); } catch (IllegalArgumentException expected) {}
    }
}
