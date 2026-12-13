package app.s.wear;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import com.google.android.gms.wearable.*;
import org.json.*;
import java.nio.charset.StandardCharsets;
public class NodeService extends WearableListenerService {
 @Override public void onMessageReceived(MessageEvent event){
 if(event.getPath().startsWith(app.s.hub.Hub.PREFIX)){if(getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH))MasterHub.get(this).onMessage(event.getSourceNodeId(),event.getPath(),event.getData());return;}
 if(getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH)||!"/s/task".equals(event.getPath()))return;
 try{if(event.getData().length>32768||!getSharedPreferences("s_node",0).getBoolean("allowed",false))return;JSONObject req=new JSONObject(new String(event.getData(),StandardCharsets.UTF_8));String id=req.getString("id"),cmd=req.getString("cmd");if(id.length()>100)return;JSONObject out=new JSONObject().put("id",id);
 if(cmd.equals("status")){BatteryManager b=(BatteryManager)getSystemService(Context.BATTERY_SERVICE);out.put("battery",b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).put("available",true);}
 else if(cmd.equals("solve")){try{out.put("result",PhysicsCore.solve(req.getJSONObject("problem")));}catch(Exception e){out.put("error","invalid or unsupported problem");}}
 else if(cmd.equals("echo"))out.put("value",req.optString("value"));
 else out.put("error","unsupported action");
 Wearable.getMessageClient(this).sendMessage(event.getSourceNodeId(),"/s/result",out.toString().getBytes(StandardCharsets.UTF_8));}catch(Exception ignored){}
 }
}
