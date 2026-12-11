package kr.silvertalk.devkit;

import android.content.Context;
import java.io.IOException;
import java.io.StringReader;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

final class LiveInformation {
  static final ZoneId KOREA=ZoneId.of("Asia/Seoul");
  private static final DateTimeFormatter DAY=DateTimeFormatter.BASIC_ISO_DATE;
  private static final DateTimeFormatter STAMP=DateTimeFormatter.ofPattern("M월 d일 HH:mm",Locale.KOREA);
  private static final String NEWS="https://www.yna.co.kr/rss/news.xml";
  private static final String WEATHER="https://www.data.go.kr/data/15084084/openapi.do";
  private static final String FX="https://www.data.go.kr/data/3068846/openapi.do";
  private static final int MAX_BODY=1024*1024;
  private static final int SEARCH_BUDGET=1000;
  private static final OkHttpClient CLIENT=new OkHttpClient.Builder().callTimeout(5,TimeUnit.SECONDS)
      .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();

  static final class Result {
    final String text,reference;
    final Map<String,String> links=new LinkedHashMap<>();
    Result(String text,String reference){this.text=text;this.reference=reference;}
    Result link(String url,String title){if(SearchSources.webUri(url)!=null)links.put(url,title);return this;}
  }

  private final Context context;
  private final LiveProfile profile;
  LiveInformation(Context context){this.context=context.getApplicationContext();profile=new LiveProfile(context);}

  Result lookup(JSONObject args){
    String kind=args.optString("kind");
    try{
      switch(kind){
        case "news": return rankedSearch(args.optString("query","오늘 한국 주요 뉴스"),true);
        case "weather": return profile.enabled("weather")?weather(args):message("보호자가 날씨 조회를 꺼 두었어요.");
        case "fx": return profile.enabled("fx")?exchange(args):message("보호자가 환율 조회를 꺼 두었어요.");
        case "web": return rankedSearch(args.optString("query"),false);
        default: return message("이 정보는 조회할 수 없어요.");
      }
    }catch(IllegalArgumentException ex){return message("조회할 지역, 날짜 또는 통화를 다시 알려주세요.");}
    catch(Exception ex){return message("지금은 해당 출처에서 정보를 가져오지 못했어요. 잠시 뒤 다시 물어봐 주세요.");}
  }

  static Result message(String text){return new Result(text,"");}

  private static String fetch(Request request)throws IOException{
    try(Response response=CLIENT.newCall(request).execute()){
      ResponseBody body=response.body();
      if(!response.isSuccessful()||body==null)throw new IOException("Provider response "+response.code());
      okio.BufferedSource source=body.source();
      if(source.request(MAX_BODY+1L))throw new IOException("Provider response exceeded limit");
      return source.readUtf8();
    }
  }

  static Result parseNews(String xml)throws Exception{
    if(xml.contains("<!DOCTYPE"))throw new IOException("RSS contains a document type declaration");
    XmlPullParser parser=XmlPullParserFactory.newInstance().newPullParser();
    parser.setInput(new StringReader(xml));
    Map<String,String> links=new LinkedHashMap<>();
    StringBuilder text=new StringBuilder();
    String firstTime="",link="",title="",published="";
    boolean item=false;
    for(int event=parser.next();event!=XmlPullParser.END_DOCUMENT&&links.size()<3;event=parser.next()){
      if(event==XmlPullParser.START_TAG){
        String name=parser.getName();
        if("item".equals(name)){item=true;link=title=published="";}
        else if(item&&"title".equals(name))title=clean(parser.nextText(),160);
        else if(item&&"link".equals(name))link=parser.nextText().trim();
        else if(item&&"pubDate".equals(name))published=publication(parser.nextText());
      }else if(event==XmlPullParser.END_TAG&&"item".equals(parser.getName())){
        item=false;
        if(title.isEmpty()||SearchSources.webUri(link)==null||links.containsKey(link))continue;
        if(firstTime.isEmpty())firstTime=published;
        links.put(link,published.isEmpty()?title:published+" · "+title);
        if(text.length()>0)text.append('\n');
        text.append(links.size()).append(". ").append(title);
        if(!published.isEmpty())text.append(". ").append(published).append(" 보도.");
      }
    }
    if(links.isEmpty())return message("연합뉴스에서 확인할 수 있는 최신 기사가 없어요.");
    Result result=new Result("연합뉴스 최신 소식입니다.\n"+text,"연합뉴스 · "+
        (firstTime.isEmpty()?STAMP.format(ZonedDateTime.now(KOREA))+" 조회":firstTime+" 보도"));
    links.forEach(result::link);
    return result;
  }

  private static String publication(String value){
    try{return STAMP.format(ZonedDateTime.parse(value.trim(),DateTimeFormatter.RFC_1123_DATE_TIME).withZoneSameInstant(KOREA));}
    catch(java.time.DateTimeException ignored){return "";}
  }

  private Result weather(JSONObject args)throws Exception{
    LiveKey key=new LiveKey(context,"weather");
    if(!key.configured())return message("보호자 관리 앱에서 기상청 키를 등록해 주세요.");
    LocalDateTime now=LocalDateTime.now(KOREA);
    String requested=clean(args.optString("region"),60);
    String home=profile.prefs.getString("weatherRegion","");
    if(requested.isEmpty())requested=home;
    int[] grid=requested.equals(home)?configuredGrid():null;
    if(grid==null)grid=cityGrid(requested);
    if(grid==null&&requested.contains(" ")){
      boolean gyeonggi=requested.startsWith("경기도 ")||requested.startsWith("경기 ");
      String area=gyeonggi?requested.substring(requested.indexOf(' ')+1).trim():requested;
      String city=(gyeonggi?"경기도 ":"")+area.split("\\s+",2)[0];
      grid=cityGrid(city);
      if(grid!=null)requested=city+" 중심 지역";
    }
    if(grid==null)return message("예보를 확인할 시·군 이름을 알려주세요. 보호자 앱에서 우리 동네를 지정할 수도 있어요.");
    LocalDate date=requestDate(args.optString("date"),now.toLocalDate());
    if(date.isBefore(now.toLocalDate())||date.isAfter(now.toLocalDate().plusDays(2)))
      return message("기상청 단기예보는 오늘부터 모레까지 조회할 수 있어요.");
    LocalDateTime issue=forecastIssue(now);
    String auth=key.read();
    for(int attempt=0;attempt<2;attempt++,issue=issue.minusHours(3)){
      HttpUrl url=HttpUrl.get("https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0/getVilageFcst").newBuilder()
          .addQueryParameter("serviceKey",auth).addQueryParameter("pageNo","1").addQueryParameter("numOfRows","1200")
          .addQueryParameter("dataType","JSON").addQueryParameter("base_date",DAY.format(issue.toLocalDate()))
          .addQueryParameter("base_time",DateTimeFormatter.ofPattern("HHmm").format(issue))
          .addQueryParameter("nx",Integer.toString(grid[0])).addQueryParameter("ny",Integer.toString(grid[1])).build();
      JSONObject payload;
      try{payload=new JSONObject(fetch(new Request.Builder().url(url).build())).getJSONObject("response");}
      catch(IOException ex){
        if("Provider response 401".equals(ex.getMessage())||"Provider response 403".equals(ex.getMessage()))
          return message("기상청 인증이 거절됐어요. 공공데이터포털에서 단기예보 활용 승인과 일반 인증키를 확인해 주세요.");
        throw ex;
      }
      String code=payload.getJSONObject("header").optString("resultCode");
      if("03".equals(code))continue;
      if(!"00".equals(code))return message("기상청에서 조회를 승인하지 않았어요. 보호자 앱에서 키를 확인해 주세요.");
      JSONArray rows=payload.getJSONObject("body").getJSONObject("items").getJSONArray("item");
      return forecast(rows,requested,date,issue,now);
    }
    return message("기상청에서 이 지역의 최신 예보를 아직 받지 못했어요.");
  }

  private int[] configuredGrid(){
    int x=profile.prefs.getInt("weatherX",0),y=profile.prefs.getInt("weatherY",0);
    return x>0&&y>0?new int[]{x,y}:null;
  }

  static LocalDateTime forecastIssue(LocalDateTime now){
    LocalDateTime available=now.minusMinutes(15).withMinute(0).withSecond(0).withNano(0);
    return available.minusHours(Math.floorMod(available.getHour()-2,3));
  }

  static int[] cityGrid(String region){
    String place=region.trim();
    boolean gyeonggi=place.startsWith("경기도")||place.startsWith("경기 ");
    if(gyeonggi)place=place.replaceFirst("^경기도?\\s*","");
    if((gyeonggi&&(place.equals("광주")||place.equals("광주시")))||place.equals("광주시"))return new int[]{65,123};
    String city=place.replaceAll("(특별자치시|특별시|광역시|특별자치도|시|군)$","").trim();
    int[] local=gyeonggiGrid(city);
    if(local!=null||gyeonggi)return local;
    switch(city){
      case "서울":return new int[]{60,127}; case "부산":return new int[]{98,76}; case "대구":return new int[]{89,90};
      case "인천":return new int[]{55,124}; case "광주":return new int[]{58,74}; case "대전":return new int[]{67,100};
      case "울산":return new int[]{102,84}; case "세종":return new int[]{66,103}; case "제주":return new int[]{52,38};
      case "춘천":return new int[]{73,134}; case "청주":return new int[]{69,106};
      case "전주":return new int[]{63,89}; case "창원":return new int[]{90,77};
      case "포항":return new int[]{102,94}; case "강릉":return new int[]{92,131}; case "목포":return new int[]{50,67};
      default:return null;
    }
  }

  // 기상청 단기예보 활용가이드 2610. 구가 있는 도시는 대표 구 격자를 사용한다.
  private static int[] gyeonggiGrid(String city){
    switch(city){
      case "가평":return new int[]{69,133}; case "고양":return new int[]{57,128}; case "과천":return new int[]{60,124};
      case "광명":return new int[]{58,125}; case "구리":return new int[]{62,127}; case "군포":return new int[]{59,122};
      case "김포":return new int[]{55,128}; case "남양주":return new int[]{64,128}; case "동두천":return new int[]{61,134};
      case "부천":return new int[]{57,125}; case "성남":return new int[]{63,124}; case "수원":return new int[]{60,121};
      case "시흥":return new int[]{57,123}; case "안산":return new int[]{57,121}; case "안성":return new int[]{65,115};
      case "안양":return new int[]{59,123}; case "양주":return new int[]{61,131}; case "양평":return new int[]{69,125};
      case "여주":return new int[]{71,121}; case "연천":return new int[]{61,138}; case "오산":return new int[]{62,118};
      case "용인":return new int[]{64,119}; case "의왕":return new int[]{60,122}; case "의정부":return new int[]{61,130};
      case "이천":return new int[]{68,121}; case "파주":return new int[]{56,131}; case "평택":return new int[]{62,114};
      case "포천":return new int[]{64,134}; case "하남":return new int[]{64,126}; case "화성":return new int[]{59,117};
      default:return null;
    }
  }

  static Result forecast(JSONArray rows,String region,LocalDate date,LocalDateTime issue,LocalDateTime now){
    Map<String,Map<String,String>> times=new LinkedHashMap<>();
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);
      if(row==null||!DAY.format(date).equals(row.optString("fcstDate")))continue;
      String time=row.optString("fcstTime");
      if(!time.matches("[0-2][0-9][0-5][0-9]"))continue;
      times.computeIfAbsent(time,unused->new LinkedHashMap<>()).put(row.optString("category"),row.optString("fcstValue"));
    }
    if(times.isEmpty())return message("선택하신 날짜의 기상청 예보가 아직 없어요.");
    String nearest=null;
    int highestRain=-1;
    String rainTime="";
    String cutoff=date.equals(now.toLocalDate())?DateTimeFormatter.ofPattern("HHmm").format(now):"0600";
    for(String time:new java.util.TreeSet<>(times.keySet())){
      Map<String,String> values=times.get(time);
      if(time.compareTo(cutoff)<0)continue;
      if(nearest==null&&values.containsKey("TMP"))nearest=time;
      try{
        int chance=Integer.parseInt(values.getOrDefault("POP","-1"));
        if(chance>highestRain&&chance<=100){highestRain=chance;rainTime=time;}
      }catch(NumberFormatException ignored){}
    }
    if(nearest==null)return message("선택하신 시간 이후의 기상청 예보가 아직 없어요.");
    Map<String,String> values=times.get(nearest);
    String temperature=values.get("TMP");
    if(!temperature.matches("-?[0-9]{1,2}(?:\\.[0-9])?"))return message("기상청에서 유효한 기온 예보를 받지 못했어요.");
    String sky;
    switch(values.getOrDefault("PTY","0")){
      case "1":case "4":sky="비";break;
      case "2":sky="비 또는 눈";break;
      case "3":sky="눈";break;
      default:
        String code=values.getOrDefault("SKY","");
        sky=code.equals("1")?"맑음":code.equals("3")?"구름 많음":code.equals("4")?"흐림":"";
    }
    String text=region+" "+date.getMonthValue()+"월 "+date.getDayOfMonth()+"일 "+hour(nearest)+" 예보는 기온 "+temperature+"도";
    if(!sky.isEmpty())text+=", "+sky;
    text+="입니다.";
    if(highestRain>=0)text+=" 이후 강수 확률 최고는 "+hour(rainTime)+" "+highestRain+"퍼센트입니다.";
    return new Result(text,"기상청 · "+STAMP.format(issue)+" 발표").link(WEATHER,"기상청 단기예보");
  }

  private static String hour(String time){return Integer.parseInt(time.substring(0,2))+"시";}

  private Result exchange(JSONObject args)throws Exception{
    LiveKey key=new LiveKey(context,"exchange");
    if(!key.configured())return message("보호자 관리 앱에서 한국수출입은행 환율 키를 등록해 주세요.");
    String currency=args.optString("currency","USD").toUpperCase(Locale.ROOT).trim();
    if(!currency.matches("[A-Z]{3}"))throw new IllegalArgumentException();
    LocalDate today=LocalDate.now(KOREA),date=requestDate(args.optString("date"),today);
    if(date.isAfter(today))return message("미래 날짜의 공시 환율은 조회할 수 없어요.");
    String auth=key.read();
    for(int i=0;i<7;i++,date=date.minusDays(1)){
      if(date.getDayOfWeek().getValue()>5)continue;
      HttpUrl url=HttpUrl.get("https://oapi.koreaexim.go.kr/site/program/financial/exchangeJSON").newBuilder()
          .addQueryParameter("authkey",auth).addQueryParameter("searchdate",DAY.format(date))
          .addQueryParameter("data","AP01").build();
      JSONArray rows=new JSONArray(fetch(new Request.Builder().url(url).build()));
      if(rows.length()==0)continue;
      return exchangeRate(rows,currency,date);
    }
    return message("최근 영업일의 공시 환율을 확인하지 못했어요.");
  }

  static Result exchangeRate(JSONArray rows,String currency,LocalDate date){
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);
      if(row==null)continue;
      if(row.optInt("result",1)!=1)return message("한국수출입은행에서 환율 조회를 승인하지 않았어요. 등록한 키와 한도를 확인해 주세요.");
      String unit=row.optString("cur_unit");
      if(!unit.equals(currency)&&!unit.equals(currency+"(100)"))continue;
      String rate=row.optString("deal_bas_r");
      if(!rate.matches("[0-9,]+(?:\\.[0-9]+)?"))break;
      String display=unit.endsWith("(100)")?"100 "+currency:"1 "+currency;
      return new Result(display+"의 매매기준율은 "+rate+"원입니다. "+date+" 고시 기준입니다.",
          "한국수출입은행 · "+date+" 공시").link(FX,"한국수출입은행 환율");
    }
    return message("해당 통화의 공시 환율을 찾지 못했어요.");
  }

  private Result search(String query,boolean news)throws Exception{
    LiveKey key=new LiveKey(context,"tavily");
    if(!key.configured())return message("범용 검색을 쓰려면 보호자 관리 앱에서 Tavily 무료 키를 등록해 주세요.");
    if(query.isEmpty()||query.length()>250)return message("찾아볼 내용을 짧게 다시 말씀해 주세요.");
    if(!reserveSearch())return message("이 기기에 설정된 이번 달 무료 검색 한도에 도달했어요.");
    JSONObject params=new JSONObject().put("query",query).put("search_depth","basic").put("max_results",3)
        .put("auto_parameters",false).put("include_answer",false).put("include_raw_content",false).put("include_published_date",true);
    if(news)params.put("topic","news");
    Request request=new Request.Builder().url("https://api.tavily.com/search").header("Authorization","Bearer "+key.read())
        .post(RequestBody.create(params.toString(),MediaType.get("application/json; charset=utf-8"))).build();
    JSONArray rows=new JSONObject(fetch(request)).optJSONArray("results");
    return searchResult(rows,ZonedDateTime.now(KOREA));
  }

  private Result rankedSearch(String query,boolean news)throws Exception{
    String term=query.trim();
    if(term.isEmpty())term=news?"오늘 한국 주요 뉴스":"";
    if(term.isEmpty()||term.length()>250)return message("찾아볼 내용을 짧게 말씀해 주세요.");
    for(String provider:profile.searchOrder().split(",")){
      if(!profile.enabled(provider)||(!news&&provider.equals("news")))continue;
      try{
        Result result;
        switch(provider){
          case "google": result=GoogleLiveSearch.find(context,profile,term);break;
          case "tavily": result=search(term,news);break;
          default: result=parseNews(fetch(new Request.Builder().url(NEWS).build()));
        }
        if(result!=null&&!result.links.isEmpty())return result;
      }catch(Exception ignored){}
    }
    return message(news?"현재 켜진 서비스에서 뉴스 출처를 찾지 못했어요.":"웹 검색에서 확인할 수 있는 결과를 얻지 못했어요.");
  }

  private boolean reserveSearch(){
    synchronized(LiveInformation.class){
      String month=YearMonth.now(KOREA).toString();
      int count=month.equals(profile.prefs.getString("searchMonth",""))?profile.prefs.getInt("searchCount",0):0;
      if(count>=SEARCH_BUDGET)return false;
      return profile.prefs.edit().putString("searchMonth",month).putInt("searchCount",count+1).commit();
    }
  }

  static Result searchResult(JSONArray rows,ZonedDateTime fetched){
    StringBuilder text=new StringBuilder();
    Map<String,String> links=new LinkedHashMap<>();
    if(rows!=null)for(int i=0;i<Math.min(3,rows.length());i++){
      JSONObject item=rows.optJSONObject(i);
      if(item==null)continue;
      String href=item.optString("url"),title=clean(item.optString("title"),120);
      if(title.isEmpty()||SearchSources.webUri(href)==null||links.containsKey(href))continue;
      if(text.length()>0)text.append('\n');
      text.append(title).append('.');
      String info=clean(item.optString("content"),210);
      if(!info.isEmpty())text.append(' ').append(info);
      String published=clean(item.optString("published_date",""),40);
      links.put(href,published.isEmpty()?title:published+" · "+title);
    }
    if(links.isEmpty())return message("확인할 수 있는 검색 결과가 없어요.");
    Result result=new Result(text.toString(),"Tavily 검색 · "+STAMP.format(fetched)+" 조회");
    links.forEach(result::link);
    return result;
  }

  static LocalDate requestDate(String date,LocalDate fallback){
    switch(date.trim()){
      case "":case "오늘":return fallback;
      case "내일":return fallback.plusDays(1);
      case "모레":return fallback.plusDays(2);
      default:
        try{return LocalDate.parse(date.trim());}
        catch(java.time.DateTimeException ex){throw new IllegalArgumentException("날짜를 다시 알려주세요.");}
    }
  }

  static String clean(String value,int limit){
    return LiveArchive.limit(value.replaceAll("<[^>]*>","").replaceAll("[\\p{Cc}\\p{Cf}]"," ").replaceAll(" +"," ").trim(),limit);
  }
}
