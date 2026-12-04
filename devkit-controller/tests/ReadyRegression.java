package kr.silvertalk.devkit;

final class ReadyRegression {
    static void check(boolean pass) { if (!pass) throw new AssertionError(); }
    public static void main(String[] args) {
        AppSequence sesame = new AppSequence(2);
        sesame.selectIdle(1);
        check(sesame.selected()==1 && !sesame.busy());
        check(sesame.startOrKeep(100));
        check(sesame.preparingCall());
        check(sesame.step(0,AppSequence.Screen.UNKNOWN,200)==AppSequence.Action.OPEN);
        check(sesame.step(1,AppSequence.Screen.IDLE,300)==AppSequence.Action.START);
        check(sesame.step(1,AppSequence.Screen.ACTIVE,400)==AppSequence.Action.NONE && !sesame.busy());
        check(!sesame.preparingCall());
        check(sesame.startOrKeep(500));
        check(sesame.step(1,AppSequence.Screen.ACTIVE,600)==AppSequence.Action.NONE && !sesame.busy());
        check(sesame.select(2,700,true));
        check(sesame.step(1,AppSequence.Screen.ACTIVE,800)==AppSequence.Action.STOP);
        check(sesame.step(1,AppSequence.Screen.IDLE,900)==AppSequence.Action.NONE);
        check(sesame.step(1,AppSequence.Screen.IDLE,1000)==AppSequence.Action.OPEN);
        check(sesame.step(2,AppSequence.Screen.IDLE,1600)==AppSequence.Action.START && sesame.preparingCall());
        check(sesame.selected()==2);
        check(VoiceLabels.supportsLiveCamera(VoiceService.GEMINI));
        check(!VoiceLabels.supportsLiveCamera(VoiceService.SESAME));
        check(VoiceLabels.cameraAction("Turn on video streaming","",false,false)==1);
        check(VoiceLabels.cameraAction("카메라 끄기","",false,false)==2);
        check(VoiceLabels.cameraAction("Camera","켜짐",false,false)==2);
        check(VoiceLabels.cameraAction("Camera","",true,false)==1);
        check(VoiceLabels.cameraAction("카메라 전환","",true,false)==1);
        check(VoiceLabels.cameraAction("카메라 전환","",true,true)==2);
        check(VoiceLabels.cameraAction("카메라 전환","",false,false)==0);
        check(VoiceLabels.cameraAction("Camera","",false,false)==0);
        check(VoiceLabels.cameraAction("Switch camera","",false,false)==0);
        check(VoiceLabels.cameraAction("Share screen","",false,false)==0);
        System.out.println("PASS: one-step call, switch and live-camera button recognition");
    }
}
