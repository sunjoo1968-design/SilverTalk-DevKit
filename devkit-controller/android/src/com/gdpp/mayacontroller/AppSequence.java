package kr.silvertalk.devkit;

/** UI acknowledgements, not successful intent dispatch, advance each stage. */
final class AppSequence {
  enum Screen { UNKNOWN, IDLE, CONNECTING, ACTIVE, BLOCKED, AMBIGUOUS }
  enum Action { NONE, OPEN, START, STOP }
  private enum Phase { NONE, SOURCE, STOPPING, TARGET, STARTING }
  private Phase phase=Phase.NONE;
  private int selected=1,working=1,target=1;
  private boolean switching=false,resume=false,sent=false,opened=false,redirect=false;
  private boolean stopRequested=false,keepActive=false;
  private long deadline=0,notBefore=0,lastOpenAt=0;
  private long activeSince=-1;
  private long ambiguousSince=-1;
  String error="";
  int completed=0;
  AppSequence(int initial){selected=working=target=VoiceService.valid(initial)?initial:VoiceService.SESAME;}
  int selected(){return selected;}
  int working(){return working;}
  int target(){return target;}
  boolean busy(){return phase!=Phase.NONE;}
  boolean switchingService(){return busy()&&switching;}
  boolean stopping(){return phase==Phase.STOPPING;}
  boolean starting(){return phase==Phase.STARTING||(phase==Phase.TARGET&&resume);}
  boolean preparingCall(){return busy()&&(keepActive||switching||starting());}
  boolean expire(long now){if(busy()&&now>=deadline){fail("대화 상태 확인 시간 초과 · 현재 앱을 확인하세요");return true;}return false;}
  boolean select(int service,long now){
    return select(service,now,false);
  }
  boolean select(int service,long now,boolean wasActive){
    if(!VoiceService.valid(service))return false;
    if(busy()){
      if(service==target)return false;
      target=service;switching=true;
      if(phase==Phase.STARTING){
        resume=true;
        if(sent)redirect=service!=working; // A late start only needs cleanup when leaving that app.
        else{phase=Phase.TARGET;opened=false;}
      }else if(phase==Phase.STOPPING&&!sent&&service==working){
        phase=Phase.STARTING;sent=true;redirect=false;activeSince=-1;
      }
      return true;
    }
    begin(true,service,now);resume=wasActive;return true;
  }
  boolean toggle(long now){return toggle(now,false);}
  boolean toggle(long now,boolean wasActive){
    if(busy())return false;
    begin(false,selected,now);stopRequested=wasActive;return true;
  }
  void selectIdle(int service){
    selected=working=target=service;
    error="";
  }
  boolean startOrKeep(long now){
    if(busy())return false;
    begin(false,selected,now);
    keepActive=true;
    return true;
  }
  private void begin(boolean isSwitch,int service,long now){
    switching=isSwitch;resume=false;sent=false;opened=false;redirect=false;stopRequested=false;keepActive=false;error="";
    working=selected;target=service;phase=Phase.SOURCE;deadline=now+45000;notBefore=now;activeSince=-1;ambiguousSince=-1;
  }
  void fail(String message){phase=Phase.NONE;error=message;sent=false;redirect=false;}
  private void finish(){phase=Phase.NONE;sent=false;redirect=false;completed++;}
  private void target(long now){phase=Phase.TARGET;sent=false;opened=false;activeSince=-1;notBefore=now+500;deadline=now+45000;}
  private Action observe(int visibleService,long now){
    if(visibleService==working)return Action.NONE;
    // An older asynchronous app launch can arrive after the latest one.
    // Reassert the required app without flooding Android with launches.
    if(!opened||now-lastOpenAt>=1500){opened=true;lastOpenAt=now;return Action.OPEN;}
    return Action.NONE;
  }
  private boolean activeConfirmed(long now){
    if(working==VoiceService.SESAME||working==VoiceService.NATIVE_LIVE)return true;
    if(activeSince<0)activeSince=now;
    return now-activeSince>=2000;
  }
  Action step(int visibleService,Screen screen,long now){
    if(!busy())return Action.NONE;
    if(expire(now))return Action.NONE;
    if(phase==Phase.TARGET&&working!=target){working=selected=target;opened=false;sent=false;activeSince=-1;}
    if(visibleService!=working||screen!=Screen.ACTIVE)activeSince=-1;
    if(visibleService!=working)return observe(visibleService,now);
    if(screen==Screen.AMBIGUOUS){
      if(ambiguousSince<0)ambiguousSince=now;
      if(now-ambiguousSince>=800)fail("음성 버튼이 중복되어 명령을 중단했어요");
      return Action.NONE;
    }
    ambiguousSince=-1;
    if(screen==Screen.UNKNOWN)return Action.NONE;
    if(phase==Phase.SOURCE){
      if(screen==Screen.BLOCKED&&working==VoiceService.NATIVE_LIVE){
        if(switching){target(now);return Action.NONE;}
        if(stopRequested){finish();return Action.NONE;}
        phase=Phase.STARTING;sent=true;deadline=now+35000;
        return Action.START;
      }
      if(screen==Screen.BLOCKED&&!switching){fail("선택 앱 음성 한도/오류 안내를 확인하세요");return Action.NONE;}
      if(keepActive && (screen==Screen.ACTIVE||screen==Screen.CONNECTING)){
        phase=Phase.STARTING;sent=(screen==Screen.ACTIVE);deadline=now+35000;
      }else if(screen==Screen.ACTIVE||screen==Screen.CONNECTING||screen==Screen.BLOCKED){
        resume=switching&&(resume||screen!=Screen.BLOCKED);
        phase=Phase.STOPPING;sent=false;opened=false;deadline=now+35000;
      }else if(switching){target(now);return Action.NONE;}
      else if(stopRequested){finish();return Action.NONE;}
      else{phase=Phase.STARTING;sent=false;deadline=now+35000;}
    }
    if(phase==Phase.STOPPING){
      if(screen==Screen.IDLE){
        if(switching){target(now);return Action.NONE;}
        finish();return Action.NONE;
      }
      if(!sent){sent=true;return Action.STOP;}
      return Action.NONE;
    }
    if(phase==Phase.TARGET){
      if(screen==Screen.BLOCKED){
        if(working==VoiceService.NATIVE_LIVE&&resume){
          phase=Phase.STARTING;sent=true;deadline=now+35000;
          return Action.START;
        }
        fail("선택 앱 음성 한도/오류로 자동 연결을 중단했어요");return Action.NONE;
      }
      if(screen==Screen.ACTIVE){if(activeConfirmed(now))finish();return Action.NONE;}
      if(screen!=Screen.IDLE)return Action.NONE;
      if(!resume){finish();return Action.NONE;}
      phase=Phase.STARTING;sent=false;deadline=now+35000;
    }
    if(phase==Phase.STARTING){
      if(screen==Screen.BLOCKED){
        if(redirect){phase=Phase.STOPPING;sent=true;opened=false;redirect=false;deadline=now+35000;return Action.STOP;}
        fail("선택 앱 음성 한도/오류로 연결하지 못했어요");return Action.NONE;
      }
      if(screen==Screen.ACTIVE){
        if(redirect){phase=Phase.STOPPING;sent=false;opened=false;redirect=false;resume=true;deadline=now+35000;return Action.NONE;}
        // Gemini Live can expose End briefly before settling or showing a quota error.
        if(!activeConfirmed(now))return Action.NONE;
        finish();return Action.NONE;
      }
      if(screen==Screen.IDLE&&!sent&&now>=notBefore){sent=true;return Action.START;}
    }
    return Action.NONE;
  }
  String status(){
    if(!error.isEmpty())return error;
    if(phase==Phase.STOPPING)return "현재 대화 종료 확인 중…";
    if(phase==Phase.STARTING)return "선택 앱 음성 연결 확인 중…";
    if(phase==Phase.TARGET)return resume?"선택 앱으로 이동 후 자동 연결 중…":"선택 앱 화면 확인 중…";
    return busy()?"현재 앱의 대화 상태 확인 중…":"";
  }
}





