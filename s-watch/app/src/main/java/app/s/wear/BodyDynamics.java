package app.s.wear;
import org.json.*;
import java.util.*;

final class BodyDynamics {
 // Schematic anatomical network: heart, head, shoulders, wrists, abdomen, pelvis, feet.
 static final float[][] P={{0,.47f,.06f},{0,.87f,.02f},{-.25f,.43f,0},{.25f,.43f,0},{-.39f,-.13f,0},{.39f,-.13f,0},{0,.13f,0},{0,-.06f,0},{-.14f,-.94f,0},{.14f,-.94f,0}};
 static final int[][] E={{0,1},{0,2},{0,3},{2,4},{3,5},{0,6},{6,7},{7,8},{7,9}};
 static final double[] R={1.2,1.3,1.3,2.0,2.0,.9,1.0,2.6,2.6};
 static final class Frame {final double[] blood,electric;double[] headTrace=new double[0];String headSource="",bloodSource="",electricSource="";final double eegPhase,amplitude,bpm,residual;final boolean observed;Frame(double[] b,double[] e,double phase,double amp,double bpm,double residual,boolean observed){blood=b;electric=e;eegPhase=phase;amplitude=amp;this.bpm=bpm;this.residual=residual;this.observed=observed;}}
 // Unitless arterial tree + return tree; terminal resistance couples each leaf to return.
 static Frame solve(double proxy,double bpm,double seconds,boolean observed){
  double amplitude=Math.max(0,Math.min(1,Math.abs(proxy)));double rate=bpm>0?bpm:70;double pulse=.75+.25*Math.sin(2*Math.PI*seconds*rate/60);
  double[] p=new double[20];p[0]=pulse*(.8+.2*amplitude);p[10]=0;
  double[][] g=new double[20][20];for(int i=0;i<E.length;i++){int a=E[i][0],b=E[i][1];g[a][b]=g[b][a]=1/R[i];g[a+10][b+10]=g[b+10][a+10]=1/(R[i]*.65);}
  for(int leaf:new int[]{1,4,5,8,9})g[leaf][leaf+10]=g[leaf+10][leaf]=.35;
  for(int k=0;k<180;k++)for(int i=1;i<20;i++){if(i==10)continue;double sum=0,weight=0;for(int j=0;j<20;j++){sum+=g[i][j]*p[j];weight+=g[i][j];}if(weight>0)p[i]=sum/weight;}
  double[] b=new double[E.length*2];for(int i=0;i<E.length;i++){int a=E[i][0],c=E[i][1];b[i]=(p[a]-p[c])/R[i];b[i+E.length]=(p[c+10]-p[a+10])/(R[i]*.65);}
  double residual=0;for(int i=1;i<20;i++){if(i==10)continue;double sum=0;for(int j=0;j<20;j++)sum+=g[i][j]*(p[i]-p[j]);residual=Math.max(residual,Math.abs(sum));}
  // The existing electrical graph is a normalized assumed boundary, not physiological voltage.
  return new Frame(b,inverse(proxy,.35,.20),seconds*2*Math.PI*10,amplitude,rate,residual,observed);
 }
 // Regularized inverse: solve (H^T H + lambda K^T K + mu I)x = H^T y.
 // K is the discrete damped Helmholtz operator on the Kirchhoff graph.
 static double[] inverse(double measured,double waveNumber,double damping){
  int n=10;double[][] k=new double[n][n],a=new double[n][n];double[] b=new double[n];
  for(int[] e:PhysicsCore.EDGES){k[e[0]][e[0]]++;k[e[1]][e[1]]++;k[e[0]][e[1]]--;k[e[1]][e[0]]--;}
  for(int i=0;i<n;i++)k[i][i]+=damping-waveNumber*waveNumber;
  for(int i=0;i<n;i++)for(int j=0;j<n;j++){for(int t=0;t<n;t++)a[i][j]+=k[t][i]*k[t][j];if(i==j)a[i][j]+=.05;}
  a[0][0]+=20;b[0]=20*measured;
  for(int i=0;i<n;i++){int pivot=i;for(int j=i+1;j<n;j++)if(Math.abs(a[j][i])>Math.abs(a[pivot][i]))pivot=j;double[] row=a[i];a[i]=a[pivot];a[pivot]=row;double tmp=b[i];b[i]=b[pivot];b[pivot]=tmp;double div=a[i][i];for(int j=i;j<n;j++)a[i][j]/=div;b[i]/=div;for(int t=0;t<n;t++){if(t==i)continue;double v=a[t][i];for(int j=i;j<n;j++)a[t][j]-=v*a[i][j];b[t]-=v*b[i];}}
  return b;
 }
 static Frame fromChannels(double ppg,String ppgChannel,double ecg,String ecgChannel,double bpm,double seconds){boolean optical=!ppgChannel.isEmpty(),electrical=!ecgChannel.isEmpty();Frame base=solve(optical?ppg:0,bpm,seconds,optical||electrical);Frame out=new Frame(base.blood,electrical?inverse(ecg,.35,.20):new double[0],0,base.amplitude,base.bpm,base.residual,optical||electrical);out.bloodSource=optical?ppgChannel:"";out.electricSource=electrical?ecgChannel:"";return out;}
 static void head(Frame frame,double[] raw,String channel){if(raw.length<24)return;double mean=Arrays.stream(raw).average().orElse(0),ss=0;for(double v:raw)ss+=(v-mean)*(v-mean);double sd=Math.sqrt(ss/raw.length);if(sd<1e-9)return;double gain=inverse(1,.35,.20)[4];frame.headTrace=new double[raw.length];for(int i=0;i<raw.length;i++)frame.headTrace[i]=gain*Math.tanh((raw[i]-mean)/(2*sd));frame.headSource=channel;}
 static JSONObject describe(Frame f)throws JSONException{return new JSONObject().put("circulation","unitless arterial/venous resistance network simulation; not measured flow").put("electrical","regularized discrete Kirchhoff-Helmholtz inverse from a normalized wrist proxy; assumed graph and parameters; not measured body current").put("brain","Head-node inverse of wrist signal; not EEG or brain activity measurement").put("headTraceSource",f.headSource.isEmpty()?JSONObject.NULL:f.headSource).put("headTraceAvailable",f.headTrace.length>0).put("bloodInputChannel",f.bloodSource.isEmpty()?JSONObject.NULL:f.bloodSource).put("electricInputChannel",f.electricSource.isEmpty()?JSONObject.NULL:f.electricSource).put("electricEstimateAvailable",f.electric.length==10).put("wholeBodyAccuracy",JSONObject.NULL).put("brainActivityAccuracy",JSONObject.NULL).put("boundaryProxyAvailable",f.observed).put("simulationHeartRateBpm",f.bpm).put("maxConservationResidual",f.residual);}
}
