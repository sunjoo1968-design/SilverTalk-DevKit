package kr.silvertalk.devkit;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

final class RemoteDevice {
  private static final int JOB_ID=40216;
  private static final long CHECKIN_MS=30_000;
  private final Context context;
  private final LiveProfile profile;
  private final SharedPreferences panel;
  private final SharedPreferences remote;
  private final RemoteWire.Credentials credentials;
  private final Handler main=new Handler(Looper.getMainLooper());
  private final ExecutorService work=Executors.newSingleThreadExecutor();
  private long next;
  private boolean checking;
  private volatile int revision;

  RemoteDevice(Context context){
    this.context=context.getApplicationContext();
    profile=new LiveProfile(context);
    panel=context.getSharedPreferences(ControllerLink.SETTINGS,0);
    remote=context.getSharedPreferences("live-remote",0);
    credentials=new RemoteWire.Credentials(context);
  }

  void schedule(){
    if(!remote.getBoolean("enabled",false))return;
    JobScheduler jobs=context.getSystemService(JobScheduler.class);
    if(jobs==null)return;
    try{
      if(jobs.getPendingJob(JOB_ID)!=null)return;
      jobs.schedule(new JobInfo.Builder(JOB_ID,new ComponentName(context,RemoteCheckinJob.class))
          .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(15*60*1000).setPersisted(true).build());
    }catch(RuntimeException ignored){}
  }

  synchronized boolean tick(Runnable complete){
    long now=SystemClock.elapsedRealtime();
    if(!remote.getBoolean("enabled",false)||checking||now<next)return false;
    checking=true;
    next=now+CHECKIN_MS;
    work.execute(()->{
      try{checkin();}
      finally{
        synchronized(this){checking=false;}
        if(complete!=null)main.post(complete);
      }
    });
    return true;
  }

  Bundle localAction(String method,Bundle request){
    Bundle result=new Bundle();
    try{
      if(method.equals("remoteSetup")){
        if(remote.getBoolean("enabled",false))throw new IllegalStateException("기존 원격 연결을 해제한 뒤 새 서버를 등록하세요.");
        String url=RemoteWire.httpsAddress(request.getString("url",""));
        JSONObject response=RemoteWire.request(url,"/v1/enroll",request.getString("setup",""),new JSONObject());
        credentials.save(url,response.getString("deviceToken"));
        revision++;
        remote.edit().clear().putString("url",url).putBoolean("enabled",true).commit();
        result.putString("pair",response.getString("pair"));
        schedule();tick(null);
      }else{
        JSONObject auth=credentials.read();
        if(!remote.getBoolean("enabled",false))throw new IllegalStateException("먼저 중계 서버를 등록해 주세요.");
        String url=auth.getString("url"),key=auth.getString("token");
        if(method.equals("remotePair")){
          JSONObject response=RemoteWire.request(url,"/v1/pair",key,new JSONObject());
          result.putString("pair",response.getString("pair"));
        }else if(method.equals("remoteRevoke")){
          revision++;
          RemoteWire.request(url,"/v1/revoke",key,new JSONObject());
          credentials.clear();remote.edit().clear().commit();
          JobScheduler jobs=context.getSystemService(JobScheduler.class);
          if(jobs!=null)jobs.cancel(JOB_ID);
        }else throw new IllegalArgumentException("지원하지 않는 원격 관리 요청입니다.");
      }
      result.putString("url",remote.getString("url",""));
    }catch(Exception ex){
      result.putString("error",ex instanceof IllegalStateException?ex.getMessage():ex instanceof IllegalArgumentException
          ?"중계 서버의 HTTPS 주소를 확인해 주세요.":RemoteWire.failureMessage(ex));
    }
    return result;
  }

  void fill(Bundle result){
    result.putBoolean("remoteEnabled",remote.getBoolean("enabled",false));
    result.putBoolean("remoteLinked",remote.getBoolean("linked",false));
    result.putString("remoteUrl",remote.getString("url",""));
    result.putLong("remoteLast",remote.getLong("last",0));
    result.putString("remoteError",remote.getString("error",""));
  }

  private void checkin(){
    try{
      int nowRevision=revision;
      JSONObject auth=credentials.read();
      if(!remote.getBoolean("enabled",false)||nowRevision!=revision)return;
      String url=auth.getString("url"),key=auth.getString("token");
      JSONObject data=new JSONObject().put("snapshot",snapshot());
      String ack=remote.getString("ack","");
      if(!ack.isEmpty())data.put("ack",new JSONObject(ack));
      JSONObject result=RemoteWire.request(url,"/v1/checkin",key,data);
      if(nowRevision!=revision||!remote.getBoolean("enabled",false))return;
      remote.edit().putLong("last",System.currentTimeMillis()).putBoolean("linked",result.optBoolean("linked")).remove("error").apply();
      JSONObject command=result.optJSONObject("command");
      if(command==null)return;
      String id=command.getString("id");
      if(!ack.isEmpty()&&id.equals(new JSONObject(ack).optString("id")))return;
      FutureTask<String> task=new FutureTask<>(()->{
        if(nowRevision!=revision)return null;
        try{return apply(command);}
        catch(Exception failure){return "설정을 적용하지 못했어요. 값을 확인해 주세요.";}
      });
      main.post(task);
      String failure;
      try{failure=task.get(3,TimeUnit.SECONDS);}
      catch(Exception ex){task.cancel(false);return;}
      if(failure==null||nowRevision!=revision)return;
      JSONObject receipt=new JSONObject().put("id",id).put("status",failure.isEmpty()?"applied":"failed").put("message",failure);
      if(!remote.edit().putString("ack",receipt.toString()).commit())return;
      data.put("ack",receipt).put("snapshot",snapshot());
      if(nowRevision==revision)RemoteWire.request(url,"/v1/checkin",key,data);
    }catch(Exception failure){
      if(remote.getBoolean("enabled",false))remote.edit().putString("error",RemoteWire.failureMessage(failure)).apply();
    }
  }

  private JSONObject snapshot()throws Exception{
    SesameControlService service=SesameControlService.current;
    PowerManager power=context.getSystemService(PowerManager.class);
    LivePanelAssignments positions=new LivePanelAssignments(panel.getInt("assignments",LivePanelAssignments.DEFAULT));
    String failure=profile.prefs.getString("recentError","");
    LiveCalendar calendar=new LiveCalendar(context);
    org.json.JSONArray calendarIds=new org.json.JSONArray().put(0);
    org.json.JSONArray calendarChoices=new org.json.JSONArray();
    for(String item:calendar.choices()){
      if(calendarChoices.length()>=40)break;
      String[] parts=item.split("\t",2);
      long id=Long.parseLong(parts[0]);
      if(calendarIds.length()<16)calendarIds.put(id);
      calendarChoices.put(new JSONObject().put("id",id).put("name",parts[1]));
    }
    JSONObject result=new JSONObject().put("version",context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName)
        .put("connected",service!=null&&service.boardConnected()).put("usb",service!=null&&service.hasUsb())
        .put("board",service==null?"박스 제어 서비스 꺼짐":service.boardStatus())
        .put("accessibility",service!=null).put("foreground",service!=null&&service.foregroundReady())
        .put("batteryUnrestricted",power!=null&&power.isIgnoringBatteryOptimizations(context.getPackageName()))
        .put("recentError",failure).put("quotaPaused",new LiveArchive(context).quotaPaused())
        .put("a",positions.a).put("b",positions.b).put("model",profile.modelIndex())
        .put("orientation",panel.getInt("liveOrientation",0)).put("awake",panel.getBoolean("liveKeepScreen",true))
        .put("searchOrder",profile.searchOrder()).put("history",profile.history()).put("resume",profile.resume())
        .put("useMemory",profile.prefs.getBoolean("useMemory",false)).put("calendarId",calendar.selected())
        .put("calendarIds",calendarIds).put("calendarChoices",calendarChoices)
        .put("calendarReminder",panel.getBoolean("calendarVoice",false))
        .put("canReadCalendar",calendar.canRead()).put("canWriteCalendar",calendar.canWrite())
        .put("region",profile.prefs.getString("weatherRegion","")).put("weatherX",profile.prefs.getInt("weatherX",0))
        .put("weatherY",profile.prefs.getInt("weatherY",0)).put("ip",panel.getString("ip",""))
        .put("tokens",profile.prefs.getLong("latestTokens",-1)).put("geminiKey",new LiveKey(context).configured());
    for(String name:LiveProfile.SERVICES)result.put("service."+name,profile.enabled(name));
    for(String name:new String[]{"weather","exchange","tavily"})
      result.put(name+"Key",new LiveKey(context,name).configured());
    return result;
  }

  private String apply(JSONObject command)throws Exception{
    JSONObject values=command.getJSONObject("values");
    String kind=command.getString("kind");
    Bundle settings=new Bundle();
    switch(kind){
      case "assign":
        settings.putInt("a",values.getInt("a"));
        settings.putInt("b",values.getInt("b"));
        break;
      case "model":
        settings.putInt("value",values.getInt("model"));
        break;
      case "screen":
        int direction=values.getInt("orientation");
        if(direction<0||direction>2)return "지원하지 않는 화면 방향이에요.";
        settings.putInt("orientation",direction);
        settings.putBoolean("awake",values.getBoolean("awake"));
        break;
      case "services":
        settings.putString("searchOrder",values.getString("searchOrder"));
        for(String name:LiveProfile.SERVICES)settings.putBoolean(name,values.getBoolean(name));
        break;
      case "memory":
        for(String name:new String[]{"history","resume","useMemory"})settings.putBoolean(name,values.getBoolean(name));
        break;
      case "calendar":
        settings.putLong("calendarId",values.getLong("calendarId"));
        settings.putBoolean("calendarVoice",values.getBoolean("calendarVoice"));
        break;
      case "region":
        settings.putString("region",values.getString("region"));
        settings.putInt("weatherX",values.getInt("weatherX"));
        settings.putInt("weatherY",values.getInt("weatherY"));
        kind="dataKeys";
        break;
      case "ip":
        settings.putString("ip",values.getString("ip"));
        break;
      case "clearHistory":
        break;
      case "reconnect":
        SesameControlService controller=SesameControlService.current;
        if(controller==null)return "부모님 기기에서 박스 제어를 켜야 해요.";
        return controller.reconnectBoard()?"":"진행 중인 대화 또는 기기 작업이 있어요. 끝난 뒤 다시 시도하세요.";
      default:
        return "지원하지 않는 원격 설정이에요.";
    }
    GuardianProvider guardian=((LiveApp)context).guardianSettings;
    if(guardian==null)return "부모님 기기의 관리 서비스를 확인해 주세요.";
    Bundle result=guardian.applySetting(kind,settings);
    if(kind.equals("screen")&&LiveActivity.visible!=null)LiveActivity.visible.applyScreenSettings();
    return result.getString("error","");
  }
}
