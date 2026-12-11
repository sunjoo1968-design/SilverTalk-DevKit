package kr.silvertalk.devkit;

import android.app.PendingIntent;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Only the signed companion app can call this interface, and settings require the guardian PIN. */
public final class GuardianProvider extends ContentProvider {
  private static final String PERMISSION="kr.silvertalk.devkit.live.permission.MANAGE";
  private static final String ADMIN="kr.silvertalk.devkit.guardian";
  private final Handler main=new Handler(Looper.getMainLooper());
  private SharedPreferences settings;
  private LiveProfile profile;
  private LiveKey key;
  private LiveArchive archive;
  private LiveCalendar calendar;
  private String token="";
  private long unlockedUntil,lockedUntil;
  private int badAttempts;

  @Override public boolean onCreate(){
    Context context=getContext();
    settings=context.getSharedPreferences(ControllerLink.SETTINGS,Context.MODE_PRIVATE);
    profile=new LiveProfile(context);
    key=new LiveKey(context);
    archive=new LiveArchive(context);
    calendar=new LiveCalendar(context);
    ((LiveApp)context.getApplicationContext()).guardianSettings=this;
    return true;
  }

  @Override public Bundle call(String method,String arg,Bundle extras){
    getContext().enforceCallingPermission(PERMISSION,"SilverTalk guardian only");
    if(!ADMIN.equals(getCallingPackage()))throw new SecurityException("SilverTalk guardian only");
    Bundle request=extras==null?new Bundle():new Bundle(extras);
    FutureTask<Bundle> task=new FutureTask<>(()->dispatch(method,request));
    if(Looper.myLooper()==Looper.getMainLooper())task.run();
    else main.post(task);
    try{
      Bundle allowed=task.get(4,TimeUnit.SECONDS);
      if(allowed.getBoolean("remoteAuthorized")&&Looper.myLooper()!=Looper.getMainLooper())
        return remote().localAction(method,request);
      return allowed;
    }
    catch(Exception ex){
      task.cancel(false);
      return error("관리 앱의 요청을 처리하지 못했어요. 잠시 후 다시 시도하세요.");
    }
  }

  private Bundle dispatch(String method,Bundle request)throws Exception{
    Bundle result=new Bundle();
    if(method.equals("hello")){
      result.putBoolean("hasPin",settings.contains("pinHash"));
      return result;
    }
    if(method.equals("unlock"))return unlock(request.getString("pin",""));
    if(token.isEmpty()||!token.equals(request.getString("token"))||SystemClock.elapsedRealtime()>=unlockedUntil){
      result.putBoolean("locked",true);
      return result;
    }
    if(method.equals("remoteSetup")||method.equals("remotePair")||method.equals("remoteRevoke")){
      result.putBoolean("remoteAuthorized",true);return result;
    }
    return applySetting(method,request);
  }

  Bundle applySetting(String method,Bundle request)throws Exception{
    Bundle result=new Bundle();
    SesameControlService controller=SesameControlService.current;
    switch(method){
      case "settings":
        fill(result,controller);
        break;
      case "assign":
        int a=request.getInt("a"),b=request.getInt("b");
        if(LivePanelAssignments.index(a)<0||LivePanelAssignments.index(b)<0)return error("서비스를 다시 선택하세요.");
        if(controller!=null&&!controller.applyAssignments(a,b))return error("진행 중인 대화를 끝내고 다시 저장하세요.");
        if(controller==null)settings.edit().putInt("assignments",VoiceService.pack(a,b)).apply();
        break;
      case "model":
        int choice=request.getInt("value",-1);
        if(choice<0||choice>=LiveProfile.MODELS.length)return error("모델을 다시 선택하세요.");
        profile.prefs.edit().putInt("model",choice).apply();
        break;
      case "key":
        String candidate=GeminiKeyInput.normalize(request.getString("key",""));
        if(candidate==null||!request.getBoolean("free"))return error("무료 프로젝트 키 전체를 입력하고 확인란을 선택하세요.");
        key.save(candidate);
        profile.prefs.edit().remove("googleSearchRetryAfter").apply();
        break;
      case "dataKeys":
        return saveDataKeys(request);
      case "services":
        String order=request.getString("searchOrder",profile.searchOrder());
        if(!SearchPriority.valid(order))return error("검색 순위마다 서로 다른 서비스를 선택해 주세요.");
        SharedPreferences.Editor services=profile.prefs.edit();
        services.putString("searchOrder",order);
        for(String name:LiveProfile.SERVICES)services.putBoolean("service."+name,request.getBoolean(name,profile.enabled(name)));
        services.apply();
        CalendarVoice.refresh(getContext());
        break;
      case "calendar":
        if(!calendar.select(request.getLong("calendarId")))return error("사용할 캘린더를 다시 선택해 주세요.");
        settings.edit().putBoolean("calendarVoice",request.getBoolean("calendarVoice")).apply();
        CalendarVoice.refresh(getContext());
        break;
      case "pin":
        String pin=request.getString("pin","");
        if(!validPin(pin))return error("PIN은 숫자 4~8자리로 입력하세요.");
        savePin(pin);
        break;
      case "history":
        result.putString("history",archive.display());
        break;
      case "clearHistory":
        archive.clear();
        break;
      case "memory":
        boolean history=request.getBoolean("history");
        boolean resume=history&&request.getBoolean("resume");
        profile.prefs.edit().putBoolean("history",history).putBoolean("resume",resume)
            .putBoolean("useMemory",request.getBoolean("useMemory"))
            .putString("memory",LiveArchive.limit(request.getString("memory",profile.prefs.getString("memory","")).trim(),1200)).apply();
        if(!resume)archive.removePendingQuestion();
        break;
      case "screen":
        profileScreen(request);
        break;
      case "usb":
        UsbManager usb=getContext().getSystemService(UsbManager.class);
        UsbDevice board=ControllerLink.findBoard(usb);
        if(board==null)return error("USB에 연결된 SilverTalk 박스를 찾지 못했어요.");
        if(!usb.hasPermission(board))
          usb.requestPermission(board,PendingIntent.getBroadcast(getContext(),0,new Intent(getContext(),LiveUsbPermission.class),
              PendingIntent.FLAG_IMMUTABLE));
        break;
      case "scan":
        if(controller==null||!controller.hasUsb())return error("박스 제어와 USB 연결을 먼저 켜 주세요.");
        controller.scanWifi();
        break;
      case "wifi":
        if(controller==null||!controller.hasUsb())return error("박스 USB 연결이 필요합니다.");
        String ssid=request.getString("ssid","");
        if(!controller.accessPoints().contains(ssid))return error("검색 목록에서 Wi-Fi를 다시 선택하세요.");
        try{controller.configureBox(ssid,request.getString("password",""));}
        catch(IllegalArgumentException ex){return error(ex.getMessage());}
        break;
      case "ip":
        String ip=request.getString("ip","").trim();
        if(!ip.isEmpty()&&!validIp(ip))return error("박스에 표시된 올바른 IPv4 주소를 입력하세요.");
        settings.edit().putString("ip",ip).apply();
        break;
      default:
        return error("지원하지 않는 관리 항목입니다.");
    }
    return result;
  }

  private void profileScreen(Bundle request){
    int orientation=request.getInt("orientation",0);
    if(orientation<0||orientation>2)orientation=0;
    settings.edit().putInt("liveOrientation",orientation)
        .putBoolean("liveKeepScreen",request.getBoolean("awake",true)).apply();
  }

  private RemoteDevice remote(){return ((LiveApp)getContext().getApplicationContext()).remote;}

  private Bundle saveDataKeys(Bundle request)throws Exception{
    String weather=request.getString("weather","").trim();
    String exchange=request.getString("exchange","").trim();
    String tavily=request.getString("tavily","").trim();
    String region=LiveInformation.clean(request.getString("region",""),60);
    int x=request.getInt("weatherX"),y=request.getInt("weatherY");
    if(!weather.matches("[A-Za-z0-9_+/=%-]{0,160}")||!exchange.matches("[A-Za-z0-9_-]{0,120}")
        ||(!tavily.isEmpty()&&!tavily.matches("tvly-[A-Za-z0-9_-]{12,180}")))return error("발급받은 API 키를 확인해 주세요.");
    if((x!=0||y!=0)&&(x<1||x>149||y<1||y>253||region.isEmpty()))
      return error("기상청 격자 X/Y와 지역 이름을 모두 확인해 주세요.");
    if(weather.contains("%"))weather=Uri.decode(weather);
    if(!weather.matches("[A-Za-z0-9_+/=-]{0,160}"))return error("기상청 API 키를 확인해 주세요.");
    if(!tavily.isEmpty()&&!request.getBoolean("tavilyFree"))return error("Tavily 무료 키 확인란을 선택해 주세요.");
    if(!weather.isEmpty())new LiveKey(getContext(),"weather").save(weather);
    if(!exchange.isEmpty())new LiveKey(getContext(),"exchange").save(exchange);
    if(!tavily.isEmpty())new LiveKey(getContext(),"tavily").save(tavily);
    if(request.getBoolean("removeTavily"))new LiveKey(getContext(),"tavily").clear();
    profile.prefs.edit().putString("weatherRegion",region).putInt("weatherX",x).putInt("weatherY",y).apply();
    return new Bundle();
  }

  private void fill(Bundle result,SesameControlService controller){
    result.putStringArray("usageServiceIds",LiveProfile.SERVICES);
    result.putStringArray("usageServiceLabels",LiveProfile.SERVICE_LABELS);
    for(String name:LiveProfile.SERVICES)result.putBoolean("service."+name,profile.enabled(name));
    result.putString("searchOrder",profile.searchOrder());
    LivePanelAssignments values=new LivePanelAssignments(settings.getInt("assignments",LivePanelAssignments.DEFAULT));
    result.putInt("a",values.a);result.putInt("b",values.b);
    result.putIntArray("services",LivePanelAssignments.OPTIONS);
    String[] services=new String[LivePanelAssignments.OPTIONS.length];
    for(int i=0;i<services.length;i++)services[i]=VoiceService.TITLES[LivePanelAssignments.OPTIONS[i]];
    result.putStringArray("serviceLabels",services);
    result.putStringArray("modelLabels",LiveProfile.MODEL_LABELS);
    result.putInt("model",profile.modelIndex());
    result.putBoolean("key",key.configured());
    for(String name:new String[]{"weather","exchange","tavily"})
      result.putBoolean(name+"Key",new LiveKey(getContext(),name).configured());
    result.putString("region",profile.prefs.getString("weatherRegion",""));
    result.putInt("weatherX",profile.prefs.getInt("weatherX",0));
    result.putInt("weatherY",profile.prefs.getInt("weatherY",0));
    result.putBoolean("calendarRead",calendar.canRead());
    result.putBoolean("calendarWrite",calendar.canWrite());
    result.putLong("calendarId",calendar.selected());
    result.putStringArrayList("calendars",new ArrayList<>(calendar.choices()));
    result.putBoolean("calendarVoice",settings.getBoolean("calendarVoice",false));
    result.putBoolean("quota",archive.quotaPaused());
    result.putLong("tokens",profile.prefs.getLong("latestTokens",-1));
    result.putBoolean("history",profile.history());
    result.putBoolean("resume",profile.resume());
    result.putString("memory",profile.prefs.getString("memory",""));
    result.putBoolean("useMemory",profile.prefs.getBoolean("useMemory",false));
    result.putString("ip",settings.getString("ip",""));
    result.putInt("orientation",settings.getInt("liveOrientation",0));
    result.putBoolean("awake",settings.getBoolean("liveKeepScreen",true));
    result.putBoolean("usb",controller!=null&&controller.hasUsb());
    result.putBoolean("controllerRunning",controller!=null);
    result.putBoolean("foreground",controller!=null&&controller.foregroundReady());
    android.os.PowerManager power=getContext().getSystemService(android.os.PowerManager.class);
    result.putBoolean("batteryUnrestricted",power!=null&&power.isIgnoringBatteryOptimizations(getContext().getPackageName()));
    if(remote()!=null)remote().fill(result);
    result.putString("board",controller==null?"박스 제어 서비스 꺼짐":controller.boardStatus());
    result.putInt("slot",controller==null?0:controller.slotPosition());
    if(controller!=null){
      result.putString("scanStatus",controller.wifiScanStatus());
      result.putString("configStatus",controller.configurationStatus());
      result.putStringArrayList("networks",new ArrayList<>(controller.accessPoints()));
    }
  }

  private Bundle unlock(String pin)throws Exception{
    long now=SystemClock.elapsedRealtime();
    if(now<lockedUntil)return error("PIN 입력을 잠시 기다렸다가 다시 시도하세요.");
    if(!validPin(pin))return error("PIN은 숫자 4~8자리로 입력하세요.");
    if(!settings.contains("pinHash"))savePin(pin);
    else {
      String salt=settings.getString("pinSalt","");
      String saved=settings.getString("pinHash","");
      String actual=saved.startsWith("v2:")?hash(pin,salt):encode(
          MessageDigest.getInstance("SHA-256").digest((salt+pin).getBytes(StandardCharsets.UTF_8)));
      if(!MessageDigest.isEqual(saved.getBytes(StandardCharsets.UTF_8),actual.getBytes(StandardCharsets.UTF_8))){
        if(++badAttempts>=5){lockedUntil=now+30000;badAttempts=0;}
        return error("보호자 PIN이 다릅니다.");
      }
    }
    badAttempts=0;
    unlockedUntil=now+10*60*1000;
    token=UUID.randomUUID().toString();
    Bundle result=new Bundle();
    result.putString("token",token);
    return result;
  }

  private void savePin(String pin)throws Exception{
    byte[] raw=new byte[16];
    new SecureRandom().nextBytes(raw);
    String salt=encode(raw);
    settings.edit().putString("pinSalt",salt).putString("pinHash",hash(pin,salt)).apply();
  }

  private static boolean validPin(String pin){return pin.matches("[0-9]{4,8}");}
  private static boolean validIp(String address){
    if(!address.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}"))return false;
    for(String part:address.split("\\."))if(Integer.parseInt(part)>255)return false;
    return true;
  }
  private static String hash(String pin,String salt)throws Exception{
    PBEKeySpec spec=new PBEKeySpec(pin.toCharArray(),Base64.decode(salt,Base64.NO_WRAP),100000,256);
    try{return "v2:"+encode(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());}
    finally{spec.clearPassword();}
  }
  private static String encode(byte[] bytes){return Base64.encodeToString(bytes,Base64.NO_WRAP);}
  private static Bundle error(String message){Bundle response=new Bundle();response.putString("error",message);return response;}
  @Override public Cursor query(Uri uri,String[] p,String s,String[] a,String o){return null;}
  @Override public String getType(Uri uri){return null;}
  @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
  @Override public int delete(Uri uri,String where,String[] args){throw new UnsupportedOperationException();}
  @Override public int update(Uri uri,ContentValues values,String where,String[] args){throw new UnsupportedOperationException();}
}
