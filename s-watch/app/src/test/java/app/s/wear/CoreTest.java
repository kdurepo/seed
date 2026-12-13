package app.s.wear;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.*;

public class CoreTest {
 @Test public void inverseIsLinearAndFinite(){double[] a=BodyDynamics.inverse(.2,.35,.2),b=BodyDynamics.inverse(.4,.35,.2);assertEquals(10,a.length);for(int i=0;i<a.length;i++){assertTrue(Double.isFinite(a[i]));assertEquals(2*a[i],b[i],1e-8);}assertTrue(a[0]>0);}
 @Test public void headProjectionRequiresSignal(){BodyDynamics.Frame f=BodyDynamics.solve(0,75,1,false);assertEquals(0,f.headTrace.length);double[] raw=new double[48];for(int i=0;i<raw.length;i++)raw[i]=Math.sin(i*.3);BodyDynamics.head(f,raw,"PPG/GREEN");assertEquals(48,f.headTrace.length);assertEquals("PPG/GREEN",f.headSource);for(double x:f.headTrace)assertTrue(Double.isFinite(x));}
 @Test public void conservation(){BodyDynamics.Frame f=BodyDynamics.solve(.5,75,1,true);assertEquals(18,f.blood.length);assertTrue(f.residual<1e-4);for(double q:f.blood)assertTrue(Double.isFinite(q));}
 @Test public void satChecks()throws Exception{JSONObject p=new JSONObject("{\"n\":2,\"clauses\":[[1,2],[-1,2],[1,-2]]}");JSONObject result=PhysicsCore.solve(p);assertEquals("sat",result.getString("status"));assertTrue(result.getJSONArray("assignment").getBoolean(0));assertTrue(result.getJSONArray("assignment").getBoolean(1));assertEquals("unsat",PhysicsCore.solve(new JSONObject("{\"n\":1,\"clauses\":[[1],[-1]]}")).getString("status"));}
 @Test public void trainingAndRestore()throws Exception{PhysicsCore p=new PhysicsCore();long t=System.currentTimeMillis();for(int i=0;i<80;i++){p.add("PPG/GREEN",100+10*Math.sin(i*.3),t+i);p.add("PPG/STATUS",1,t+i);}assertArrayEquals(new String[]{"PPG/GREEN"},p.channels());PhysicsCore.Result r=p.learn("PPG/GREEN");assertTrue(r.metrics.has("checkpoint"));assertTrue(r.metrics.getDouble("validationSelectedRMSE")<=r.metrics.getDouble("validationBaselineRMSE"));assertTrue(Double.isFinite(r.metrics.getDouble("testSelectedRMSE")));assertEquals(16,r.metrics.getInt("testCount"));double[] q=p.infer(new JSONObject(r.metrics.toString()));assertEquals(10,q.length);for(double x:q)assertTrue(Double.isFinite(x));assertEquals(80,p.timeline("PPG/GREEN",100).length());}
}
