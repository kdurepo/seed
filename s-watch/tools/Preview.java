package app.s.wear;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/** Off-device preview: real Reconstruction + mesh, HUD layout ported 1:1 from NativeScreen to Java2D. */
public class Preview {
    static final int W = 450;
    static double cl(double x) { return Math.max(0, Math.min(1, x)); }
    static double[] mix(double[] a, double[] b, double t) { return new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t}; }

    static class Card { String line = ""; Card say(String x) { line = x; return this; } String title, value, unit, sub; float[] wave; float conf; int color, layer;
        Card(String t, String v, String u, String s, double[] w, double c, int col, int l) { title = t; value = v; unit = u; sub = s == null ? "" : s; conf = (float) c; color = col; layer = l;
            if (w != null && w.length > 120) { double[] y = new double[120]; for (int i = 0; i < 120; i++) { int a = i * w.length / 120, b = Math.max(a + 1, (i + 1) * w.length / 120); double hi = w[a], lo = w[a]; for (int k = a; k < b; k++) { hi = Math.max(hi, w[k]); lo = Math.min(lo, w[k]); } y[i] = Math.abs(hi) > Math.abs(lo) ? hi : lo; } w = y; }
            if (w != null && w.length > 1) { double lo = 1e300, hi = -1e300; for (double x : w) { lo = Math.min(lo, x); hi = Math.max(hi, x); } double d = Math.max(1e-12, hi - lo); wave = new float[w.length]; for (int i = 0; i < w.length; i++) wave[i] = (float) ((w[i] - lo) / d - .5); } } }

    static final String[] LAYERS = {"나", "맥박", "심장", "또렷함", "AI 예측"};
    static final int[] LAYER_COLOR = {0xff4fe3ff, 0xffd06bff, 0xffff4d7a, 0xff5cf2c8, 0xffa98bff};
    static final int CYAN = 0xff4fe3ff, MAGENTA = 0xffff4fa8, NAVY = 0x081530; static double TIME = 3.2; static float HR = 72;
    static Font font(float size, boolean bold) { return new Font("WenQuanYi Zen Hei", bold ? Font.BOLD : Font.PLAIN, 1).deriveFont(size); }
    static Color col(int argb) { return new Color(argb, true); }
    static Color col(int rgb, int alpha) { return new Color((alpha << 24) | (rgb & 0xffffff), true); }

    public static void main(String[] a) throws Exception {
        String out = a[0];
        Reconstruction.vcg = VcgPrior.parse(new String(Files.readAllBytes(Paths.get(a[1])), "UTF-8"));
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
        for (int k = 0; k < 400; k++) { r.personal.observe("ECG/ECG_MV", ecg[1][k]); r.personal.observe("PPG/PPG_GREEN", ppg[1][k % 250]); }
        Reconstruction.Snapshot s = r.snapshot();
        // cards, same rules as NativeActivity.buildCards
        List<Card> cards = new ArrayList<>(); double clear = r.meanConfidence(0);
        cards.add(new Card("지금 내 모습", Math.round(100 * clear) + "", "%", "또렷하게 보이는 정도", null, clear, 0xff4fe3ff, 0).say(clear > .6 ? "지금 아주 잘 보여요!" : clear > .3 ? "조금씩 또렷해지고 있어요" : "나를 더 알려 줘요"));
        cards.add(new Card("심장", "72", "bpm", "", Arrays.copyOfRange(ecg[1], n - 700, n), s.electricMeanConf, 0xffff4d7a, 2).say("두근두근, 1분에 72번"));
        cards.add(new Card("맥박", "72", "bpm", "", Arrays.copyOfRange(ppg[1], 130, 250), s.bloodMeanConf, 0xffd06bff, 1).say("손목까지 피가 잘 오고 있어요"));
        cards.add(new Card("자세", "서 있어요", "", "", null, -1, 0xff5fb8ff, 0).say("똑바로 서 있네요"));
        String br = String.format(Locale.ROOT, "%.0f", r.personal.respRate);
        cards.add(new Card("숨", br, "번/분", "", null, -1, 0xff7fd6ff, 1).say("후~ 1분에 " + br + "번 숨 쉬어요"));
        cards.add(new Card("나를 알아가는 중", Math.round(100 * r.personal.progress()) + "", "%", "", null, r.personal.progress(), 0xff5cf2c8, 3).say("당신 몸을 " + Math.round(100 * r.personal.progress()) + "% 알게 됐어요"));
        synchronized (r.pinn) { cards.add(new Card("AI 공부", Math.round(100 * r.pinn.quality()) + "", "%", "", null, r.pinn.quality(), 0xffa98bff, 4).say("AI가 열심히 배우는 중이에요")); }
        System.out.println("cards " + cards.size() + " vcg " + (s.vcgLoop != null) + " resp " + r.personal.respRate + " pinn " + r.pinn.steps);
        String mode = a.length > 2 ? a[2] : "stills";
        if (mode.equals("motion")) { motion(r, cards, out); return; }
        long wall = s.wall;
        if (mode.equals("stills")) {
            for (int i = 0; i < cards.size(); i++) {
                int layer = cards.get(i).layer < 0 ? 0 : cards.get(i).layer;
                SAY = cards.get(i).line; TALK = 0; BLINK = 0;
                BufferedImage img = body(r, wall + 310, layer, .35);
                hud(img, cards, i, 0, layer, r.meanConfidence(layer));
                ImageIO.write(round(img), "png", new File(out + String.format("/card-%02d.png", i + 1)));
            }
        } else {
            int f = 0, layer = 0; double ang = .35;
            for (int i = 0; i < 8; i++) {
                layer = cards.get(i).layer < 0 ? 0 : cards.get(i).layer;
                for (int k = 0; k < 22; k++, f++) {
                    SAY = k < 20 ? cards.get(i).line : null; TALK = k < 9 ? .5 + .5 * Math.sin(k * 1.9) : 0; BLINK = (f % 40 == 30) ? 1 : (f % 40 == 29 || f % 40 == 31) ? .5 : 0;
                    BufferedImage img = body(r, wall + (f * 70L) % 900, layer, ang); ang += .02;
                    hud(img, cards, i, 0, layer, r.meanConfidence(layer));
                    ImageIO.write(round(img), "png", new File(out + String.format("/f%04d.png", f)));
                }
                for (int k = 1; k <= 5 && i < 7; k++, f++) {
                    SAY = null; TALK = 0; BLINK = 0;
                    BufferedImage img = body(r, wall + (f * 70L) % 900, layer, ang); ang += .02;
                    hud(img, cards, i, -W * .7f * k / 5f * .9f, layer, r.meanConfidence(layer));
                    ImageIO.write(round(img), "png", new File(out + String.format("/f%04d.png", f)));
                }
            }
        }
    }

    static BufferedImage round(BufferedImage img) {
        BufferedImage o = new BufferedImage(W, W, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = o.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x1b1d20)); g.fillRect(0, 0, W, W);
        g.setClip(new Ellipse2D.Float(2, 2, W - 4, W - 4)); g.drawImage(img, 0, 0, null); g.setClip(null);
        g.setColor(new Color(0x3a3d42)); g.setStroke(new BasicStroke(3)); g.draw(new Ellipse2D.Float(2, 2, W - 4, W - 4));
        g.dispose(); return o;
    }

    static void text(Graphics2D g, String s, float x, float y, float size, int color, boolean bold) {
        g.setFont(font(size, bold)); g.setColor(col(color)); FontMetrics fm = g.getFontMetrics(); g.drawString(s, x - fm.stringWidth(s) / 2f, y);
    }
    static void circle(Graphics2D g, float x, float y, float r, int c) { g.setColor(col(c)); g.fill(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r)); }
    static void ring(Graphics2D g, float x, float y, float r, int c, float w) { g.setColor(col(c)); g.setStroke(new BasicStroke(w)); g.draw(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r)); }
    static void line(Graphics2D g, float x, float y, float a, float b, int c, float w) { g.setColor(col(c)); g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(new Line2D.Float(x, y, a, b)); }

    static void button(Graphics2D g, float x, float y, float r, int type, int layer) {
        circle(g, x, y, r, 0xc0061226); ring(g, x, y, r, 0x304fe3ff, 5f); ring(g, x, y, r, 0x994fe3ff, 1.6f);
        int c = 0xffcfefff; float k = r * .46f;
        if (type == 0) { ring(g, x, y, k * .55f, c, 2); for (int i = 0; i < 8; i++) { double t = i * Math.PI / 4; line(g, x + (float) Math.cos(t) * k * .8f, y + (float) Math.sin(t) * k * .8f, x + (float) Math.cos(t) * k * 1.2f, y + (float) Math.sin(t) * k * 1.2f, c, 2); } }
        else if (type == 1) { float[] z = {-1.1f, 0, -.5f, 0, -.25f, -.8f, .15f, .8f, .45f, 0, 1.1f, 0}; for (int i = 0; i < z.length - 2; i += 2) line(g, x + z[i] * k, y + z[i + 1] * k, x + z[i + 2] * k, y + z[i + 3] * k, 0xff7cf3d4, 2.2f); }
        else if (type == 2) { g.setColor(col(c)); g.setStroke(new BasicStroke(2)); g.draw(new RoundRectangle2D.Float(x - k * .6f, y - k, k * 1.2f, k * 2, k * .5f, k * .5f)); circle(g, x, y + k * .66f, k * .12f, c); }
        else for (int i = 0; i < 3; i++) { float yy = y + (i - 1) * k * .62f; Path2D d = new Path2D.Float(); d.moveTo(x - k, yy); d.lineTo(x, yy - k * .38f); d.lineTo(x + k, yy); d.lineTo(x, yy + k * .38f); d.closePath(); g.setColor(col(i == 0 ? LAYER_COLOR[layer] : c)); g.setStroke(new BasicStroke(1.8f)); g.draw(d); }
    }

    static void brackets(Graphics2D g, float l, float t, float rt, float b, float len, int color, float w) {
        for (float[] st : new float[][]{{w * 4, 0x30}, {w, 0xff}}) {
            g.setColor(col(color, (int) st[1] * ((color >>> 24) & 0xff) / 255)); g.setStroke(new BasicStroke(st[0], BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER));
            g.draw(new Line2D.Float(l, t, l + len, t)); g.draw(new Line2D.Float(l, t, l, t + len)); g.draw(new Line2D.Float(rt, t, rt - len, t)); g.draw(new Line2D.Float(rt, t, rt, t + len));
            g.draw(new Line2D.Float(l, b, l + len, b)); g.draw(new Line2D.Float(l, b, l, b - len)); g.draw(new Line2D.Float(rt, b, rt - len, b)); g.draw(new Line2D.Float(rt, b, rt, b - len));
        }
    }
    static void neon(Graphics2D g, Shape path, int color, int alpha, float w) {
        g.setColor(col(color, alpha * 60 / 255)); g.setStroke(new BasicStroke(w * 3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(path);
        g.setColor(col(color, alpha)); g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(path);
    }
    static void glowText(Graphics2D g, String t, float x, float y, int color, int glow, int alpha) {
        for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) { if (dx == 0 && dy == 0) continue; g.setColor(col(glow, alpha * 22 / 255)); g.drawString(t, x + dx, y + dy); }
        g.setColor(col(color, alpha)); g.drawString(t, x, y);
    }

    static void drawCard(Graphics2D g, Card k, float cx, float top, float cw, float ch, float s, int alpha) {
        float left = cx - cw / 2, right = cx + cw / 2, bottom = top + ch;
        RoundRectangle2D r = new RoundRectangle2D.Float(left, top, cw, ch, s * .036f, s * .036f);
        g.setColor(col(NAVY, Math.min(255, alpha * 200 / 255))); g.fill(r);
        g.setColor(col(k.color, alpha * 70 / 255)); g.setStroke(new BasicStroke(1f)); g.draw(r);
        brackets(g, left, top, right, bottom, s * .035f, (alpha << 24) | (k.color & 0xffffff), 2f);
        circle(g, left + s * .04f, top + s * .045f, s * .01f, (alpha << 24) | (k.color & 0xffffff));
        g.setFont(font(s * .033f, true)); g.setColor(col(0xa9e6f5, alpha)); g.drawString(k.title, left + s * .065f, top + s * .057f);
        float vx = left + s * .04f, vy = top + ch * .67f;
        g.setFont(font(s * .085f, true)); glowText(g, k.value, vx, vy, 0xf4fdff, k.color, alpha); float vw = g.getFontMetrics().stringWidth(k.value);
        g.setFont(font(s * .032f, false)); g.setColor(col(0x8fb3c8, alpha)); g.drawString(k.unit, vx + vw + s * .012f, vy);
        if (!k.sub.isEmpty()) { g.setFont(font(s * .028f, false)); g.setColor(col(0x7f9fb8, alpha)); g.drawString(k.sub, vx, bottom - s * .03f); }
        float x0 = cx + s * .02f, ww = right - s * .04f - x0, y0 = top + ch * .5f;
        if (k.wave != null) {
            float hh = ch * .32f;
            g.setColor(col(0x6fb8ff, alpha * 40 / 255)); g.setStroke(new BasicStroke(1f));
            for (int q = -1; q <= 1; q++) g.draw(new Line2D.Float(x0, y0 + q * hh, x0 + ww, y0 + q * hh));
            for (int q = 0; q <= 4; q++) g.draw(new Line2D.Float(x0 + ww * q / 4, y0 - hh, x0 + ww * q / 4, y0 + hh));
            Path2D p = new Path2D.Float();
            for (int i = 0; i < k.wave.length; i++) { float x = x0 + ww * i / (k.wave.length - 1), y = y0 - k.wave[i] * hh; if (i == 0) p.moveTo(x, y); else p.lineTo(x, y); }
            neon(g, p, k.color, alpha, 1.8f);
        } else if (k.conf >= 0) {
            int seg = 10, on = Math.round(seg * Math.max(0, Math.min(1, k.conf))); float gap = s * .006f, sw = (ww - gap * (seg - 1)) / seg, bh = s * .022f;
            for (int i = 0; i < seg; i++) { g.setColor(i < Math.max(1, on) ? col(k.color, alpha) : col(0x2a4a66, alpha * 60 / 255)); g.fill(new Rectangle2D.Float(x0 + i * (sw + gap), y0 - bh / 2, sw, bh)); }
        }
    }

    static void hud(BufferedImage img, List<Card> cards, int i, float swipe, int layer, double conf) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        float w = W, h = W, s = W, cx = w / 2, cy = h / 2;
        float tr = s * .488f;
        for (int q = 0; q < 72; q++) { double t = q * Math.PI / 36; float len = q % 6 == 0 ? s * .022f : s * .011f;
            g.setStroke(new BasicStroke(q % 6 == 0 ? 1.6f : 1f)); g.setColor(col(q % 6 == 0 ? 0x704fe3ff : 0x384fe3ff));
            g.draw(new Line2D.Float(cx + (float) Math.cos(t) * tr, cy + (float) Math.sin(t) * tr, cx + (float) Math.cos(t) * (tr - len), cy + (float) Math.sin(t) * (tr - len))); }
        double mk = (TIME % 12) / 12 * 2 * Math.PI; float mx = cx + (float) Math.cos(mk) * (tr - s * .006f), my0 = cy + (float) Math.sin(mk) * (tr - s * .006f);
        circle(g, mx, my0, s * .016f, 0x404fe3ff); circle(g, mx, my0, s * .006f, 0xffbff6ff);
        float rr = s * .465f;
        // Android drawArc: start angle clockwise from 3 o'clock; Java2D: counter-clockwise
        java.util.function.BiConsumer<float[], Integer> arc = (se, c) -> g.draw(new Arc2D.Float(cx - rr, cy - rr, 2 * rr, 2 * rr, -se[0], -se[1], Arc2D.OPEN));
        g.setStroke(new BasicStroke(s * .016f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(col(0x2a4fe3ff)); arc.accept(new float[]{215, 110}, 0);
        int cc = conf > .6 ? CYAN : conf > .3 ? 0xffffc04d : 0xffff4f7a;
        g.setStroke(new BasicStroke(s * .04f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(col(cc, 0x40)); arc.accept(new float[]{215, (float) (110 * Math.min(1, conf))}, 0);
        g.setStroke(new BasicStroke(s * .016f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(col(cc)); arc.accept(new float[]{215, (float) (110 * Math.min(1, conf))}, 0);
        g.setStroke(new BasicStroke(s * .011f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(col(0x30ff4fa8)); arc.accept(new float[]{22, 46}, 0);
        if (HR > 0) { float f = 46 * Math.min(1, HR / 180f); g.setStroke(new BasicStroke(s * .035f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(col(MAGENTA, 0x40)); arc.accept(new float[]{22, f}, 0);
            g.setStroke(new BasicStroke(s * .011f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(col(MAGENTA)); arc.accept(new float[]{22, f}, 0); }
        g.setColor(col(0x304fe3ff)); arc.accept(new float[]{112, 46}, 0);
        float sweep = (float) ((TIME % 2.4) / 2.4); g.setColor(col(0xb04fe3ff)); arc.accept(new float[]{112 + 40 * sweep, 6}, 0);
        if (HR > 0) { g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 1).deriveFont(s * .026f)); String hs = Math.round(HR) + " BPM"; double ang = Math.toRadians(45); float lr = rr - s * .055f;
            g.setColor(col(0xffff8cc6)); g.drawString(hs, cx + s * .43f - g.getFontMetrics().stringWidth(hs), cy + s * .085f); }
        Font mono = new Font(Font.MONOSPACED, Font.BOLD, 1).deriveFont(s * .026f).deriveFont(java.util.Map.of(java.awt.font.TextAttribute.TRACKING, .18f));
        g.setFont(mono); g.setColor(col(0xcc4fe3ff)); String title = "BODY SCAN"; g.drawString(title, cx - g.getFontMetrics().stringWidth(title) / 2f, h * .078f);
        String chip = LAYERS[layer];
        g.setFont(font(s * .036f, true)); float tw = g.getFontMetrics().stringWidth(chip) + s * .07f;
        float top = h * .128f, chh = s * .058f;
        g.setColor(col(0xb0081530)); g.fill(new RoundRectangle2D.Float(cx - tw / 2, top, tw, chh, s * .02f, s * .02f));
        brackets(g, cx - tw / 2, top, cx + tw / 2, top + chh, s * .018f, LAYER_COLOR[layer], 1.6f);
        circle(g, cx - tw / 2 + s * .026f, top + chh / 2, s * .009f, LAYER_COLOR[layer]);
        text(g, chip, cx + s * .012f, top + chh / 2 + s * .013f, s * .036f, 0xffe8f8ff, true);
        button(g, w * .22f, h * .26f, s * .058f, 3, layer);
        button(g, w * .78f, h * .26f, s * .058f, 0, layer);
        button(g, w * .09f, h * .5f, s * .05f, 1, layer);
        button(g, w * .91f, h * .5f, s * .05f, 2, layer);
        float cw = w * .7f, ch = s * .235f, ct = h * .615f;
        if (Math.abs(swipe) > 1) {
            int j = Math.floorMod(i + (swipe < 0 ? 1 : -1), cards.size()); float f = Math.min(1, Math.abs(swipe) / cw);
            drawCard(g, cards.get(i), cx + swipe, ct, cw, ch, s, (int) (255 * (1 - .6f * f)));
            drawCard(g, cards.get(j), cx + swipe + (swipe < 0 ? cw + s * .04f : -cw - s * .04f), ct, cw, ch, s, (int) (255 * (.4f + .6f * f)));
        } else drawCard(g, cards.get(i), cx, ct, cw, ch, s, 255);
        int nn = cards.size(); float dy = ct + ch + s * .025f, gap = s * .022f, x0 = cx - gap * (nn - 1) / 2;
        for (int k = 0; k < nn; k++) circle(g, x0 + gap * k, dy, k == i ? s * .007f : s * .0045f, k == i ? CYAN : 0x665f86a6);
        float bx = cx, by = h * .935f, br = s * .04f;
        ring(g, bx, by, br * 1.25f, 0x404fe3ff, 6); ring(g, bx, by, br * 1.25f, 0x994fe3ff, 2); circle(g, bx, by, br, 0xd0061226);
        g.setColor(col(0xffcff7ee)); g.fill(new RoundRectangle2D.Float(bx - br * .2f, by - br * .55f, br * .4f, br * .67f, br * .4f, br * .4f));
        g.setStroke(new BasicStroke(br * .1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(new Arc2D.Float(bx - br * .36f, by - br * .4f, br * .72f, br * .7f, -20, -140, Arc2D.OPEN));
        line(g, bx, by + br * .3f, bx, by + br * .5f, 0xffcff7ee, br * .1f);
        if (SAY != null && !SAY.isEmpty()) {
            g.setFont(font(s * .036f, true)); String m = SAY.length() > 22 ? SAY.substring(0, 21) + "…" : SAY;
            float mw = Math.min(w * .74f, g.getFontMetrics().stringWidth(m) + s * .07f), my = h * .55f, mh = s * .06f;
            RoundRectangle2D bub = new RoundRectangle2D.Float(cx - mw / 2, my, mw, mh, mh, mh);
            g.setColor(col(0xe0081530)); g.fill(bub);
            Path2D t = new Path2D.Float(); t.moveTo(cx - s * .02f, my + 1); t.lineTo(cx + s * .005f, my - s * .025f); t.lineTo(cx + s * .02f, my + 1); t.closePath(); g.fill(t);
            g.setColor(col(0x404fe3ff)); g.setStroke(new BasicStroke(5f)); g.draw(bub); g.setColor(col(0xcc4fe3ff)); g.setStroke(new BasicStroke(1.4f)); g.draw(bub);
            text(g, m, cx, my + mh / 2 + s * .013f, s * .036f, 0xffeafcff, true);
        }
        g.dispose();
    }

    /** Character proportions: enlarge the head (render only; physics keeps the anatomical mesh). Same as the GLSL. */
    static double[] headScale(double[] p, int bone) {
        if (bone != BodyModel.NECK) return p;
        double k = HEAD_SCALE * ss(1.57, 1.62, p[1]);
        return new double[]{p[0] * (1 + k), 1.665 + (p[1] - 1.665) * (1 + k) + .05 * k / HEAD_SCALE, .012 + (p[2] - .012) * (1 + k)};
    }
    static double HEAD_SCALE = .5; static String SAY = null; static long POSE_NOW = 0;
    static double BLINK = 0, SMILE = .7, TALK = 0;
    static double ss(double e0, double e1, double x) { double t = cl((x - e0) / (e1 - e0)); return t * t * (3 - 2 * t); }
    /** Character face + hair painted procedurally on the head (same formula as the GLSL in BodyGLView). */
    static double[] face(double[] col, double[] p, int bone, double blink, double smile, double talk) {
        if (bone != BodyModel.NECK) return col;
        double qx = p[0] / .088, qy = (p[1] - 1.665) / .112, qz = (p[2] - .012) / .10;
        if (qy < -.75) return col;
        double[] hairC = {.33, .74, .72};
        double fringe = .30 + .10 * Math.cos(qx * 9) * (qz > .3 ? 1 : 0) - .25 * Math.max(0, -qz);
        double hair = ss(fringe - .03, fringe + .03, qy);
        hair = Math.max(hair, ss(.05, -.15, qz) * ss(-.62, -.5, qy));
        if (Math.abs(qx) > .82 && qy > -.35) hair = Math.max(hair, ss(.82, .9, Math.abs(qx)));
        col = mix(col, hairC, hair);
        if (qz > .4 && hair < .5) {
            double ex = Math.abs(qx) - .34, ey = qy - .0;
            double h = .19 * (1 - blink) + .025;
            double d = Math.hypot(ex / .12, ey / h);
            col = mix(col, new double[]{.09, .11, .18}, ss(1.08, .92, d));
            double hl = Math.hypot((ex + .035) / .04, (ey - .06) / (.05 * (1 - blink) + .001));
            col = mix(col, new double[]{1, 1, 1}, ss(1.2, .8, hl) * (1 - blink));
            double bl = Math.hypot((Math.abs(qx) - .5) / .13, (qy + .24) / .07);
            col = mix(col, new double[]{1, .58, .62}, .5 * ss(1, .2, bl));
            if (talk > .05) {
                double m = Math.hypot(qx / .1, (qy + .36) / (.025 + .07 * talk));
                col = mix(col, new double[]{.35, .12, .16}, ss(1.08, .92, m));
            } else if (Math.abs(qx) < .17) {
                double y = -.38 + smile * .1 * (1 - (qx / .17) * (qx / .17)) * -1 + smile * .1;
                double yc = -.38 + smile * .16 * (qx / .17) * (qx / .17);
                col = mix(col, new double[]{.3, .14, .18}, ss(.028, .012, Math.abs(qy - yc)));
            }
        }
        return col;
    }

    static RenderMesh RM; static int[] MAP;
    static RenderMesh renderMesh(Reconstruction r) throws RuntimeException {
        if (RM == null) try (java.io.InputStream in = new java.io.FileInputStream(System.getProperty("mesh", "src/main/assets/body_mh.bin"))) { RM = new RenderMesh(in); MAP = RM.mapTo(r.mesh); } catch (Exception e) { throw new RuntimeException(e); }
        return RM;
    }

    static BufferedImage body(Reconstruction r, long now, int layer, double ang) {
        float[] f = new float[r.nv], c = new float[r.nv]; int mode = r.frame(now, layer, f, c);
        float[] bones = new float[22 * 16]; double[][] rots = r.pose.rotations(POSE_NOW > 0 ? POSE_NOW : now); PoseEstimator.skin(rots, r.pose.rootOffset(), bones);
        int H = W; BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB); double[] zb = new double[W * H]; Arrays.fill(zb, 1e9);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) { // HUD backdrop, same formula as BodyGLView.BG_FS
            double px = (x - W / 2.0) / (W / 2.0), py = -(y - H / 2.0) / (H / 2.0), qx = px, qy = py - .05, rr = Math.hypot(qx, qy), tt = ss(0, 1.05, rr);
            double[] c0 = mix(new double[]{.035, .075, .17}, new double[]{.006, .012, .035}, tt);
            double gx = Math.abs((px * 9) - Math.floor(px * 9) - .5), gy = Math.abs((py * 9) - Math.floor(py * 9) - .5);
            double grid = ss(.47, .5, Math.max(gx, gy)) * .06 * (1 - ss(.25, .95, rr));
            double ring = ss(.005, 0, Math.abs(rr - .62)) * .16 + ss(.004, 0, Math.abs(rr - .82)) * .10;
            double an = Math.atan2(qy, qx), fr = an * 9.549 + TIME * .05, dash = (fr - Math.floor(fr)) > .55 ? 1 : 0;
            double mag = ss(.006, 0, Math.abs(rr - .72)) * (Math.sin(an * 2 + TIME * .25) > .2 ? 1 : 0) * .22;
            int rgb = 0; double[] add = {.2, .8, 1}, mg = {1, .25, .75};
            for (int i = 0; i < 3; i++) rgb = (rgb << 8) | (int) (255 * cl(c0[i] + add[i] * (grid + ring * (.6 + .4 * dash)) + mg[i] * mag));
            img.setRGB(x, y, rgb); }
        double dist = 7.7, el = .10, tx = 0, ty = .64; double ex = tx + dist * Math.sin(ang) * Math.cos(el), ey = ty + dist * Math.sin(el), ez = dist * Math.cos(ang) * Math.cos(el);
        double[] fw = {tx - ex, ty - ey, -ez}; double l = Lin.norm(fw); for (int i = 0; i < 3; i++) fw[i] /= l; double[] rt = BodyMesh.cross(fw, new double[]{0, 1, 0}); l = Lin.norm(rt); for (int i = 0; i < 3; i++) rt[i] /= l; double[] up = BodyMesh.cross(rt, fw);
        double focal = 1 / Math.tan(Math.toRadians(14));
        RenderMesh rm = renderMesh(r); int nv = rm.vertices; double[][] P = new double[nv][], N = new double[nv][], S = new double[nv][];
        float[] f2 = new float[nv], c2 = new float[nv]; for (int v = 0; v < nv; v++) { f2[v] = f[MAP[v]]; c2[v] = c[MAP[v]]; } f = f2; c = c2;
        for (int v = 0; v < nv; v++) { int k = v * RenderMesh.STRIDE; int b1 = (int) rm.vertex[k + 6], b2 = (int) rm.vertex[k + 7]; double w = rm.vertex[k + 8];
            double[] p = {rm.vertex[k], rm.vertex[k + 1], rm.vertex[k + 2]}, q = {rm.vertex[k + 3], rm.vertex[k + 4], rm.vertex[k + 5]};
            P[v] = new double[3]; N[v] = new double[3];
            for (int s2 = 0; s2 < 2; s2++) { int o = (s2 == 0 ? b1 : b2) * 16; double ww = s2 == 0 ? w : 1 - w; if (ww <= 0) continue;
                for (int i2 = 0; i2 < 3; i2++) { P[v][i2] += ww * (bones[o + i2] * p[0] + bones[o + 4 + i2] * p[1] + bones[o + 8 + i2] * p[2] + bones[o + 12 + i2]); N[v][i2] += ww * (bones[o + i2] * q[0] + bones[o + 4 + i2] * q[1] + bones[o + 8 + i2] * q[2]); } }
            double[] d = {P[v][0] - ex, P[v][1] - ey, P[v][2] - ez}; double zc = Lin.dot(d, fw); S[v] = new double[]{W / 2.0 + Lin.dot(d, rt) / zc * focal * H / 2, H / 2.0 - Lin.dot(d, up) / zc * focal * H / 2, zc}; }
        short[] idx = rm.tri;
        for (int k = 0; k < idx.length; k += 3) { int a = idx[k] & 0xffff, b = idx[k + 1] & 0xffff, cc = idx[k + 2] & 0xffff; double[] A = S[a], B = S[b], C = S[cc];
            int x0 = (int) Math.max(0, Math.floor(Math.min(A[0], Math.min(B[0], C[0])))), x1 = (int) Math.min(W - 1, Math.ceil(Math.max(A[0], Math.max(B[0], C[0])))), y0 = (int) Math.max(0, Math.floor(Math.min(A[1], Math.min(B[1], C[1])))), y1 = (int) Math.min(H - 1, Math.ceil(Math.max(A[1], Math.max(B[1], C[1]))));
            double den = (B[1] - C[1]) * (A[0] - C[0]) + (C[0] - B[0]) * (A[1] - C[1]); if (Math.abs(den) < 1e-12) continue;
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) { double px = x + .5, py = y + .5; double w0 = ((B[1] - C[1]) * (px - C[0]) + (C[0] - B[0]) * (py - C[1])) / den, w1 = ((C[1] - A[1]) * (px - C[0]) + (A[0] - C[0]) * (py - C[1])) / den, w2 = 1 - w0 - w1; if (w0 < 0 || w1 < 0 || w2 < 0) continue;
                double z = w0 * A[2] + w1 * B[2] + w2 * C[2]; if (z >= zb[y * W + x]) continue; zb[y * W + x] = z;
                double[] nn = {w0 * N[a][0] + w1 * N[b][0] + w2 * N[cc][0], w0 * N[a][1] + w1 * N[b][1] + w2 * N[cc][1], w0 * N[a][2] + w1 * N[b][2] + w2 * N[cc][2]}; l = Lin.norm(nn); for (int i = 0; i < 3; i++) nn[i] /= l;
                double[] wp = {w0 * P[a][0] + w1 * P[b][0] + w2 * P[cc][0], w0 * P[a][1] + w1 * P[b][1] + w2 * P[cc][1], w0 * P[a][2] + w1 * P[b][2] + w2 * P[cc][2]}; double[] V = {ex - wp[0], ey - wp[1], ez - wp[2]}; l = Lin.norm(V); for (int i = 0; i < 3; i++) V[i] /= l; if (Lin.dot(nn, V) < 0) for (int i = 0; i < 3; i++) nn[i] = -nn[i];
                double fv = w0 * f[a] + w1 * f[b] + w2 * f[cc], cv = w0 * c[a] + w1 * c[b] + w2 * c[cc];
                boolean holo = layer == 0; double[] base = holo ? new double[]{.30, .62, .86} : new double[]{.86, .85, .9}, fc = base; double amt = 0;
                if (mode == 1) { double xx = fv * 1.4; double[] mid = {.9, .93, .95}; fc = xx < 0 ? mix(mid, new double[]{.15, .45, 1}, cl(-xx)) : mix(mid, new double[]{1, .4, .22}, cl(xx)); amt = cv; }
                else if (mode == 2) { double tq = cl(fv * .5 + .5); fc = mix(new double[]{.35, .08, .16}, new double[]{1, .33, .33}, tq); for (int i = 0; i < 3; i++) fc[i] += new double[]{.4, .32, .18}[i] * Math.pow(tq, 4); amt = cv; }
                else if (mode == 3) { fc = mix(mix(new double[]{.33, .34, .42}, new double[]{.98, .78, .3}, cl(fv * 2)), new double[]{.2, .92, .72}, cl(fv * 2 - 1)); amt = 1; }
                double[] alb = mix(base, fc, cl(amt) * (holo ? .35 : .95));
                double[] L1 = {-.45, .8, .6}; l = Lin.norm(L1); for (int i = 0; i < 3; i++) L1[i] /= l; double[] L2 = {.7, .15, -.45}; l = Lin.norm(L2); for (int i = 0; i < 3; i++) L2[i] /= l;
                double wrap = Math.max((Lin.dot(nn, L1) + .3) / 1.3, 0), back = Math.max(Lin.dot(nn, L2), 0) * .3; double[] amb = mix(new double[]{.07, .08, .1}, new double[]{.26, .3, .34}, nn[1] * .5 + .5);
                double[] Hh = {L1[0] + V[0], L1[1] + V[1], L1[2] + V[2]}; l = Lin.norm(Hh); for (int i = 0; i < 3; i++) Hh[i] /= l; double spec = Math.pow(Math.max(Lin.dot(nn, Hh), 0), 40) * .2; double rim = Math.pow(1 - Math.max(Lin.dot(nn, V), 0), 3);
                double[] rim3 = {.3, .8, .9}; int rgb = 0; double fres = Math.pow(1 - Math.max(Lin.dot(nn, V), 0), 2.2), lines2 = .5 + .5 * Math.sin(wp[1] * 260), band = ss(.07, 0, Math.abs(wp[1] - ((TIME * .45) % 2.4 - .2)));
                double[] hc = {.30, .92, 1}, sc = {.2, .8, 1}, rc = {.25, .85, 1};
                for (int i = 0; i < 3; i++) { double cc2 = holo ? alb[i] * (.22 + .62 * wrap) + hc[i] * fres * 1.15 + sc[i] * (.06 * lines2 + .5 * band) + spec * .6 : alb[i] * (amb[i] + .78 * wrap + back) + spec + rim * rim3[i] * .4 + rim * rc[i] * .25; rgb = (rgb << 8) | (int) (255 * cl(cc2)); } img.setRGB(x, y, rgb); } }
        // scan wireframe on top (additive, depth tested like BodyGLView's GL_LINES pass)
        boolean holo = layer == 0; double[] lc0 = {.35, .95, 1};
        for (int e = 0; e < rm.edge.length; e += 2) { int a = rm.edge[e] & 0xffff, b = rm.edge[e + 1] & 0xffff; double[] A = S[a], B = S[b];
            int steps = (int) Math.max(1, Math.ceil(Math.max(Math.abs(B[0] - A[0]), Math.abs(B[1] - A[1]))));
            double fv = .5 * (f[a] + f[b]), cv = .5 * (c[a] + c[b]); double[] lc = lc0;
            if (!holo && mode == 2) { double tq = cl(fv * .5 + .5); lc = mix(lc0, mix(new double[]{.35, .08, .16}, new double[]{1, .33, .33}, tq), cl(cv)); }
            else if (!holo && mode == 1) { double xx = fv * 1.4; double[] mid = {.9, .93, .95}; lc = mix(lc0, xx < 0 ? mix(mid, new double[]{.15, .45, 1}, cl(-xx)) : mix(mid, new double[]{1, .4, .22}, cl(xx)), cl(cv)); }
            else if (!holo && mode == 3) lc = mix(lc0, mix(mix(new double[]{.33, .34, .42}, new double[]{.98, .78, .3}, cl(fv * 2)), new double[]{.2, .92, .72}, cl(fv * 2 - 1)), 1);
            double alpha = holo ? .42 : .16;
            for (int t = 0; t <= steps; t++) { double u = t / (double) steps; int x = (int) (A[0] + u * (B[0] - A[0])), y = (int) (A[1] + u * (B[1] - A[1])); if (x < 0 || y < 0 || x >= W || y >= H) continue;
                double z = A[2] + u * (B[2] - A[2]); if (z > zb[y * W + x] + .02) continue; int o = img.getRGB(x, y), rgb = 0;
                for (int i = 0; i < 3; i++) { int ch = (o >> (16 - 8 * i)) & 255; rgb = (rgb << 8) | (int) Math.min(255, ch + 255 * lc[i] * alpha); } img.setRGB(x, y, rgb); } }
        return img;
    }

    // ---------- simulated wrist IMU (left wrist) driving the real PoseEstimator ----------
    static double[] quatFromTo(double[] d) { // rotation taking device x (1,0,0) to d, minimal twist
        double[] x = {1, 0, 0}; double c = x[0] * d[0] + x[1] * d[1] + x[2] * d[2];
        double[] ax = {x[1] * d[2] - x[2] * d[1], x[2] * d[0] - x[0] * d[2], x[0] * d[1] - x[1] * d[0]};
        double w = 1 + c; if (w < 1e-6) return new double[]{0, 0, 1, 0};
        double n = Math.sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2] + w * w);
        return new double[]{ax[0] / n, ax[1] / n, ax[2] / n, w / n};
    }
    static double[] rotT(double[] q, double[] v) { // R^T v (world -> device)
        double x = -q[0], y = -q[1], z = -q[2], w = q[3];
        double[] t = {2 * (y * v[2] - z * v[1]), 2 * (z * v[0] - x * v[2]), 2 * (x * v[1] - y * v[0])};
        return new double[]{v[0] + w * t[0] + (y * t[2] - z * t[1]), v[1] + w * t[1] + (z * t[0] - x * t[2]), v[2] + w * t[2] + (x * t[1] - y * t[0])};
    }
    static double[] dirOf(double el, double az) { return new double[]{Math.cos(el) * Math.cos(az), Math.cos(el) * Math.sin(az), Math.sin(el)}; }
    static double lerp(double a, double b, double t) { t = cl(t); t = t * t * (3 - 2 * t); return a + (b - a) * t; }

    static double[] qmul(double[] a, double[] b) {
        return new double[]{a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1], a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0], a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3], a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }
    static double smooth(double x) { x = cl(x); return .5 - .5 * Math.cos(Math.PI * x); }
    /** body yaw (rad) of the scripted wearer */
    static double yawAt(double t) { return 1.4 * smooth((t - 2) / 1.3); }
    /** vertical body displacement (m) */
    static double zAt(double t) { return -.42 * smooth((t - 10) / 1.0) + .42 * smooth((t - 14.5) / 1.0); }
    static boolean air(double t) { return t > 17 && t < 17.38; }
    /** world forearm direction (x = forward, y = left, z = up) in the body frame, before body yaw */
    static double[] script(double t) {
        double el, az;
        if (t < 6) { el = -1.5; az = 0; }
        else if (t < 8) { el = lerp(-1.5, -.05, (t - 6) / 1.1); az = lerp(0, -.75, (t - 6) / 1.1); }          // look at the watch
        else if (t < 9.3) { el = lerp(-.05, -1.5, (t - 8) / 1.0); az = lerp(-.75, 0, (t - 8) / 1.0); }
        else if (t < 18.5) { el = -1.5; az = 0; }
        else { el = -1.3; az = .38 * Math.sin(2 * Math.PI * .9 * (t - 18.5)); }                                   // walking arm swing
        return dirOf(el, az);
    }

    static void motion(Reconstruction r, List<Card> cards, String out) throws Exception {
        PoseEstimator pe = r.pose;
        for (int i = 0; i < 5000; i++) pe.personal.heading(0, 1);
        long t0 = 1_000_000; double fsI = 50, dtS = 1 / fsI; int frame = 0; double[] qPrev = null;
        java.util.Random rnd = new java.util.Random(1);
        for (int k = 0; k < (int) (27 * fsI); k++) {
            double t = k / fsI; long ms = t0 + (long) (t * 1000);
            double yaw = yawAt(t);
            double[] qd = quatFromTo(script(t)), qy = {0, 0, Math.sin(yaw / 2), Math.cos(yaw / 2)}, q = qmul(qy, qd);
            double az = (zAt(t + dtS) - 2 * zAt(t) + zAt(t - dtS)) / (dtS * dtS);
            double bounce = t > 18.5 ? 2.6 * Math.sin(2 * Math.PI * 1.8 * (t - 18.5)) : 0;
            double f = 9.81 + az + bounce;
            if (air(t)) f = .4; else if (t >= 17.38 && t < 17.44) f = 26;
            double[] acc = rotT(q, new double[]{0, 0, f});
            for (int c = 0; c < 3; c++) acc[c] += .04 * rnd.nextGaussian();
            pe.accel(acc[0], acc[1], acc[2], ms);
            double[] w = {0, 0, 0};
            if (qPrev != null) { double[] dq = qmul(new double[]{-qPrev[0], -qPrev[1], -qPrev[2], qPrev[3]}, q); double sg = dq[3] < 0 ? -1 : 1; for (int c = 0; c < 3; c++) w[c] = 2 * sg * dq[c] / dtS; }
            qPrev = q;
            pe.gyro(w[0] + .01 * rnd.nextGaussian(), w[1] + .01 * rnd.nextGaussian(), w[2] + .01 * rnd.nextGaussian(), ms);
            pe.rotation(q[0], q[1], q[2], q[3], ms);
            if (k % 4 == 0) {
                double ang = .35; POSE_NOW = ms;
                BufferedImage img = body(r, r.snapshot().wall + (frame * 70L) % 900, 0, ang);
                String say = t < 2 ? "가만히 서 있는 중" : t < 6 ? "어? 왼쪽으로 돌았네요" : t < 9.5 ? "시계 보는 중이네요!" : t < 13.5 ? "앉았네요, 좀 쉬어요" : t < 16.5 ? "일어났다!" : t < 18.5 ? "점프!" : "같이 걷는 중!";
                SAY = say; TALK = 0; BLINK = frame % 40 == 30 ? 1 : 0;
                String act = pe.cadence > 0 ? pe.activity : pe.seated() ? "앉아 있어요" : "서 있어요";
                String sub = (pe.event.isEmpty() ? "" : "감지: " + pe.event + " · ") + String.format(Locale.ROOT, "회전 %.0f°", Math.toDegrees(pe.bodyYaw));
                List<Card> c2 = new ArrayList<>();
                c2.add(new Card("자세", act, "", sub, null, -1, 0xff5fb8ff, 0));
                hud(img, c2, 0, 0, 0, r.meanConfidence(0));
                ImageIO.write(round(img), "png", new File(out + String.format("/m%04d.png", frame++)));
                if (k % 50 == 0) System.out.printf(Locale.ROOT, "t=%.0f event=%s seat=%s yaw=%.2f z=%.2f cad=%.2f%n", t, pe.event, pe.seated(), pe.bodyYaw, pe.zWrist, pe.cadence);
            }
        }
        System.out.println("motion frames " + frame + " cadence " + pe.cadence);
    }
}
