package app.s.wear;
import java.util.*;
import org.json.*;

final class AdaptivePINN {
 static final int L=4,H=8,N=10;
 static final class Net {
  final double[][] w=new double[H][L],v=new double[N][H];
  final double[] b=new double[H],c=new double[N];
  double mean,sd=1;
  Net(){Random r=new Random(42);for(double[] row:w)for(int j=0;j<L;j++)row[j]=(r.nextDouble()-.5)*.4;for(double[] row:v)for(int j=0;j<H;j++)row[j]=(r.nextDouble()-.5)*.2;}
  double norm(double x){return Math.max(-6,Math.min(6,(x-mean)/sd));}
  double[] predict(double[] raw,int end){double[] z=new double[H],y=c.clone();for(int j=0;j<H;j++){double s=b[j];for(int k=0;k<L;k++)s+=w[j][k]*norm(raw[end-L+k]);z[j]=Math.tanh(s);}for(int i=0;i<N;i++)for(int j=0;j<H;j++)y[i]+=v[i][j]*z[j];return y;}
  void step(double[] raw,int end,double rate){double[] x=new double[L],z=new double[H],y=c.clone(),d=new double[N],dz=new double[H];for(int k=0;k<L;k++)x[k]=norm(raw[end-L+k]);for(int j=0;j<H;j++){double s=b[j];for(int k=0;k<L;k++)s+=w[j][k]*x[k];z[j]=Math.tanh(s);}for(int i=0;i<N;i++)for(int j=0;j<H;j++)y[i]+=v[i][j]*z[j];
   d[0]=2*(y[0]-norm(raw[end]));d[9]=2*y[9];for(int i=1;i<9;i++){double residual=0;int deg=0;for(int[] e:PhysicsCore.EDGES){if(e[0]==i){residual+=y[i]-y[e[1]];deg++;}else if(e[1]==i){residual+=y[i]-y[e[0]];deg++;}}double g=.5*residual/(deg*deg);d[i]+=g*deg;for(int[] e:PhysicsCore.EDGES){if(e[0]==i)d[e[1]]-=g;else if(e[1]==i)d[e[0]]-=g;}}
   for(int i=0;i<N;i++){d[i]=Math.max(-8,Math.min(8,d[i]));for(int j=0;j<H;j++)dz[j]+=d[i]*v[i][j];}
   for(int i=0;i<N;i++){c[i]-=rate*d[i];for(int j=0;j<H;j++)v[i][j]-=rate*d[i]*z[j];}
   for(int j=0;j<H;j++){double g=rate*dz[j]*(1-z[j]*z[j]);b[j]-=g;for(int k=0;k<L;k++)w[j][k]-=g*x[k];}
  }
  JSONObject save()throws JSONException{return new JSONObject().put("w",matrix(w)).put("v",matrix(v)).put("b",new JSONArray(b)).put("c",new JSONArray(c)).put("mean",mean).put("sd",sd);}
  static Net load(JSONObject cp)throws JSONException{Net n=new Net();n.mean=cp.getDouble("mean");n.sd=cp.getDouble("sd");if(n.sd<=0||!Double.isFinite(n.sd))throw new JSONException("scale");read(cp.getJSONArray("w"),n.w);read(cp.getJSONArray("v"),n.v);read(cp.getJSONArray("b"),n.b);read(cp.getJSONArray("c"),n.c);return n;}
 }
 static JSONArray matrix(double[][] x)throws JSONException{JSONArray a=new JSONArray();for(double[] r:x)a.put(new JSONArray(r));return a;}
 static void read(JSONArray a,double[] r)throws JSONException{if(a.length()!=r.length)throw new JSONException("shape");for(int i=0;i<r.length;i++)r[i]=a.getDouble(i);}
 static void read(JSONArray a,double[][] r)throws JSONException{if(a.length()!=r.length)throw new JSONException("shape");for(int i=0;i<r.length;i++)read(a.getJSONArray(i),r[i]);}
 static double rmse(Net n,double[] x,int start,int end){double sum=0;for(int i=start;i<end;i++){double p=n==null?x[i-1]:n.mean+n.sd*n.predict(x,i)[0];double e=p-x[i];sum+=e*e;}return Math.sqrt(sum/(end-start));}
 static double residual(double[] y){double sum=y[9]*y[9];for(int i=1;i<9;i++){double r=0;int count=0;for(int[] e:PhysicsCore.EDGES){if(e[0]==i){r+=y[i]-y[e[1]];count++;}else if(e[1]==i){r+=y[i]-y[e[0]];count++;}}sum+=r*r/(count*count);}return Math.sqrt(sum/9);}
 static double physics(Net n,double[] raw,int start,int end){double sum=0;for(int i=start;i<end;i++){double r=residual(n.predict(raw,i));sum+=r*r;}return Math.sqrt(sum/(end-start));}
 static PhysicsCore.Result fit(String channel,double[] raw,JSONObject previous,String session,long endSeq)throws JSONException{
  if(raw.length<64)throw new IllegalArgumentException(Txt.s(R.string.t_adapti_5c6237));
  int train=raw.length*3/5,val=raw.length*4/5;Net n=new Net();for(int i=0;i<train;i++)n.mean+=raw[i];n.mean/=train;double ss=0;for(int i=0;i<train;i++)ss+=(raw[i]-n.mean)*(raw[i]-n.mean);n.sd=Math.sqrt(ss/train);if(n.sd<1e-9)throw new IllegalArgumentException(Txt.s(R.string.t_adapti_5414d5));
  Net old=null;long validationStart=endSeq-raw.length+train+1;
  if(previous!=null&&channel.equals(previous.optString("channel"))&&"adaptive-v2".equals(previous.optString("version"))&&"pinn".equals(previous.optString("selected"))&&(!session.equals(previous.optString("session"))||previous.optLong("selectionEndSeq",Long.MAX_VALUE)<validationStart))try{old=Net.load(previous.getJSONObject("checkpoint"));}catch(Exception ignored){}
  // Fixed epochs; no access to validation or test during training.
  for(int epoch=0;epoch<100;epoch++){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();for(int i=L;i<train;i++)n.step(raw,i,.008);}
  double base=rmse(null,raw,train,val),candidate=rmse(n,raw,train,val),candidatePhysics=physics(n,raw,train,val);
  Net winner=null;double best=base;String selection="persistence";
  if(old!=null){double e=rmse(old,raw,train,val),p=physics(old,raw,train,val);if(Double.isFinite(e)&&p<=.15&&e<best){winner=old;best=e;selection="previous";}}
  if(Double.isFinite(candidate)&&candidatePhysics<=.15&&candidate<best){winner=n;best=candidate;selection="new";}
  double baselineTest=rmse(null,raw,val,raw.length),test=rmse(winner,raw,val,raw.length);
  double[] nodes=winner==null?PhysicsCore.graph(n.norm(raw[raw.length-1])):winner.predict(raw,raw.length);
  JSONObject cp=(winner==null?n:winner).save();
  JSONObject m=new JSONObject().put("version","adaptive-v2").put("channel",channel).put("session",session).put("selectionEndSeq",endSeq-raw.length+val).put("selected",winner==null?"persistence":"pinn").put("selection",selection).put("trainCount",train-L).put("validationCount",val-train).put("testCount",raw.length-val).put("validationBaselineRMSE",base).put("validationCandidateRMSE",candidate).put("validationSelectedRMSE",best).put("testBaselineRMSE",baselineTest).put("testSelectedRMSE",test).put("testImprovementPercent",baselineTest>1e-12?100*(1-test/baselineTest):JSONObject.NULL).put("heldOutPhysicsLoss",winner==null?residual(nodes):physics(winner,raw,val,raw.length)).put("checkpoint",cp).put("nodes",new JSONArray(nodes)).put("source","one-step prediction of the measured wrist channel; internal nodes are physics-constrained; held-out test is not used for model selection");
  return new PhysicsCore.Result(nodes,m);
 }
 static double[] infer(JSONObject model,double[] raw)throws JSONException{if(raw.length<L)return null;Net n=Net.load(model.getJSONObject("checkpoint"));return "pinn".equals(model.optString("selected"))?n.predict(raw,raw.length):PhysicsCore.graph(n.norm(raw[raw.length-1]));}
}
