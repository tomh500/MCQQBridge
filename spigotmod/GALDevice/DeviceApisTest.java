package top.luotiany1.device;
import java.lang.reflect.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
public final class DeviceApisTest {
 public static void main(String[] args)throws Exception{
  ClassLoader parent=DeviceApisTest.class.getClassLoader();
  try(URLClassLoader fg=new URLClassLoader(new URL[]{Paths.get(args[0]).toUri().toURL()},parent);
      URLClassLoader ge=new URLClassLoader(new URL[]{Paths.get(args[1]).toUri().toURL()},parent)){
   Class<?> f=fg.loadClass("org.geysermc.floodgate.api.FloodgateApi"),g=ge.loadClass("org.geysermc.geyser.api.GeyserApi");
   Class<?> fp=f.getMethod("getPlayer",UUID.class).getReturnType(),gc=g.getMethod("connectionByUuid",UUID.class).getReturnType();
   Class<?> os=fp.getMethod("getDeviceOs").getReturnType(),input=gc.getMethod("inputMode").getReturnType();
   if(os==ge.loadClass(os.getName()))throw new AssertionError("Independent enum copies required");
   Object platform=os.getEnumConstants()[0],mode=input.getEnumConstants()[0];
   Object player=ProxyFactory.make(fp,(o,m,a)->m.getName().equals("getDeviceOs")?platform:null);
   Object connection=ProxyFactory.make(gc,(o,m,a)->m.getName().equals("inputMode")?mode:null);
   Object flood=ProxyFactory.make(f,(o,m,a)->m.getName().equals("getPlayer")?player:null);
   Object geyser=ProxyFactory.make(g,(o,m,a)->m.getName().equals("connectionByUuid")?connection:null);
   DeviceApis.Snapshot s=new DeviceApis(f,g,flood,geyser).read(UUID.randomUUID());
   if(!s.platform.equals(((Enum<?>)platform).name()) || !s.input.equals(((Enum<?>)mode).name()))throw new AssertionError("Metadata lost");
   Object javaApi=ProxyFactory.make(f,(o,m,a)->null);
   if(new DeviceApis(f,g,javaApi,geyser).read(UUID.randomUUID())!=null)throw new AssertionError("Java marked Bedrock");
   System.out.println("PASS independent Floodgate/Geyser loaders, foreign enum metadata, Java fallback");
  }
 }
 private static class ProxyFactory{
  static Object make(Class<?> type,InvocationHandler handler){return java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},handler);}
 }
}
