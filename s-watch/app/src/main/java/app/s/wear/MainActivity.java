package app.s.wear;
import android.Manifest;
import android.app.Activity;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import android.webkit.*;
import android.net.Uri;
import android.content.Intent;
import com.google.android.gms.wearable.*;
import androidx.webkit.WebViewAssetLoader;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity implements SensorEventListener {
 private SamsungBridge samsung; private final MessageClient.OnMessageReceivedListener nodeListener=e->{if("/s/result".equals(e.getPath()))js("window.__nodeResult("+JSONObject.quote(new String(e.getData(),StandardCharsets.UTF_8))+")");};
 private WebView web; private SensorManager sensors; private SpeechRecognizer recognizer; private TextToSpeech tts; private boolean ready, sensorOn; private final ExecutorService executor=Executors.newSingleThreadExecutor();
 private final Map<Integer,Long> last=new HashMap<>();
 @Override public void onCreate(Bundle state){super.onCreate(state);web=new WebView(this);setContentView(web);sensors=(SensorManager)getSystemService(SENSOR_SERVICE);
 WebSettings w=web.getSettings();w.setJavaScriptEnabled(true);w.setDomStorageEnabled(true);w.setAllowFileAccess(false);w.setAllowContentAccess(false);w.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
 WebViewAssetLoader loader=new WebViewAssetLoader.Builder().addPathHandler("/assets/",new WebViewAssetLoader.AssetsPathHandler(this)).build();
 web.setWebViewClient(new WebViewClient(){@Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){Uri u=r.getUrl();if("https".equals(u.getScheme())&&"appassets.androidplatform.net".equals(u.getHost())){String path=u.getPath();if(path!=null&&!path.startsWith("/assets/"))u=u.buildUpon().path("/assets"+path).build();return loader.shouldInterceptRequest(u);}return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}
 @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}});
 samsung=new SamsungBridge(this,(type,value)->js("window.__samsung("+JSONObject.quote(type)+","+value+")"));Wearable.getMessageClient(this).addListener(nodeListener);web.setWebChromeClient(new WebChromeClient());web.addJavascriptInterface(new Bridge(),"SNative");
 tts=new TextToSpeech(this,s->{if(s==TextToSpeech.SUCCESS){ready=true;tts.setLanguage(Locale.getDefault());}});web.loadUrl("https://appassets.androidplatform.net/assets/index.html");}
 private void js(String s){runOnUiThread(()->{if(web!=null)web.evaluateJavascript(s,null);});}
 private void error(String s){js("document.getElementById('output').textContent="+JSONObject.quote(s)+";document.getElementById('bot').dataset.state='error'");}
 private void listenNow(){if(!SpeechRecognizer.isRecognitionAvailable(this)){error("Speech service unavailable");return;}if(recognizer!=null){recognizer.destroy();}recognizer=SpeechRecognizer.createSpeechRecognizer(this);recognizer.setRecognitionListener(new RecognitionListener(){public void onReadyForSpeech(Bundle b){js("document.getElementById('bot').dataset.state='listen'");}public void onBeginningOfSpeech(){}public void onRmsChanged(float f){}public void onBufferReceived(byte[] b){}public void onEndOfSpeech(){}public void onError(int e){error("Speech "+e);}public void onResults(Bundle b){ArrayList<String> a=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);if(a!=null&&!a.isEmpty())js("window.__speech("+JSONObject.quote(a.get(0))+")");}public void onPartialResults(Bundle b){}public void onEvent(int t,Bundle b){}});
 Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE,Locale.getDefault().toLanguageTag());recognizer.startListening(i);}
 private void start(){sensorOn=true;for(int type:new int[]{Sensor.TYPE_ACCELEROMETER,Sensor.TYPE_GYROSCOPE,Sensor.TYPE_HEART_RATE}){if(type==Sensor.TYPE_HEART_RATE&&checkSelfPermission(Manifest.permission.BODY_SENSORS)!=PackageManager.PERMISSION_GRANTED)continue;Sensor s=sensors.getDefaultSensor(type);if(s!=null)sensors.registerListener(this,s,SensorManager.SENSOR_DELAY_NORMAL);}}
 @Override public void onSensorChanged(SensorEvent e){long t=System.currentTimeMillis();int type=e.sensor.getType();if(t-last.getOrDefault(type,0L)<100)return;last.put(type,t);try{JSONArray a=new JSONArray();for(float f:e.values)if(Float.isFinite(f))a.put((double)f);JSONObject o=new JSONObject();o.put("type",type);o.put("t",t);o.put("values",a);o.put("accuracy",e.accuracy);js("window.__sensor("+o+")");}catch(Exception ignored){}}
 @Override public void onAccuracyChanged(Sensor s,int a){}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED){if(r==1)listenNow();if(r==2&&sensorOn)start();if(r==3&&checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)==PackageManager.PERMISSION_GRANTED)samsung.connect();}else error("Permission denied");}
 private class Bridge{
 @JavascriptInterface public void samsungConnect(){runOnUiThread(()->{if(!getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH)){error("Watch only");return;}if(checkSelfPermission(Manifest.permission.BODY_SENSORS)!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.BODY_SENSORS,Manifest.permission.ACTIVITY_RECOGNITION},3);return;}samsung.connect();});}
 @JavascriptInterface public void samsungStart(String type){runOnUiThread(()->samsung.start(type));}
 @JavascriptInterface public void samsungStop(String type){runOnUiThread(()->samsung.stop(type));}
 @JavascriptInterface public void phoneTask(String id,String cmd,String value){runOnUiThread(()->{if(!getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH)||!Arrays.asList("status","echo").contains(cmd)||value.length()>1024)return;Wearable.getNodeClient(MainActivity.this).getConnectedNodes().addOnSuccessListener(nodes->{if(nodes.isEmpty()){error("Phone node unavailable");return;}try{JSONObject q=new JSONObject().put("id",id).put("cmd",cmd).put("value",value);Wearable.getMessageClient(MainActivity.this).sendMessage(nodes.get(0).getId(),"/s/task",q.toString().getBytes(StandardCharsets.UTF_8)).addOnFailureListener(e->error("Node send failed"));}catch(Exception e){error(e.toString());}}).addOnFailureListener(e->error("Node discovery failed"));});}

 @JavascriptInterface public void listen(){runOnUiThread(()->{if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},1);else listenNow();});}
 @JavascriptInterface public void speak(String s){runOnUiThread(()->{if(ready&&s.length()<20000)tts.speak(s,TextToSpeech.QUEUE_FLUSH,null,"s");});}
 @JavascriptInterface public void stopSpeech(){runOnUiThread(()->{if(tts!=null)tts.stop();});}
 @JavascriptInterface public void startSensors(){runOnUiThread(()->{start();if(checkSelfPermission(Manifest.permission.BODY_SENSORS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.BODY_SENSORS},2);});}
 @JavascriptInterface public void stopSensors(){runOnUiThread(()->{sensorOn=false;sensors.unregisterListener(MainActivity.this);});}
 @JavascriptInterface public void post(int id,String url,String headers,String body){executor.execute(()->{HttpURLConnection c=null;try{URL u=new URL(url);if(!u.getProtocol().equals("https")||u.getUserInfo()!=null||!u.getPath().endsWith("/v1/chat/completions")||body.length()>500000)throw new IOException("Invalid API");c=(HttpURLConnection)u.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(45000);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");JSONObject h=new JSONObject(headers);String auth=h.optString("Authorization");if(!auth.isEmpty())c.setRequestProperty("Authorization",auth);try(OutputStream out=c.getOutputStream()){out.write(body.getBytes(StandardCharsets.UTF_8));}int status=c.getResponseCode();InputStream in=status<400?c.getInputStream():c.getErrorStream();ByteArrayOutputStream out=new ByteArrayOutputStream();if(in!=null){try(InputStream s=in){byte[] b=new byte[4096];int n;while((n=s.read(b))!=-1){if(out.size()+n>2000000)throw new IOException("Response limit");out.write(b,0,n);}}}JSONObject r=new JSONObject();r.put("status",status);r.put("body",out.toString("UTF-8"));js("window.__nativeResult("+id+",true,"+r+")");}catch(Exception e){js("window.__nativeResult("+id+",false,"+JSONObject.quote(String.valueOf(e.getMessage()))+")");}finally{if(c!=null)c.disconnect();}});}
 }
 @Override protected void onPause(){super.onPause();sensors.unregisterListener(this);if(samsung!=null)samsung.close();}
 @Override protected void onResume(){super.onResume();if(sensorOn&&sensors!=null)start();}
 @Override protected void onDestroy(){sensorOn=false;Wearable.getMessageClient(this).removeListener(nodeListener);if(samsung!=null)samsung.close();sensors.unregisterListener(this);if(recognizer!=null)recognizer.destroy();if(tts!=null)tts.shutdown();executor.shutdownNow();if(web!=null){web.removeJavascriptInterface("SNative");web.destroy();web=null;}super.onDestroy();}
}
