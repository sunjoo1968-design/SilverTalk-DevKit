package kr.silvertalk.devkit;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import org.json.JSONArray;
import org.json.JSONObject;

final class LiveRefreshRegression {
  public static void main(String[] args)throws Exception{
    JSONObject setup=new JSONObject(GeminiLive.appSetup("2026-12-11","gemini-4-live","Kore","",""))
        .getJSONObject("setup");
    JSONArray tools=setup.getJSONArray("tools");
    check(tools.length()==1&&!tools.getJSONObject(0).has("googleSearch"),"The deployed setup never requests paid search grounding");
    check(tools.getJSONObject(0).getJSONArray("functionDeclarations").getJSONObject(0).getString("name")
        .equals("silvertalk_lookup"),"Gemini can dispatch SilverTalk data tools");
    check(setup.getJSONObject("realtimeInputConfig").getString("activityHandling").equals("NO_INTERRUPTION"),"Barge-in remains off");

    LiveIdle idle=new LiveIdle();
    idle.start(100);
    idle.connected(200);
    check(!idle.canRetry(1000,0),"No reconnection loop before any interaction");
    idle.activity(10_200);
    check(idle.canRetry(30_000,1)&&!idle.canRetry(30_000,2),"A recent conversation has at most two retries");
    check(!idle.expired(100_199)&&idle.expired(100_200),"Inactivity is measured from the last conversation");
    check(!idle.canRetry(55_200,0),"A stale conversation never reconnects");

    check(LiveInformation.forecastIssue(LocalDateTime.parse("2026-12-11T02:10"))
        .equals(LocalDateTime.parse("2026-12-10T23:00")),"Previous day for unpublished early forecast");
    check(LiveInformation.forecastIssue(LocalDateTime.parse("2026-12-11T02:15"))
        .equals(LocalDateTime.parse("2026-12-11T02:00")),"Latest published forecast");
    JSONArray weather=new JSONArray("[{\"fcstDate\":\"20261212\",\"fcstTime\":\"0900\",\"category\":\"TMP\",\"fcstValue\":\"7\"},"
        +"{\"fcstDate\":\"20261212\",\"fcstTime\":\"0900\",\"category\":\"SKY\",\"fcstValue\":\"1\"},"
        +"{\"fcstDate\":\"20261212\",\"fcstTime\":\"1500\",\"category\":\"POP\",\"fcstValue\":\"70\"}]");
    LiveInformation.Result forecast=LiveInformation.forecast(weather,"서울",LocalDate.parse("2026-12-12"),
        LocalDateTime.parse("2026-12-11T23:00"),LocalDateTime.parse("2026-12-11T23:30"));
    check(forecast.text.contains("7도")&&forecast.text.contains("15시 70퍼센트")&&forecast.reference.contains("23:00"),"Weather and timestamp come from source");
    LiveInformation.Result fx=LiveInformation.exchangeRate(new JSONArray("[{\"result\":1,\"cur_unit\":\"JPY(100)\",\"deal_bas_r\":\"940.23\"}]"),
        "JPY",LocalDate.parse("2026-12-10"));
    check(fx.text.contains("100 JPY")&&fx.text.contains("940.23")&&fx.reference.contains("2026-12-10"),"Currency unit and published date are preserved");
    JSONArray search=new JSONArray("[{\"title\":\"자료\",\"url\":\"https://example.org\",\"content\":\"확인 결과\",\"published_date\":\"2026-12-10\"},"
        +"{\"title\":\"악성 링크\",\"url\":\"file:///hidden\"}]");
    LiveInformation.Result internet=LiveInformation.searchResult(search,ZonedDateTime.parse("2026-12-11T10:00+09:00"));
    check(internet.links.size()==1&&internet.links.get("https://example.org").contains("2026-12-10"),"External search renders only web links and source dates");
    String rss="<rss><channel><item><title>한국 뉴스</title><link>https://www.yna.co.kr/view/EXAMPLE</link>"
        +"<pubDate>Thu, 10 Dec 2026 23:00:00 GMT</pubDate></item></channel></rss>";
    LiveInformation.Result headlines=LiveInformation.parseNews(rss);
    check(headlines.links.size()==1&&headlines.text.contains("한국 뉴스")&&headlines.reference.contains("12월 11일 08:00"),"RSS links and Korean publication time");
    if(args.length>0){
      LiveInformation.Result current=LiveInformation.parseNews(new String(Files.readAllBytes(Paths.get(args[0])),StandardCharsets.UTF_8));
      check(current.links.size()==3&&current.reference.contains("보도"),"Live Yonhap RSS provides three headlines and publication time");
    }
    System.out.println("SilverTalk setup, idle policy, weather, news, exchange and web result tests passed");
  }

  private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}
