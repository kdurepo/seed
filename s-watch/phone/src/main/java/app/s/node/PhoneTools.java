package app.s.node;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.AlarmClock;
import android.view.KeyEvent;
import app.s.hub.Hub;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Direct phone controls. Each one is small, visible to the person, and reversible. No messages or calls are sent on the person's behalf. */
final class PhoneTools {
    final Context ctx;
    static volatile boolean foreground;
    boolean torch;
    Ringtone ring;

    PhoneTools(Context c) { ctx = c; }

    JSONArray specs() throws JSONException {
        JSONArray a = new JSONArray();
        a.put(spec("battery", ctx.getString(R.string.tl_battery), "Phone battery level and charging state.", new JSONObject()));
        a.put(spec("flashlight", ctx.getString(R.string.tl_flashlight), "Turn the phone flashlight on or off (toggles when 'on' is omitted).", new JSONObject().put("on", new JSONObject().put("type", "boolean"))));
        a.put(spec("find_phone", ctx.getString(R.string.tl_find_phone), "Ring the phone loudly for 10 seconds so the person can find it.", new JSONObject()));
        a.put(spec("media", ctx.getString(R.string.tl_media), "Media control for whatever app is playing.", new JSONObject().put("action", new JSONObject().put("type", "string").put("enum", new JSONArray().put("play_pause").put("next").put("previous")))));
        a.put(spec("volume", ctx.getString(R.string.tl_volume), "Set media volume in percent.", new JSONObject().put("level", new JSONObject().put("type", "integer")), "level"));
        a.put(spec("set_alarm", ctx.getString(R.string.tl_set_alarm), "Set an alarm in the clock app. time is HH:mm (24h).", new JSONObject().put("time", Hub.str("HH:mm")).put("label", Hub.str("label")), "time"));
        a.put(spec("set_timer", ctx.getString(R.string.tl_set_timer), "Start a countdown timer.", new JSONObject().put("minutes", new JSONObject().put("type", "number")).put("label", Hub.str("label")), "minutes"));
        a.put(spec("open_url", ctx.getString(R.string.tl_open_url), "Open an https link on the phone.", new JSONObject().put("url", Hub.str("https URL")), "url"));
        a.put(spec("notify", ctx.getString(R.string.tl_notify), "Show a notification on the phone.", new JSONObject().put("title", Hub.str("title")).put("text", Hub.str("text")), "text"));
        a.put(spec("dial", ctx.getString(R.string.tl_dial), "Open the dialer with a number filled in. The person still presses call.", new JSONObject().put("number", Hub.str("phone number")), "number"));
        return a;
    }

    JSONObject spec(String name, String label, String desc, JSONObject props, String... req) throws JSONException {
        JSONObject f = Hub.fn(name, desc, props, req);
        f.getJSONObject("function").put("x-label", label);
        return f;
    }

    /** Compact form for the watch control grid: {name,label,description,parameters}. */
    JSONArray specsForWatch() throws JSONException {
        JSONArray out = new JSONArray(), s = specs();
        for (int i = 0; i < s.length(); i++) {
            JSONObject f = s.getJSONObject(i).getJSONObject("function");
            out.put(new JSONObject().put("name", f.getString("name")).put("label", f.optString("x-label")).put("description", f.getString("description")).put("parameters", f.getJSONObject("parameters")));
        }
        return out;
    }

    int battery() { return ((BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE)).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY); }

    JSONObject run(String name, JSONObject a) throws Exception {
        switch (name) {
            case "battery": {
                BatteryManager b = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
                return ok(ctx.getString(R.string.r_battery, battery())).put("battery", battery()).put("charging", b.isCharging());
            }
            case "flashlight": {
                CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
                String cam = null;
                for (String c : cm.getCameraIdList()) if (Boolean.TRUE.equals(cm.getCameraCharacteristics(c).get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) { cam = c; break; }
                if (cam == null) throw new IllegalStateException(ctx.getString(R.string.r_no_torch));
                torch = a.has("on") ? a.optBoolean("on") : !torch;
                cm.setTorchMode(cam, torch);
                return ok(ctx.getString(torch ? R.string.r_torch_on : R.string.r_torch_off));
            }
            case "find_phone": {
                Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (ring != null) ring.stop();
                ring = RingtoneManager.getRingtone(ctx, u);
                ring.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
                ring.play();
                new Handler(Looper.getMainLooper()).postDelayed(() -> { if (ring != null) ring.stop(); }, 10000);
                return ok(ctx.getString(R.string.r_ring));
            }
            case "media": {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                String act = a.optString("action", "play_pause");
                int key = act.equals("next") ? KeyEvent.KEYCODE_MEDIA_NEXT : act.equals("previous") ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
                return ok(ctx.getString(act.equals("next") ? R.string.r_next : act.equals("previous") ? R.string.r_prev : R.string.r_playpause));
            }
            case "volume": {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), lv = Math.max(0, Math.min(100, a.getInt("level")));
                am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * lv / 100f), AudioManager.FLAG_SHOW_UI);
                return ok(ctx.getString(R.string.r_volume, lv));
            }
            case "set_alarm": {
                String[] t = a.getString("time").trim().split(":");
                int h = Integer.parseInt(t[0].trim()), m = t.length > 1 ? Integer.parseInt(t[1].trim()) : 0;
                if (h < 0 || h > 23 || m < 0 || m > 59) throw new IllegalArgumentException(ctx.getString(R.string.r_time_format));
                Intent i = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "S")).putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                return launch(i, ctx.getString(R.string.r_alarm, h, m));
            }
            case "set_timer": {
                int sec = (int) Math.round(a.getDouble("minutes") * 60);
                if (sec <= 0 || sec > 86400) throw new IllegalArgumentException(ctx.getString(R.string.r_timer_range));
                Intent i = new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, sec).putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "S")).putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                return launch(i, ctx.getString(R.string.r_timer, sec / 60));
            }
            case "open_url": {
                Uri u = Uri.parse(a.getString("url"));
                if (!"https".equals(u.getScheme())) throw new SecurityException(ctx.getString(R.string.r_https_only));
                return launch(new Intent(Intent.ACTION_VIEW, u), ctx.getString(R.string.r_open_link));
            }
            case "notify": notify(a.optString("title", ctx.getString(R.string.app_name)), a.getString("text"), null); return ok(ctx.getString(R.string.r_notified));
            case "dial": {
                String n = a.getString("number").replaceAll("[^0-9+*#]", "");
                return launch(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + n)), ctx.getString(R.string.r_dial));
            }
        }
        throw new IllegalArgumentException(ctx.getString(R.string.r_unsupported, name));
    }

    static JSONObject ok(String text) throws JSONException { return new JSONObject().put("ok", true).put("text", text); }

    /** Android blocks activity starts from the background, so when the app is not on screen the action becomes a tap-to-run notification. */
    JSONObject launch(Intent i, String what) throws JSONException {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (foreground) { ctx.startActivity(i); return ok(ctx.getString(R.string.r_done, what)); }
        notify(ctx.getString(R.string.notif_prefix, what), ctx.getString(R.string.r_tap_to_run), PendingIntent.getActivity(ctx, (int) System.currentTimeMillis(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return ok(ctx.getString(R.string.r_tap_hint, what)).put("needsTap", true);
    }

    void notify(String title, String text, PendingIntent pi) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("s", ctx.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_HIGH));
        android.app.Notification.Builder b = new android.app.Notification.Builder(ctx, "s").setSmallIcon(R.drawable.s_icon).setContentTitle(title).setContentText(text).setAutoCancel(true);
        if (pi != null) b.setContentIntent(pi);
        nm.notify((int) (System.currentTimeMillis() % 100000), b.build());
    }
}
