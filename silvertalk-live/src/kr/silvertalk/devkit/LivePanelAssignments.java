package kr.silvertalk.devkit;

/** Enabled voice services for this build. The Android and panel protocols use separate IDs. */
final class LivePanelAssignments {
  static final int[] OPTIONS={VoiceService.GEMINI,VoiceService.SESAME,VoiceService.NATIVE_LIVE,VoiceService.CHATGPT};
  static final int DEFAULT=VoiceService.pack(VoiceService.GEMINI,VoiceService.NATIVE_LIVE);
  final int a,b;

  LivePanelAssignments(int stored){
    a=valid(stored&15,VoiceService.GEMINI);
    b=valid((stored>>4)&15,VoiceService.NATIVE_LIVE);
  }

  int packed(){return VoiceService.pack(a,b);}
  int forSlot(int oneBasedSlot){return oneBasedSlot==1?a:oneBasedSlot==2?b:0;}

  static int index(int service){
    for(int i=0;i<OPTIONS.length;i++)if(OPTIONS[i]==service)return i;
    return -1;
  }

  private static int valid(int service,int fallback){return index(service)>=0?service:fallback;}
}
