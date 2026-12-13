import app.s.hub.ui.Painter;
import app.s.hub.ui.Texts;
import app.s.hub.ui.Theme;
import app.s.hub.ui.WatchRenderer;
import org.json.JSONObject;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;

/**
 * Off-device preview of node-drawn watch screens. Reads the theme node, a text node and every scene
 * in a folder, draws each with the same WatchRenderer the watch uses, and writes one PNG per scene
 * plus all of them side by side. Anything a node left out is printed, never filled in.
 *
 *   java -cp <classes>:json.jar NodePreview <ui dir> <out dir> [px] [font family]
 */
public final class NodePreview {
    static final class G2 implements Painter {
        final Graphics2D g; final String family;
        G2(Graphics2D g, String family) { this.g = g; this.family = family; }
        private Font font(float size, boolean bold) { return new Font(family, bold ? Font.BOLD : Font.PLAIN, 1).deriveFont(size); }
        private static Color c(int argb) { return new Color(argb, true); }
        public void circle(float cx, float cy, float r, int fill, int stroke, float sw) {
            Shape s = new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r); paint(s, fill, stroke, sw);
        }
        public void roundRect(float x, float y, float w, float h, float rad, int fill, int stroke, float sw) {
            paint(new RoundRectangle2D.Float(x, y, w, h, 2 * rad, 2 * rad), fill, stroke, sw);
        }
        private void paint(Shape s, int fill, int stroke, float sw) {
            if (fill != 0) { g.setColor(c(fill)); g.fill(s); }
            if (stroke != 0 && sw > 0) { g.setColor(c(stroke)); g.setStroke(new BasicStroke(sw)); g.draw(s); }
        }
        public void arc(float cx, float cy, float r, float start, float sweep, int color, float sw) {
            g.setColor(c(color)); g.setStroke(new BasicStroke(sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Arc2D.Float(cx - r, cy - r, 2 * r, 2 * r, 90 - start, -sweep, Arc2D.OPEN));
        }
        public void text(String s, float x, float y, float size, boolean bold, int color) {
            g.setFont(font(size, bold)); g.setColor(c(color));
            g.drawString(s, x - g.getFontMetrics().stringWidth(s) / 2f, y);
        }
        public float textWidth(String s, float size, boolean bold) { return g.getFontMetrics(font(size, bold)).stringWidth(s); }
    }

    public static void main(String[] a) throws Exception {
        File ui = new File(a[0]), out = new File(a[1]); out.mkdirs();
        int px = a.length > 2 ? Integer.parseInt(a[2]) : 450;
        String family = a.length > 3 ? a[3] : Font.SANS_SERIF;
        Theme theme = new Theme(read(new File(ui, "theme.json")), px);
        Texts texts = new Texts(read(new File(ui, "text.ko.json")));
        WatchRenderer r = new WatchRenderer(theme, texts);
        File[] scenes = new File(ui, "scenes").listFiles((d, n) -> n.endsWith(".json"));
        java.util.Arrays.sort(scenes, java.util.Comparator.comparing(File::getName));
        String[] order = {"start.json", "body.now.json", "approve.json"};
        java.util.List<File> sorted = new java.util.ArrayList<>();
        for (String o : order) for (File f : scenes) if (f.getName().equals(o)) sorted.add(f);
        for (File f : scenes) if (!sorted.contains(f)) sorted.add(f);
        int pad = px / 10;
        BufferedImage all = new BufferedImage(sorted.size() * (px + pad) + pad, px + 2 * pad, BufferedImage.TYPE_INT_ARGB);
        Graphics2D ga = all.createGraphics(); ga.setColor(new Color(0x0b0f17)); ga.fillRect(0, 0, all.getWidth(), all.getHeight());
        int i = 0, problems = 0;
        for (File f : sorted) {
            JSONObject node = read(f);
            BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setClip(new Ellipse2D.Float(0, 0, px, px));
            WatchRenderer.Result res = r.draw(node.optJSONObject("view").optJSONObject("watch"), node.optJSONObject("data"), new G2(g, family), px);
            g.dispose();
            String name = f.getName().replace(".json", "");
            ImageIO.write(img, "png", new File(out, name + ".png"));
            ga.drawImage(img, pad + i++ * (px + pad), pad, null);
            System.out.println(name + ": placed " + res.placed + (res.missing.isEmpty() ? "" : " MISSING " + res.missing));
            problems += res.missing.size();
        }
        ga.dispose();
        ImageIO.write(all, "png", new File(out, "all-scenes.png"));
        if (problems > 0) System.exit(2);
    }

    static JSONObject read(File f) throws Exception { return new JSONObject(new String(Files.readAllBytes(f.toPath()), "UTF-8")); }
}
