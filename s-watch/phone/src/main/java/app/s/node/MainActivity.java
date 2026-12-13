package app.s.node;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.webkit.*;
import androidx.webkit.WebViewAssetLoader;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Locale;

/** Phone UI: the bot workspace (channels, nodes, task threads) shared with the PC app. */
public class MainActivity extends Activity {
    private WebView web;
    private PhoneNode node;
    private SpeechRecognizer speech;
    private TextToSpeech tts;
    private boolean ttsReady;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        node = PhoneNode.get(this);
        web = new WebView(this);
        web.setBackgroundColor(0xff0b0f14);
        setContentView(web);
        WebSettings w = web.getSettings();
        w.setJavaScriptEnabled(true);
        w.setDomStorageEnabled(true);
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
        web.addJavascriptInterface(new Bridge(), "SNode");
        web.loadUrl("https://appassets.androidplatform.net/assets/hub/app.html");
        tts = new TextToSpeech(this, s -> { if (s == TextToSpeech.SUCCESS) { ttsReady = true; tts.setLanguage(Locale.KOREAN); } });
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        node.hello();
    }

    void push() { js("window.nodeUpdate&&window.nodeUpdate(" + node.state() + ")"); }
    void js(String s) { runOnUiThread(() -> { if (web != null) web.evaluateJavascript(s, null); }); }

    void listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { js("window.nodeVoice(null," + JSONObject.quote(getString(R.string.voice_unavailable)) + ")"); return; }
        if (speech != null) speech.destroy();
        speech = SpeechRecognizer.createSpeechRecognizer(this);
        speech.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle b) { js("window.nodeListening&&window.nodeListening(true)"); }
            public void onBeginningOfSpeech() {}
            public void onRmsChanged(float f) {}
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() { js("window.nodeListening&&window.nodeListening(false)"); }
            public void onError(int e) { js("window.nodeVoice(null," + JSONObject.quote(getString(R.string.voice_error, e)) + ")"); }
            public void onResults(Bundle b) { ArrayList<String> a = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); js("window.nodeVoice(" + JSONObject.quote(a == null || a.isEmpty() ? "" : a.get(0)) + ",null)"); }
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
        if (r == 1) { if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) listen(); else js("window.nodeVoice(null," + JSONObject.quote(getString(R.string.mic_needed)) + ")"); }
    }

    private class Bridge {
        @JavascriptInterface public String state() { return node.state().toString(); }
        @JavascriptInterface public void say(String ch, String text) { node.say(ch, text); }
        @JavascriptInterface public void listen() { runOnUiThread(MainActivity.this::listen); }
        @JavascriptInterface public void speak(String s) { runOnUiThread(() -> { if (ttsReady && s.length() < 4000) tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "s"); }); }
        @JavascriptInterface public void hello() { node.hello(); }
        @JavascriptInterface public void stop() { node.stopTask(); }
        @JavascriptInterface public void rename(String n) { node.rename(n); }
        @JavascriptInterface public String setLlm(String base, String model, String key) { try { node.setLlm(base, model, key); return ""; } catch (Exception e) { return String.valueOf(e.getMessage()); } }
        @JavascriptInterface public void gateway(boolean on) {
            runOnUiThread(() -> {
                Intent i = new Intent(MainActivity.this, NodeKeeper.class);
                if (on) startForegroundService(i); else stopService(i);
            });
        }
        @JavascriptInterface public void newCode() { node.gateway.newCode(); }
        @JavascriptInterface public void decide(String id, boolean yes) {}
    }

    @Override protected void onResume() { super.onResume(); PhoneTools.foreground = true; node.listener = this::push; push(); node.hello(); }
    @Override protected void onPause() { PhoneTools.foreground = false; super.onPause(); }
    @Override protected void onDestroy() {
        node.listener = null;
        if (speech != null) speech.destroy();
        if (tts != null) tts.shutdown();
        if (web != null) { web.removeJavascriptInterface("SNode"); web.destroy(); web = null; }
        super.onDestroy();
    }
}
