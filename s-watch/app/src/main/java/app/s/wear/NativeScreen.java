package app.s.wear;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import android.text.InputType;
import java.util.*;

final class NativeScreen extends View {
 interface Actions {void listen();void settings();void sensors();void phone();}
 final Actions actions;final Paint p=new Paint(3);float angle=.25f,lastX;String message="",state="";float hr=0;long time;boolean moved;
 final float[][] parts={{0,.88f,0,.12f,.15f,.10f},{0,.69f,0,.065f,.09f,.06f},{0,.40f,0,.22f,.28f,.13f},{0,.06f,0,.17f,.18f,.11f},{-.28f,.35f,0,.08f,.23f,.07f},{.28f,.35f,0,.08f,.23f,.07f},{-.40f,-.01f,0,.06f,.19f,.06f},{.40f,-.01f,0,.06f,.19f,.06f},{-.12f,-.30f,0,.09f,.28f,.09f},{.12f,-.30f,0,.09f,.28f,.09f},{-.14f,-.76f,0,.065f,.24f,.07f},{.14f,-.76f,0,.065f,.24f,.07f}};
 NativeScreen(Context c,Actions a){super(c);actions=a;setLayerType(View.LAYER_TYPE_SOFTWARE,null);}
 void update(String s,String m){state=s;message=m==null?"":m;invalidate();}
 void heart(float h){hr=h;invalidate();}
 void circle(Canvas c,float x,float y,float r,int col){p.setColor(col);p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,r,p);}
 void line(Canvas c,float x,float y,float a,float b,int col,float width){p.setColor(col);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);c.drawLine(x,y,a,b,p);}
 @Override protected void onDraw(Canvas c){super.onDraw(c);float w=getWidth(),h=getHeight(),s=Math.min(w,h),cx=w/2,cy=h*.44f,scale=s*.27f; c.drawColor(Color.rgb(7,12,17));p.setShader(new RadialGradient(cx,cy,s*.46f,new int[]{0xff16313b,0xff080c11},null,Shader.TileMode.CLAMP));c.drawCircle(cx,cy,s*.47f,p);p.setShader(null);
 p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);p.setColor(0x254ce5dc);for(int i=1;i<4;i++)c.drawCircle(cx,cy,i*s*.12f,p);p.setStyle(Paint.Style.FILL);
 ArrayList<float[]> q=new ArrayList<>();float co=(float)Math.cos(angle),si=(float)Math.sin(angle);
 for(float[] a:parts){float x=a[0]*co+a[2]*si,z=a[2]*co-a[0]*si;float k=3/(3-z);q.add(new float[]{cx+x*scale*k,cy-a[1]*scale*k,(float)Math.hypot(a[3]*co,a[5]*si)*scale*k,a[4]*scale*k,z});}
 q.sort(Comparator.comparingDouble(a->a[4]));for(float[] a:q){p.setShader(new RadialGradient(a[0]-a[2]*.3f,a[1]-a[3]*.3f,Math.max(a[2],a[3]),new int[]{0xff92d8d9,0xff245261},null,Shader.TileMode.CLAMP));c.drawOval(a[0]-a[2],a[1]-a[3],a[0]+a[2],a[1]+a[3],p);p.setShader(null);}
 float bx=cx,by=h*.82f,r=s*.095f;circle(c,bx,by,r*1.15f,state.equals("listen")?0xff478e84:0xff213e45);p.setColor(0xff9de7dc);c.drawRoundRect(bx-r,by-r*.8f,bx+r,by+r*.8f,r*.6f,r*.6f,p);p.setColor(0xff10252e);c.drawRoundRect(bx-r*.78f,by-r*.52f,bx+r*.78f,by+r*.52f,r*.4f,r*.4f,p);circle(c,bx-r*.32f,by,r*.09f,0xffc1fff2);circle(c,bx+r*.32f,by,r*.09f,0xffc1fff2);
 p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextSize(s*.06f);p.setColor(0xffe2fff8);c.drawText("S",cx,h*.12f,p);circle(c,w*.79f,h*.22f,s*.035f,0xff477b7b);circle(c,w*.21f,h*.72f,s*.035f,hr>0?0xff65ddca:0xff45636c);circle(c,w*.79f,h*.72f,s*.035f,0xff45636c);
 if(!message.isEmpty()){p.setTextSize(s*.044f);String m=message.replace('\n',' ');if(m.length()>180)m=m.substring(0,180)+"…";ArrayList<String> lines=new ArrayList<>();while(!m.isEmpty()&&lines.size()<5){int n=Math.max(1,p.breakText(m,true,w*.70f,null));lines.add(m.substring(0,n));m=m.substring(n);}float top=h*.61f-lines.size()*s*.025f;p.setColor(0xe9080c11);c.drawRoundRect(w*.12f,top-s*.05f,w*.88f,top+lines.size()*s*.055f,s*.04f,s*.04f,p);p.setColor(0xffe2fff8);for(String l:lines){c.drawText(l,cx,top,p);top+=s*.055f;}}
 }
 @Override public boolean onTouchEvent(android.view.MotionEvent e){float x=e.getX(),y=e.getY(),w=getWidth(),h=getHeight();switch(e.getAction()){case MotionEvent.ACTION_DOWN:lastX=x;moved=false;return true;case MotionEvent.ACTION_MOVE:float dx=x-lastX;if(Math.abs(dx)>2){angle+=dx*.02f;lastX=x;moved=true;invalidate();}return true;case MotionEvent.ACTION_UP:if(!moved){if(x>w*.65f&&y<h*.35f)actions.settings();else if(y>h*.65f&&x<w*.35f)actions.sensors();else if(y>h*.65f&&x>w*.65f)actions.phone();else if(y>h*.65f)actions.listen();}return true;}return true;}
}
