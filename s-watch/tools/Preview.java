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

    static class Card { String title, value, unit, sub; float[] wave; float conf; int color, layer;
        Card(String t, String v, String u, String s, double[] w, double c, int col, int l) { title = t; value = v; unit = u; sub = s == null ? "" : s; conf = (float) c; color = col; layer = l;
            if (w != null && w.length > 120) { double[] y = new double[120]; for (int i = 0; i < 120; i++) { int a = i * w.length / 120, b = Math.max(a + 1, (i + 1) * w.length / 120); double hi = w[a], lo = w[a]; for (int k = a; k < b; k++) { hi = Math.max(hi, w[k]); lo = Math.min(lo, w[k]); } y[i] = Math.abs(hi) > Math.abs(lo) ? hi : lo; } w = y; }
            if (w != null && w.length > 1) { double lo = 1e300, hi = -1e300; for (double x : w) { lo = Math.min(lo, x); hi = Math.max(hi, x); } double d = Math.max(1e-12, hi - lo); wave = new float[w.length]; for (int i = 0; i < w.length; i++) wave[i] = (float) ((w[i] - lo) / d - .5); } } }

    static final String[] LAYERS = {"전신 복원", "혈류 맥파장", "전위장 · ECG", "신뢰도 지도", "PINN 전위장"};
    static final int[] LAYER_COLOR = {0xff8fe3d6, 0xffff7a7a, 0xffffc067, 0xff7cf0c2, 0xffb69cff};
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
        List<Card> cards = new ArrayList<>(); double bpm = 72;
        cards.add(new Card("전신 복원", Math.round(100 * r.meanConfidence(0)) + "", "%", s.fusedGain != null ? "KH + PINN" : "KH", null, r.meanConfidence(0), 0xff8fe3d6, 0));
        double[] ecgTail = Arrays.copyOfRange(ecg[1], n - 700, n);
        cards.add(new Card("심전도", "72", "bpm", s.vcgLoop != null ? String.format(Locale.ROOT, "QRS 축 %.0f°", s.vcgLoop.axisDeg) : "", ecgTail, s.electricMeanConf, 0xffffc067, 2));
        cards.add(new Card("맥파", "72", "bpm", String.format(Locale.ROOT, "PWV %.1f m/s", s.pwv), Arrays.copyOfRange(ppg[1], 130, 250), s.bloodMeanConf, 0xffff7a7a, 1));
        double[] v = new double[BodyModel.JOINTS]; for (int j = 0; j < v.length; j++) v[j] = s.estimate.gain[j];
        cards.add(new Card("가상센서", v.length + "", "개", "관측 " + Math.round(100 * s.estimate.observedFraction) + "%", v, s.estimate.observedFraction, 0xffffd28a, 2));
        cards.add(new Card("자세", "서 있음", "", "팔 " + Math.round(Math.toDegrees(r.pose.forearmElevation)) + "°", null, -1, 0xff9ad0ff, 0));
        cards.add(new Card("호흡", String.format(Locale.ROOT, "%.0f", r.personal.respRate), "/분", "", null, -1, 0xff7fd6ff, 1));
        synchronized (r.pinn) { cards.add(new Card("PINN", Math.round(100 * r.pinn.quality()) + "", "%", r.pinn.steps + " 단계", null, r.pinn.quality(), 0xffb69cff, 4)); }
        cards.add(new Card("내 몸 학습", Math.round(100 * r.personal.progress()) + "", "%", "", null, r.personal.progress(), 0xff7cf0c2, 3));
        double[] temp = new double[120]; for (int i = 0; i < 120; i++) temp[i] = 33.4 + .05 * Math.sin(i / 9.0) + .002 * i;
        cards.add(new Card("피부 온도", "33.6", "", null, temp, -1, 0xff8fb8c8, -1));
        System.out.println("cards " + cards.size() + " vcg " + (s.vcgLoop != null) + " resp " + r.personal.respRate + " pinn " + r.pinn.steps);
        String mode = a.length > 2 ? a[2] : "stills";
        long wall = s.wall;
        if (mode.equals("stills")) {
            for (int i = 0; i < cards.size(); i++) {
                int layer = cards.get(i).layer < 0 ? 0 : cards.get(i).layer;
                BufferedImage img = body(r, wall + 310, layer, .35);
                hud(img, cards, i, 0, layer, r.meanConfidence(layer));
                ImageIO.write(round(img), "png", new File(out + String.format("/card-%02d.png", i + 1)));
            }
        } else {
            int f = 0, layer = 0; double ang = .35;
            for (int i = 0; i < 8; i++) {
                layer = cards.get(i).layer < 0 ? 0 : cards.get(i).layer;
                for (int k = 0; k < 12; k++, f++) {
                    BufferedImage img = body(r, wall + (f * 70L) % 900, layer, ang); ang += .02;
                    hud(img, cards, i, 0, layer, r.meanConfidence(layer));
                    ImageIO.write(round(img), "png", new File(out + String.format("/f%04d.png", f)));
                }
                for (int k = 1; k <= 5 && i < 7; k++, f++) {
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
        circle(g, x, y, r, 0x8c0b1a20); ring(g, x, y, r, 0x5596c8c4, 1.4f);
        int c = 0xffcfe9e5; float k = r * .46f;
        if (type == 0) { ring(g, x, y, k * .55f, c, 2); for (int i = 0; i < 8; i++) { double t = i * Math.PI / 4; line(g, x + (float) Math.cos(t) * k * .8f, y + (float) Math.sin(t) * k * .8f, x + (float) Math.cos(t) * k * 1.2f, y + (float) Math.sin(t) * k * 1.2f, c, 2); } }
        else if (type == 1) { float[] z = {-1.1f, 0, -.5f, 0, -.25f, -.8f, .15f, .8f, .45f, 0, 1.1f, 0}; for (int i = 0; i < z.length - 2; i += 2) line(g, x + z[i] * k, y + z[i + 1] * k, x + z[i + 2] * k, y + z[i + 3] * k, 0xff7cf3d4, 2.2f); }
        else if (type == 2) { g.setColor(col(c)); g.setStroke(new BasicStroke(2)); g.draw(new RoundRectangle2D.Float(x - k * .6f, y - k, k * 1.2f, k * 2, k * .5f, k * .5f)); circle(g, x, y + k * .66f, k * .12f, c); }
        else for (int i = 0; i < 3; i++) { float yy = y + (i - 1) * k * .62f; Path2D d = new Path2D.Float(); d.moveTo(x - k, yy); d.lineTo(x, yy - k * .38f); d.lineTo(x + k, yy); d.lineTo(x, yy + k * .38f); d.closePath(); g.setColor(col(i == 0 ? LAYER_COLOR[layer] : c)); g.setStroke(new BasicStroke(1.8f)); g.draw(d); }
    }

    static void drawCard(Graphics2D g, Card k, float cx, float top, float cw, float ch, float s, int alpha) {
        RoundRectangle2D r = new RoundRectangle2D.Float(cx - cw / 2, top, cw, ch, s * .09f, s * .09f);
        float left = cx - cw / 2, right = cx + cw / 2, bottom = top + ch;
        g.setColor(col(0x0e1d24, Math.min(255, alpha * 175 / 255))); g.fill(r);
        g.setColor(col(k.color, alpha * 90 / 255)); g.setStroke(new BasicStroke(1.2f)); g.draw(r);
        circle(g, left + s * .04f, top + s * .045f, s * .011f, (alpha << 24) | (k.color & 0xffffff));
        g.setFont(font(s * .034f, true)); g.setColor(col(0xbcd6d3, alpha)); g.drawString(k.title, left + s * .065f, top + s * .057f);
        if (k.conf >= 0) { g.setFont(font(s * .03f, false)); g.setColor(col(0x7f9a9e, alpha)); String c = Math.round(k.conf * 100) + "%"; g.drawString(c, right - s * .035f - g.getFontMetrics().stringWidth(c), top + s * .057f); }
        float vx = left + s * .04f, vy = top + ch * .67f;
        g.setFont(font(s * .085f, true)); g.setColor(col(0xeefcf9, alpha)); g.drawString(k.value, vx, vy); float vw = g.getFontMetrics().stringWidth(k.value);
        g.setFont(font(s * .032f, false)); g.setColor(col(0x9fb6bf, alpha)); g.drawString(k.unit, vx + vw + s * .012f, vy);
        if (!k.sub.isEmpty()) { g.setFont(font(s * .028f, false)); g.setColor(col(0x8aa6aa, alpha)); g.drawString(k.sub, vx, bottom - s * .03f); }
        float x0 = cx + s * .02f, ww = right - s * .04f - x0, y0 = top + ch * .5f;
        if (k.wave != null) {
            float hh = ch * .32f; Path2D p = new Path2D.Float();
            for (int i = 0; i < k.wave.length; i++) { float x = x0 + ww * i / (k.wave.length - 1), y = y0 - k.wave[i] * hh; if (i == 0) p.moveTo(x, y); else p.lineTo(x, y); }
            g.setColor(col(k.color, alpha * 220 / 255)); g.setStroke(new BasicStroke(1.6f)); g.draw(p);
        } else if (k.conf >= 0) {
            float bh = s * .014f;
            g.setColor(col(0x24343b, alpha)); g.fill(new RoundRectangle2D.Float(x0, y0 - bh / 2, ww, bh, bh, bh));
            g.setColor(col(k.color, alpha)); g.fill(new RoundRectangle2D.Float(x0, y0 - bh / 2, ww * Math.max(.04f, Math.min(1, k.conf)), bh, bh, bh));
        }
    }

    static void hud(BufferedImage img, List<Card> cards, int i, float swipe, int layer, double conf) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        float w = W, h = W, s = W, cx = w / 2, cy = h / 2;
        float rr = s * .465f;
        g.setStroke(new BasicStroke(s * .018f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        // Android drawArc: start angle clockwise from 3 o'clock; Java2D: counter-clockwise
        g.setColor(col(0x33a6d8d2)); g.draw(new Arc2D.Float(cx - rr, cy - rr, 2 * rr, 2 * rr, -215, -110, Arc2D.OPEN));
        g.setColor(col(conf > .6 ? 0xff5fe8c0 : conf > .3 ? 0xfff5c65f : 0xffff8a7a)); g.draw(new Arc2D.Float(cx - rr, cy - rr, 2 * rr, 2 * rr, -215, (float) (-110 * Math.min(1, conf)), Arc2D.OPEN));
        String chip = LAYERS[layer];
        g.setFont(font(s * .036f, true)); float tw = g.getFontMetrics().stringWidth(chip) + s * .07f;
        float top = h * .12f, chh = s * .058f;
        g.setColor(col(0x99102027)); g.fill(new RoundRectangle2D.Float(cx - tw / 2, top, tw, chh, s * .06f, s * .06f));
        circle(g, cx - tw / 2 + s * .026f, top + chh / 2, s * .009f, LAYER_COLOR[layer]);
        text(g, chip, cx + s * .012f, top + chh / 2 + s * .013f, s * .036f, 0xffe8f4f2, true);
        int legend = layer == 3 ? 3 : layer == 2 || layer == 0 || layer == 4 ? 1 : 2;
        float lw = s * .26f, lx = cx - lw / 2, ly = h * .205f, lh = s * .012f;
        int[] cols = legend == 1 ? new int[]{0xff2673ff, 0xffe6edf2, 0xffff6a38} : legend == 2 ? new int[]{0xff59142a, 0xffff5656, 0xffffd9a0} : new int[]{0xff555769, 0xfffac64d, 0xff33ebb8};
        g.setPaint(new LinearGradientPaint(lx, 0, lx + lw, 0, new float[]{0, .5f, 1}, new Color[]{col(cols[0]), col(cols[1]), col(cols[2])}));
        g.fill(new RoundRectangle2D.Float(lx, ly, lw, lh, lh, lh));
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
        for (int k = 0; k < nn; k++) circle(g, x0 + gap * k, dy, k == i ? s * .007f : s * .0045f, k == i ? 0xffe4fbf6 : 0x667f9a9e);
        float bx = cx, by = h * .935f, br = s * .04f;
        ring(g, bx, by, br * 1.25f, 0x5546707a, 2);
        g.setPaint(new GradientPaint(bx - br, by - br, col(0xffd5fff5), bx + br, by + br, col(0xff3f958d)));
        g.fill(new RoundRectangle2D.Float(bx - br, by - br * .8f, 2 * br, 1.6f * br, br * 1.2f, br * 1.2f));
        g.setColor(col(0xff0e232b)); g.fill(new RoundRectangle2D.Float(bx - br * .76f, by - br * .5f, 1.52f * br, br, br * .8f, br * .8f));
        for (int e : new int[]{-1, 1}) { float ex = bx + e * br * .32f; g.setColor(col(0xffbdfef0)); g.fill(new RoundRectangle2D.Float(ex - br * .09f, by - br * .17f, br * .18f, br * .34f, br * .16f, br * .16f)); }
        g.dispose();
    }

    static BufferedImage body(Reconstruction r, long now, int layer, double ang) {
        float[] f = new float[r.nv], c = new float[r.nv]; int mode = r.frame(now, layer, f, c);
        float[] bones = new float[22 * 16]; double[][] rots = r.pose.rotations(now); PoseEstimator.skin(rots, r.pose.rootOffset(), bones);
        int H = W; BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB); double[] zb = new double[W * H]; Arrays.fill(zb, 1e9);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) { double rr = Math.hypot((x - W / 2.0) / (W / 2.0), (y - H / 2.0) / (H / 2.0) - .05); double tt = cl(rr / 1.05); int R = (int) (255 * (.085 + (.018 - .085) * tt)), G = (int) (255 * (.17 + (.03 - .17) * tt)), B = (int) (255 * (.2 + (.042 - .2) * tt)); img.setRGB(x, y, (R << 16) | (G << 8) | B); }
        double dist = 6.1, el = .10, tx = 0, ty = .9; double ex = tx + dist * Math.sin(ang) * Math.cos(el), ey = ty + dist * Math.sin(el), ez = dist * Math.cos(ang) * Math.cos(el);
        double[] fw = {tx - ex, ty - ey, -ez}; double l = Lin.norm(fw); for (int i = 0; i < 3; i++) fw[i] /= l; double[] rt = BodyMesh.cross(fw, new double[]{0, 1, 0}); l = Lin.norm(rt); for (int i = 0; i < 3; i++) rt[i] /= l; double[] up = BodyMesh.cross(rt, fw);
        double focal = 1 / Math.tan(Math.toRadians(14));
        int nv = r.nv; double[][] P = new double[nv][], N = new double[nv][], S = new double[nv][];
        for (int v = 0; v < nv; v++) { int b = (int) r.mesh.bone[v]; int o = b * 16; double[] p = r.mesh.vertex(v), q = r.mesh.normalAt(v);
            P[v] = new double[]{bones[o] * p[0] + bones[o + 4] * p[1] + bones[o + 8] * p[2] + bones[o + 12], bones[o + 1] * p[0] + bones[o + 5] * p[1] + bones[o + 9] * p[2] + bones[o + 13], bones[o + 2] * p[0] + bones[o + 6] * p[1] + bones[o + 10] * p[2] + bones[o + 14]};
            N[v] = new double[]{bones[o] * q[0] + bones[o + 4] * q[1] + bones[o + 8] * q[2], bones[o + 1] * q[0] + bones[o + 5] * q[1] + bones[o + 9] * q[2], bones[o + 2] * q[0] + bones[o + 6] * q[1] + bones[o + 10] * q[2]};
            double[] d = {P[v][0] - ex, P[v][1] - ey, P[v][2] - ez}; double zc = Lin.dot(d, fw); S[v] = new double[]{W / 2.0 + Lin.dot(d, rt) / zc * focal * H / 2, H / 2.0 - Lin.dot(d, up) / zc * focal * H / 2, zc}; }
        short[] idx = r.mesh.index;
        for (int k = 0; k < idx.length; k += 3) { int a = idx[k] & 0xffff, b = idx[k + 1] & 0xffff, cc = idx[k + 2] & 0xffff; double[] A = S[a], B = S[b], C = S[cc];
            int x0 = (int) Math.max(0, Math.floor(Math.min(A[0], Math.min(B[0], C[0])))), x1 = (int) Math.min(W - 1, Math.ceil(Math.max(A[0], Math.max(B[0], C[0])))), y0 = (int) Math.max(0, Math.floor(Math.min(A[1], Math.min(B[1], C[1])))), y1 = (int) Math.min(H - 1, Math.ceil(Math.max(A[1], Math.max(B[1], C[1]))));
            double den = (B[1] - C[1]) * (A[0] - C[0]) + (C[0] - B[0]) * (A[1] - C[1]); if (Math.abs(den) < 1e-12) continue;
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) { double px = x + .5, py = y + .5; double w0 = ((B[1] - C[1]) * (px - C[0]) + (C[0] - B[0]) * (py - C[1])) / den, w1 = ((C[1] - A[1]) * (px - C[0]) + (A[0] - C[0]) * (py - C[1])) / den, w2 = 1 - w0 - w1; if (w0 < 0 || w1 < 0 || w2 < 0) continue;
                double z = w0 * A[2] + w1 * B[2] + w2 * C[2]; if (z >= zb[y * W + x]) continue; zb[y * W + x] = z;
                double[] nn = {w0 * N[a][0] + w1 * N[b][0] + w2 * N[cc][0], w0 * N[a][1] + w1 * N[b][1] + w2 * N[cc][1], w0 * N[a][2] + w1 * N[b][2] + w2 * N[cc][2]}; l = Lin.norm(nn); for (int i = 0; i < 3; i++) nn[i] /= l;
                double[] wp = {w0 * P[a][0] + w1 * P[b][0] + w2 * P[cc][0], w0 * P[a][1] + w1 * P[b][1] + w2 * P[cc][1], w0 * P[a][2] + w1 * P[b][2] + w2 * P[cc][2]}; double[] V = {ex - wp[0], ey - wp[1], ez - wp[2]}; l = Lin.norm(V); for (int i = 0; i < 3; i++) V[i] /= l; if (Lin.dot(nn, V) < 0) for (int i = 0; i < 3; i++) nn[i] = -nn[i];
                double fv = w0 * f[a] + w1 * f[b] + w2 * f[cc], cv = w0 * c[a] + w1 * c[b] + w2 * c[cc];
                double[] base = {.6, .65, .7}, fc = base; double amt = 0;
                if (mode == 1) { double xx = fv * 1.4; double[] mid = {.9, .93, .95}; fc = xx < 0 ? mix(mid, new double[]{.15, .45, 1}, cl(-xx)) : mix(mid, new double[]{1, .4, .22}, cl(xx)); amt = cv; }
                else if (mode == 2) { double tq = cl(fv * .5 + .5); fc = mix(new double[]{.35, .08, .16}, new double[]{1, .33, .33}, tq); for (int i = 0; i < 3; i++) fc[i] += new double[]{.4, .32, .18}[i] * Math.pow(tq, 4); amt = cv; }
                else if (mode == 3) { fc = mix(mix(new double[]{.33, .34, .42}, new double[]{.98, .78, .3}, cl(fv * 2)), new double[]{.2, .92, .72}, cl(fv * 2 - 1)); amt = 1; }
                double[] alb = mix(base, fc, cl(amt) * .95);
                double[] L1 = {-.45, .8, .6}; l = Lin.norm(L1); for (int i = 0; i < 3; i++) L1[i] /= l; double[] L2 = {.7, .15, -.45}; l = Lin.norm(L2); for (int i = 0; i < 3; i++) L2[i] /= l;
                double wrap = Math.max((Lin.dot(nn, L1) + .3) / 1.3, 0), back = Math.max(Lin.dot(nn, L2), 0) * .3; double[] amb = mix(new double[]{.07, .08, .1}, new double[]{.26, .3, .34}, nn[1] * .5 + .5);
                double[] Hh = {L1[0] + V[0], L1[1] + V[1], L1[2] + V[2]}; l = Lin.norm(Hh); for (int i = 0; i < 3; i++) Hh[i] /= l; double spec = Math.pow(Math.max(Lin.dot(nn, Hh), 0), 40) * .2; double rim = Math.pow(1 - Math.max(Lin.dot(nn, V), 0), 3);
                double[] rim3 = {.3, .8, .9}; int rgb = 0; for (int i = 0; i < 3; i++) { double cc2 = alb[i] * (amb[i] + .78 * wrap + back) + spec + rim * rim3[i] * .4; rgb = (rgb << 8) | (int) (255 * cl(cc2)); } img.setRGB(x, y, rgb); } }
        return img;
    }
}
