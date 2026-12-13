package top.luotiany1.device;
import java.util.*;
public final class WireTest {
 public static void main(String[] args)throws Exception{
  byte[] key=new byte[32];new java.security.SecureRandom().nextBytes(key);
  String[] message={"snapshot",UUID.randomUUID().toString(),UUID.randomUUID().toString(),"true","IOS","TOUCH","iPad"};
  byte[] encoded=Wire.pack(key,message);
  if(!Arrays.equals(message,Wire.read(key,encoded)))throw new AssertionError("roundtrip");
  byte[] changed=encoded.clone();changed[8]^=1;
  if(Wire.read(key,changed)!=null)throw new AssertionError("tampered frame");
  byte[] other=new byte[32];if(Wire.read(other,encoded)!=null)throw new AssertionError("wrong proxy key");
  if(Wire.read(key,new byte[33])!=null||Wire.read(key,new byte[2049])!=null)throw new AssertionError("limits");
  if(!Wire.eligible("IOS","TOUCH",true)||!Wire.eligible("GOOGLE","TOUCH",true))throw new AssertionError("mobile touch");
  for(String os:Arrays.asList("UWP","WIN32","WINDOWS_PHONE","UNKNOWN","DEDICATED"))
   if(Wire.eligible(os,"TOUCH",true))throw new AssertionError(os);
  for(String input:Arrays.asList("UNKNOWN","CONTROLLER","KEYBOARD_MOUSE","VR"))
   if(Wire.eligible("IOS",input,true))throw new AssertionError(input);
  if(Wire.eligible("IOS","TOUCH",false))throw new AssertionError("java");
  if(!"model".equals(Wire.clean("mo§del"))||Wire.clean(null).length()!=0)throw new AssertionError("display clean");
  System.out.println("GALDevice protocol and eligibility tests passed");
 }
}
