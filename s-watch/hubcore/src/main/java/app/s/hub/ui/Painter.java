package app.s.hub.ui;

/**
 * The only drawing surface the renderer knows. Android (Canvas) and the desktop preview (Java2D)
 * each implement it, so the same view node draws the same screen on both.
 * Colours are ARGB ints; 0 means "no fill" or "no stroke".
 */
public interface Painter {
    void circle(float cx, float cy, float r, int fill, int stroke, float strokeWidth);
    void roundRect(float x, float y, float w, float h, float radius, int fill, int stroke, float strokeWidth);
    /** Arc on a circle, angles in degrees, 0 = 12 o'clock, clockwise. */
    void arc(float cx, float cy, float r, float startDeg, float sweepDeg, int color, float strokeWidth);
    /** Text centred on x, with its baseline at y. */
    void text(String s, float x, float y, float size, boolean bold, int color);
    float textWidth(String s, float size, boolean bold);
}
