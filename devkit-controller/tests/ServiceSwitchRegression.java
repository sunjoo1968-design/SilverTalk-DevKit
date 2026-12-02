package kr.silvertalk.devkit;

import static kr.silvertalk.devkit.VoiceService.GEMINI;
import static kr.silvertalk.devkit.VoiceService.SESAME;

final class ServiceSwitchRegression {
  private static void expect(AppSequence sequence,int service,AppSequence.Screen screen,long now,AppSequence.Action expected){
    AppSequence.Action actual=sequence.step(service,screen,now);
    if(actual!=expected)throw new AssertionError("Expected "+expected+" but got "+actual+" at "+now);
  }

  private static void expectSwitching(AppSequence sequence,boolean expected){
    if(sequence.switchingService()!=expected)throw new AssertionError("Incorrect switching feedback");
  }

  private static void alreadyOpenGeminiDoesNotClearReadyBeforeCallIsConfirmed(){
    AppSequence sequence=new AppSequence(SESAME);
    CallState calls=new CallState();
    sequence.select(GEMINI,100,true);
    expect(sequence,SESAME,AppSequence.Screen.ACTIVE,101,AppSequence.Action.STOP);
    expect(sequence,SESAME,AppSequence.Screen.IDLE,200,AppSequence.Action.NONE);
    expect(sequence,SESAME,AppSequence.Screen.IDLE,201,AppSequence.Action.OPEN);

    // Gemini may show End before its mic controls or a stable live call are visible.
    AppSequence.Screen active=VoiceLabels.classifyGemini(0,1,0,0,false,false,false);
    calls.observe(GEMINI,active,300);
    expect(sequence,GEMINI,active,300,AppSequence.Action.NONE);
    if(!sequence.switchingService()&&!calls.active(GEMINI))
      throw new AssertionError("SLEEP was emitted between READY and the confirmed Gemini call");

    calls.observe(GEMINI,AppSequence.Screen.UNKNOWN,600);
    expect(sequence,GEMINI,AppSequence.Screen.UNKNOWN,600,AppSequence.Action.NONE);
    calls.observe(GEMINI,active,700);
    expect(sequence,GEMINI,active,700,AppSequence.Action.NONE);
    expectSwitching(sequence,true);
    calls.observe(GEMINI,active,2699);
    expect(sequence,GEMINI,active,2699,AppSequence.Action.NONE);
    expectSwitching(sequence,true);
    if(!calls.observe(GEMINI,active,2700))throw new AssertionError("Expected confirmed Gemini call");
    expect(sequence,GEMINI,active,2700,AppSequence.Action.NONE);
    expectSwitching(sequence,false);
  }

  private static AppSequence returningToGemini(){
    AppSequence sequence=new AppSequence(GEMINI);
    expectSwitching(sequence,false);
    sequence.select(SESAME,100,true);
    expectSwitching(sequence,true);
    expect(sequence,GEMINI,AppSequence.Screen.ACTIVE,101,AppSequence.Action.STOP);
    expect(sequence,GEMINI,AppSequence.Screen.IDLE,200,AppSequence.Action.NONE);
    expectSwitching(sequence,true);
    expect(sequence,GEMINI,AppSequence.Screen.IDLE,201,AppSequence.Action.OPEN);
    expect(sequence,SESAME,AppSequence.Screen.IDLE,710,AppSequence.Action.START);
    expect(sequence,SESAME,AppSequence.Screen.ACTIVE,900,AppSequence.Action.NONE);
    expectSwitching(sequence,false);
    if(sequence.busy()||sequence.selected()!=SESAME)throw new AssertionError("Sesame handoff incomplete");

    sequence.select(GEMINI,1100,true);
    expect(sequence,SESAME,AppSequence.Screen.ACTIVE,1101,AppSequence.Action.STOP);
    expect(sequence,SESAME,AppSequence.Screen.IDLE,1400,AppSequence.Action.NONE);
    expectSwitching(sequence,true);
    expect(sequence,SESAME,AppSequence.Screen.IDLE,1401,AppSequence.Action.OPEN);
    expect(sequence,GEMINI,AppSequence.Screen.IDLE,1910,AppSequence.Action.START);
    return sequence;
  }

  public static void main(String[] args){
    alreadyOpenGeminiDoesNotClearReadyBeforeCallIsConfirmed();
    AppSequence sequence=returningToGemini();
    // The switch settles back on Gemini before its in-flight start reports ACTIVE.
    sequence.select(SESAME,1930,true);
    sequence.select(GEMINI,1990,true);
    expect(sequence,GEMINI,AppSequence.Screen.ACTIVE,2200,AppSequence.Action.NONE);
    expect(sequence,GEMINI,AppSequence.Screen.ACTIVE,2300,AppSequence.Action.NONE);
    expect(sequence,GEMINI,AppSequence.Screen.ACTIVE,4300,AppSequence.Action.NONE);
    if(sequence.busy()||sequence.selected()!=GEMINI)throw new AssertionError("Gemini handoff incomplete");
    expectSwitching(sequence,false);

    sequence=returningToGemini();
    sequence.select(SESAME,1930,true);
    expect(sequence,GEMINI,AppSequence.Screen.ACTIVE,2200,AppSequence.Action.NONE);
    // The switch can also settle after ACTIVE, while the redirect stop is still pending.
    sequence.select(GEMINI,2250,true);
    expect(sequence,GEMINI,AppSequence.Screen.ACTIVE,2300,AppSequence.Action.NONE);
    expect(sequence,GEMINI,AppSequence.Screen.ACTIVE,4300,AppSequence.Action.NONE);
    if(sequence.busy()||sequence.selected()!=GEMINI)throw new AssertionError("Pending stop was not cancelled");

    sequence=returningToGemini();
    sequence.select(SESAME,1930,true);
    expect(sequence,GEMINI,AppSequence.Screen.ACTIVE,2200,AppSequence.Action.NONE);
    expect(sequence,GEMINI,AppSequence.Screen.ACTIVE,2300,AppSequence.Action.STOP);
    expectSwitching(sequence,true);
    if(!sequence.expire(100000))throw new AssertionError("Stalled switch did not expire");
    expectSwitching(sequence,false);
    if(!sequence.toggle(100001,true))throw new AssertionError("Normal hang-up did not start");
    expectSwitching(sequence,false);
    System.out.println("PASS: switch feedback remains active between services and clears on completion or timeout");
  }
}
