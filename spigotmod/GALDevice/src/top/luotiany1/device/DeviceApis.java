package top.luotiany1.device;
import java.lang.reflect.Method;
import java.util.UUID;

/** Optional APIs must resolve their enum return types in their own plugin loader. */
final class DeviceApis {
 private final Object floodgate,geyser;
 private final Method player,connection,deviceOs,inputMode;
 DeviceApis(Class<?> floodgateType,Class<?> geyserType)throws ReflectiveOperationException{
  this(floodgateType,geyserType,floodgateType.getMethod("getInstance").invoke(null),geyserType.getMethod("api").invoke(null));
 }
 DeviceApis(Class<?> floodgateType,Class<?> geyserType,Object floodgate,Object geyser)throws ReflectiveOperationException{
  this.floodgate=floodgate;this.geyser=geyser;
  player=floodgateType.getMethod("getPlayer",UUID.class);
  connection=geyserType.getMethod("connectionByUuid",UUID.class);
  deviceOs=player.getReturnType().getMethod("getDeviceOs");
  inputMode=connection.getReturnType().getMethod("inputMode");
 }
 Snapshot read(UUID id)throws ReflectiveOperationException{
  Object p=player.invoke(floodgate,id),c=connection.invoke(geyser,id);
  if(p==null || c==null)return null;
  String model="";
  try{
   Object data=c.getClass().getMethod("getClientData").invoke(c);
   model=(String)data.getClass().getMethod("getDeviceModel").invoke(data);
  }catch(ReflectiveOperationException ignored){/* Optional diagnostic metadata. */}
  return new Snapshot(((Enum<?>)deviceOs.invoke(p)).name(),((Enum<?>)inputMode.invoke(c)).name(),model);
 }
 static final class Snapshot {
  final String platform,input,model;
  Snapshot(String platform,String input,String model){this.platform=platform;this.input=input;this.model=model;}
 }
}
