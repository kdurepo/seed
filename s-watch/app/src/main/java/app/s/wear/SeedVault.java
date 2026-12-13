package app.s.wear;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.security.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

final class SeedVault {
 private final SharedPreferences store;private final SecureRandom random=new SecureRandom();private SecretKeySpec key;private String identity="";private JSONArray events=new JSONArray();
 SeedVault(Context c){store=c.getSharedPreferences("s_encrypted_vault",0);}
 static String hex(byte[] x){StringBuilder s=new StringBuilder();for(byte b:x)s.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return s.toString();}
 static byte[] unhex(String s){byte[] x=new byte[s.length()/2];for(int i=0;i<x.length;i++)x[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return x;}
 static byte[] digest(byte[] x)throws Exception{return MessageDigest.getInstance("SHA-256").digest(x);}
 static byte[] utf(String s){return s.getBytes(StandardCharsets.UTF_8);}
 static String hash(String s)throws Exception{return hex(digest(utf(s)));}
 String generate(){byte[] b=new byte[32];random.nextBytes(b);return hex(b);}
 synchronized void unlock(String seed)throws Exception{if(!seed.matches("(?i)[0-9a-f]{64}"))throw new IllegalArgumentException(Txt.s(R.string.t_seedva_863eb4));String s=seed.toLowerCase(java.util.Locale.ROOT);byte[] raw=unhex(s);Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(raw,"HmacSHA256"));SecretKeySpec candidate=new SecretKeySpec(mac.doFinal(utf("S-vault-v1")),"AES");String id=hash("S-id-v1:"+s);JSONArray list=new JSONArray(store.getString(id,"[]"));verify(list,candidate);identity=id;key=candidate;events=list;java.util.Arrays.fill(raw,(byte)0);}
 synchronized boolean unlocked(){return key!=null;}
 synchronized String id(){return identity.isEmpty()?"":identity.substring(0,12);}
 private JSONArray verify(JSONArray list,SecretKeySpec k)throws Exception{if(list.length()>512)throw new IllegalArgumentException("ledger limit");JSONArray out=new JSONArray();String prev="";for(int i=0;i<list.length();i++){JSONObject e=list.getJSONObject(i);String iv=e.getString("iv"),data=e.getString("data"),h=e.getString("hash");if(!prev.equals(e.getString("prev"))||!h.equals(hash(prev+":"+iv+":"+data)))throw new SecurityException("hash mismatch");Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,k,new GCMParameterSpec(128,unhex(iv)));c.updateAAD(utf(prev));out.put(new JSONObject(new String(c.doFinal(Base64.decode(data,Base64.NO_WRAP)),StandardCharsets.UTF_8)));prev=h;}return out;}
 synchronized boolean append(JSONObject value)throws Exception{if(key==null||events.length()>=512)return false;String prev=events.length()==0?"":events.getJSONObject(events.length()-1).getString("hash");byte[] iv=new byte[12];random.nextBytes(iv);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,iv));c.updateAAD(utf(prev));String data=Base64.encodeToString(c.doFinal(utf(value.toString())),Base64.NO_WRAP),v=hex(iv);JSONArray next=new JSONArray(events.toString()).put(new JSONObject().put("prev",prev).put("iv",v).put("data",data).put("hash",hash(prev+":"+v+":"+data)));if(!store.edit().putString(identity,next.toString()).commit())throw new IllegalStateException(Txt.s(R.string.t_seedva_504690));events=next;return true;}
 synchronized JSONArray recall()throws Exception{if(key==null)return new JSONArray();JSONArray all=verify(events,key),out=new JSONArray();for(int i=Math.max(0,all.length()-12);i<all.length();i++)out.put(all.get(i));return out;}
 synchronized JSONObject latest(String type)throws Exception{if(key==null)return null;JSONArray all=verify(events,key);for(int i=all.length()-1;i>=0;i--){JSONObject item=all.getJSONObject(i);if(type.equals(item.optString("type")))return item.optJSONObject("data");}return null;}
 synchronized String backup()throws Exception{if(key==null)throw new IllegalStateException(Txt.s(R.string.t_seedva_6836c6));return new JSONObject().put("identity",identity).put("version",1).put("events",events).toString();}
 synchronized void restore(String text)throws Exception{if(key==null)throw new IllegalStateException(Txt.s(R.string.t_seedva_6836c6));JSONObject obj=new JSONObject(text);if(obj.getInt("version")!=1||!identity.equals(obj.getString("identity")))throw new SecurityException(Txt.s(R.string.t_seedva_10d3fb));JSONArray next=obj.getJSONArray("events");verify(next,key);if(events.length()>0){if(next.length()<events.length())throw new SecurityException(Txt.s(R.string.t_seedva_03f635));for(int i=0;i<events.length();i++)if(!events.getJSONObject(i).getString("hash").equals(next.getJSONObject(i).getString("hash")))throw new SecurityException(Txt.s(R.string.t_seedva_dbc1c4));}if(!store.edit().putString(identity,next.toString()).commit())throw new IllegalStateException(Txt.s(R.string.t_seedva_504690));events=next;}
}
