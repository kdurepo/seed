package app.s.wear.memory;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Raw sensor access for Jarvis. It does not decide what to measure: Jarvis lists what the device has,
 * picks sensors and a window, and gets back statistics plus a short down-sampled series to reason over or draw.
 */
public final class SensorHub {
    private final SensorManager sm;
    private final Context ctx;

    public SensorHub(Context c) { ctx = c.getApplicationContext(); sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE); }

    static String key(Sensor s) {
        switch (s.getType()) {
            case Sensor.TYPE_HEART_RATE: return "heart_rate";
            case Sensor.TYPE_ACCELEROMETER: return "accelerometer";
            case Sensor.TYPE_GYROSCOPE: return "gyroscope";
            case Sensor.TYPE_PRESSURE: return "pressure";
            case Sensor.TYPE_LIGHT: return "light";
            case Sensor.TYPE_MAGNETIC_FIELD: return "magnetic_field";
            case Sensor.TYPE_GRAVITY: return "gravity";
            case Sensor.TYPE_LINEAR_ACCELERATION: return "linear_acceleration";
            case Sensor.TYPE_ROTATION_VECTOR: return "rotation_vector";
            case Sensor.TYPE_STEP_COUNTER: return "step_counter";
            case Sensor.TYPE_AMBIENT_TEMPERATURE: return "temperature";
            case Sensor.TYPE_RELATIVE_HUMIDITY: return "humidity";
            case Sensor.TYPE_HEART_BEAT: return "heart_beat";
            case Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT: return "offbody";
        }
        String t = s.getStringType();
        return t == null ? "type_" + s.getType() : t.replace("com.samsung.", "samsung.").replace("android.sensor.", "").toLowerCase(Locale.ROOT);
    }

    public JSONObject list() throws Exception {
        JSONArray a = new JSONArray();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Sensor s : sm.getSensorList(Sensor.TYPE_ALL)) {
            String k = key(s);
            if (!seen.add(k)) continue;
            a.put(new JSONObject().put("id", k).put("name", s.getName()).put("vendor", s.getVendor()).put("max_hz", s.getMinDelay() > 0 ? Math.round(1e6 / s.getMinDelay()) : 0));
        }
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        JSONObject o = new JSONObject().put("sensors", a);
        if (b != null) o.put("battery_percent", Math.round(100f * b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100))));
        o.put("note", "ECG, PPG (green/IR/red) and the whole-body reconstruction are available through open_body_hud and the Samsung Health Sensor SDK pipeline");
        return o;
    }

    /** Samples the chosen sensors together for a few seconds. */
    public JSONObject read(JSONArray ids, double seconds) throws Exception {
        seconds = Math.max(0.5, Math.min(30, seconds));
        List<Sensor> chosen = new ArrayList<>();
        for (Sensor s : sm.getSensorList(Sensor.TYPE_ALL)) {
            String k = key(s);
            for (int i = 0; i < ids.length(); i++) if (k.equals(ids.getString(i)) && !containsType(chosen, s)) chosen.add(s);
        }
        if (chosen.isEmpty()) throw new IllegalArgumentException("no matching sensor; call sensors_list first");
        final List<List<float[]>> data = new ArrayList<>();
        final List<List<Long>> times = new ArrayList<>();
        for (int i = 0; i < chosen.size(); i++) { data.add(new ArrayList<>()); times.add(new ArrayList<>()); }
        HandlerThread th = new HandlerThread("jarvis-sensors");
        th.start();
        SensorEventListener l = new SensorEventListener() {
            public void onSensorChanged(SensorEvent e) {
                int i = chosen.indexOf(e.sensor);
                if (i < 0) return;
                synchronized (data) { if (data.get(i).size() < 4000) { data.get(i).add(e.values.clone()); times.get(i).add(e.timestamp); } }
            }
            public void onAccuracyChanged(Sensor s, int a) {}
        };
        for (Sensor s : chosen) sm.registerListener(l, s, 20000, new Handler(th.getLooper()));
        try { new CountDownLatch(1).await((long) (seconds * 1000), TimeUnit.MILLISECONDS); }
        finally { sm.unregisterListener(l); th.quitSafely(); }
        JSONObject out = new JSONObject();
        synchronized (data) {
            for (int i = 0; i < chosen.size(); i++) out.put(key(chosen.get(i)), summarize(data.get(i), times.get(i)));
        }
        return out.put("seconds", seconds);
    }

    static boolean containsType(List<Sensor> l, Sensor s) { for (Sensor x : l) if (x.getType() == s.getType()) return true; return false; }

    static JSONObject summarize(List<float[]> v, List<Long> t) throws Exception {
        JSONObject o = new JSONObject().put("samples", v.size());
        if (v.isEmpty()) return o.put("note", "no samples in the window (sensor idle, off-wrist or permission missing)");
        double span = (t.get(t.size() - 1) - t.get(0)) / 1e9;
        double rate = span > 0 ? (v.size() - 1) / span : 0;
        o.put("rate_hz", Math.round(rate * 10) / 10.0);
        int axes = v.get(0).length;
        JSONArray chans = new JSONArray();
        for (int a = 0; a < Math.min(axes, 4); a++) {
            JSONArray series = new JSONArray();
            for (float[] x : v) series.put((double) x[a]);
            JSONObject st = MathTool.series(series, rate);
            JSONArray down = new JSONArray();
            int step = Math.max(1, v.size() / 48);
            for (int i = 0; i < v.size(); i += step) down.put(Math.round(v.get(i)[a] * 1000) / 1000.0);
            chans.put(st.put("axis", a).put("series", down));
        }
        return o.put("channels", chans).put("last", new JSONArray(v.get(v.size() - 1)));
    }
}
