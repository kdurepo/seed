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
        a.put(spec("battery", "배터리", "Phone battery level and charging state.", new JSONObject()));
        a.put(spec("flashlight", "손전등", "Turn the phone flashlight on or off (toggles when 'on' is omitted).", new JSONObject().put("on", new JSONObject().put("type", "boolean"))));
        a.put(spec("find_phone", "폰 찾기", "Ring the phone loudly for 10 seconds so the person can find it.", new JSONObject()));
        a.put(spec("media", "재생/정지", "Media control for whatever app is playing.", new JSONObject().put("action", new JSONObject().put("type", "string").put("enum", new JSONArray().put("play_pause").put("next").put("previous")))));
        a.put(spec("volume", "볼륨", "Set media volume in percent.", new JSONObject().put("level", new JSONObject().put("type", "integer")), "level"));
        a.put(spec("set_alarm", "알람", "Set an alarm in the clock app. time is HH:mm (24h).", new JSONObject().put("time", Hub.str("HH:mm")).put("label", Hub.str("label")), "time"));
        a.put(spec("set_timer", "타이머", "Start a countdown timer.", new JSONObject().put("minutes", new JSONObject().put("type", "number")).put("label", Hub.str("label")), "minutes"));
        a.put(spec("open_url", "링크 열기", "Open an https link on the phone.", new JSONObject().put("url", Hub.str("https URL")), "url"));
        a.put(spec("notify", "알림", "Show a notification on the phone.", new JSONObject().put("title", Hub.str("title")).put("text", Hub.str("text")), "text"));
        a.put(spec("dial", "전화 걸기 화면", "Open the dialer with a number filled in. The person still presses call.", new JSONObject().put("number", Hub.str("phone number")), "number"));
        return a;
    }

    static JSONObject spec(String name, String label, String desc, JSONObject props, String... req) throws JSONException {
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
                return ok("배터리 " + battery() + "%").put("battery", battery()).put("charging", b.isCharging());
            }
            case "flashlight": {
                CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
                String cam = null;
                for (String c : cm.getCameraIdList()) if (Boolean.TRUE.equals(cm.getCameraCharacteristics(c).get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) { cam = c; break; }
                if (cam == null) throw new IllegalStateException("손전등이 없어요");
                torch = a.has("on") ? a.optBoolean("on") : !torch;
                cm.setTorchMode(cam, torch);
                return ok(torch ? "손전등을 켰어요" : "손전등을 껐어요");
            }
            case "find_phone": {
                Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (ring != null) ring.stop();
                ring = RingtoneManager.getRingtone(ctx, u);
                ring.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
                ring.play();
                new Handler(Looper.getMainLooper()).postDelayed(() -> { if (ring != null) ring.stop(); }, 10000);
                return ok("폰이 10초 동안 울려요");
            }
            case "media": {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                String act = a.optString("action", "play_pause");
                int key = act.equals("next") ? KeyEvent.KEYCODE_MEDIA_NEXT : act.equals("previous") ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
                return ok(act.equals("next") ? "다음 곡" : act.equals("previous") ? "이전 곡" : "재생/정지");
            }
            case "volume": {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), lv = Math.max(0, Math.min(100, a.getInt("level")));
                am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * lv / 100f), AudioManager.FLAG_SHOW_UI);
                return ok("볼륨 " + lv + "%");
            }
            case "set_alarm": {
                String[] t = a.getString("time").trim().split(":");
                int h = Integer.parseInt(t[0].trim()), m = t.length > 1 ? Integer.parseInt(t[1].trim()) : 0;
                if (h < 0 || h > 23 || m < 0 || m > 59) throw new IllegalArgumentException("시간 형식은 HH:mm");
                Intent i = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "S")).putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                return launch(i, String.format(java.util.Locale.ROOT, "%02d:%02d 알람", h, m));
            }
            case "set_timer": {
                int sec = (int) Math.round(a.getDouble("minutes") * 60);
                if (sec <= 0 || sec > 86400) throw new IllegalArgumentException("1초~24시간");
                Intent i = new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, sec).putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "S")).putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                return launch(i, (sec / 60) + "분 타이머");
            }
            case "open_url": {
                Uri u = Uri.parse(a.getString("url"));
                if (!"https".equals(u.getScheme())) throw new SecurityException("https 링크만 열 수 있어요");
                return launch(new Intent(Intent.ACTION_VIEW, u), "링크 열기");
            }
            case "notify": notify(a.optString("title", "S"), a.getString("text"), null); return ok("알림을 띄웠어요");
            case "dial": {
                String n = a.getString("number").replaceAll("[^0-9+*#]", "");
                return launch(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + n)), "전화 화면 열기");
            }
        }
        throw new IllegalArgumentException("지원하지 않는 도구: " + name);
    }

    static JSONObject ok(String text) throws JSONException { return new JSONObject().put("ok", true).put("text", text); }

    /** Android blocks activity starts from the background, so when the app is not on screen the action becomes a tap-to-run notification. */
    JSONObject launch(Intent i, String what) throws JSONException {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (foreground) { ctx.startActivity(i); return ok(what + " 완료"); }
        notify("S · " + what, "탭해서 실행", PendingIntent.getActivity(ctx, (int) System.currentTimeMillis(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return ok(what + ": 폰 알림을 탭하면 실행돼요").put("needsTap", true);
    }

    void notify(String title, String text, PendingIntent pi) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("s", "S 노드", NotificationManager.IMPORTANCE_HIGH));
        android.app.Notification.Builder b = new android.app.Notification.Builder(ctx, "s").setSmallIcon(R.drawable.s_icon).setContentTitle(title).setContentText(text).setAutoCancel(true);
        if (pi != null) b.setContentIntent(pi);
        nm.notify((int) (System.currentTimeMillis() % 100000), b.build());
    }
}
