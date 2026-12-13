package app.s.wear;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** Transparent HUD over the 3D body: confidence arc, layer chip, controls, assistant, and a swipeable sensor card bar. */
final class NativeScreen extends View {
    interface Actions { void listen(); void settings(); void sensors(); void phone(); void layer(); void card(int layer); }

    /** One sensor card: title, main value + unit, one short line, optional waveform, confidence (<0 = none), 3D layer to show. */
    static final class Card {
        final String key, title, value, unit, sub; final float[] wave; final float conf; final int color, layer;
        Card(String key, String title, String value, String unit, String sub, double[] wave, double conf, int color, int layer) {
            this.key = key; this.title = title; this.value = value; this.unit = unit; this.sub = sub == null ? "" : sub;
            this.wave = norm(wave); this.conf = (float) conf; this.color = color; this.layer = layer;
        }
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

    static final String[] LAYERS = {"전신 복원", "혈류 맥파장", "전위장 · ECG", "신뢰도 지도", "PINN 전위장"};
    static final int[] LAYER_COLOR = {0xff8fe3d6, 0xffff7a7a, 0xffffc067, 0xff7cf0c2, 0xffb69cff};

    final Actions actions;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    volatile float angle = 0, zoom = 1, focusX, focusY;
    private float lastX, hr;
    private boolean moved, collecting, linked;
    private int layer;
    private String region = "전체", state = "", message = "", source = "입력 없음", status = "", detail = "";
    private long messageAt;
    private float confidence;
    private int legend; // Reconstruction.MODE_*
    private float[] waveform = new float[0];
    private volatile java.util.List<Card> cards = new java.util.ArrayList<>();
    private String cardKey = "";
    private float downX, downY, swipe; // horizontal card offset while dragging
    private boolean cardDrag;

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

    private int cardIndex(java.util.List<Card> list) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).key.equals(cardKey)) return i;
        return 0;
    }

    private void flip(int dir) {
        java.util.List<Card> list = cards; if (list.isEmpty()) return;
        int i = Math.floorMod(cardIndex(list) + dir, list.size());
        cardKey = list.get(i).key; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        actions.card(list.get(i).layer);
    }

    private void drawCard(Canvas c, Card k, float cx, float top, float cw, float ch, float s, int alpha) {
        RectF r = new RectF(cx - cw / 2, top, cx + cw / 2, top + ch);
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor((Math.min(255, alpha * 175 / 255) << 24) | 0x0e1d24); c.drawRoundRect(r, s * .045f, s * .045f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.2f); p.setColor((alpha * 90 / 255 << 24) | (k.color & 0xffffff)); c.drawRoundRect(r, s * .045f, s * .045f, p); p.setStyle(Paint.Style.FILL);
        int a = alpha << 24;
        // title row
        circle(c, r.left + s * .04f, r.top + s * .045f, s * .011f, a | (k.color & 0xffffff));
        p.setTextAlign(Paint.Align.LEFT); p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); p.setTextSize(s * .034f); p.setColor(a | 0xbcd6d3);
        c.drawText(k.title, r.left + s * .065f, r.top + s * .057f, p);
        if (k.conf >= 0) { p.setTextAlign(Paint.Align.RIGHT); p.setTextSize(s * .03f); p.setColor(a | 0x7f9a9e); c.drawText(Math.round(k.conf * 100) + "%", r.right - s * .035f, r.top + s * .057f, p); }
        // value
        p.setTextAlign(Paint.Align.LEFT); p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); p.setTextSize(s * .085f); p.setColor(a | 0xeefcf9);
        float vx = r.left + s * .04f, vy = r.top + ch * .67f;
        c.drawText(k.value, vx, vy, p); float vw = p.measureText(k.value);
        p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL)); p.setTextSize(s * .032f); p.setColor(a | 0x9fb6bf);
        c.drawText(k.unit, vx + vw + s * .012f, vy, p);
        if (!k.sub.isEmpty()) { p.setTextSize(s * .028f); p.setColor(a | 0x8aa6aa); c.drawText(k.sub, vx, r.bottom - s * .03f, p); }
        // waveform on the right half
        if (k.wave != null) {
            float x0 = r.centerX() + s * .02f, ww = r.right - s * .04f - x0, y0 = r.top + ch * .5f, hh = ch * .32f;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.6f); p.setColor((alpha * 220 / 255 << 24) | (k.color & 0xffffff));
            Path path = new Path();
            for (int i = 0; i < k.wave.length; i++) { float x = x0 + ww * i / (k.wave.length - 1), y = y0 - k.wave[i] * hh; if (i == 0) path.moveTo(x, y); else path.lineTo(x, y); }
            c.drawPath(path, p); p.setStyle(Paint.Style.FILL);
        } else if (k.conf >= 0) {
            float x0 = r.centerX() + s * .02f, ww = r.right - s * .04f - x0, y0 = r.top + ch * .5f, bh = s * .014f;
            p.setColor(a | 0x24343b); c.drawRoundRect(x0, y0 - bh / 2, x0 + ww, y0 + bh / 2, bh / 2, bh / 2, p);
            p.setColor(a | (k.color & 0xffffff)); c.drawRoundRect(x0, y0 - bh / 2, x0 + ww * Math.max(.04f, Math.min(1, k.conf)), y0 + bh / 2, bh / 2, bh / 2, p);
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
        circle(c, x, y, r, 0x8c0b1a20);
        ring(c, x, y, r, active ? 0xff5fe0c0 : 0x5596c8c4, 1.4f);
        int col = active ? 0xff7cf3d4 : 0xffcfe9e5; float k = r * .46f;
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
        // confidence arc around the top edge (round watch friendly)
        float rr = s * .465f; RectF arc = new RectF(cx - rr, cy - rr, cx + rr, cy + rr);
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(s * .018f);
        p.setColor(0x33a6d8d2); c.drawArc(arc, 215, 110, false, p);
        p.setColor(confidence > .6f ? 0xff5fe8c0 : confidence > .3f ? 0xfff5c65f : 0xffff8a7a);
        if (confidence > 0.005f) c.drawArc(arc, 215, 110 * Math.min(1, confidence), false, p);
        p.setStyle(Paint.Style.FILL);
        // layer chip with link dot
        String chip = LAYERS[layer] + (zoom > 1.01f ? " · " + region : "");
        p.setTextSize(s * .036f); float tw = p.measureText(chip) + s * .07f;
        RectF r = new RectF(cx - tw / 2, h * .12f, cx + tw / 2, h * .12f + s * .058f);
        p.setColor(0x99102027); c.drawRoundRect(r, s * .03f, s * .03f, p);
        circle(c, r.left + s * .026f, r.centerY(), s * .009f, linked ? 0xff75efbd : LAYER_COLOR[layer]);
        text(c, chip, cx + s * .012f, r.centerY() + s * .013f, s * .036f, 0xffe8f4f2, true);
        // legend: colour bar only
        if (legend > 0) {
            float lw = s * .26f, lx = cx - lw / 2, ly = h * .205f, lh = s * .012f;
            int[] cols = legend == 1 ? new int[]{0xff2673ff, 0xffe6edf2, 0xffff6a38} : legend == 2 ? new int[]{0xff59142a, 0xffff5656, 0xffffd9a0} : new int[]{0xff555769, 0xfffac64d, 0xff33ebb8};
            p.setShader(new LinearGradient(lx, 0, lx + lw, 0, cols, null, Shader.TileMode.CLAMP));
            c.drawRoundRect(lx, ly, lx + lw, ly + lh, lh / 2, lh / 2, p); p.setShader(null);
        }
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
            } else drawCard(c, list.get(i), cx, top, cw, ch, s, 255);
            int n = list.size(); float dy = top + ch + s * .025f, gap = s * .022f, x0 = cx - gap * (n - 1) / 2;
            for (int k = 0; k < n; k++) circle(c, x0 + gap * k, dy, k == i ? s * .007f : s * .0045f, k == i ? 0xffe4fbf6 : 0x667f9a9e);
        }
        // assistant bubble
        float bx = cx, by = h * .935f, br = s * .04f;
        int stateColor = state.equals("listen") ? 0xff71f2cf : state.equals("think") ? 0xff65b9e8 : state.equals("speak") ? 0xffefb36c : 0x5546707a;
        ring(c, bx, by, br * 1.25f, stateColor, 2);
        p.setShader(new LinearGradient(bx - br, by - br, bx + br, by + br, 0xffd5fff5, 0xff3f958d, Shader.TileMode.CLAMP));
        c.drawRoundRect(bx - br, by - br * .8f, bx + br, by + br * .8f, br * .6f, br * .6f, p); p.setShader(null);
        p.setColor(0xff0e232b); c.drawRoundRect(bx - br * .76f, by - br * .5f, bx + br * .76f, by + br * .5f, br * .4f, br * .4f, p);
        boolean blink = (android.os.SystemClock.uptimeMillis() % 4500) > 4380;
        for (int i : new int[]{-1, 1}) { float ex = bx + i * br * .32f; p.setColor(0xffbdfef0); c.drawRoundRect(ex - br * .09f, by - br * (blink ? .04f : .17f), ex + br * .09f, by + br * (blink ? .04f : .17f), br * .08f, br * .08f, p); }
        // transient message
        if (!message.isEmpty() && System.currentTimeMillis() - messageAt < 3500) {
            p.setTextSize(s * .032f);
            String m = message.length() > 46 ? message.substring(0, 45) + "…" : message;
            float mw = Math.min(w * .8f, p.measureText(m) + s * .06f);
            RectF mr = new RectF(cx - mw / 2, h * .53f, cx + mw / 2, h * .53f + s * .06f);
            p.setColor(0xd0142a31); c.drawRoundRect(mr, s * .03f, s * .03f, p);
            text(c, m, cx, mr.centerY() + s * .011f, s * .032f, 0xffeafffa, false);
        }
        postInvalidateDelayed(state.isEmpty() ? 300 : 100);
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
                    else { if (zoom > 1.01f) { zoom = 1; focusX = 0; focusY = 0; region = "전체"; } else { message = ""; } invalidate(); }
                }
                return true;
        }
        return true;
    }
}
