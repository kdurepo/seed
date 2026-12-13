package app.s.wear;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.webkit.*;
import androidx.webkit.WebViewAssetLoader;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Watch management screen: worker nodes, approval, direct control and "send" (task dispatch). The main watch screen is unchanged. */
public class HubActivity extends Activity {
    private WebView web;
    private MasterHub hub;
    private SpeechRecognizer speech;
    private final ExecutorService work = Executors.newCachedThreadPool();

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        hub = MasterHub.get(this);
        web = new WebView(this);
        web.setBackgroundColor(0xff05080b);
        setContentView(web);
        WebSettings w = web.getSettings();
        w.setJavaScriptEnabled(true);
        w.setAllowFileAccess(false);
        w.setAllowContentAccess(false);
        WebViewAssetLoader loader = new WebViewAssetLoader.Builder().addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this)).build();
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("https".equals(u.getScheme()) && "appassets.androidplatform.net".equals(u.getHost())) return loader.shouldInterceptRequest(u);
                return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "SHub");
        web.loadUrl("https://appassets.androidplatform.net/assets/hub/watch.html");
        hub.listener = this::push;
    }

    void push() { js("window.hubUpdate&&window.hubUpdate(" + hub.state() + ")"); }
    void js(String s) { runOnUiThread(() -> { if (web != null) web.evaluateJavascript(s, null); }); }
    void toast(String s) { js("window.hubToast&&window.hubToast(" + JSONObject.quote(s) + ")"); }

    @Override public void onBackPressed() {
        if (web == null) { super.onBackPressed(); return; }
        web.evaluateJavascript("window.hubBack?window.hubBack():false", v -> { if (!"true".equals(v)) finish(); });
    }

    void listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { js("window.hubVoice(null," + JSONObject.quote(getString(R.string.hub_voice_unavailable)) + ")"); return; }
        if (speech != null) speech.destroy();
        speech = SpeechRecognizer.createSpeechRecognizer(this);
        speech.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle b) { js("window.hubListening&&window.hubListening(true)"); }
            public void onBeginningOfSpeech() {}
            public void onRmsChanged(float f) {}
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() { js("window.hubListening&&window.hubListening(false)"); }
            public void onError(int e) { js("window.hubVoice(null," + JSONObject.quote(getString(R.string.hub_voice_error, e)) + ")"); }
            public void onResults(Bundle b) {
                ArrayList<String> a = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                js("window.hubVoice(" + JSONObject.quote(a == null || a.isEmpty() ? "" : a.get(0)) + ",null)");
            }
            public void onPartialResults(Bundle b) {}
            public void onEvent(int t, Bundle b) {}
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
        speech.startListening(i);
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        super.onRequestPermissionsResult(r, p, g);
        if (r == 1 && g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) listen();
        else js("window.hubVoice(null," + JSONObject.quote(getString(R.string.hub_mic_needed)) + ")");
    }

    private class Bridge {
        @JavascriptInterface public String state() { return hub.state().toString(); }
        @JavascriptInterface public void approve(String id) { hub.setStatus(id, "approved"); }
        @JavascriptInterface public void block(String id) { hub.setStatus(id, "blocked"); }
        @JavascriptInterface public void forget(String id) { hub.forget(id); }
        @JavascriptInterface public void shareAi(String id, boolean on) { hub.shareAi(id, on); }
        @JavascriptInterface public void remember(boolean on) { hub.remember(on); }
        @JavascriptInterface public void listen() { runOnUiThread(HubActivity.this::listen); }
        @JavascriptInterface public void stop(String id) { hub.stop(id); toast(getString(R.string.hub_stop_sent)); }
        @JavascriptInterface public void send(String id, String text) {
            work.execute(() -> {
                try {
                    if (id.equals("jarvis")) {
                        String me = getString(R.string.hub_me);
                        hub.post("jarvis", "user", me, text, null);
                        String a = hub.ask(text, me, null);
                        hub.post("jarvis", "bot", getString(R.string.hub_jarvis), a, null);
                        toast(a);
                    } else { hub.sendTask(id, text, getString(R.string.hub_me)); toast(getString(R.string.hub_sent)); }
                } catch (Exception e) { toast(String.valueOf(e.getMessage())); }
            });
        }
        @JavascriptInterface public void call(String id, String tool, String args) {
            work.execute(() -> {
                try {
                    JSONObject r = hub.call(id, tool, new JSONObject(args.isEmpty() ? "{}" : args), 15000);
                    toast(r.has("error") ? getString(R.string.hub_failed, r.optString("error")) : r.optString("text", r.has("result") ? String.valueOf(r.opt("result")) : getString(R.string.hub_done)));
                } catch (Exception e) { toast(String.valueOf(e.getMessage())); }
            });
        }
    }

    @Override protected void onResume() { super.onResume(); hub.listener = this::push; push(); }
    @Override protected void onDestroy() {
        if (hub.listener != null) hub.listener = null;
        if (speech != null) speech.destroy();
        work.shutdownNow();
        if (web != null) { web.removeJavascriptInterface("SHub"); web.destroy(); web = null; }
        super.onDestroy();
    }
}
