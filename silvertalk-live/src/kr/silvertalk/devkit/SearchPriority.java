package kr.silvertalk.devkit;

public final class SearchPriority {
  public static final String DEFAULT="google,tavily,news";
  public static final String[] IDS=DEFAULT.split(",");
  public static final String[] LABELS={"Google 검색","Tavily 웹 검색","연합뉴스 RSS"};

  private SearchPriority(){}

  public static boolean valid(String order){
    if(order==null)return false;
    String[] proposed=order.split(",",-1);
    if(proposed.length!=IDS.length)return false;
    java.util.List<String> entries=java.util.Arrays.asList(proposed);
    for(String id:IDS)if(!entries.contains(id))return false;
    return true;
  }
}
