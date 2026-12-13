package app.s.wear;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Watch management screen (native views: Wear OS has no WebView). Friends list with approval,
 * one-tap device controls, "send" (voice or typed task to Jarvis or a node), stop, and AI sharing.
 * The main watch screen is unchanged.
 */
public class HubActivity extends Activity {
    static final int BG = 0xff06090c, CARD = 0xff141b22, CARD2 = 0xff1c252e, FG = 0xffeef4f3, DIM = 0xff8c9ba3, MINT = 0xff8fe3d6,
            INK = 0xff082621, LAV = 0xffc6b6ff, PEACH = 0xffffd08a, RED = 0xffff8a8a, GREEN = 0xff86e8bf, ASK = 0xff1e1a30, WARN_BG = 0xff2e1a1d, OK_BG = 0xff163528;
    private MasterHub hub;
    private JSONObject S = new JSONObject();
    private String page = "home", nodeId, sendTo = "jarvis", draft = "";
    private boolean listening;
    private float dp;
    private FrameLayout root, sheet;
    private ScrollView scroll;
    private LinearLayout content;
    private TextView toast;
    private FrameLayout mic;
    private SpeechRecognizer speech;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newCachedThreadPool();

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            hub = MasterHub.get(this);
            dp = getResources().getDisplayMetrics().density;
            int w = getResources().getDisplayMetrics().widthPixels;
            root = new FrameLayout(this);
            root.setBackgroundColor(BG);
            scroll = new ScrollView(this);
            scroll.setVerticalScrollBarEnabled(false);
            content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            int px = Math.round(w * 0.11f);
            content.setPadding(px, Math.round(w * 0.08f), px, Math.round(w * 0.26f));
            scroll.addView(content);
            root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
            mic = new FrameLayout(this);
            mic.setBackground(round(MINT, 99));
            ImageView mi = new ImageView(this);
            mi.setImageDrawable(HubIcons.get("mic", INK, px(24)));
            mic.addView(mi, new FrameLayout.LayoutParams(px(24), px(24), Gravity.CENTER));
            mic.setOnClickListener(v -> startSend(page.equals("node") ? nodeId : page.equals("jarvis") ? "jarvis" : null));
            FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(px(54), px(54), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            ml.bottomMargin = Math.round(w * 0.04f);
            root.addView(mic, ml);
            sheet = new FrameLayout(this);
            sheet.setBackgroundColor(0xf406090c);
            sheet.setVisibility(View.GONE);
            sheet.setClickable(true);
            root.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
            toast = new TextView(this);
            toast.setTextColor(FG);
            toast.setTextSize(13);
            toast.setGravity(Gravity.CENTER);
            toast.setBackground(round(CARD2, 22));
            toast.setPadding(px(14), px(10), px(14), px(10));
            toast.setVisibility(View.GONE);
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
            tl.leftMargin = tl.rightMargin = Math.round(w * 0.13f);
            root.addView(toast, tl);
            setContentView(root);
            refresh();
        } catch (Throwable e) {
            Toast.makeText(this, getString(R.string.h_open_failed, String.valueOf(e.getMessage())), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    int px(float v) { return Math.round(v * dp); }
    static GradientDrawable round(int color, float radiusDp) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(radiusDp * android.content.res.Resources.getSystem().getDisplayMetrics().density); return g; }
    String s(int id, Object... a) { return getString(id, a); }

    void refresh() {
        try { S = hub.state(); } catch (Exception e) { S = new JSONObject(); }
        if (sheet.getVisibility() != View.VISIBLE) render();
    }

    // ---------- small view builders ----------

    TextView text(CharSequence t, float sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    LinearLayout.LayoutParams lp(int w, int h, int top) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h); l.topMargin = top; return l; }

    BuddyView buddy(String kind, String mood, int sizeDp, boolean anim) { BuddyView v = new BuddyView(this).set(kind, mood, anim); v.setLayoutParams(new LinearLayout.LayoutParams(px(sizeDp), px(sizeDp))); return v; }

    void hero(String kind, String mood, int size, String title, String say, int sayColor) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setGravity(Gravity.CENTER_HORIZONTAL);
        h.addView(buddy(kind, mood, size, true));
        TextView t = text(title, 16, FG, true); t.setGravity(Gravity.CENTER); h.addView(t);
        if (say != null) { TextView sv = text(say, 12, sayColor, false); sv.setGravity(Gravity.CENTER); h.addView(sv); }
        content.addView(h, lp(-1, -2, 0));
    }

    void section(String label) { TextView t = text(label, 11, DIM, true); t.setPadding(px(6), 0, 0, 0); content.addView(t, lp(-1, -2, px(14))); }

    View button(String label, String icon, int bg, int fg, View.OnClickListener on) {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(bg, 99));
        b.setPadding(px(10), px(10), px(10), px(10));
        if (icon != null) { ImageView i = new ImageView(this); i.setImageDrawable(HubIcons.get(icon, fg, px(16))); LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(16), px(16)); il.rightMargin = px(6); b.addView(i, il); }
        b.addView(text(label, 13, fg, true));
        b.setOnClickListener(on);
        return b;
    }

    void bigButton(String label, String icon, int bg, int fg, View.OnClickListener on) { content.addView(button(label, icon, bg, fg, on), lp(-1, px(48), px(10))); }

    void buttonRow(View a, View b) {
        LinearLayout r = new LinearLayout(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, px(42), 1); l1.rightMargin = px(3);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, px(42), 1); l2.leftMargin = px(3);
        r.addView(a, l1); r.addView(b, l2);
        content.addView(r, lp(-1, -2, px(8)));
    }

    LinearLayout card(int bg, View.OnClickListener on) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(round(bg, 22));
        c.setPadding(px(10), px(8), px(12), px(8));
        if (on != null) c.setOnClickListener(on);
        content.addView(c, lp(-1, -2, px(8)));
        return c;
    }

    void cardBody(LinearLayout c, String kind, String mood, String name, String meta, boolean chevron) {
        BuddyView bv = buddy(kind, mood, 38, false);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(px(38), px(38)); bl.rightMargin = px(10);
        c.addView(bv, bl);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        TextView n = text(name, 14, FG, true); n.setSingleLine(); n.setEllipsize(TextUtils.TruncateAt.END); col.addView(n);
        TextView m = text(meta, 11, DIM, false); m.setSingleLine(); m.setEllipsize(TextUtils.TruncateAt.END); col.addView(m);
        c.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        if (chevron) { ImageView i = new ImageView(this); i.setImageDrawable(HubIcons.get("chevron", DIM, px(16))); c.addView(i, new LinearLayout.LayoutParams(px(16), px(16))); }
    }

    void toggle(String label, String sub, boolean on, View.OnClickListener click) {
        LinearLayout c = card(CARD, click);
        c.setPadding(px(12), px(10), px(12), px(10));
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(label, 12.5f, FG, false));
        if (sub != null) col.addView(text(sub, 11, DIM, false));
        c.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout sw = new FrameLayout(this);
        sw.setBackground(round(on ? 0xff2f8f82 : 0xff33414a, 99));
        View knob = new View(this); knob.setBackground(round(on ? MINT : 0xffa8b9bd, 99));
        sw.addView(knob, new FrameLayout.LayoutParams(px(17), px(17), Gravity.CENTER_VERTICAL | (on ? Gravity.END : Gravity.START)));
        sw.setPadding(px(3), 0, px(3), 0);
        c.addView(sw, new LinearLayout.LayoutParams(px(40), px(23)));
    }

    void empty(String t) { TextView v = text(t, 12, DIM, false); v.setGravity(Gravity.CENTER); content.addView(v, lp(-1, -2, px(12))); }

    // ---------- pages ----------

    JSONArray nodes() { JSONArray a = S.optJSONArray("nodes"); return a == null ? new JSONArray() : a; }
    JSONArray tasks() { JSONArray a = S.optJSONArray("tasks"); return a == null ? new JSONArray() : a; }
    JSONObject node(String id) { JSONArray a = nodes(); for (int i = 0; i < a.length(); i++) if (id.equals(a.optJSONObject(i).optString("id"))) return a.optJSONObject(i); return null; }
    static String mood(JSONObject n) { String st = n.optString("status"); return st.equals("blocked") ? "sad" : st.equals("pending") ? "idle" : n.optBoolean("busy") ? "think" : n.optBoolean("online") ? "idle" : "sleep"; }

    String meta(JSONObject n) {
        String st = n.optString("status");
        if (st.equals("pending")) return s(R.string.h_w_pending);
        if (st.equals("blocked")) return s(R.string.h_w_blocked);
        StringBuilder b = new StringBuilder(s(n.optBoolean("online") ? (n.optBoolean("busy") ? R.string.h_w_busy : R.string.h_w_online) : R.string.h_w_offline));
        if (n.has("battery") && n.optInt("battery") >= 0) b.append(" · ").append(n.optInt("battery")).append('%');
        String ws = n.optString("workspace");
        if (!ws.isEmpty()) b.append(" · ").append(ws.replaceAll(".*[\\\\/]", ""));
        return b.toString();
    }

    void render() {
        content.removeAllViews();
        JSONObject ai = S.optJSONObject("ai") == null ? new JSONObject() : S.optJSONObject("ai");
        if (page.equals("home")) {
            boolean busy = false;
            for (int i = 0; i < nodes().length(); i++) busy |= nodes().optJSONObject(i).optBoolean("busy");
            boolean ready = ai.optBoolean("ready");
            hero("jarvis", listening ? "listen" : !ready ? "sleep" : busy ? "think" : "happy", 92, s(R.string.h_w_title), s(ready ? R.string.h_w_ready : R.string.h_w_need_llm), ready ? GREEN : DIM);
            for (int i = 0; i < nodes().length(); i++) {
                JSONObject n = nodes().optJSONObject(i);
                if (!"pending".equals(n.optString("status"))) continue;
                String id = n.optString("id");
                cardBody(card(ASK, null), n.optString("kind"), "idle", n.optString("name"), s(R.string.h_w_new), false);
                buttonRow(button(s(R.string.h_w_approve), "check", OK_BG, GREEN, v -> hub.setStatus(id, "approved")), button(s(R.string.h_w_block), "x", WARN_BG, RED, v -> hub.setStatus(id, "blocked")));
            }
            cardBody(card(CARD, v -> open("jarvis", null)), "jarvis", "idle", s(R.string.h_jarvis), s(R.string.h_w_jarvis_sub), true);
            for (int i = 0; i < nodes().length(); i++) {
                JSONObject n = nodes().optJSONObject(i);
                if ("pending".equals(n.optString("status"))) continue;
                String id = n.optString("id");
                cardBody(card(CARD, v -> open("node", id)), n.optString("kind"), mood(n), n.optString("name"), meta(n), true);
            }
            if (nodes().length() == 0) empty(s(R.string.h_w_empty));
            boolean header = false;
            for (int i = 0; i < tasks().length(); i++) {
                JSONObject t = tasks().optJSONObject(i);
                if (!"running".equals(t.optString("state"))) continue;
                if (!header) { section(s(R.string.h_w_running)); header = true; }
                taskCard(t, true);
            }
            section(s(R.string.h_w_settings));
            boolean rem = ai.optBoolean("remember");
            toggle(s(R.string.h_w_remember), s(R.string.h_w_remember_sub), rem, v -> hub.remember(!rem));
        } else if (page.equals("jarvis")) {
            hero("jarvis", listening ? "listen" : "happy", 88, s(R.string.h_jarvis), s(R.string.h_w_jarvis_hero), DIM);
            bigButton(s(R.string.h_w_say), "mic", MINT, INK, v -> startSend("jarvis"));
            bigButton(s(R.string.h_w_type), "keyboard", CARD2, FG, v -> confirmSend("jarvis", "", true));
            section(s(R.string.h_w_recent));
            for (int i = 0; i < Math.min(4, tasks().length()); i++) taskCard(tasks().optJSONObject(i), true);
            if (tasks().length() == 0) empty(s(R.string.h_w_none));
        } else {
            JSONObject n = node(nodeId);
            if (n == null) { page = "home"; render(); return; }
            String id = nodeId, st = n.optString("status");
            hero(n.optString("kind"), listening ? "listen" : mood(n), 72, n.optString("name"), meta(n), DIM);
            if (st.equals("approved")) {
                bigButton(s(R.string.h_w_send), "mic", MINT, INK, v -> startSend(id));
                if (n.optBoolean("busy")) bigButton(s(R.string.h_w_stop_now), "stop", WARN_BG, RED, v -> { hub.stop(id); show(s(R.string.hub_stop_sent)); });
                JSONArray tools = n.optJSONArray("tools");
                if (tools != null && tools.length() > 0) { section(s(R.string.h_w_controls)); toolGrid(id, tools); }
                JSONArray mcp = n.optJSONArray("mcp");
                if (mcp != null && mcp.length() > 0) {
                    section(s(R.string.h_w_mcp));
                    StringBuilder b = new StringBuilder();
                    for (int i = 0; i < mcp.length(); i++) b.append(i > 0 ? " · " : "").append(mcp.optString(i));
                    LinearLayout c = card(CARD, null);
                    ImageView ic = new ImageView(this); ic.setImageDrawable(HubIcons.get("plug", MINT, px(18)));
                    LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(18), px(18)); il.rightMargin = px(8);
                    c.addView(ic, il); c.addView(text(b, 11.5f, DIM, false));
                }
                section(s(R.string.h_w_tasks));
                int shown = 0;
                for (int i = 0; i < tasks().length() && shown < 3; i++) { JSONObject t = tasks().optJSONObject(i); if (id.equals(t.optString("node"))) { taskCard(t, false); shown++; } }
                if (shown == 0) empty(s(R.string.h_w_no_tasks));
                section(s(R.string.h_w_manage));
                boolean share = n.optBoolean("shareAi");
                toggle(s(R.string.h_w_share_ai), null, share, v -> hub.shareAi(id, !share));
                buttonRow(button(s(R.string.h_w_type_send), "keyboard", CARD2, FG, v -> confirmSend(id, "", true)), button(s(R.string.h_w_block), null, WARN_BG, RED, v -> hub.setStatus(id, "blocked")));
            } else if (st.equals("blocked")) {
                buttonRow(button(s(R.string.h_w_allow_again), null, OK_BG, GREEN, v -> hub.setStatus(id, "approved")), button(s(R.string.h_w_forget), null, WARN_BG, RED, v -> { hub.forget(id); open("home", null); }));
            } else {
                buttonRow(button(s(R.string.h_w_approve), "check", OK_BG, GREEN, v -> hub.setStatus(id, "approved")), button(s(R.string.h_w_block), "x", WARN_BG, RED, v -> hub.setStatus(id, "blocked")));
            }
        }
    }

    void toolGrid(String id, JSONArray tools) {
        LinearLayout row = null;
        for (int i = 0; i < Math.min(12, tools.length()); i++) {
            JSONObject t = tools.optJSONObject(i);
            if (t == null) continue;
            if (row == null || row.getChildCount() == 2) { row = new LinearLayout(this); content.addView(row, lp(-1, -2, px(6))); }
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(round(CARD, 18));
            cell.setPadding(px(4), px(9), px(4), px(8));
            ImageView ic = new ImageView(this); ic.setImageDrawable(HubIcons.get(t.optString("name"), MINT, px(22)));
            cell.addView(ic, new LinearLayout.LayoutParams(px(22), px(22)));
            TextView l = text(t.optString("label", t.optString("name")), 11.5f, FG, false); l.setGravity(Gravity.CENTER); l.setSingleLine(); l.setEllipsize(TextUtils.TruncateAt.END);
            cell.addView(l);
            cell.setOnClickListener(v -> tap(id, t));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1);
            if (row.getChildCount() == 0) cl.rightMargin = px(3); else cl.leftMargin = px(3);
            row.addView(cell, cl);
        }
        if (row != null && row.getChildCount() == 1) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    }

    void taskCard(JSONObject t, boolean owner) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 18));
        c.setPadding(px(12), px(9), px(12), px(9));
        String title = (owner ? t.optString("nodeName") + " · " : "") + t.optString("text");
        TextView tt = text(title, 12.5f, FG, true); tt.setMaxLines(2); tt.setEllipsize(TextUtils.TruncateAt.END); c.addView(tt);
        String st = t.optString("state");
        int label = st.equals("running") ? R.string.h_t_running : st.equals("done") ? R.string.h_t_done : st.equals("error") ? R.string.h_t_error : st.equals("stopped") ? R.string.h_t_stopped : R.string.h_t_unknown;
        int col = st.equals("running") ? PEACH : st.equals("done") ? GREEN : st.equals("error") ? RED : DIM;
        c.addView(text(s(label), 10.5f, col, true));
        if (st.equals("running")) {
            JSONArray steps = t.optJSONArray("steps");
            for (int i = steps == null ? 0 : Math.max(0, steps.length() - 3); steps != null && i < steps.length(); i++) {
                JSONObject sp = steps.optJSONObject(i);
                if ("start".equals(sp.optString("kind"))) continue;
                TextView v = text(sp.optString("text"), 11, "tool".equals(sp.optString("kind")) ? 0xffd4c9ff : DIM, false); v.setMaxLines(2); v.setEllipsize(TextUtils.TruncateAt.END); v.setPadding(px(8), px(2), 0, 0);
                c.addView(v);
            }
        } else if (!t.optString("result").isEmpty()) {
            TextView v = text(t.optString("result"), 11, st.equals("error") ? RED : FG, false); v.setMaxLines(3); v.setEllipsize(TextUtils.TruncateAt.END); v.setPadding(0, px(2), 0, 0);
            c.addView(v);
        }
        content.addView(c, lp(-1, -2, px(8)));
    }

    void open(String p, String id) { page = p; nodeId = id; render(); scroll.scrollTo(0, 0); }

    // ---------- sheets ----------

    LinearLayout sheetBox() {
        sheet.removeAllViews();
        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int w = getResources().getDisplayMetrics().widthPixels;
        box.setPadding(Math.round(w * .13f), Math.round(w * .14f), Math.round(w * .13f), Math.round(w * .14f));
        box.setMinimumHeight(getResources().getDisplayMetrics().heightPixels);
        sc.addView(box);
        sheet.addView(sc, new FrameLayout.LayoutParams(-1, -1));
        sheet.setVisibility(View.VISIBLE);
        mic.setVisibility(View.GONE);
        return box;
    }

    void closeSheet() { sheet.setVisibility(View.GONE); sheet.removeAllViews(); mic.setVisibility(View.VISIBLE); render(); }

    EditText input(LinearLayout box, String hint, int lines) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(DIM);
        e.setTextColor(FG);
        e.setTextSize(13);
        e.setBackground(round(CARD, 16));
        e.setPadding(px(10), px(8), px(10), px(8));
        e.setMinLines(lines);
        box.addView(e, lp(-1, -2, px(6)));
        return e;
    }

    void sheetButtons(LinearLayout box, String okLabel, String okIcon, View.OnClickListener ok) {
        LinearLayout r = new LinearLayout(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, px(42), 1); l1.rightMargin = px(3);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, px(42), 1); l2.leftMargin = px(3);
        r.addView(button(s(R.string.h_w_cancel), null, CARD2, FG, v -> closeSheet()), l1);
        r.addView(button(okLabel, okIcon, MINT, INK, ok), l2);
        box.addView(r, lp(-1, -2, px(12)));
    }

    void tap(String id, JSONObject t) {
        JSONObject params = t.optJSONObject("parameters");
        JSONArray req = params == null ? null : params.optJSONArray("required");
        String name = t.optString("name");
        if (req == null || req.length() == 0) { call(id, name, new JSONObject()); return; }
        LinearLayout box = sheetBox();
        ImageView ic = new ImageView(this); ic.setImageDrawable(HubIcons.get(name, MINT, px(28)));
        box.addView(ic, new LinearLayout.LayoutParams(px(28), px(28)));
        TextView q = text(t.optString("label", name), 14.5f, FG, true); q.setGravity(Gravity.CENTER); box.addView(q, lp(-2, -2, px(6)));
        TextView d = text(t.optString("description"), 11, DIM, false); d.setGravity(Gravity.CENTER); box.addView(d);
        String key = req.optString(0);
        EditText e = input(box, key, 2);
        sheetButtons(box, s(R.string.h_w_run), null, v -> {
            String val = e.getText().toString().trim();
            JSONObject args;
            try { args = new JSONObject(val); } catch (Exception ex) {
                args = new JSONObject();
                try { args.put(key, val.matches("\\d+(\\.\\d+)?") ? (Object) Double.valueOf(val) : val); } catch (Exception ignored) {}
            }
            closeSheet();
            call(id, name, args);
        });
    }

    void call(String id, String tool, JSONObject args) {
        show(s(R.string.h_w_running_tool));
        work.execute(() -> {
            String msg;
            try {
                JSONObject r = hub.call(id, tool, args, 15000);
                msg = r.has("error") ? s(R.string.hub_failed, r.optString("error")) : r.optString("text", r.has("result") ? String.valueOf(r.opt("result")) : s(R.string.hub_done));
            } catch (Exception e) { msg = String.valueOf(e.getMessage()); }
            String m = msg;
            ui.post(() -> show(m));
        });
    }

    void confirmSend(String target, String text, boolean typing) {
        sendTo = target == null ? "jarvis" : target;
        draft = text;
        LinearLayout box = sheetBox();
        ArrayList<String[]> opts = new ArrayList<>();
        opts.add(new String[]{"jarvis", s(R.string.h_jarvis), "jarvis"});
        for (int i = 0; i < nodes().length(); i++) { JSONObject n = nodes().optJSONObject(i); if ("approved".equals(n.optString("status"))) opts.add(new String[]{n.optString("id"), n.optString("name"), n.optString("kind")}); }
        String kind = "jarvis";
        for (String[] o : opts) if (o[0].equals(sendTo)) kind = o[2];
        BuddyView top = buddy(kind, "happy", 60, true);
        box.addView(top);
        box.addView(text(s(R.string.h_w_send_title), 11.5f, DIM, false), lp(-2, -2, px(4)));
        EditText e = null;
        if (typing) e = input(box, s(R.string.h_w_draft_ph), 3);
        else { TextView q = text("“" + text + "”", 14.5f, FG, true); q.setGravity(Gravity.CENTER); box.addView(q, lp(-2, -2, px(6))); }
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.VERTICAL);
        box.addView(chips, lp(-1, -2, px(8)));
        ArrayList<View> chipViews = new ArrayList<>();
        for (String[] o : opts) {
            LinearLayout chip = new LinearLayout(this);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(px(6), px(4), px(12), px(4));
            BuddyView bv = buddy(o[2], "idle", 24, false);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(px(24), px(24)); bl.rightMargin = px(6);
            chip.addView(bv, bl);
            TextView name = text(o[1], 12.5f, FG, true);
            chip.addView(name);
            chip.setTag(o);
            chipViews.add(chip);
            chips.addView(chip, lp(-1, -2, px(4)));
        }
        Runnable paint = () -> {
            for (View cv : chipViews) {
                String[] o = (String[]) cv.getTag();
                boolean sel = o[0].equals(sendTo);
                cv.setBackground(round(sel ? MINT : CARD2, 99));
                ((TextView) ((LinearLayout) cv).getChildAt(1)).setTextColor(sel ? INK : FG);
                if (sel) top.set(o[2], "happy", true);
            }
        };
        for (View cv : chipViews) cv.setOnClickListener(v -> { sendTo = ((String[]) v.getTag())[0]; paint.run(); });
        paint.run();
        final EditText field = e;
        sheetButtons(box, s(R.string.h_w_go), "send", v -> {
            String msg = field != null ? field.getText().toString().trim() : draft;
            closeSheet();
            if (!msg.isEmpty()) send(sendTo, msg);
        });
    }

    void send(String target, String text) {
        show(s(target.equals("jarvis") ? R.string.h_w_thinking : R.string.h_w_sending));
        work.execute(() -> {
            String msg;
            try {
                if (target.equals("jarvis")) {
                    String me = s(R.string.hub_me);
                    hub.post("jarvis", "user", me, text, null);
                    msg = hub.ask(text, me, null);
                    hub.post("jarvis", "bot", s(R.string.hub_jarvis), msg, null);
                } else { hub.sendTask(target, text, s(R.string.hub_me)); msg = s(R.string.hub_sent); }
            } catch (Exception e) { msg = String.valueOf(e.getMessage()); }
            String m = msg;
            ui.post(() -> show(m));
        });
    }

    void show(String m) {
        toast.setText(m);
        toast.setVisibility(View.VISIBLE);
        ui.removeCallbacksAndMessages("toast");
        ui.postAtTime(() -> toast.setVisibility(View.GONE), "toast", android.os.SystemClock.uptimeMillis() + Math.min(8000, 2500 + m.length() * 40L));
    }

    // ---------- voice ----------

    void startSend(String target) {
        sendTo = target;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { confirmSend(target, "", true); return; }
        try {
            if (speech != null) speech.destroy();
            speech = SpeechRecognizer.createSpeechRecognizer(this);
            speech.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle b) { listening(true); }
                public void onBeginningOfSpeech() {}
                public void onRmsChanged(float f) {}
                public void onBufferReceived(byte[] b) {}
                public void onEndOfSpeech() { listening(false); }
                public void onError(int e) { listening(false); show(s(R.string.hub_voice_error, e)); }
                public void onResults(Bundle b) {
                    listening(false);
                    ArrayList<String> a = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (a != null && !a.isEmpty() && !a.get(0).trim().isEmpty()) confirmSend(sendTo, a.get(0), false);
                }
                public void onPartialResults(Bundle b) {}
                public void onEvent(int t, Bundle b) {}
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
            speech.startListening(i);
        } catch (Exception e) { listening(false); confirmSend(target, "", true); }
    }

    void listening(boolean on) {
        listening = on;
        mic.setBackground(round(on ? 0xffff9aa8 : MINT, 99));
        if (sheet.getVisibility() != View.VISIBLE) render();
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        super.onRequestPermissionsResult(r, p, g);
        if (r == 1 && g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) startSend(sendTo);
        else if (r == 1) show(s(R.string.hub_mic_needed));
    }

    @Override public void onBackPressed() {
        if (sheet != null && sheet.getVisibility() == View.VISIBLE) { closeSheet(); return; }
        if (!"home".equals(page)) { open("home", null); return; }
        super.onBackPressed();
    }

    @Override protected void onResume() { super.onResume(); if (hub != null) { hub.listener = () -> { if (!isFinishing()) refresh(); }; refresh(); } }
    @Override protected void onPause() { if (hub != null) hub.listener = null; super.onPause(); }
    @Override protected void onDestroy() { if (speech != null) speech.destroy(); work.shutdownNow(); super.onDestroy(); }
}
