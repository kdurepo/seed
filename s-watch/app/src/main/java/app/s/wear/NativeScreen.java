package app.s.wear;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** Transparent HUD over the 3D body: confidence arc, layer chip, controls, assistant, and a swipeable sensor card bar. */
final class NativeScreen extends View {
    interface Actions { void listen(); void settings(); void sensors(); void phone(); void layer(); void card(int layer); boolean pick(float x, float y); }

    /** One sensor card: title, main value + unit, one short line, optional waveform, confidence (<0 = none), 3D layer to show. */
    static final class Card {
        final String key, title, value, unit, sub; String line = ""; final float[] wave; final float conf; final int color, layer;
        Card(String key, String title, String value, String unit, String sub, double[] wave, double conf, int color, int layer) {
            this.key = key; this.title = title; this.value = value; this.unit = unit; this.sub = sub == null ? "" : sub;
            this.wave = norm(wave); this.conf = (float) conf; this.color = color; this.layer = layer;
        }
        Card say(String s) { line = s == null ? "" : s; return this; }
        private static float[] norm(double[] x) {
            if (x == null || x.length < 2) return null;
            if (x.length > 120) { double[] y = new double[120]; for (int i = 0; i < 120; i++) { int a = i * x.length / 120, b = Math.max(a + 1, (i + 1) * x.length / 120); double hi = x[a], lo = x[a]; for (int k = a; k < b; k++) { hi = Math.max(hi, x[k]); lo = Math.min(lo, x[k]); } y[i] = Math.abs(hi) > Math.abs(lo) ? hi : lo; } x = y; }
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (double v : x) { lo = Math.min(lo, v); hi = Math.max(hi, v); }
            double d = Math.max(1e-12, hi - lo); float[] r = new float[x.length];
            for (int i = 0; i < x.length; i++) r[i] = (float) ((x[i] - lo) / d - .5);
            return r;
        }
    }

    static final String[] LAYERS = {Txt.s(R.string.t_native_811e02), Txt.s(R.string.t_native_d9652f), Txt.s(R.string.t_bodymo_342af6), Txt.s(R.string.t_native_1d147e), Txt.s(R.string.t_native_b455ea)};
    static final int[] LAYER_COLOR = {0xff4fe3ff, 0xffd06bff, 0xffff4d7a, 0xff5cf2c8, 0xffa98bff};
    static final int CYAN = 0xff4fe3ff, MAGENTA = 0xffff4fa8, NAVY = 0x081530;
    private static final Typeface MONO = Typeface.create("monospace", Typeface.BOLD);

    final Actions actions;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    volatile float angle = 0, zoom = 1, focusX, focusY;
    private float lastX, hr;
    private boolean moved, collecting, linked;
    private int layer;
    private String region = Txt.s(R.string.t_native_934dd2), state = "", message = "", source = Txt.s(R.string.t_native_19b6fc), status = "", detail = "";
    private long messageAt;
    private float confidence;
    private int legend; // Reconstruction.MODE_*
    private float[] waveform = new float[0];
    private volatile java.util.List<Card> cards = new java.util.ArrayList<>();
    private String cardKey = "";
    private float downX, downY, swipe; // horizontal card offset while dragging
    private boolean cardDrag;
    private volatile float mood = .7f;
    private int pokes;
    static final String[] HELLO = {Txt.s(R.string.t_native_1940e8), Txt.s(R.string.t_native_4d7936), Txt.s(R.string.t_native_031779), Txt.s(R.string.t_native_87af0c), Txt.s(R.string.t_native_337b6e)};

    NativeScreen(Context c, Actions callbacks) {
        super(c);
        actions = callbacks;
        setContentDescription("S");
        setBackgroundColor(Color.TRANSPARENT);
    }

    void update(String s, String m) { state = s; if (m != null && !m.isEmpty()) { message = m; messageAt = System.currentTimeMillis(); } else if (m != null && s.isEmpty()) message = ""; invalidate(); }
    void body(BodyDynamics.Frame f) { invalidate(); }
    void field(double[] x) { }
    void layer(int v) { layer = v; setContentDescription("S · " + LAYERS[v]); invalidate(); }
    void linked(boolean v) { linked = v; invalidate(); }
    void focus(String label, float x, float y, float z) { region = label; focusX = x; focusY = y; zoom = z; invalidate(); }
    void heart(float h) { hr = h; invalidate(); }
    void collecting(boolean v) { collecting = v; invalidate(); }
    void wave(double[] x) {
        if (x.length < 2) return;
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (double v : x) { lo = Math.min(lo, v); hi = Math.max(hi, v); }
        double d = Math.max(1e-9, hi - lo);
        waveform = new float[x.length];
        for (int i = 0; i < x.length; i++) waveform[i] = (float) ((x[i] - lo) / d - .5);
        invalidate();
    }

    void cards(java.util.List<Card> list) { cards = list; invalidate(); }
    /** Character speech bubble. */
    void say(String m) { if (m == null || m.isEmpty()) return; message = m; messageAt = System.currentTimeMillis(); invalidate(); }
    void mood(float m) { mood = m; }
    float mood() { return mood; }
    boolean talking() { return state.equals("speak") || (!message.isEmpty() && System.currentTimeMillis() - messageAt < 1600); }

    private int cardIndex(java.util.List<Card> list) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).key.equals(cardKey)) return i;
        return 0;
    }

    private void flip(int dir) {
        java.util.List<Card> list = cards; if (list.isEmpty()) return;
        int i = Math.floorMod(cardIndex(list) + dir, list.size());
        cardKey = list.get(i).key; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        actions.card(list.get(i).layer);
        say(list.get(i).line);
    }

    /** HUD corner brackets around r. */
    private void brackets(Canvas c, RectF r, float len, int color, float w) {
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setStrokeCap(Paint.Cap.SQUARE); p.setColor(color);
        p.setShadowLayer(w * 3, 0, 0, color);
        float l = r.left, t = r.top, rt = r.right, b = r.bottom;
        c.drawLine(l, t, l + len, t, p); c.drawLine(l, t, l, t + len, p);
        c.drawLine(rt, t, rt - len, t, p); c.drawLine(rt, t, rt, t + len, p);
        c.drawLine(l, b, l + len, b, p); c.drawLine(l, b, l, b - len, p);
        c.drawLine(rt, b, rt - len, b, p); c.drawLine(rt, b, rt, b - len, p);
        p.clearShadowLayer(); p.setStyle(Paint.Style.FILL);
    }

    /** Neon polyline: a wide faint pass for the glow, then the bright core. */
    private void neon(Canvas c, Path path, int color, int alpha, float w) {
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.ROUND); p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(w * 3.2f); p.setColor((alpha * 60 / 255 << 24) | (color & 0xffffff)); c.drawPath(path, p);
        p.setStrokeWidth(w); p.setColor((alpha << 24) | (color & 0xffffff)); c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawCard(Canvas c, Card k, float cx, float top, float cw, float ch, float s, int alpha) {
        RectF r = new RectF(cx - cw / 2, top, cx + cw / 2, top + ch);
        int a = alpha << 24, rgb = k.color & 0xffffff;
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor((Math.min(255, alpha * 200 / 255) << 24) | NAVY); c.drawRoundRect(r, s * .018f, s * .018f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setColor((alpha * 70 / 255 << 24) | rgb); c.drawRoundRect(r, s * .018f, s * .018f, p); p.setStyle(Paint.Style.FILL);
        brackets(c, r, s * .035f, a | rgb, 2f);
        // title row
        circle(c, r.left + s * .04f, r.top + s * .045f, s * .01f, a | rgb);
        p.setTextAlign(Paint.Align.LEFT); p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); p.setTextSize(s * .033f); p.setColor(a | 0xa9e6f5);
        c.drawText(k.title, r.left + s * .065f, r.top + s * .057f, p);
        // value with glow
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); p.setTextSize(s * .085f); p.setColor(a | 0xf4fdff);
        p.setShadowLayer(s * .02f, 0, 0, (alpha * 200 / 255 << 24) | rgb);
        float vx = r.left + s * .04f, vy = r.top + ch * .67f;
        c.drawText(k.value, vx, vy, p); float vw = p.measureText(k.value); p.clearShadowLayer();
        p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL)); p.setTextSize(s * .032f); p.setColor(a | 0x8fb3c8);
        c.drawText(k.unit, vx + vw + s * .012f, vy, p);
        if (!k.sub.isEmpty()) { p.setTextSize(s * .028f); p.setColor(a | 0x7f9fb8); c.drawText(k.sub, vx, r.bottom - s * .03f, p); }
        float x0 = r.centerX() + s * .02f, ww = r.right - s * .04f - x0, y0 = r.top + ch * .5f;
        if (k.wave != null) {
            float hh = ch * .32f;
            p.setStrokeWidth(1); p.setStyle(Paint.Style.STROKE); p.setColor((alpha * 40 / 255 << 24) | 0x6fb8ff); // scope grid
            for (int g = -1; g <= 1; g++) c.drawLine(x0, y0 + g * hh, x0 + ww, y0 + g * hh, p);
            for (int g = 0; g <= 4; g++) c.drawLine(x0 + ww * g / 4, y0 - hh, x0 + ww * g / 4, y0 + hh, p);
            p.setStyle(Paint.Style.FILL);
            Path path = new Path();
            for (int i = 0; i < k.wave.length; i++) { float x = x0 + ww * i / (k.wave.length - 1), y = y0 - k.wave[i] * hh; if (i == 0) path.moveTo(x, y); else path.lineTo(x, y); }
            neon(c, path, k.color, alpha, 1.8f);
        } else if (k.conf >= 0) { // segmented HUD meter
            int seg = 10, on = Math.round(seg * Math.max(0, Math.min(1, k.conf)));
            float gap = s * .006f, sw = (ww - gap * (seg - 1)) / seg, bh = s * .022f;
            for (int i = 0; i < seg; i++) {
                p.setColor(i < Math.max(1, on) ? a | rgb : (alpha * 60 / 255 << 24) | 0x2a4a66);
                c.drawRect(x0 + i * (sw + gap), y0 - bh / 2, x0 + i * (sw + gap) + sw, y0 + bh / 2, p);
            }
        }
        p.setTextAlign(Paint.Align.CENTER);
    }

    /** Reconstruction summary for the HUD. */
    void info(String source, float confidence, int legend, String status, String detail) {
        this.source = source; this.confidence = confidence; this.legend = legend; this.status = status; this.detail = detail;
        invalidate();
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, boolean bold) {
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        p.setTextSize(size); p.setColor(color);
        c.drawText(s, x, y, p);
    }

    private void circle(Canvas c, float x, float y, float r, int col) { p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(col); c.drawCircle(x, y, r, p); }
    private void ring(Canvas c, float x, float y, float r, int col, float w) { p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setColor(col); c.drawCircle(x, y, r, p); p.setStyle(Paint.Style.FILL); }
    private void line(Canvas c, float x, float y, float a, float b, int col, float w) { p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(w); p.setColor(col); c.drawLine(x, y, a, b, p); p.setStyle(Paint.Style.FILL); }

    /** Glass button with icon: 0 settings, 1 sensors(pulse), 2 phone, 3 layers. */
    private void button(Canvas c, float x, float y, float r, int type, boolean active) {
        circle(c, x, y, r, 0xc0061226);
        p.setShadowLayer(r * .35f, 0, 0, active ? CYAN : 0x804fe3ff);
        ring(c, x, y, r, active ? CYAN : 0x994fe3ff, 1.6f);
        p.clearShadowLayer();
        int col = active ? 0xff9ff3ff : 0xffcfefff; float k = r * .46f;
        if (type == 0) {
            ring(c, x, y, k * .55f, col, 2);
            for (int i = 0; i < 8; i++) { double t = i * Math.PI / 4; line(c, x + (float) Math.cos(t) * k * .8f, y + (float) Math.sin(t) * k * .8f, x + (float) Math.cos(t) * k * 1.2f, y + (float) Math.sin(t) * k * 1.2f, col, 2); }
        } else if (type == 1) {
            float[] z = {-1.1f, 0, -.5f, 0, -.25f, -.8f, .15f, .8f, .45f, 0, 1.1f, 0};
            for (int i = 0; i < z.length - 2; i += 2) line(c, x + z[i] * k, y + z[i + 1] * k, x + z[i + 2] * k, y + z[i + 3] * k, col, 2.2f);
        } else if (type == 2) {
            p.setColor(col); p.setStrokeWidth(2); p.setStyle(Paint.Style.STROKE);
            c.drawRoundRect(x - k * .6f, y - k, x + k * .6f, y + k, k * .25f, k * .25f, p); p.setStyle(Paint.Style.FILL);
            circle(c, x, y + k * .66f, k * .12f, col);
        } else {
            for (int i = 0; i < 3; i++) {
                float yy = y + (i - 1) * k * .62f;
                Path d = new Path(); d.moveTo(x - k, yy); d.lineTo(x, yy - k * .38f); d.lineTo(x + k, yy); d.lineTo(x, yy + k * .38f); d.close();
                p.setColor(i == 0 ? LAYER_COLOR[layer] : col); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.8f); c.drawPath(d, p); p.setStyle(Paint.Style.FILL);
            }
        }
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight(), s = Math.min(w, h), cx = w / 2, cy = h / 2;
        long now = System.currentTimeMillis();
        // outer HUD tick ring (round watch edge) with a travelling marker
        float tr = s * .488f;
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.BUTT);
        for (int i = 0; i < 72; i++) {
            double t = i * Math.PI / 36; float len = i % 6 == 0 ? s * .022f : s * .011f;
            p.setStrokeWidth(i % 6 == 0 ? 1.6f : 1f); p.setColor(i % 6 == 0 ? 0x704fe3ff : 0x384fe3ff);
            c.drawLine(cx + (float) Math.cos(t) * tr, cy + (float) Math.sin(t) * tr, cx + (float) Math.cos(t) * (tr - len), cy + (float) Math.sin(t) * (tr - len), p);
        }
        double mk = (now % 12000) / 12000.0 * 2 * Math.PI;
        p.setStyle(Paint.Style.FILL); p.setShadowLayer(s * .015f, 0, 0, CYAN);
        circle(c, cx + (float) Math.cos(mk) * (tr - s * .006f), cy + (float) Math.sin(mk) * (tr - s * .006f), s * .006f, 0xffbff6ff);
        p.clearShadowLayer();
        // confidence arc around the top edge
        float rr = s * .465f; RectF arc = new RectF(cx - rr, cy - rr, cx + rr, cy + rr);
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(s * .016f);
        p.setColor(0x2a4fe3ff); c.drawArc(arc, 215, 110, false, p);
        int confCol = confidence > .6f ? CYAN : confidence > .3f ? 0xffffc04d : 0xffff4f7a;
        p.setColor(confCol); p.setShadowLayer(s * .02f, 0, 0, confCol);
        if (confidence > 0.005f) c.drawArc(arc, 215, 110 * Math.min(1, confidence), false, p);
        p.clearShadowLayer();
        // heart-rate gauge on the lower right edge (magenta), scanning sweep on the lower left (cyan)
        p.setStrokeWidth(s * .011f); p.setColor(0x30ff4fa8); c.drawArc(arc, 22, 46, false, p);
        if (hr > 0) { p.setColor(MAGENTA); p.setShadowLayer(s * .02f, 0, 0, MAGENTA); c.drawArc(arc, 22, 46 * Math.min(1, hr / 180f), false, p); p.clearShadowLayer(); }
        p.setColor(0x304fe3ff); c.drawArc(arc, 112, 46, false, p);
        float sweep = (now % 2400) / 2400f;
        p.setColor(0xb04fe3ff); c.drawArc(arc, 112 + 40 * sweep, 6, false, p);
        p.setStyle(Paint.Style.FILL);
        if (hr > 0) {
            p.setTextAlign(Paint.Align.RIGHT); p.setTypeface(MONO); p.setTextSize(s * .026f); p.setColor(0xffff8cc6);
            c.drawText(Math.round(hr) + " BPM", cx + s * .43f, cy + s * .085f, p); p.setTextAlign(Paint.Align.CENTER);
        }
        // header + layer chip in a HUD frame
        p.setTextAlign(Paint.Align.CENTER); p.setTypeface(MONO); p.setTextSize(s * .026f); p.setLetterSpacing(.18f); p.setColor(0xcc4fe3ff);
        c.drawText(getContext().getString(R.string.hud_title), cx, h * .078f, p); p.setLetterSpacing(0);
        String chip = LAYERS[layer] + (zoom > 1.01f ? " · " + region : "");
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); p.setTextSize(s * .036f); float tw = p.measureText(chip) + s * .07f;
        RectF r = new RectF(cx - tw / 2, h * .128f, cx + tw / 2, h * .128f + s * .058f);
        p.setColor(0xb0081530); c.drawRoundRect(r, s * .01f, s * .01f, p);
        brackets(c, r, s * .018f, linked ? 0xff75efbd : LAYER_COLOR[layer], 1.6f);
        circle(c, r.left + s * .026f, r.centerY(), s * .009f, linked ? 0xff75efbd : LAYER_COLOR[layer]);
        text(c, chip, cx + s * .012f, r.centerY() + s * .013f, s * .036f, 0xffe8f8ff, true);
        // controls: layers / settings at the top, sensors / phone at the sides
        button(c, w * .22f, h * .26f, s * .058f, 3, false);
        button(c, w * .78f, h * .26f, s * .058f, 0, false);
        button(c, w * .09f, h * .5f, s * .05f, 1, collecting);
        button(c, w * .91f, h * .5f, s * .05f, 2, false);
        // sensor card bar
        java.util.List<Card> list = cards;
        if (!list.isEmpty()) {
            int i = cardIndex(list); float cw = w * .7f, ch = s * .235f, top = h * .615f;
            if (Math.abs(swipe) > 1) {
                int j = Math.floorMod(i + (swipe < 0 ? 1 : -1), list.size());
                float f = Math.min(1, Math.abs(swipe) / cw);
                drawCard(c, list.get(i), cx + swipe, top, cw, ch, s, (int) (255 * (1 - .6f * f)));
                if (j != i) drawCard(c, list.get(j), cx + swipe + (swipe < 0 ? cw + s * .04f : -cw - s * .04f), top, cw, ch, s, (int) (255 * (.4f + .6f * f)));
            } else {
                // peek of the neighbouring cards so the bar reads as swipeable
                if (list.size() > 1) {
                    c.save(); c.clipRect(0, top, cx - cw / 2 - s * .012f, top + ch);
                    drawCard(c, list.get(Math.floorMod(i - 1, list.size())), cx - cw - s * .04f, top, cw, ch, s, 90); c.restore();
                    c.save(); c.clipRect(cx + cw / 2 + s * .012f, top, w, top + ch);
                    drawCard(c, list.get(Math.floorMod(i + 1, list.size())), cx + cw + s * .04f, top, cw, ch, s, 90); c.restore();
                }
                drawCard(c, list.get(i), cx, top, cw, ch, s, 255);
            }
            if (list.size() > 1 && Math.abs(swipe) <= 1) { // pulsing chevrons on both edges
                float t = (System.currentTimeMillis() % 1600) / 1600f, nudge = s * .008f * (float) Math.sin(2 * Math.PI * t);
                int ca = (int) (150 + 100 * Math.sin(2 * Math.PI * t)); int col = (ca << 24) | (CYAN & 0xffffff);
                float my = top + ch / 2, ax = s * .02f, ay = s * .03f, lx = cx - cw / 2 - s * .03f - nudge, rx = cx + cw / 2 + s * .03f + nudge;
                line(c, lx + ax / 2, my - ay, lx - ax / 2, my, col, s * .008f); line(c, lx - ax / 2, my, lx + ax / 2, my + ay, col, s * .008f);
                line(c, rx - ax / 2, my - ay, rx + ax / 2, my, col, s * .008f); line(c, rx + ax / 2, my, rx - ax / 2, my + ay, col, s * .008f);
                postInvalidateDelayed(50);
            }
            int n = list.size(); float dy = top + ch + s * .025f, gap = s * .022f, x0 = cx - gap * (n - 1) / 2;
            for (int k = 0; k < n; k++) circle(c, x0 + gap * k, dy, k == i ? s * .007f : s * .0045f, k == i ? CYAN : 0x665f86a6);
            text(c, (i + 1) + " / " + n, cx + gap * (n + 1) / 2 + s * .045f, dy + s * .009f, s * .024f, 0xaa8fd8f0, false);
        }
        // assistant bubble
        float bx = cx, by = h * .935f, br = s * .04f;
        int stateColor = state.equals("listen") ? CYAN : state.equals("think") ? 0xffa98bff : state.equals("speak") ? MAGENTA : 0x664fe3ff;
        p.setShadowLayer(br * .5f, 0, 0, stateColor); ring(c, bx, by, br * 1.25f, stateColor, 2); p.clearShadowLayer();
        circle(c, bx, by, br, 0xd0061226);
        p.setColor(0xffcff7ee); c.drawRoundRect(bx - br * .2f, by - br * .55f, bx + br * .2f, by + br * .12f, br * .2f, br * .2f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(br * .1f); c.drawArc(new RectF(bx - br * .36f, by - br * .4f, bx + br * .36f, by + br * .3f), 20, 140, false, p); p.setStyle(Paint.Style.FILL);
        line(c, bx, by + br * .3f, bx, by + br * .5f, 0xffcff7ee, br * .1f);
        // character speech bubble (points up at the character)
        if (!message.isEmpty() && System.currentTimeMillis() - messageAt < 4000) {
            p.setTextSize(s * .036f); p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            // up to two lines; a long message (e.g. a tapped body part) breaks at " · "
            String m1 = message, m2 = "";
            if (message.length() > 22) { int cut = message.lastIndexOf(" · ", 22); if (cut < 6) cut = 21; m1 = message.substring(0, cut).trim(); m2 = message.substring(cut).replaceFirst("^ · ", "").trim(); if (m2.length() > 22) m2 = m2.substring(0, 21) + "…"; }
            float tw2 = Math.max(p.measureText(m1), m2.isEmpty() ? 0 : p.measureText(m2));
            float mw = Math.min(w * .8f, tw2 + s * .07f), my = h * .55f - (m2.isEmpty() ? 0 : s * .045f), mh = s * (m2.isEmpty() ? .06f : .105f);
            RectF mr = new RectF(cx - mw / 2, my, cx + mw / 2, my + mh);
            p.setColor(0xe0081530); c.drawRoundRect(mr, s * .03f, s * .03f, p);
            Path tail = new Path(); tail.moveTo(cx - s * .02f, my + 1); tail.lineTo(cx + s * .005f, my - s * .025f); tail.lineTo(cx + s * .02f, my + 1); tail.close(); c.drawPath(tail, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.4f); p.setColor(0xcc4fe3ff); p.setShadowLayer(s * .012f, 0, 0, CYAN); c.drawRoundRect(mr, s * .03f, s * .03f, p); p.clearShadowLayer(); p.setStyle(Paint.Style.FILL);
            if (m2.isEmpty()) text(c, m1, cx, mr.centerY() + s * .013f, s * .036f, 0xffeafcff, true);
            else { text(c, m1, cx, my + s * .045f, s * .036f, 0xffeafcff, true); text(c, m2, cx, my + s * .088f, s * .032f, 0xffa9e6f5, false); }
        }
        postInvalidateDelayed(state.isEmpty() ? 200 : 80); // marker and sweep animate
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY(), w = getWidth(), h = getHeight();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: lastX = downX = x; downY = y; moved = false; cardDrag = y > h * .6f && y < h * .87f && !cards.isEmpty(); swipe = 0; return true;
            case MotionEvent.ACTION_MOVE:
                if (cardDrag) { swipe = x - downX; if (Math.abs(swipe) > 6) moved = true; invalidate(); return true; }
                float dx = x - lastX;
                if (Math.abs(dx) > 2) { angle += dx * .012f; lastX = x; moved = true; }
                return true;
            case MotionEvent.ACTION_CANCEL: swipe = 0; cardDrag = false; invalidate(); return true;
            case MotionEvent.ACTION_UP:
                if (cardDrag) {
                    float d = x - downX; swipe = 0; cardDrag = false;
                    if (Math.abs(d) > w * .12f) flip(d < 0 ? 1 : -1);
                    else if (!moved) flip(1); // tap = next card
                    invalidate(); return true;
                }
                if (!moved) {
                    if (x > w * .65f && y < h * .36f) actions.settings();
                    else if (x < w * .35f && y < h * .36f) actions.layer();
                    else if (x < w * .18f && Math.abs(y - h * .5f) < h * .1f) actions.sensors();
                    else if (x > w * .82f && Math.abs(y - h * .5f) < h * .1f) actions.phone();
                    else if (y > h * .87f) actions.listen();
                    else if (actions.pick(x, y)) invalidate(); // tapped a body part: focus it and show what is measured there
                    else { if (zoom > 1.01f) { zoom = 1; focusX = 0; focusY = 0; region = Txt.s(R.string.t_native_934dd2); } else say(HELLO[pokes++ % HELLO.length]); invalidate(); }
                }
                return true;
        }
        return true;
    }
}
