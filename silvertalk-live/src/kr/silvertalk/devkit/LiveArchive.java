package kr.silvertalk.devkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.DateFormat;
import java.util.Date;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Private, bounded device history, separate from approved session context. */
final class LiveArchive {
  private final SharedPreferences prefs;
  LiveArchive(Context context){prefs=context.getSharedPreferences("live-history",Context.MODE_PRIVATE);}

  void record(String question,String answer){
    if(answer.trim().isEmpty())return;
    try{
      JSONArray entries=entries();
      while(entries.length()>=30)entries.remove(0);
      entries.put(new JSONObject().put("at",System.currentTimeMillis()).put("q",limit(question,1200))
          .put("a",limit(answer,2400)));
      prefs.edit().putString("turns",entries.toString()).apply();
    }catch(JSONException ignored){}
  }

  void clear(){prefs.edit().remove("turns").remove("pendingQuestion").apply();}

  void checkpoint(String pendingQuestion){
    SharedPreferences.Editor edit=prefs.edit().putBoolean("quotaPaused",true);
    if(!pendingQuestion.trim().isEmpty())edit.putString("pendingQuestion",limit(pendingQuestion,1200));
    edit.apply();
  }

  boolean quotaPaused(){return prefs.getBoolean("quotaPaused",false);}
  void clearCheckpoint(){prefs.edit().remove("quotaPaused").remove("pendingQuestion").apply();}
  void removePendingQuestion(){prefs.edit().remove("pendingQuestion").apply();}

  String continuation(){
    JSONArray entries=entries();
    StringBuilder result=new StringBuilder();
    for(int i=Math.max(0,entries.length()-2);i<entries.length();i++){
      JSONObject row=entries.optJSONObject(i);
      if(row!=null)result.append("\n앞선 질문: ").append(limit(row.optString("q"),350))
          .append("\n앞선 답변: ").append(limit(row.optString("a"),650));
    }
    String pending=prefs.getString("pendingQuestion","");
    if(!pending.isEmpty())result.append("\n한도로 중단된 질문: ").append(limit(pending,350));
    return result.toString().trim();
  }

  String display(){
    JSONArray entries=entries();
    StringBuilder result=new StringBuilder();
    for(int i=entries.length()-1;i>=0;i--){
      JSONObject row=entries.optJSONObject(i);
      if(row==null)continue;
      result.append(DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(row.optLong("at")))).append('\n');
      String question=row.optString("q").trim();
      if(!question.isEmpty())result.append("질문: ").append(question).append('\n');
      result.append("답변: ").append(row.optString("a")).append("\n\n");
    }
    return result.toString().trim();
  }

  private JSONArray entries(){
    try{return new JSONArray(prefs.getString("turns","[]"));}
    catch(JSONException ex){return new JSONArray();}
  }

  static String limit(String value,int max){return value.length()<=max?value:value.substring(0,max);}
}
