package kr.silvertalk.devkit;

import kr.silvertalk.devkit.AppSequence.Action;
import kr.silvertalk.devkit.AppSequence.Screen;

final class LivePanelAssignmentsRegression {
  public static void main(String[] args){
    LivePanelAssignments defaults=new LivePanelAssignments(0);
    check(defaults.forSlot(1)==VoiceService.GEMINI,"Default A");
    check(defaults.forSlot(2)==VoiceService.NATIVE_LIVE,"Default B");
    for(int a:LivePanelAssignments.OPTIONS)for(int b:LivePanelAssignments.OPTIONS){
      LivePanelAssignments saved=new LivePanelAssignments(VoiceService.pack(a,b));
      check(saved.a==a&&saved.b==b,"Both positions accept every offered service");
    }
    check(VoiceService.panelService(VoiceService.NATIVE_LIVE)==VoiceService.GEMINI,
        "Existing firmware receives a supported display ID");
    AppSequence sequence=new AppSequence(VoiceService.NATIVE_LIVE);
    check(sequence.startOrKeep(100),"A single standby button begins preparation");
    check(sequence.step(0,Screen.UNKNOWN,101)==Action.OPEN,"Open selected app after wake");
    check(sequence.step(VoiceService.NATIVE_LIVE,Screen.IDLE,102)==Action.START,"Connect without another press");
    check(sequence.step(VoiceService.NATIVE_LIVE,Screen.ACTIVE,104)==Action.NONE&&!sequence.busy(),"Call ready");
    PttState ptt=new PttState();
    ptt.enable();
    ptt.context(VoiceService.NATIVE_LIVE,true,false);
    check(ptt.muted(105),"Connected in mute mode");
    transfer(sequence,VoiceService.NATIVE_LIVE,VoiceService.SESAME,1000);
    transfer(sequence,VoiceService.SESAME,VoiceService.CHATGPT,4000);
    transfer(sequence,VoiceService.CHATGPT,VoiceService.GEMINI,7000);
    transfer(sequence,VoiceService.GEMINI,VoiceService.NATIVE_LIVE,10000);
    System.out.println("A/B options, wake-to-ready and four connected-service handoffs passed");
  }

  private static void transfer(AppSequence sequence,int source,int target,long time){
    check(sequence.select(target,time,true),"Switch during an active call");
    check(sequence.step(source,Screen.ACTIVE,time+1)==Action.STOP,"Old app stops before switching");
    check(sequence.step(source,Screen.IDLE,time+2)==Action.NONE,"Wait for idle acknowledgement");
    check(sequence.step(source,Screen.IDLE,time+502)==Action.OPEN,"Open new app");
    check(sequence.step(target,Screen.IDLE,time+503)==Action.START,"New app starts from the same switch action");
    sequence.step(target,Screen.ACTIVE,time+504);
    sequence.step(target,Screen.ACTIVE,time+2505);
    check(!sequence.busy()&&sequence.selected()==target,"New call confirmed");
  }

  private static void check(boolean condition,String label){
    if(!condition)throw new AssertionError(label);
  }
}
