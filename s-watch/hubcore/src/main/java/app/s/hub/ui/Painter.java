package app.s.hub.ui;

/**
 * The only drawing surface the renderer knows. Android (Canvas) and the desktop preview (Java2D)
 * each implement it, so the same view node draws the same screen on both.
 * Colours are ARGB ints; 0 means "no fill" or "no stroke". Lines and arcs have round ends.
 */
public interface Painter {
    void circle(float cx, float cy, float r, int fill, int stroke, float strokeWidth);
    void roundRect(float x, float y, float w, float h, float radius, int fill, int stroke, float strokeWidth);
    /** Arc on a circle, angles in degrees, 0 = 12 o'clock, clockwise. */
    void arc(float cx, float cy, float r, float startDeg, float sweepDeg, int color, float strokeWidth);
    void line(float x1, float y1, float x2, float y2, int color, float strokeWidth);
    /** A polyline (x0, y0, x1, y1, ...), optionally closed and filled. */
    void path(float[] xy, boolean closed, int fill, int stroke, float strokeWidth);
    /**
     * Text with its baseline at y. align -1 = x is the left edge, 0 = centred on x, 1 = x is the right edge.
     * face is a font name from the theme ("sans", "mono", ...); tracking is extra letter spacing in em.
     */
    void text(String s, float x, float y, float size, String face, boolean bold, float tracking, int align, int color);
    float textWidth(String s, float size, String face, boolean bold, float tracking);
    /**
     * A layer only the host can draw, such as the live 3D body. The renderer names it and passes the
     * view's arguments; the host returns false when it has no such layer, which is reported as missing.
     */
    boolean backdrop(String kind, java.util.Map<String, Object> args, float px);
}
