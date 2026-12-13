package app.s.wear;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import androidx.core.graphics.PathParser;

/** The S companion character drawn on Canvas (same design as s-pc/web/hub/buddy.js; Wear OS has no WebView). */
final class BuddyView extends View {
    static final int[][] PAL = { // body, shade, cheek, ink
            {0xff8fe3d6, 0xff5cc4b4, 0xffffb3c1, 0xff0d2b28}, // jarvis
            {0xffc6b6ff, 0xff9d88f0, 0xffffb3d0, 0xff1d1640}, // pc
            {0xffffd08a, 0xfff2ad55, 0xffff9f9f, 0xff3a2408}, // phone
            {0xff9fd8ff, 0xff6fb6ea, 0xffffb3c1, 0xff0c2638}, // watch
            {0xffb9c8cf, 0xff8ea2ab, 0xfff4b4c0, 0xff1a262c}};
    String kind = "jarvis", mood = "idle";
    boolean animate = true;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final long t0 = System.currentTimeMillis();

    BuddyView(Context c) { super(c); }
    BuddyView set(String kind, String mood, boolean animate) { this.kind = kind == null ? "node" : kind; this.mood = mood; this.animate = animate; invalidate(); return this; }

    static int pal(String kind) { switch (kind) { case "jarvis": return 0; case "pc": return 1; case "phone": return 2; case "watch": return 3; } return 4; }
    static Path path(String d) { return PathParser.createPathFromPathData(d); }
    static final Path BELLY = path("M20 70 Q50 98 80 70 Q80 88 50 90 Q20 88 20 70Z"), STAR = path("M50 1 L52.4 6.6 L58 9 L52.4 11.4 L50 17 L47.6 11.4 L42 9 L47.6 6.6Z"),
            BAND = path("M22 46 Q22 26 50 24 Q78 26 78 46"), LEAF = path("M50 20 Q49 12 43 8 Q51 6 54 13 Q58 7 65 9 Q59 13 51 20Z"),
            WAVE_L = path("M9 46 Q4 56 9 66"), WAVE_R = path("M91 46 Q96 56 91 66");
    static Path mouth(String m) {
        switch (m) {
            case "happy": return path("M41 64 Q50 75 59 64 Q50 69 41 64Z");
            case "talk": return path("M44 65 Q50 72 56 65 Q50 68 44 65Z");
            case "listen": return path("M45 66 Q50 69 55 66");
            case "sad": return path("M43 69 Q50 64 57 69");
            case "sleep": return path("M45 67 L55 67");
            case "think": { Path o = new Path(); o.addOval(new RectF(47, 64.6f, 53, 69.4f), Path.Direction.CW); return o; }
        }
        return path("M43 66 Q50 71 57 66");
    }

    void fill(int c, float alpha) { p.setStyle(Paint.Style.FILL); p.setColor(c); p.setAlpha((int) (255 * alpha)); }
    void stroke(int c, float w) { p.setStyle(Paint.Style.STROKE); p.setColor(c); p.setAlpha(255); p.setStrokeWidth(w); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); }

    @Override protected void onDraw(Canvas c) {
        int[] k = PAL[pal(kind)];
        int body = k[0], shade = k[1], cheek = k[2], ink = k[3];
        if ("sleep".equals(mood)) { body = desat(body); shade = desat(shade); }
        float s = Math.min(getWidth(), getHeight()) / 100f;
        float t = animate ? (System.currentTimeMillis() - t0) / 1000f : 0;
        c.save();
        c.translate((getWidth() - 100 * s) / 2, (getHeight() - 100 * s) / 2);
        c.scale(s, s);
        fill(0xff000000, .25f);
        c.drawOval(new RectF(24, 90, 76, 98), p);
        c.save();
        float bob = "happy".equals(mood) ? (float) Math.max(0, Math.sin(t * 7)) * 6 : (float) (Math.sin(t * 2 * Math.PI / 3.2) * 1.6 + 1.6);
        c.translate(0, -bob);
        switch (kind) {
            case "jarvis":
                stroke(shade, 2.4f); c.drawLine(50, 19, 50, 9, p);
                fill(0xfffff3a8, 1); c.save(); float sc = animate ? (float) (0.88 + 0.12 * Math.cos(t * 2.6)) : 1; c.scale(sc, sc, 50, 9); c.drawPath(STAR, p); c.restore(); break;
            case "pc":
                stroke(ink, 3); p.setAlpha(190); c.drawPath(BAND, p);
                fill(ink, .8f); c.drawRoundRect(new RectF(15, 44, 24, 59), 4, 4, p); c.drawRoundRect(new RectF(76, 44, 85, 59), 4, 4, p); break;
            case "phone": fill(0xff8fdc8c, 1); c.drawPath(LEAF, p); break;
            case "watch": fill(shade, 1); c.drawCircle(27, 25, 7, p); c.drawCircle(73, 25, 7, p); break;
        }
        fill(body, 1); c.drawRoundRect(new RectF(14, 20, 86, 90), 33, 33, p);
        fill(shade, .45f); c.drawPath(BELLY, p);
        fill(0xffffffff, .45f); c.drawOval(new RectF(25, 27, 43, 37), p);
        boolean closed = "sleep".equals(mood) || "happy".equals(mood);
        if (closed) {
            stroke(ink, 3);
            float yy = "happy".equals(mood) ? 47 : 56;
            Path e = new Path(); e.moveTo(33, 53); e.quadTo(38, yy, 43, 53); e.moveTo(57, 53); e.quadTo(62, yy, 67, 53); c.drawPath(e, p);
        } else {
            float ey = "think".equals(mood) ? 50 : 53, ry = "listen".equals(mood) ? 8.6f : 7.4f;
            float blink = animate && (t % 4.6f) > 4.35f ? .12f : 1f;
            c.save(); c.scale(1, blink, 50, ey);
            fill(ink, 1); c.drawOval(new RectF(32.4f, ey - ry, 43.6f, ey + ry), p); c.drawOval(new RectF(56.4f, ey - ry, 67.6f, ey + ry), p);
            fill(0xffffffff, 1); c.drawCircle(40, ey - 3, 2.1f, p); c.drawCircle(64, ey - 3, 2.1f, p);
            c.restore();
        }
        fill(cheek, .75f); c.drawOval(new RectF(22, 60.4f, 34, 67.6f), p); c.drawOval(new RectF(66, 60.4f, 78, 67.6f), p);
        Path m = mouth(mood);
        c.save();
        if ("talk".equals(mood) && animate) c.scale(1, 1 + 0.7f * (float) Math.abs(Math.sin(t * 10)), 50, 66);
        if ("happy".equals(mood) || "talk".equals(mood)) { fill(ink, 1); c.drawPath(m, p); }
        stroke(ink, 2.6f); c.drawPath(m, p);
        c.restore();
        c.restore();
        if ("think".equals(mood)) {
            float[][] d = {{80, 20, 3.4f}, {89, 12, 2.6f}, {95, 5, 1.9f}};
            for (int i = 0; i < 3; i++) { fill(0xffffffff, animate ? (float) (0.3 + 0.7 * Math.max(0, Math.sin(t * 5 - i))) : .6f); c.drawCircle(d[i][0], d[i][1], d[i][2], p); }
        } else if ("listen".equals(mood)) {
            stroke(shade, 2.4f); p.setAlpha(animate ? (int) (255 * (0.5 + 0.5 * Math.sin(t * 6))) : 255); c.drawPath(WAVE_L, p); c.drawPath(WAVE_R, p);
        } else if ("sleep".equals(mood)) {
            fill(shade, 1); p.setTextSize(13); p.setFakeBoldText(true); c.drawText("z", 76, 22, p); p.setFakeBoldText(false);
        }
        c.restore();
        if (animate && isShown()) postInvalidateDelayed(40);
    }

    static int desat(int c) { int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255, l = (r * 3 + g * 6 + b) / 10; return 0xff000000 | ((r + l) / 2) << 16 | ((g + l) / 2) << 8 | (b + l) / 2; }
}
