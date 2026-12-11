package kr.silvertalk.devkit;

import android.content.Context;
import android.content.SharedPreferences;

final class LiveProfile {
  static final String[] MODELS={"gemini-4-live","gemini-3.8-live"};
  static final String[] MODEL_LABELS={"Gemini 4 Live","Gemini 3.8 Live"};
  static final String[] VOICES={"Zephyr","Kore","Puck","Aoede"};
  static final String[] SERVICES={"google","tavily","news","weather","fx","calendarRead","calendarWrite","calendarVoice"};
  static final String[] SERVICE_LABELS={"Google 검색","Tavily 웹 검색","연합뉴스 RSS","기상청 날씨","한국수출입은행 환율",
      "Google 캘린더 조회","Google 캘린더 등록·변경","일정 음성 알림"};
  static final String[] SPEED_LABELS={"느리게 (0.8배)","보통 (1배)","빠르게 (1.15배)"};
  private static final float[] SPEEDS={0.8f,1f,1.15f};
  final SharedPreferences prefs;

  LiveProfile(Context context){prefs=context.getSharedPreferences("live-profile",Context.MODE_PRIVATE);}
  int modelIndex(){return index("model",MODELS.length,0);}
  int voiceIndex(){return index("voice",VOICES.length,0);}
  int speedIndex(){return index("speed",SPEEDS.length,1);}
  String model(){return MODELS[modelIndex()];}
  String modelLabel(){return MODEL_LABELS[modelIndex()];}
  String voice(){return VOICES[voiceIndex()];}
  float speed(){return SPEEDS[speedIndex()];}
  boolean history(){return prefs.getBoolean("history",false);}
  boolean resume(){return history()&&prefs.getBoolean("resume",false);}
  String memory(){return prefs.getBoolean("useMemory",false)?prefs.getString("memory",""):"";}
  boolean enabled(String service){return prefs.getBoolean("service."+service,true);}
  String searchOrder(){
    String saved=prefs.getString("searchOrder",SearchPriority.DEFAULT);
    return SearchPriority.valid(saved)?saved:SearchPriority.DEFAULT;
  }

  private int index(String key,int size,int fallback){
    int value=prefs.getInt(key,fallback);
    return value>=0&&value<size?value:fallback;
  }
}
