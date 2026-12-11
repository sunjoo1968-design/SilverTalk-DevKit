package kr.silvertalk.devkit;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.media.AudioAttributes;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import kr.silvertalk.live.ConversationState;
import kr.silvertalk.live.ConversationState.Mode;
import org.json.JSONArray;
import org.json.JSONObject;

public final class LiveActivity extends Activity {
  private static final String VERSION="1.21.9-dev";
  static volatile LiveActivity visible;
  volatile NativeVoiceBridge.Snapshot controlSnapshot;

  private final Handler main=new Handler(Looper.getMainLooper());
  private final ConversationState state=new ConversationState();
  private final LiveAudio audio=new LiveAudio();
  private final LiveIdle idle=new LiveIdle();
  private final SearchSources searchSources=new SearchSources();
  private boolean permissionPending;
  private boolean cameraPermissionPending;
  private boolean cameraGrantedPending;
  private boolean foreground;
  private GeminiLive live;
  private LiveKey keys;
  private LiveProfile profile;
  private LiveArchive archive;
  private LiveInformation information;
  private LiveCalendar calendar;
  private final ExecutorService toolWorker=Executors.newSingleThreadExecutor();
  private final java.util.Set<String> pendingTools=new java.util.HashSet<>();
  private Runnable toolSpeech;
  private boolean toolTurn;
  private boolean toolVoice;
  private LiveInformation.Result pendingVoiceResult;
  private LiveCalendar.Change calendarChange;
  private long calendarConfirmUntil;
  private int turnNumber,calendarOfferedTurn;
  private LiveCamera camera;
  private FrameLayout visual;
  private ImageView preview;
  private Button flipCamera;
  private boolean frontCamera,sharingCamera;
  private String cameraNote="";
  private boolean voiceSettings;
  private SearchSourceView sourceView;
  private LiveFace face;
  private LinearLayout page,details;
  private TextView status,source,boxStatus,usage,answer,reference;
  private ScrollView answerScroll;
  private final StringBuilder questionText=new StringBuilder(),answerText=new StringBuilder();
  private boolean newAnswer=true;
  private boolean continuous,boxHeld,boxPressed,inputActivity,pttCapture;
  private final ContinuousSpeech handsFree=new ContinuousSpeech();
  private final ContinuousSpeech.Sink speechSink=new ContinuousSpeech.Sink(){
    @Override public void start(){startInputActivity();}
    @Override public void audio(byte[] pcm){sendAudio(pcm);}
    @Override public void end(){endInputActivity();}
  };
  private boolean demo=true;
  private long token,connectionDeadline,reconnectAt;
  private int retries;
  private String error="";
  private boolean idleEnded;
  private final Runnable pump=()->pumpAudio();
  private final Runnable connectionStatus=new Runnable(){
    @Override public void run(){
      if(!foreground)return;
      showConnectionStatus();
      main.postDelayed(this,800);
    }
  };

  @Override protected void onCreate(Bundle saved){
    super.onCreate(saved);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().setStatusBarColor(0xff0b1524);
    getWindow().setNavigationBarColor(0xff0b1524);
    keys=new LiveKey(this);
    profile=new LiveProfile(this);
    archive=new LiveArchive(this);
    information=new LiveInformation(this);
    calendar=new LiveCalendar(this);
    demo=!keys.configured();
    applyScreenSettings();
    state.select(ConversationState.Slot.LIVE);
    setContentView(createScreen());
    refresh();
  }

  @Override protected void onResume(){
    super.onResume();
    foreground=true;
    visible=this;
    demo=!keys.configured();
    applyScreenSettings();
    audio.setSpeed(profile.speed());
    LiveStartup.keepReady(this);
    refresh();
    notifyController();
    main.post(connectionStatus);
    resumePermission();
    startGrantedCamera();
    if(ready()){
      main.removeCallbacks(pump);
      main.post(pump);
    }
  }

  @Override protected void onPause(){
    foreground=false;
    main.removeCallbacks(connectionStatus);
    if(!permissionPending&&!cameraPermissionPending&&visible==this)visible=null;
    if(cameraPermissionPending)controllerInput(true,false);
    else endSession();
    notifyController();
    super.onPause();
  }

  @Override protected void onStop(){
    if(cameraPermissionPending){
      cameraPermissionPending=false;
      endSession();
    }
    cameraGrantedPending=false;
    if(!permissionPending&&visible==this)visible=null;
    super.onStop();
  }

  @Override protected void onDestroy(){
    if(visible==this)visible=null;
    toolWorker.shutdownNow();
    notifyController();
    sourceView.destroySuggestions();
    super.onDestroy();
  }

  @Override public void onConfigurationChanged(Configuration configuration){
    super.onConfigurationChanged(configuration);
    if(page!=null)layoutConversation(configuration.orientation);
    if(camera!=null)restartCamera();
  }

  void controllerInput(boolean muted,boolean continuousMode){
    boolean permitted=foreground&&ready()&&!voiceSettings&&!cameraPermissionPending;
    boolean held=permitted&&!muted&&!continuousMode;
    boolean openContinuous=permitted&&!muted&&continuousMode;
    if(held==boxHeld&&openContinuous==continuous)return;
    boolean wasHeld=boxPressed;
    if(held!=boxHeld){
      boxHeld=held;
      if(held&&(toolSpeech!=null||toolVoice)){
        pendingVoiceResult=null;
        if(toolVoice){audio.clearPlayback();toolVoice=false;toolTurn=true;}
        stopToolSpeech();state.stopReadout(token);
      }
      boxPressed=held&&state.mode()==Mode.LISTENING;
      if(held)idle.activity(SystemClock.elapsedRealtime());
    }
    if(openContinuous&&!continuous){idle.conversation(SystemClock.elapsedRealtime());handsFree.newSession();}
    continuous=openContinuous;
    if(wasHeld&&!boxPressed&&openContinuous){endInputActivity();handsFree.reset();}
    state.continuous(continuous);
    applyInput();
  }

  private boolean ready(){return state.mode()==Mode.LISTENING||state.mode()==Mode.SPEAKING;}
  private SharedPreferences prefs(){return getSharedPreferences(ControllerLink.SETTINGS,MODE_PRIVATE);}

  void applyScreenSettings(){
    if(prefs().getBoolean("liveKeepScreen",true))getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    int saved=prefs().getInt("liveOrientation",0);
    int orientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    if(saved==1)orientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
    if(saved==2)orientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
    if(getRequestedOrientation()!=orientation)setRequestedOrientation(orientation);
  }

  void startSession(){
    if(!foreground||voiceSettings||ready()||state.mode()==Mode.CONNECTING)return;
    if(!demo&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
      if(permissionPending)return;
      permissionPending=true;
      refresh();
      requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},9);
      return;
    }
    endSession();
    if(searchSources.clear())sourceView.showSources(searchSources);
    error="";
    idleEnded=false;
    idle.start(SystemClock.elapsedRealtime());
    token=state.start();
    retries=0;
    reconnectAt=0;
    resetTranscript();
    if(demo){
      state.connected(token);
      playSample();
    }else if(!openSocket())return;
    refresh();
    main.post(pump);
  }

  private boolean openSocket(){
    final long attempt=token;
    reconnectAt=0;
    connectionDeadline=SystemClock.elapsedRealtime()+15000;
    try{
      String key=keys.read();
      String continuation=archive.quotaPaused()&&profile.resume()?archive.continuation():"";
      live=new GeminiLive(main,new GeminiLive.Events(){
        @Override public void message(String json){if(attempt==token)receive(json);}
        @Override public void failed(GeminiLive.Failure failure){if(attempt==token)socketFailure(failure);}
      },profile.model(),profile.voice(),profile.memory(),continuation);
      live.open(key);
      return true;
    }catch(Exception ex){fail("API 키를 읽지 못했어요. 관리 앱에서 키를 확인하세요.");return false;}
  }

  private void socketFailure(GeminiLive.Failure failure){
    if(failure.quota){
      String question=profile.resume()?questionText.toString():"";
      archive.checkpoint(question);
      fail(failure.message);
      return;
    }
    long now=SystemClock.elapsedRealtime();
    if(failure.retry&&(idle.expired(now)||failure.idle)){
      sleepSession();
      return;
    }
    if(!failure.retry||!foreground||!idle.canRetry(now,retries)){
      fail(failure.message+(failure.retry?" 다시 연결해 주세요.":""));
      return;
    }
    release();
    state.stop();
    token=state.start();
    retries++;
    reconnectAt=SystemClock.elapsedRealtime()+(retries==1?3000:6000);
    refresh();
    main.post(pump);
  }

  @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
    super.onRequestPermissionsResult(request,permissions,grants);
    if(request==10){
      boolean requested=cameraPermissionPending;
      cameraPermissionPending=false;
      if(!requested)return;
      cameraGrantedPending=grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED;
      if(cameraGrantedPending)startGrantedCamera();
      else if(ready())cameraStatus("카메라 권한을 확인하세요.");
      return;
    }
    if(request!=9)return;
    if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)main.post(this::resumePermission);
    else {
      permissionPending=false;
      error="마이크 사용 권한을 허용해 주세요.";
      token=state.start();
      fail(error);
    }
  }

  private void resumePermission(){
    if(!permissionPending||!foreground||checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)return;
    permissionPending=false;
    SesameControlService controller=SesameControlService.current;
    if(controller!=null&&controller.nativeStartPending())startSession();
    else refresh();
  }

  void endSession(){
    state.stop();
    token=state.generation();
    release();
    reconnectAt=0;
    if(status!=null)refresh();
  }

  private void release(){
    main.removeCallbacks(pump);
    cameraGrantedPending=false;
    pendingTools.clear();
    toolTurn=false;
    toolVoice=false;
    pendingVoiceResult=null;
    setCalendarChange(null);
    stopToolSpeech();
    boxHeld=boxPressed=continuous=inputActivity=pttCapture=false;
    handsFree.reset();
    audio.stopCapture();
    audio.clearPlayback();
    if(live!=null){live.close();live=null;}
    stopCamera();
  }

  private void fail(String message){
    if(!state.failed(token))return;
    error=message;
    profile.prefs.edit().putString("recentError",LiveArchive.limit(message,120)).apply();
    release();
    refresh();
  }

  private void receive(String json){
    try{
      JSONObject response=new JSONObject(json);
      JSONObject failure=response.optJSONObject("error");
      if(failure!=null){
        socketFailure(GeminiLive.error(failure.optInt("code"),failure.optString("status")+" "+failure.optString("message")));
        return;
      }
      JSONObject report=response.optJSONObject("usageMetadata");
      if(report!=null&&report.has("totalTokenCount")){
        long tokens=Math.max(0,report.optLong("totalTokenCount",0));
        profile.prefs.edit().putLong("latestTokens",tokens).apply();
        showUsage();
      }
      if(response.has("setupComplete")&&state.connected(token)){
        idle.connected(SystemClock.elapsedRealtime());
        profile.prefs.edit().remove("recentError").apply();
        refresh();
      }
      JSONObject tool=response.optJSONObject("toolCall");
      if(tool!=null&&ready())executeTools(tool.optJSONArray("functionCalls"));
      JSONObject cancellation=response.optJSONObject("toolCallCancellation");
      if(cancellation!=null){
        JSONArray ids=cancellation.optJSONArray("ids");
        if(ids!=null)for(int i=0;i<ids.length();i++)pendingTools.remove(ids.optString(i));
        if(pendingTools.isEmpty()&&toolTurn&&toolSpeech==null)state.replyComplete(token);
      }
      JSONObject turn=response.optJSONObject("serverContent");
      if(turn==null||!ready())return;
      renderTranscription(turn);
      JSONObject model=turn.optJSONObject("modelTurn");
      JSONArray parts=model==null?null:model.optJSONArray("parts");
      if(!toolTurn&&parts!=null)for(int i=0;i<parts.length();i++){
        JSONObject part=parts.optJSONObject(i);
        JSONObject inline=part==null?null:part.optJSONObject("inlineData");
        if(inline!=null&&inline.optString("mimeType").startsWith("audio/pcm")){
          byte[] pcm=Base64.decode(inline.getString("data"),Base64.DEFAULT);
          if(pcm.length==0)continue;
          pendingVoiceResult=null;
          beginReply();
          audio.enqueue(pcm);
        }
      }
      if(turn.optBoolean("generationComplete")||turn.optBoolean("turnComplete")||turn.optBoolean("interrupted"))
        state.replyComplete(token);
      if(turn.optBoolean("turnComplete")){
        if(pendingVoiceResult!=null)playBackupReadout();
        turnNumber++;toolTurn=false;
      }
    }catch(Exception ex){fail("응답 음성을 처리하지 못했어요. 다시 시작하세요.");}
  }

  private void executeTools(JSONArray calls){
    if(calls==null)return;
    for(int i=0;i<calls.length();i++){
      JSONObject call=calls.optJSONObject(i);
      if(call==null)continue;
      String id=call.optString("id"),name=call.optString("name");
      if(id.isEmpty()||!pendingTools.add(id))continue;
      if(!"silvertalk_lookup".equals(name)||pendingTools.size()>1){
        finishTool(id,name,LiveInformation.message("요청한 기능을 실행할 수 없어요."),false);
        continue;
      }
      JSONObject args=call.optJSONObject("args");
      if(args==null)args=new JSONObject();
      dispatchTool(id,name,args);
    }
  }

  private void dispatchTool(String id,String name,JSONObject args){
    String kind=args.optString("kind");
    toolTurn=true;
    toolVoice=false;
    pendingVoiceResult=null;
    idle.activity(SystemClock.elapsedRealtime());
    if(archive.quotaPaused())archive.clearCheckpoint();
    beginReply();
    status.setText("정보를 확인하고 있어요.");
    if("calendar_confirm".equals(kind)){
      long session=token;
      if(saveSpoken())completeCalendarTool(id,name);
      else main.postDelayed(()->{
        if(session!=token||!pendingTools.contains(id))return;
        if(saveSpoken())completeCalendarTool(id,name);
        else finishTool(id,name,LiveInformation.message("말하기 버튼을 눌러 네, 저장해 줘 또는 취소해 줘라고 말씀해 주세요."),true);
      },2200);
      return;
    }
    if("calendar_cancel".equals(kind)){
      setCalendarChange(null);
      finishTool(id,name,LiveInformation.message("일정 등록 또는 변경을 취소했어요."),true);
      return;
    }
    long session=token;
    toolWorker.execute(()->{
      LiveInformation.Result result;
      LiveCalendar.Change change=null;
      try{
        if("calendar_list".equals(kind))result=calendar.agenda(args.optString("date"));
        else if("calendar_add".equals(kind)||"calendar_change".equals(kind)){
          change=calendar.prepare(args,"calendar_change".equals(kind));
          result=new LiveInformation.Result(change.confirmation()+" 말하기 버튼으로 ‘네, 저장해 줘’ 또는 ‘취소해 줘’라고 말씀해 주세요.","Google 캘린더 · 음성 확인 대기");
        }else result=information.lookup(args);
      }catch(IllegalArgumentException ex){result=LiveInformation.message(ex.getMessage());}
      catch(RuntimeException ex){result=LiveInformation.message("일정을 확인하지 못했어요.");}
      LiveCalendar.Change pending=change;
      LiveInformation.Result data=result;
      main.post(()->{
        if(session!=token||!ready()||!pendingTools.contains(id))return;
        if(pending!=null){setCalendarChange(pending);calendarOfferedTurn=turnNumber;}
        if(kind.startsWith("calendar_"))finishTool(id,name,data,true);
        else finishOnlineTool(id,name,data);
      });
    });
  }

  private boolean saveSpoken(){
    if(calendarChange==null||turnNumber<=calendarOfferedTurn)return false;
    String spoken=questionText.toString().trim().replaceAll("[\\s.,!?]","");
    return spoken.matches("(네|예|응|맞아요|좋아요|그래요|그렇게해줘|그렇게해주세요)")
        ||spoken.matches("(네|예|응|맞아요)?(그대로|그렇게)?(저장|등록|변경)(해줘|해주세요|해|할게|하세요)?");
  }

  private void completeCalendarTool(String id,String name){
    finishTool(id,name,null,false);
    confirmChange();
  }

  private void finishTool(String id,String name,LiveInformation.Result data,boolean speak){
    if(!pendingTools.contains(id)||live==null)return;
    if(speak)readResult(data);
    sendTool(id,name,"{\"handledByApp\":true}");
  }

  private void finishOnlineTool(String id,String name,LiveInformation.Result result){
    if(!pendingTools.contains(id)||live==null)return;
    displayResult(result);
    toolTurn=false;
    toolVoice=true;
    pendingVoiceResult=result;
    sendTool(id,name,"{\"verifiedText\":"+JSONObject.quote(LiveArchive.limit(result.text,1500))
        +",\"reference\":"+JSONObject.quote(result.reference)+"}");
    long session=token;
    int turn=turnNumber;
    main.postDelayed(()->{
      if(session==token&&turnNumber==turn&&pendingVoiceResult==result)playBackupReadout();
    },12000);
  }

  private void playBackupReadout(){
    LiveInformation.Result result=pendingVoiceResult;
    pendingVoiceResult=null;
    toolVoice=false;
    toolTurn=true;
    readResult(result);
  }

  private void sendTool(String id,String name,String result){
    if(!pendingTools.remove(id)||live==null)return;
    live.send("{\"toolResponse\":{\"functionResponses\":[{\"id\":"+JSONObject.quote(id)+",\"name\":"
        +JSONObject.quote(name)+",\"response\":"+result+"}]}}");
  }

  private void setCalendarChange(LiveCalendar.Change change){
    calendarChange=change;
    calendarConfirmUntil=change==null?0:SystemClock.elapsedRealtime()+60000;
  }

  private void confirmChange(){
    LiveCalendar.Change change=calendarChange;
    if(change==null)return;
    boolean expired=SystemClock.elapsedRealtime()>=calendarConfirmUntil;
    setCalendarChange(null);
    if(expired){readResult(LiveInformation.message("일정 확인 시간이 지났어요. 다시 요청해 주세요."));return;}
    long session=token;
    toolWorker.execute(()->{
      LiveInformation.Result data=calendar.save(change);
      main.post(()->{if(session==token&&ready())readResult(data);});
    });
  }

  private void stopToolSpeech(){
    Runnable cancel=toolSpeech;
    toolSpeech=null;
    if(cancel!=null)cancel.run();
  }

  private void readResult(LiveInformation.Result result){
    stopToolSpeech();
    displayResult(result);
    audio.clearPlayback();
    beginReply();
    state.replyComplete(token);
    long session=token;
    toolSpeech=CalendarVoice.speak(this,result.text,profile.speed(),AudioAttributes.USAGE_MEDIA,()->{
      if(session!=token||toolSpeech==null)return;
      toolSpeech=null;
      idle.activity(SystemClock.elapsedRealtime());
    },()->android.widget.Toast.makeText(this,"갤럭시 한국어 음성 읽기 설정을 확인해 주세요.",
        android.widget.Toast.LENGTH_LONG).show());
  }

  private void displayResult(LiveInformation.Result result){
    newAnswer=true;
    answer.setText(result.text);
    reference.setText(result.reference);
    reference.setVisibility(result.reference.isEmpty()?View.GONE:View.VISIBLE);
    answerScroll.scrollTo(0,0);
    searchSources.clear();
    searchSources.links.putAll(result.links);
    sourceView.showSources(searchSources);
  }

  private void pumpAudio(){
    if(!foreground)return;
    long now=SystemClock.elapsedRealtime();
    if(calendarChange!=null&&now>=calendarConfirmUntil)setCalendarChange(null);
    boolean timedOut=continuous?idle.continuousExpired(now):!inputActivity&&idle.expired(now);
    if(!demo&&!boxPressed&&state.mode()==Mode.LISTENING&&pendingTools.isEmpty()&&timedOut){sleepSession();return;}
    if(reconnectAt>0){
      if(SystemClock.elapsedRealtime()<reconnectAt){main.postDelayed(pump,250);return;}
      if(!openSocket())return;
      refresh();
    }else if(state.mode()==Mode.CONNECTING&&SystemClock.elapsedRealtime()>=connectionDeadline){
      socketFailure(new GeminiLive.Failure("연결 시간이 초과됐어요.",true,false));
      return;
    }
    try{
      long attempt=token;
      byte[] captured=audio.read();
      if(captured!=null&&state.microphoneEnabled()){
        face.microphoneSamples(captured);
        if(boxPressed)sendAudio(captured);
        else if(continuous)handsFree.accept(captured,speechSink);
      }
      if(token!=attempt||state.mode()==Mode.ERROR||state.mode()==Mode.OFF)return;
      audio.write();
      if(state.resumeAfterPlayback(token,audio.playing()||toolSpeech!=null,SystemClock.elapsedRealtime())){
        toolVoice=false;
        if(demo)refresh();
        else applyInput();
      }
      face.level=toolSpeech==null?audio.amplitude():0.45f;
      main.postDelayed(pump,15);
    }catch(RuntimeException ex){fail("갤럭시에서 음성 입출력을 열 수 없어요. 오디오와 권한을 확인하세요.");}
  }

  private void sleepSession(){idleEnded=true;endSession();}

  private void resetTranscript(){
    questionText.setLength(0);
    answerText.setLength(0);
    newAnswer=true;
    answer.setText("답변이 여기에 표시됩니다.");
    reference.setVisibility(View.GONE);
    answerScroll.scrollTo(0,0);
  }

  private void renderTranscription(JSONObject turn){
    JSONObject input=turn.optJSONObject("inputTranscription");
    if(input!=null&&!input.optString("text").trim().isEmpty()){
      long now=SystemClock.elapsedRealtime();
      idle.activity(now);
      if(input.optString("text").codePoints().anyMatch(Character::isLetter))idle.conversation(now);
      appendTranscript(questionText,input.optString("text"),1200);
    }
    JSONObject output=turn.optJSONObject("outputTranscription");
    if(!toolTurn&&output!=null&&!output.optString("text").isEmpty()){
      if(newAnswer){
        answerText.setLength(0);
        newAnswer=false;
        if(!toolVoice){
          reference.setVisibility(View.GONE);
          if(searchSources.clear())sourceView.showSources(searchSources);
        }
        answerScroll.scrollTo(0,0);
      }
      appendTranscript(answerText,output.optString("text"),6000);
      if(!toolVoice)answer.setText(answerText.toString());
    }
    if(turn.optBoolean("turnComplete")){
      if(!newAnswer&&profile.history())archive.record(questionText.toString(),answerText.toString());
      if(!newAnswer&&archive.quotaPaused())archive.clearCheckpoint();
      questionText.setLength(0);
      newAnswer=true;
    }
  }

  static void appendTranscript(StringBuilder buffer,String chunk,int limit){
    if(chunk.isEmpty()||buffer.length()>=limit)return;
    if(buffer.length()>0&&chunk.startsWith(buffer.toString()))buffer.setLength(0);
    buffer.append(chunk,0,Math.min(chunk.length(),limit-buffer.length()));
  }

  void toggleCamera(){
    if(sharingCamera){stopCamera();refresh();return;}
    if(!foreground||!ready()||live==null||cameraPermissionPending)return;
    if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
      cameraPermissionPending=true;
      requestPermissions(new String[]{Manifest.permission.CAMERA},10);
      return;
    }
    startCamera();
  }

  private void startGrantedCamera(){
    if(!cameraGrantedPending||!foreground)return;
    cameraGrantedPending=false;
    startCamera();
  }

  private void startCamera(){
    if(camera!=null||!foreground||live==null||!ready())return;
    sharingCamera=true;
    cameraStatus("카메라 준비 중");
    int displayDegrees=getWindowManager().getDefaultDisplay().getRotation()*90;
    camera=new LiveCamera(this,main,frontCamera,displayDegrees,frame->{
      if(foreground&&ready()&&live!=null&&camera!=null){
        showFrame(frame);
        live.send("{\"realtimeInput\":{\"video\":{\"mimeType\":\"image/jpeg\",\"data\":\""
            +Base64.encodeToString(frame,Base64.NO_WRAP)+"\"}}}");
      }
    },()->cameraStatus(frontCamera?"전면 카메라 공유 중":"후면 카메라 공유 중"),()->{stopCamera();cameraStatus("카메라를 열 수 없어요.");});
    flipCamera.setVisibility(View.VISIBLE);
    flipCamera.setEnabled(true);
    flipCamera.setText(frontCamera?"후면으로 전환":"전면으로 전환");
    idle.activity(SystemClock.elapsedRealtime());
    camera.start();
  }

  private void showFrame(byte[] jpeg){
    Bitmap bitmap=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
    if(bitmap==null)return;
    try{
      android.media.ExifInterface exif=new android.media.ExifInterface(new java.io.ByteArrayInputStream(jpeg));
      int orientation=exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,1);
      int rotation=orientation==6?90:orientation==3?180:orientation==8?270:0;
      if(rotation!=0){
        Matrix matrix=new Matrix();matrix.postRotate(rotation);
        bitmap=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);
      }
    }catch(java.io.IOException|RuntimeException ignored){}
    preview.setImageBitmap(bitmap);
    preview.setVisibility(View.VISIBLE);
  }

  private void restartCamera(){
    LiveCamera previous=camera;
    if(previous==null)return;
    camera=null;
    preview.setImageDrawable(null);
    preview.setVisibility(View.GONE);
    flipCamera.setEnabled(false);
    previous.close(()->{if(sharingCamera)startCamera();});
  }

  private void stopCamera(){
    LiveCamera active=camera;
    camera=null;
    sharingCamera=false;
    cameraNote="";
    if(preview!=null){preview.setImageDrawable(null);preview.setVisibility(View.GONE);}
    if(flipCamera!=null)flipCamera.setVisibility(View.GONE);
    if(active!=null)active.close();
  }

  private void cameraStatus(String text){
    cameraNote=text;
    showConnectionStatus();
  }

  private void beginReply(){
    idle.activity(SystemClock.elapsedRealtime());
    boolean first=state.mode()!=Mode.SPEAKING;
    state.speaking(token);
    if(!first)return;
    boxPressed=false;
    audio.stopCapture();
    pttCapture=false;
    endInputActivity();
    handsFree.reset();
    refresh();
  }

  private void applyInput(){
    state.ptt(boxPressed);
    if(!ready()||demo)return;
    try{
      if(state.microphoneEnabled()){
        if(!audio.capturing())audio.startCapture();
        pttCapture=boxPressed;
      }else if(audio.capturing()){
        byte[] last=audio.stopCapture();
        if(last.length>0&&(inputActivity||pttCapture))sendAudio(last);
        pttCapture=false;
        endInputActivity();
        handsFree.reset();
      }
      refresh();
    }catch(RuntimeException ex){fail("마이크를 켤 수 없어요. 권한과 다른 앱의 통화를 확인하세요.");}
  }

  private void sendAudio(byte[] pcm){
    startInputActivity();
    if(inputActivity&&live!=null)live.send("{\"realtimeInput\":{\"audio\":{\"mimeType\":\"audio/pcm;rate=16000\",\"data\":\""
        +Base64.encodeToString(pcm,Base64.NO_WRAP)+"\"}}}");
  }

  private void startInputActivity(){
    if(!inputActivity&&live!=null){
      inputActivity=live.send("{\"realtimeInput\":{\"activityStart\":{}}}");
      if(inputActivity&&!continuous)idle.activity(SystemClock.elapsedRealtime());
    }
  }

  private void endInputActivity(){
    if(!inputActivity)return;
    inputActivity=false;
    if(!continuous)idle.activity(SystemClock.elapsedRealtime());
    if(live!=null)live.send("{\"realtimeInput\":{\"activityEnd\":{}}}");
  }

  private void playSample(){
    byte[] wave=new byte[24000*2*3];
    for(int i=0;i<wave.length/2;i++){
      double time=i/24000.0;
      double envelope=Math.pow(Math.max(0,Math.sin(time*17)),1.2)*Math.min(1,i/600.0);
      short sample=(short)(5200*envelope*Math.sin(2*Math.PI*time*(400+40*Math.sin(time*4))));
      wave[i*2]=(byte)sample;
      wave[i*2+1]=(byte)(sample>>8);
    }
    try{
      beginReply();
      audio.enqueue(wave);
      state.replyComplete(token);
    }
    catch(RuntimeException ex){fail("체험음을 재생할 수 없어요.");}
  }

  private void refresh(){
    Mode mode=state.mode();
    boolean mic=audio.capturing();
    face.mode=mode;
    face.listening=mic;
    if(!mic)face.clearMicrophone();
    source.setText(demo?"오프라인 체험":profile.modelLabel());
    showConnectionStatus();
    showUsage();
    String label;
    switch(mode){
      case CONNECTING: label=retries==0?"Gemini에 연결 중":"재연결 중 ("+retries+"/2)"; break;
      case SPEAKING: label=demo?"체험음 재생 중":"답변하고 있어요"; break;
      case LISTENING: label=demo?"체험 대기":mic?"듣고 있어요":"준비됐어요"; break;
      case ERROR: label=error; break;
      default: label=archive.quotaPaused()?"사용량 한도에서 중단됨":idleEnded?"대화 없이 대기 모드로 전환했어요":"대기 중";
    }
    status.setText(label);
    AppSequence.Screen screen=permissionPending||mode==Mode.CONNECTING?AppSequence.Screen.CONNECTING:
        ready()?AppSequence.Screen.ACTIVE:mode==Mode.ERROR?AppSequence.Screen.BLOCKED:AppSequence.Screen.IDLE;
    int micState=mic?0:1;
    NativeVoiceBridge.Snapshot previous=controlSnapshot;
    if(previous==null||previous.screen!=screen||previous.mic!=micState){
      controlSnapshot=new NativeVoiceBridge.Snapshot(screen,micState);
      notifyController();
    }
  }

  private void notifyController(){
    SesameControlService controller=SesameControlService.current;
    if(controller!=null)controller.nativeChanged();
  }

  private void showConnectionStatus(){
    SesameControlService controller=SesameControlService.current;
    String board=controller!=null&&controller.boardConnected()?"박스 연결됨":"박스 연결 대기";
    ConnectivityManager connectivity=getSystemService(ConnectivityManager.class);
    NetworkCapabilities network=connectivity==null?null:connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
    boolean online=network!=null&&network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    String text=(online?"인터넷 연결됨":"인터넷 끊김")+" · "+board;
    if(!cameraNote.isEmpty())text+="\n"+cameraNote;
    if(!text.contentEquals(boxStatus.getText()))boxStatus.setText(text);
  }

  private void showUsage(){
    long tokens=profile.prefs.getLong("latestTokens",-1);
    String count=tokens<0?"사용량 집계 대기":"최근 응답 "+java.text.NumberFormat.getIntegerInstance().format(tokens)+"토큰";
    usage.setText(count+" · 무료 등급 기준 0원");
  }

  private View createScreen(){
    page=new LinearLayout(this);
    details=new LinearLayout(this);
    details.setOrientation(LinearLayout.VERTICAL);
    page.setBackgroundColor(0xff0b1524);
    page.setPadding(dp(12),dp(6),dp(12),dp(6));
    page.setOnApplyWindowInsetsListener((view,insets)->{
      view.setPadding(dp(12)+insets.getSystemWindowInsetLeft(),dp(6)+insets.getSystemWindowInsetTop(),
          dp(12)+insets.getSystemWindowInsetRight(),dp(6)+insets.getSystemWindowInsetBottom());
      return insets;
    });
    ScrollView stateScroll=new ScrollView(this);
    LinearLayout statePanel=new LinearLayout(this);
    statePanel.setOrientation(LinearLayout.VERTICAL);
    stateScroll.addView(statePanel);
    details.addView(stateScroll,new LinearLayout.LayoutParams(-1,0,1));
    source=text(13,0xff6ee6cf);
    statePanel.addView(source);
    boxStatus=text(12,0xffacbcd0);
    statePanel.addView(boxStatus);
    face=new LiveFace(this);
    visual=new FrameLayout(this);
    visual.addView(face,new FrameLayout.LayoutParams(-1,-1));
    preview=new ImageView(this);
    preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
    preview.setContentDescription("공유 중인 카메라 미리보기");
    preview.setBackgroundColor(0xff101b30);
    preview.setVisibility(View.GONE);
    visual.addView(preview,new FrameLayout.LayoutParams(-1,-1));
    flipCamera=new Button(this);
    flipCamera.setAllCaps(false);
    flipCamera.setVisibility(View.GONE);
    flipCamera.setOnClickListener(v->{frontCamera=!frontCamera;restartCamera();});
    FrameLayout.LayoutParams flipLayout=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END);
    flipLayout.setMargins(dp(8),dp(8),dp(8),dp(8));
    visual.addView(flipCamera,flipLayout);
    page.addView(visual);
    page.addView(details);
    status=text(15,Color.WHITE);
    status.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
    status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    status.setPadding(0,dp(3),0,dp(3));
    statePanel.addView(status);
    usage=text(12,0xffacbcd0);
    statePanel.addView(usage);

    answerScroll=new ScrollView(this);
    LinearLayout response=new LinearLayout(this);
    response.setOrientation(LinearLayout.VERTICAL);
    response.setPadding(dp(10),dp(8),dp(10),dp(10));
    GradientDrawable card=new GradientDrawable();
    card.setColor(0xff152338);
    card.setCornerRadius(dp(14));
    answerScroll.setBackground(card);
    answerScroll.setFillViewport(true);
    answerScroll.addView(response);
    details.addView(answerScroll,new LinearLayout.LayoutParams(-1,0,2));
    answer=text("답변이 여기에 표시됩니다.",16,0xffeaf4ff);
    answer.setGravity(Gravity.START);
    answer.setTextIsSelectable(true);
    answer.setLineSpacing(dp(3),1);
    response.addView(answer,new LinearLayout.LayoutParams(-1,-2));
    reference=text(13,0xffacbcd0);
    reference.setGravity(Gravity.START);
    reference.setVisibility(View.GONE);
    response.addView(reference,new LinearLayout.LayoutParams(-1,-2));
    sourceView=new SearchSourceView(this);
    response.addView(sourceView,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout controls=new LinearLayout(this);
    controls.setGravity(Gravity.CENTER);
    details.addView(controls);
    button(controls,"음성 설정",this::openVoiceSettings);
    button(controls,"사용량 · 비용",this::openUsage);
    details.addView(text("SunjooAn · "+VERSION,12,0xffacbcd0));
    layoutConversation(getResources().getConfiguration().orientation);
    return page;
  }

  private void layoutConversation(int orientation){
    boolean landscape=orientation==Configuration.ORIENTATION_LANDSCAPE;
    page.setOrientation(landscape?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
    page.setGravity(landscape?Gravity.CENTER_VERTICAL:Gravity.CENTER_HORIZONTAL);
    visual.setLayoutParams(landscape?new LinearLayout.LayoutParams(0,-1,3):new LinearLayout.LayoutParams(-1,0,1));
    details.setLayoutParams(landscape?new LinearLayout.LayoutParams(0,-1,2):new LinearLayout.LayoutParams(-1,0,1));
    details.setPadding(landscape?dp(12):0,0,0,0);
  }

  private void openVoiceSettings(){
    if(voiceSettings)return;
    voiceSettings=true;
    controllerInput(true,false);
    LinearLayout form=new LinearLayout(this);
    form.setOrientation(LinearLayout.VERTICAL);
    form.setPadding(dp(20),dp(8),dp(20),dp(8));
    form.addView(text("말하는 속도",14,Color.WHITE));
    Spinner speed=select(form,LiveProfile.SPEED_LABELS,profile.speedIndex());
    form.addView(text("목소리 · 다음 대화부터 적용",14,Color.WHITE));
    Spinner voice=select(form,LiveProfile.VOICES,profile.voiceIndex());
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("음성 설정").setView(form)
        .setNegativeButton("취소",null).setPositiveButton("저장",(ignored,which)->{
          profile.prefs.edit().putInt("speed",speed.getSelectedItemPosition())
              .putInt("voice",voice.getSelectedItemPosition()).apply();
          audio.setSpeed(profile.speed());
        }).create();
    dialog.setOnDismissListener(ignored->{voiceSettings=false;notifyController();});
    dialog.show();
  }

  private Spinner select(LinearLayout form,String[] labels,int current){
    Spinner spinner=new Spinner(this);
    ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,labels);
    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    spinner.setAdapter(adapter);
    spinner.setSelection(current);
    form.addView(spinner,new LinearLayout.LayoutParams(-1,-2));
    return spinner;
  }

  private void openUsage(){
    String note=archive.quotaPaused()?"\n한도가 초기화되면 다시 연결할 수 있어요.":"";
    new AlertDialog.Builder(this).setTitle("사용량 · 비용")
        .setMessage(usage.getText()+"\n프로젝트 전체 사용량, 한도와 실제 결제 내역은 AI Studio에서 확인할 수 있어요."+note)
        .setNeutralButton("사용량",(d,i)->openLink("https://aistudio.google.com/usage"))
        .setNegativeButton("결제",(d,i)->openLink("https://aistudio.google.com/billing"))
        .setPositiveButton("닫기",null).show();
  }

  private void openLink(String url){
    try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
    catch(android.content.ActivityNotFoundException ex){
      android.widget.Toast.makeText(this,"웹브라우저를 설치해 주세요.",android.widget.Toast.LENGTH_SHORT).show();
    }
  }

  private Button button(LinearLayout row,String caption,Runnable click){
    Button button=new Button(this);
    button.setText(caption);
    button.setTextColor(0xffeaf4ff);
    GradientDrawable fill=new GradientDrawable();
    fill.setColor(0xff223751);
    fill.setCornerRadius(dp(12));
    button.setBackgroundTintList(null);
    button.setBackground(fill);
    button.setMinHeight(dp(44));
    button.setPadding(dp(10),dp(4),dp(10),dp(4));
    button.setAllCaps(false);
    button.setOnClickListener(view->click.run());
    LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-2,-2);
    layout.setMargins(dp(4),dp(4),dp(4),dp(4));
    row.addView(button,layout);
    return button;
  }
  private TextView text(int size,int color){return text("",size,color);}
  private TextView text(String value,int size,int color){
    TextView text=new TextView(this);
    text.setText(value);
    text.setTextSize(size);
    text.setTextColor(color);
    text.setGravity(Gravity.CENTER);
    return text;
  }
  private int dp(int units){return Math.round(units*getResources().getDisplayMetrics().density);}
}
