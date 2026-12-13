package app.s.wear;

import app.s.hub.ui.Painter;
import app.s.hub.ui.Texts;
import app.s.hub.ui.Theme;
import app.s.hub.ui.WatchRenderer;
import org.json.JSONObject;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.TextAttribute;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;

/**
 * Off-device preview of node-drawn watch screens. Reads the theme node, a text node and every scene
 * in a folder, and draws each with the same WatchRenderer the watch uses. The Body3D backdrop is the
 * real reconstruction and body mesh, rendered by Preview the same way as the watch's GL view.
 * Anything a node left out is printed, never filled in.
 *
 *   java -cp <classes>:json.jar -Dstrings=app/src/main/res/values/strings.xml -Dmesh=app/src/main/assets/body_mh.bin \
 *        app.s.wear.NodePreview <ui dir> <out dir> <vcg_model.json> [px] [sans family]
 */
public final class NodePreview {
    /** Host's own names for the body's colour layers (BodyGLView uses the same numbers). */
    static final Map<String, Integer> LAYER = Map.of("me", 0, "pulse", 1, "heart", 2, "clarity", 3, "ai", 4);

    static final class G2 implements Painter {
        final Graphics2D g; final String sans; final Reconstruction body; final long wall;
        G2(Graphics2D g, String sans, Reconstruction body, long wall) { this.g = g; this.sans = sans; this.body = body; this.wall = wall; }
        private Font font(float size, String face, boolean bold, float tracking) {
            Font f = new Font("mono".equals(face) ? Font.MONOSPACED : sans, bold ? Font.BOLD : Font.PLAIN, 1).deriveFont(size);
            return tracking == 0 ? f : f.deriveFont(Map.of(TextAttribute.TRACKING, tracking));
        }
        private static Color c(int argb) { return new Color(argb, true); }
        private void paint(Shape s, int fill, int stroke, float sw) {
            if (fill != 0) { g.setColor(c(fill)); g.fill(s); }
            if (stroke != 0 && sw > 0) { g.setColor(c(stroke)); g.setStroke(new BasicStroke(sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(s); }
        }
        public void circle(float cx, float cy, float r, int fill, int stroke, float sw) { paint(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r), fill, stroke, sw); }
        public void roundRect(float x, float y, float w, float h, float rad, int fill, int stroke, float sw) {
            paint(rad > 0 ? new RoundRectangle2D.Float(x, y, w, h, 2 * rad, 2 * rad) : new Rectangle2D.Float(x, y, w, h), fill, stroke, sw);
        }
        public void arc(float cx, float cy, float r, float start, float sweep, int color, float sw) {
            paint(new Arc2D.Float(cx - r, cy - r, 2 * r, 2 * r, 90 - start, -sweep, Arc2D.OPEN), 0, color, sw);
        }
        public void line(float x1, float y1, float x2, float y2, int color, float sw) { paint(new Line2D.Float(x1, y1, x2, y2), 0, color, sw); }
        public void path(float[] xy, boolean closed, int fill, int stroke, float sw) {
            Path2D p = new Path2D.Float(); p.moveTo(xy[0], xy[1]);
            for (int i = 2; i + 1 < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
            if (closed) p.closePath();
            paint(p, fill, stroke, sw);
        }
        public void text(String s, float x, float y, float size, String face, boolean bold, float tracking, int align, int color) {
            g.setFont(font(size, face, bold, tracking)); g.setColor(c(color));
            float w = g.getFontMetrics().stringWidth(s);
            g.drawString(s, align < 0 ? x : align > 0 ? x - w : x - w / 2f, y);
        }
        public float textWidth(String s, float size, String face, boolean bold, float tracking) { return g.getFontMetrics(font(size, face, bold, tracking)).stringWidth(s); }
        public boolean backdrop(String kind, Map<String, Object> args, float px) {
            if (!"Body3D".equals(kind)) return false;
            Integer layer = LAYER.get(String.valueOf(args.get("layer")));
            if (layer == null) return false;
            Object clock = args.get("clock");
            if (clock instanceof Number) Preview.TIME = ((Number) clock).doubleValue() * 12;
            Preview.SAY = null; Preview.TALK = 0; Preview.BLINK = 0;
            BufferedImage img = Preview.body(body, wall + 310, layer, .35);
            g.drawImage(img, 0, 0, (int) px, (int) px, null);
            return true;
        }
    }

    /** The same synthetic ECG, PPG and wrist pose the HUD preview uses, run through the real Reconstruction. */
    static Reconstruction demoBody(String vcg) throws Exception {
        Reconstruction.vcg = VcgPrior.parse(new String(Files.readAllBytes(new File(vcg).toPath()), "UTF-8"));
        Reconstruction r = new Reconstruction();
        int n = 2500; double[][] ecg = new double[2][n];
        for (int i = 0; i < n; i++) { ecg[0][i] = i * 2; double ph = (i * 2 / 1000.0 * 1.2) % 1; ecg[1][i] = 1.2 * Math.exp(-Math.pow((ph - .3) / .012, 2)) - .12 * Math.exp(-Math.pow((ph - .27) / .01, 2)) + .25 * Math.exp(-Math.pow((ph - .55) / .05, 2)) + .08 * Math.exp(-Math.pow((ph - .12) / .03, 2)); }
        int m = 3750; double[][] ppgLong = new double[2][m];
        for (int i = 0; i < m; i++) { double t = i * 8 / 1000.0; ppgLong[0][i] = i * 8; ppgLong[1][i] = 1000 - 50 * Reconstruction.template((t * 1.2) % 1) * (1 + .15 * Math.sin(2 * Math.PI * t * 0.25)) + 8 * Math.sin(2 * Math.PI * t * .25); }
        double[][] ppg = new double[2][250]; System.arraycopy(ppgLong[0], m - 250, ppg[0], 0, 250); System.arraycopy(ppgLong[1], m - 250, ppg[1], 0, 250);
        for (int i = 0; i < 250; i++) ppg[0][i] -= ppgLong[0][m - 250];
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < 300; i++) r.pose.accel(-9.6, .5, 1.0, t0 + i * 20);
        for (int it = 0; it < 30; it++) r.update(ecg, "ECG/ECG_MV", ppg, "PPG/PPG_GREEN", 72, null, true);
        r.respiration(ppgLong);
        return r;
    }

    public static void main(String[] a) throws Exception {
        File ui = new File(a[0]), out = new File(a[1]); out.mkdirs();
        int px = a.length > 3 ? Integer.parseInt(a[3]) : 450;
        String sans = a.length > 4 ? a[4] : Font.SANS_SERIF;
        Reconstruction body = demoBody(a[2]);
        long wall = body.snapshot().wall;
        Theme theme = new Theme(read(new File(ui, "theme.json")), px);
        Texts texts = new Texts(read(new File(ui, "text.ko.json")));
        WatchRenderer r = new WatchRenderer(theme, texts);
        File[] scenes = new File(ui, "scenes").listFiles((d, n) -> n.endsWith(".json"));
        Arrays.sort(scenes, Comparator.comparing(File::getName));
        String[] order = {"start.json", "body.now.json", "approve.json"};
        List<File> sorted = new ArrayList<>();
        for (String o : order) for (File f : scenes) if (f.getName().equals(o)) sorted.add(f);
        for (File f : scenes) if (!sorted.contains(f)) sorted.add(f);
        int pad = px / 10;
        BufferedImage all = new BufferedImage(sorted.size() * (px + pad) + pad, px + 2 * pad, BufferedImage.TYPE_INT_ARGB);
        Graphics2D ga = all.createGraphics(); ga.setColor(new Color(0x1b1d20)); ga.fillRect(0, 0, all.getWidth(), all.getHeight());
        int i = 0, problems = 0;
        for (File f : sorted) {
            JSONObject node = read(f);
            BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(0x1b1d20)); g.fillRect(0, 0, px, px);
            g.setClip(new Ellipse2D.Float(2, 2, px - 4, px - 4));
            JSONObject view = node.optJSONObject("view");
            WatchRenderer.Result res = r.draw(view == null ? null : view.optJSONObject("watch"), node.optJSONObject("data"), new G2(g, sans, body, wall), px);
            g.setClip(null); g.setColor(new Color(0x3a3d42)); g.setStroke(new BasicStroke(3)); g.draw(new Ellipse2D.Float(2, 2, px - 4, px - 4));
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
