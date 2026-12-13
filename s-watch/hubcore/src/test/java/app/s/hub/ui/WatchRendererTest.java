package app.s.hub.ui;

import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class WatchRendererTest {
    /** Records what was drawn; text width is a fixed share of the size per character. */
    static final class Rec implements Painter {
        final List<String> texts = new ArrayList<>(); final List<float[]> textBoxes = new ArrayList<>(); int shapes;
        public void circle(float cx, float cy, float r, int f, int s, float w) { shapes++; }
        public void roundRect(float x, float y, float w, float h, float r, int f, int s, float sw) { shapes++; }
        public void arc(float cx, float cy, float r, float a, float b, int c, float w) { shapes++; }
        public void text(String s, float x, float y, float size, boolean bold, int c) { texts.add(s); textBoxes.add(new float[]{x, y, textWidth(s, size, bold), size}); }
        public float textWidth(String s, float size, boolean bold) { return s.length() * size * .9f; }
    }

    static File ui() { File f = new File("../ui"); return f.isDirectory() ? f : new File("s-watch/ui"); }
    static JSONObject read(File f) throws Exception { return new JSONObject(new String(Files.readAllBytes(f.toPath()), "UTF-8")); }

    WatchRenderer renderer(float px) throws Exception {
        return new WatchRenderer(new Theme(read(new File(ui(), "theme.json")), px), new Texts(read(new File(ui(), "text.ko.json"))));
    }

    @Test public void everyDemoSceneResolvesFromNodesAlone() throws Exception {
        for (File f : new File(ui(), "scenes").listFiles((d, n) -> n.endsWith(".json"))) {
            JSONObject n = read(f);
            Rec p = new Rec();
            WatchRenderer.Result r = renderer(450).draw(n.getJSONObject("view").getJSONObject("watch"), n.optJSONObject("data"), p, 450);
            assertTrue(f.getName() + " missing " + r.missing, r.missing.isEmpty());
            assertFalse(f.getName(), p.texts.isEmpty());
        }
    }

    @Test public void emptyThemeDrawsNothingAndSaysWhy() throws Exception {
        JSONObject n = read(new File(ui(), "scenes/start.json"));
        Rec p = new Rec();
        WatchRenderer.Result r = new WatchRenderer(new Theme(new JSONObject(), 450), new Texts(read(new File(ui(), "text.ko.json"))))
                .draw(n.getJSONObject("view").getJSONObject("watch"), n.getJSONObject("data"), p, 450);
        assertEquals(0, p.shapes);
        assertTrue(p.texts.isEmpty());
        assertTrue(r.missing.contains("theme.color.bg"));
    }

    @Test public void wordsComeFromTheTextNode() throws Exception {
        JSONObject n = read(new File(ui(), "scenes/start.json"));
        JSONObject words = read(new File(ui(), "text.ko.json"));
        words.getJSONObject("text").put("hello", "Hi there");
        Rec p = new Rec();
        new WatchRenderer(new Theme(read(new File(ui(), "theme.json")), 450), new Texts(words))
                .draw(n.getJSONObject("view").getJSONObject("watch"), n.getJSONObject("data"), p, 450);
        assertTrue(p.texts.contains("Hi there"));
        assertFalse(p.texts.contains("안녕하세요"));
    }

    @Test public void missingWordIsReportedNotInvented() throws Exception {
        JSONObject view = new JSONObject("{\"type\":\"Screen\",\"children\":[{\"type\":\"Text\",\"style\":\"title\",\"text\":\"@text.nope\"}]}");
        Rec p = new Rec();
        WatchRenderer.Result r = renderer(450).draw(view, new JSONObject(), p, 450);
        assertTrue(r.missing.contains("@text.nope"));
        assertTrue(p.texts.isEmpty());
    }

    @Test public void longTextWrapsInsideTheRoundScreen() throws Exception {
        float px = 450, c = px / 2;
        JSONObject view = new JSONObject().put("type", "Screen").put("children", new org.json.JSONArray()
                .put(new JSONObject().put("type", "Text").put("style", "body").put("text", "$.t")));
        JSONObject data = new JSONObject().put("t", "자비스가 오늘 받은 메일 열두 통을 읽고 답장이 필요한 세 통만 골라 초안을 만들어 두었습니다");
        Rec p = new Rec();
        renderer(px).draw(view, data, p, px);
        assertTrue(p.texts.size() > 1);
        for (float[] b : p.textBoxes) {
            float top = b[1] - b[3], bottom = b[1];
            float dy = Math.max(Math.abs(top - c), Math.abs(bottom - c));
            float half = (float) Math.sqrt(c * c - dy * dy);
            assertTrue("line wider than the circle at its height", b[2] / 2 <= half + 0.5f);
        }
    }

    @Test public void sameNodeScalesToAnotherScreen() throws Exception {
        JSONObject n = read(new File(ui(), "scenes/approve.json"));
        Rec small = new Rec();
        WatchRenderer.Result r = renderer(396).draw(n.getJSONObject("view").getJSONObject("watch"), n.getJSONObject("data"), small, 396);
        assertTrue(r.missing.isEmpty());
        assertTrue(small.texts.contains("길게 눌러 승인"));
    }
}
