package app.s.wear;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import androidx.core.graphics.PathParser;
import java.util.HashMap;
import java.util.Map;

/** 24×24 line icons (same set as s-pc/web/hub/buddy.js), drawn as a Drawable so native watch views can use them. */
final class HubIcons {
    static final Map<String, String> P = new HashMap<>();
    static {
        P.put("mic", "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM5 11a7 7 0 0 0 14 0M12 18v3");
        P.put("send", "M12 19V5M6 11l6-6 6 6");
        P.put("stop", "M8.5 6h7a2.5 2.5 0 0 1 2.5 2.5v7a2.5 2.5 0 0 1-2.5 2.5h-7A2.5 2.5 0 0 1 6 15.5v-7A2.5 2.5 0 0 1 8.5 6z");
        P.put("check", "M5 12.5l4.5 4.5L19 7.5");
        P.put("x", "M6 6l12 12M18 6L6 18");
        P.put("chevron", "M9 6l6 6-6 6");
        P.put("keyboard", "M5.5 6h13A2.5 2.5 0 0 1 21 8.5v7a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 15.5v-7A2.5 2.5 0 0 1 5.5 6zM7 10h.5M10.5 10h.5M14 10h.5M17 10h.5M8 14h8");
        P.put("battery", "M5.5 7h11A2.5 2.5 0 0 1 19 9.5v5a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 3 14.5v-5A2.5 2.5 0 0 1 5.5 7zM21 10.5v3M6.5 10.5v3M9.5 10.5v3");
        P.put("folder", "M3.5 7a2 2 0 0 1 2-2H10l2 2.5h6.5a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z");
        P.put("plug", "M9 3v5M15 3v5M6 8h12v3a6 6 0 0 1-12 0zM12 17v4");
        P.put("link", "M10 14a4 4 0 0 0 5.6 0l3-3a4 4 0 0 0-5.6-5.6l-1 1M14 10a4 4 0 0 0-5.6 0l-3 3a4 4 0 0 0 5.6 5.6l1-1");
        P.put("tool", "M14.5 6.5a4 4 0 0 0-5 5L4 17l3 3 5.5-5.5a4 4 0 0 0 5-5l-2.5 2.5-2.5-.5-.5-2.5z");
        P.put("flashlight", "M8 3h8l-1.5 6h-5zM9.5 9h5v11a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1zM12 13v2");
        P.put("bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4");
        P.put("music", "M9 18V6l11-2v12M9 18a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0M20 16a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0");
        P.put("volume", "M4 10v4h4l5 4V6L8 10zM16.5 9a4 4 0 0 1 0 6M19 6.5a7.5 7.5 0 0 1 0 11");
        P.put("alarm", "M19 13a7 7 0 1 1-14 0a7 7 0 1 1 14 0M12 9.5V13l2.5 2M4 5l3-2.5M20 5l-3-2.5");
        P.put("timer", "M19 13.5a7 7 0 1 1-14 0a7 7 0 1 1 14 0M12 13.5V10M10 3h4");
        P.put("call", "M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a1 1 0 0 1-1 1A16 16 0 0 1 4 5a1 1 0 0 1 1-1z");
        P.put("monitor", "M5 4h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM8 20h8M12 16v4");
        P.put("branch", "M8 5a2 2 0 1 1-4 0a2 2 0 1 1 4 0M8 19a2 2 0 1 1-4 0a2 2 0 1 1 4 0M20 8a2 2 0 1 1-4 0a2 2 0 1 1 4 0M6 7v10M18 10c0 4-6 3-12 7");
        P.put("lock", "M7.5 10.5h9a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1-2.5 2.5h-9A2.5 2.5 0 0 1 5 18v-5a2.5 2.5 0 0 1 2.5-2.5zM8 10.5V8a4 4 0 0 1 8 0v2.5");
        String[][] alias = {{"find_phone", "bell"}, {"set_alarm", "alarm"}, {"set_timer", "timer"}, {"media", "music"}, {"dial", "call"}, {"open_url", "link"}, {"notify", "bell"}, {"system_info", "monitor"}, {"git_status", "branch"}, {"lock_screen", "lock"}, {"list_dir", "folder"}};
        for (String[] a : alias) P.put(a[0], P.get(a[1]));
    }

    static Drawable get(String name, int color, int px) {
        String d = P.containsKey(name) ? P.get(name) : P.get("tool");
        Path path;
        try { path = PathParser.createPathFromPathData(d); } catch (RuntimeException e) { path = new Path(); }
        final Path fp = path;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.9f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(color);
        Drawable dr = new Drawable() {
            @Override public void draw(Canvas c) { Rect b = getBounds(); c.save(); c.translate(b.left, b.top); c.scale(b.width() / 24f, b.height() / 24f); c.drawPath(fp, p); c.restore(); }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return px; }
            @Override public int getIntrinsicHeight() { return px; }
        };
        dr.setBounds(0, 0, px, px);
        return dr;
    }
}
