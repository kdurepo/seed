package app.s.wear;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;

final class NativeScreen extends View {
 interface Actions {void listen();void settings();void sensors();void phone();}
 final Actions actions; final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); final RectF oval=new RectF();
 float angle=.18f,lastX,hr; String message="",state=""; boolean moved,collecting; long messageAt;
 final float[][] parts={{0,.87f,0,.115f,.15f,.11f,0},{0,.69f,0,.06f,.09f,.065f,0},{0,.44f,0,.205f,.25f,.12f,0},{0,.13f,0,.14f,.19f,.10f,0},{0,-.04f,0,.17f,.14f,.12f,0},{-.25f,.43f,0,.075f,.21f,.075f,-.23f},{.25f,.43f,0,.075f,.21f,.075f,.23f},{-.34f,.08f,0,.055f,.19f,.055f,-.22f},{.34f,.08f,0,.055f,.19f,.055f,.22f},{-.39f,-.13f,0,.055f,.09f,.035f,-.15f},{.39f,-.13f,0,.055f,.09f,.035f,.15f},{-.10f,-.31f,0,.086f,.27f,.083f,-.04f},{.10f,-.31f,0,.086f,.27f,.083f,.04f},{-.13f,-.72f,0,.064f,.235f,.065f,-.04f},{.13f,-.72f,0,.064f,.235f,.065f,.04f},{-.14f,-.96f,.035f,.073f,.045f,.10f,0},{.14f,-.96f,.035f,.073f,.045f,.10f,0}};
 NativeScreen(Context c,Actions a){super(c);actions=a;setContentDescription("S");}
 void update(String s,String m){state=s;message=m==null?"":m;messageAt=android.os.SystemClock.uptimeMillis();invalidate();if(!message.isEmpty())postInvalidateDelayed(18000);}
 void heart(float h){hr=h;invalidate();}
 void collecting(boolean v){collecting=v;invalidate();}
 void circle(Canvas c,float x,float y,float r,int col){p.setShader(null);p.setColor(col);p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,r,p);}
 void line(Canvas c,float x,float y,float a,float b,int col,float width){p.setShader(null);p.setColor(col);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);c.drawLine(x,y,a,b,p);}
 void ring(Canvas c,float x,float y,float r,int color,float width){p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setColor(color);p.setStrokeWidth(width);c.drawCircle(x,y,r,p);p.setStyle(Paint.Style.FILL);}
 void button(Canvas c,float x,float y,float r,int type){circle(c,x,y,r,0xff12242a);ring(c,x,y,r,0xff36575d,1.5f);int col=0xffa9e8e0;float k=r*.45f;if(type==0){ring(c,x,y,k*.66f,col,2);for(int i=0;i<8;i++){double t=i*Math.PI/4;line(c,x+(float)Math.cos(t)*k,y+(float)Math.sin(t)*k,x+(float)Math.cos(t)*k*1.45f,y+(float)Math.sin(t)*k*1.45f,col,2);}}else if(type==1){int v=collecting?0xff67f0c5:col;float[] z={-1,0,-.50f,0,-.2f,-.8f,.15f,.8f,.45f,0,1,0};for(int i=0;i<z.length-2;i+=2)line(c,x+z[i]*k,y+z[i+1]*k,x+z[i+2]*k,y+z[i+3]*k,v,2.4f);}else{p.setColor(col);p.setStrokeWidth(2);p.setStyle(Paint.Style.STROKE);c.drawRoundRect(x-k*.62f,y-k,x+k*.62f,y+k,k*.2f,k*.2f,p);p.setStyle(Paint.Style.FILL);circle(c,x,y+k*.66f,k*.11f,col);}}
 @Override protected void onDraw(Canvas c){super.onDraw(c);float w=getWidth(),h=getHeight(),s=Math.min(w,h),cx=w/2,cy=h*.455f,scale=s*.265f; c.drawColor(0xff05090d);
 p.setShader(new RadialGradient(cx,cy,s*.46f,new int[]{0xff142c33,0xff05090d},null,Shader.TileMode.CLAMP));c.drawCircle(cx,cy,s*.47f,p);p.setShader(null);for(int i=1;i<4;i++)ring(c,cx,cy,i*s*.103f,0x1b73c9c2,1);
 ArrayList<float[]> q=new ArrayList<>();float co=(float)Math.cos(angle),si=(float)Math.sin(angle);
 for(float[] a:parts){float x=a[0]*co+a[2]*si,z=a[2]*co-a[0]*si,k=3/(3-z);q.add(new float[]{cx+x*scale*k,cy-a[1]*scale*k,(float)Math.hypot(a[3]*co,a[5]*si)*scale*k,a[4]*scale*k,z,a[6]*co});}
 q.sort(Comparator.comparingDouble(a->a[4]));for(float[] a:q){c.save();c.rotate((float)Math.toDegrees(a[5]),a[0],a[1]);p.setShader(new RadialGradient(a[0]-a[2]*.3f,a[1]-a[3]*.4f,Math.max(a[2],a[3]),new int[]{0xffa2e3de,0xff35666e,0xff16343e},null,Shader.TileMode.CLAMP));oval.set(a[0]-a[2],a[1]-a[3],a[0]+a[2],a[1]+a[3]);c.drawOval(oval,p);p.setShader(null);c.restore();}
 float bx=cx,by=h*.83f,r=s*.09f;ring(c,bx,by,r*1.28f,state.equals("listen")?0xff71f2cf:state.equals("think")?0xff65b9e8:0xff29454a,2);p.setShader(new LinearGradient(bx-r,by-r,bx+r,by+r,0xffd5fff5,0xff479d95,Shader.TileMode.CLAMP));c.drawRoundRect(bx-r,by-r*.82f,bx+r,by+r*.82f,r*.59f,r*.59f,p);p.setShader(null);p.setColor(0xff10252e);c.drawRoundRect(bx-r*.78f,by-r*.52f,bx+r*.78f,by+r*.52f,r*.39f,r*.39f,p);boolean blink=(android.os.SystemClock.uptimeMillis()%4500)>4380;for(int i:new int[]{-1,1}){float ex=bx+i*r*.32f;p.setColor(0xffbdfef0);c.drawRoundRect(ex-r*.085f,by-r*(blink?.04f:.17f),ex+r*.085f,by+r*(blink?.04f:.17f),r*.08f,r*.08f,p);}
 p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextSize(s*.052f);p.setColor(0xffd5f5f0);c.drawText("S",cx,h*.125f,p);button(c,w*.77f,h*.24f,s*.055f,0);button(c,w*.22f,h*.73f,s*.058f,1);button(c,w*.78f,h*.73f,s*.058f,2);if(collecting)circle(c,cx,h*.94f,s*.007f,0xff70edc7);
 if(hr>0&&collecting){p.setTextSize(s*.035f);p.setColor(0xff91d8cd);c.drawText(Math.round(hr)+" ♥",cx,h*.71f,p);}
 if(!message.isEmpty()&&android.os.SystemClock.uptimeMillis()-messageAt<18000){p.setTextSize(s*.047f);String m=message.replace('\n',' ');ArrayList<String> lines=new ArrayList<>();while(!m.isEmpty()&&lines.size()<6){int n=Math.max(1,p.breakText(m,true,w*.68f,null));lines.add(m.substring(0,n));m=m.substring(n);}if(!m.isEmpty())lines.set(lines.size()-1,lines.get(lines.size()-1)+"…");float top=h*.51f-lines.size()*s*.027f;p.setColor(0xf20b161d);c.drawRoundRect(w*.105f,top-s*.065f,w*.895f,top+(lines.size()-1)*s*.058f+s*.04f,s*.055f,s*.055f,p);p.setColor(0xffe2fff8);for(String l:lines){c.drawText(l,cx,top,p);top+=s*.058f;}}
 if(state.equals("listen")||state.equals("think"))postInvalidateDelayed(100);else postInvalidateDelayed(500);
 }
 @Override public boolean onTouchEvent(MotionEvent e){float x=e.getX(),y=e.getY(),w=getWidth(),h=getHeight();switch(e.getAction()){case MotionEvent.ACTION_DOWN:lastX=x;moved=false;return true;case MotionEvent.ACTION_MOVE:float dx=x-lastX;if(Math.abs(dx)>2){angle+=dx*.02f;lastX=x;moved=true;invalidate();}return true;case MotionEvent.ACTION_UP:if(!moved){if(x>w*.65f&&y<h*.36f)actions.settings();else if(y>h*.60f&&x<w*.35f)actions.sensors();else if(y>h*.60f&&x>w*.65f)actions.phone();else if(y>h*.65f)actions.listen();else {message="";invalidate();}}return true;}return true;}
}
