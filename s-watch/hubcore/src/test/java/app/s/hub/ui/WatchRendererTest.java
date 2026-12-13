package app.s.hub.ui;

import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class WatchRendererTest {
    /** Records what was drawn; text width is a fixed share of the size per character. */
    static final class Rec implements Painter {
        final List<String> texts = new ArrayList<>(); final List<float[]> textBoxes = new ArrayList<>(); final List<String> backdrops = new ArrayList<>();
        int shapes; boolean hasBody = true;
        public void circle(float cx, float cy, float r, int f, int s, float w) { shapes++; }
        public void roundRect(float x, float y, float w, float h, float r, int f, int s, float sw) { shapes++; }
        public void arc(float cx, float cy, float r, float a, float b, int c, float w) { shapes++; }
        public void line(float x1, float y1, float x2, float y2, int c, float w) { shapes++; }
        public void path(float[] xy, boolean closed, int f, int s, float w) { shapes++; }
        public void text(String s, float x, float y, float size, String face, boolean bold, float tr, int align, int c) {
            float w = textWidth(s, size, face, bold, tr), left = align < 0 ? x : align > 0 ? x - w : x - w / 2;
            texts.add(s); textBoxes.add(new float[]{left, y - size, left + w, y, size});
        }
        public float textWidth(String s, float size, String face, boolean bold, float tr) { return s.length() * size * .9f; }
        public boolean backdrop(String kind, Map<String, Object> args, float px) { backdrops.add(kind + ":" + args.get("layer")); return hasBody; }
    }

    static File ui() { File f = new File("../ui"); return f.isDirectory() ? f : new File("s-watch/ui"); }
    static JSONObject read(File f) throws Exception { return new JSONObject(new String(Files.readAllBytes(f.toPath()), "UTF-8")); }
    static JSONObject scene(String name) throws Exception { return read(new File(ui(), "scenes/" + name + ".json")); }
    static JSONObject view(JSONObject n) { return n.getJSONObject("view").getJSONObject("watch"); }

    WatchRenderer renderer(float px) throws Exception { return renderer(px, read(new File(ui(), "text.ko.json"))); }
    WatchRenderer renderer(float px, JSONObject words) throws Exception {
        return new WatchRenderer(new Theme(read(new File(ui(), "theme.json")), px), new Texts(words));
    }

    @Test public void everyDemoSceneResolvesFromNodesAlone() throws Exception {
        for (File f : new File(ui(), "scenes").listFiles((d, n) -> n.endsWith(".json"))) {
            JSONObject n = read(f);
            Rec p = new Rec();
            WatchRenderer.Result r = renderer(450).draw(view(n), n.optJSONObject("data"), p, 450);
            assertTrue(f.getName() + " missing " + r.missing, r.missing.isEmpty());
            assertEquals(f.getName(), n.getJSONObject("view").getJSONObject("watch").getJSONArray("parts").length() + 1, r.placed);
            assertEquals(1, p.backdrops.size());
        }
    }

    @Test public void bodyNowDrawsTheHeartLayerWithItsWave() throws Exception {
        JSONObject n = scene("body.now");
        Rec p = new Rec();
        renderer(450).draw(view(n), n.getJSONObject("data"), p, 450);
        assertEquals("Body3D:heart", p.backdrops.get(0));
        assertTrue(p.texts.contains("72 BPM"));
        assertTrue(p.texts.contains("두근두근, 1분에 72번"));
        assertTrue(p.texts.contains("추정치 · 의료기기 아님"));
    }

    @Test public void emptyThemeDrawsNothingAndSaysWhy() throws Exception {
        JSONObject n = scene("start");
        Rec p = new Rec();
        WatchRenderer.Result r = new WatchRenderer(new Theme(new JSONObject(), 450), new Texts(read(new File(ui(), "text.ko.json"))))
                .draw(view(n), n.getJSONObject("data"), p, 450);
        assertEquals(0, p.shapes);
        assertTrue(p.texts.isEmpty());
        assertTrue(r.missing.contains("theme.number.ticks.count"));
        assertTrue(r.missing.contains("theme.slot.card"));
    }

    @Test public void wordsComeFromTheTextNode() throws Exception {
        JSONObject n = scene("start");
        JSONObject words = read(new File(ui(), "text.ko.json"));
        words.getJSONObject("text").put("say.hello", "Just say it");
        Rec p = new Rec();
        renderer(450, words).draw(view(n), n.getJSONObject("data"), p, 450);
        assertTrue(p.texts.contains("Just say it"));
        assertFalse(p.texts.contains("말만 하세요, 알아서 할게요"));
    }

    @Test public void missingWordIsReportedAndItsPartSkipped() throws Exception {
        JSONObject n = scene("start");
        JSONObject words = read(new File(ui(), "text.ko.json"));
        words.getJSONObject("text").remove("card.me.title");
        Rec p = new Rec();
        WatchRenderer.Result r = renderer(450, words).draw(view(n), n.getJSONObject("data"), p, 450);
        assertTrue(r.missing.contains("@text.card.me.title"));
        assertFalse("the card must not be drawn half", p.texts.contains("68"));
        assertTrue("the rest still draws", p.texts.contains("BODY SCAN"));
    }

    @Test public void hostWithoutABodyLayerSaysSo() throws Exception {
        JSONObject n = scene("start");
        Rec p = new Rec(); p.hasBody = false;
        WatchRenderer.Result r = renderer(450).draw(view(n), n.getJSONObject("data"), p, 450);
        assertTrue(r.missing.contains("backdrop:Body3D"));
        assertTrue(p.texts.contains("BODY SCAN"));
    }

    @Test public void longLineIsCutToTheBubble() throws Exception {
        JSONObject n = scene("start");
        JSONObject words = read(new File(ui(), "text.ko.json"));
        words.getJSONObject("text").put("say.hello", "자비스가 오늘 받은 메일 열두 통을 읽고 답장이 필요한 세 통만 골라 두었어요");
        Rec p = new Rec();
        renderer(450, words).draw(view(n), n.getJSONObject("data"), p, 450);
        String cut = null; for (String s : p.texts) if (s.endsWith("…")) cut = s;
        assertNotNull(cut);
    }

    @Test public void allTextStaysInsideTheRoundScreen() throws Exception {
        for (float px : new float[]{396, 450}) for (String s : new String[]{"start", "body.now", "approve"}) {
            JSONObject n = scene(s);
            Rec p = new Rec();
            assertTrue(renderer(px).draw(view(n), n.getJSONObject("data"), p, px).missing.isEmpty());
            float c = px / 2;
            for (int i = 0; i < p.texts.size(); i++) {
                float[] b = p.textBoxes.get(i);
                for (float[] k : new float[][]{{b[0], b[1]}, {b[2], b[1]}, {b[0], b[3]}, {b[2], b[3]}})
                    assertTrue(s + "@" + px + ": " + p.texts.get(i), Math.hypot(k[0] - c, k[1] - c) <= c);
            }
        }
    }
}
