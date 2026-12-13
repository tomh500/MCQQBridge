package top.luotiany1.device;
import java.io.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.MessageDigest;
final class Wire {
 static final String CHANNEL="gal:device";
 static byte[] secret(String text) {
  try { byte[] key=Base64.getDecoder().decode(text); return key.length==32?key:null; }
  catch(IllegalArgumentException e) { return null; }
 }
 static byte[] sign(byte[] key, byte[] data) throws Exception {
  Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));return mac.doFinal(data);
 }
 static byte[] pack(byte[] key,String... fields) throws Exception {
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);
  out.writeByte(1);out.writeByte(fields.length);
  for(String field:fields)out.writeUTF(field);
  byte[] data=bytes.toByteArray();bytes.write(sign(key,data));return bytes.toByteArray();
 }
 static String[] read(byte[] key,byte[] packet) throws Exception {
  if(packet.length<34 || packet.length>2048)return null;
  byte[] data=Arrays.copyOf(packet,packet.length-32);
  if(!MessageDigest.isEqual(sign(key,data),Arrays.copyOfRange(packet,data.length,packet.length)))return null;
  DataInputStream in=new DataInputStream(new ByteArrayInputStream(data));
  if(in.readUnsignedByte()!=1)return null;
  int count=in.readUnsignedByte();if(count>8)return null;
  String[] fields=new String[count];for(int i=0;i<count;i++){fields[i]=in.readUTF();if(fields[i].length()>256)return null;}
  return in.available()==0?fields:null;
 }
 static boolean eligible(String platform,String input,boolean bedrock) {
  return bedrock && "TOUCH".equals(input) && Arrays.asList("GOOGLE","IOS","OSX","AMAZON","GEARVR","TVOS","PS4","NX","XBOX","LINUX").contains(platform);
 }
 static String clean(String value) {return value==null?"":value.replaceAll("[\\p{Cntrl}§]","").substring(0,Math.min(128,value.replaceAll("[\\p{Cntrl}§]","").length()));}
}
