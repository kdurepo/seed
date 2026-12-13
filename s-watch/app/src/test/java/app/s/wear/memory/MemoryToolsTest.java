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
        JSONArray built = new JSONArray(new String(Files.readAllBytes(Paths.get("src/main/res/raw/knowledge.json")), "UTF-8"));
        File f = File.createTempFile("knowledge", ".json");
        Knowledge k = new Knowledge(built, f);
        assertTrue(k.size() >= 10);
        assertEquals("Kirchhoff Current Law", k.search("kirchhoff current", 3).getJSONObject(0).getString("name"));
        assertEquals("Physics Informed Neural Network", k.search("physics informed neural", 3).getJSONObject(0).getString("name"));
        k.add(new JSONObject().put("name", "Faraday Law").put("category", "physics").put("equation", "emf = -dPhi/dt"));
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
}
