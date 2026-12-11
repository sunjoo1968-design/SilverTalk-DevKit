package kr.silvertalk.devkit;

import android.content.Context;
import android.net.Uri;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONObject;

/** Isolates search quota from the active audio session and accepts only grounded answers. */
final class GoogleLiveSearch extends WebSocketListener {
  private static final OkHttpClient CLIENT=new OkHttpClient.Builder().connectTimeout(5,TimeUnit.SECONDS)
      .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
  private final String setup,prompt;
  private final CountDownLatch done=new CountDownLatch(1);
  private final StringBuilder answer=new StringBuilder();
  private final SearchSources sources=new SearchSources();
  private boolean successful,quota;

  private GoogleLiveSearch(String setup,String prompt){this.setup=setup;this.prompt=prompt;}

  static LiveInformation.Result find(Context context,LiveProfile profile,String query){
    long now=System.currentTimeMillis();
    if(profile.prefs.getLong("googleSearchRetryAfter",0)>now)return null;
    WebSocket socket=null;
    try{
      String date=ZonedDateTime.now(LiveInformation.KOREA).toLocalDate().toString();
      String prompt=new JSONObject().put("realtimeInput",new JSONObject().put("text",
          date+" 한국 기준 최신 자료를 Google 검색으로 확인해 한국어 두세 문장으로 답하세요. 질문: "+query)).toString();
      GoogleLiveSearch test=new GoogleLiveSearch(GeminiLive.setupMessage(date,profile.model(),profile.voice(),"","",true),prompt);
      String key=new LiveKey(context).read();
      socket=CLIENT.newWebSocket(new Request.Builder().url("wss://generativelanguage.googleapis.com/ws/"
          +"google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="+Uri.encode(key)).build(),test);
      if(!test.done.await(12,TimeUnit.SECONDS))return null;
      if(test.quota)profile.prefs.edit().putLong("googleSearchRetryAfter",now+600_000).apply();
      if(!test.successful||test.answer.length()==0||test.sources.links.isEmpty())return null;
      String fetched=DateTimeFormatter.ofPattern("M월 d일 HH:mm").format(ZonedDateTime.now(LiveInformation.KOREA));
      LiveInformation.Result result=new LiveInformation.Result(test.answer.toString(),"Google 검색 · "+fetched+" 조회");
      test.sources.links.forEach(result::link);
      return result;
    }catch(InterruptedException ex){Thread.currentThread().interrupt();return null;}
    catch(Exception ex){return null;}
    finally{if(socket!=null)socket.cancel();}
  }

  @Override public void onOpen(WebSocket socket,Response response){socket.send(setup);}
  @Override public void onMessage(WebSocket socket,ByteString blob){onMessage(socket,blob.utf8());}
  @Override public void onMessage(WebSocket socket,String json){
    if(done.getCount()==0)return;
    try{
      JSONObject packet=new JSONObject(json),error=packet.optJSONObject("error");
      if(error!=null){failed(error.optInt("code"),error.optString("status")+" "+error.optString("message"));return;}
      if(packet.has("setupComplete"))socket.send(prompt);
      JSONObject turn=packet.optJSONObject("serverContent");
      if(turn==null)return;
      sources.update(turn);
      JSONObject transcription=turn.optJSONObject("outputTranscription");
      if(transcription!=null)LiveActivity.appendTranscript(answer,transcription.optString("text"),1500);
      if(turn.optBoolean("turnComplete")){successful=true;done.countDown();}
    }catch(Exception ex){done.countDown();}
  }
  @Override public void onClosing(WebSocket socket,int code,String reason){failed(code,reason);}
  @Override public void onFailure(WebSocket socket,Throwable error,Response response){failed(response==null?0:response.code(),"");}
  private void failed(int code,String reason){quota=GeminiLive.error(code,reason).quota;done.countDown();}
}
