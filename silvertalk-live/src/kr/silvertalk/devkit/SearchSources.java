package kr.silvertalk.devkit;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Collects references split across a single answer's streaming messages. */
final class SearchSources {
  final Map<String,String> links=new LinkedHashMap<>();
  String suggestion="";
  private boolean open;

  boolean update(JSONObject turn){
    JSONObject metadata=turn.optJSONObject("groundingMetadata");
    boolean changed=false;
    if((turn.has("modelTurn")||metadata!=null)&&!open){
      changed=clear();
      open=true;
    }
    if(metadata!=null){
      JSONArray chunks=metadata.optJSONArray("groundingChunks");
      if(chunks!=null)for(int i=0;i<chunks.length();i++){
        JSONObject chunk=chunks.optJSONObject(i);
        JSONObject web=chunk==null?null:chunk.optJSONObject("web");
        if(web==null)continue;
        String address=web.optString("uri");
        URI uri=webUri(address);
        if(uri==null||links.containsKey(address))continue;
        String title=web.optString("title").trim();
        links.put(address,title.isEmpty()?uri.getHost():title);
        changed=true;
      }
      JSONObject entry=metadata.optJSONObject("searchEntryPoint");
      String html=entry==null?"":entry.optString("renderedContent");
      if(!html.trim().isEmpty()&&!html.equals(suggestion)){
        suggestion=html;
        changed=true;
      }
    }
    if(turn.optBoolean("turnComplete"))open=false;
    return changed;
  }

  boolean clear(){
    boolean changed=!links.isEmpty()||!suggestion.isEmpty();
    links.clear();
    suggestion="";
    open=false;
    return changed;
  }

  static URI webUri(String value){
    try{
      URI uri=new URI(value);
      String scheme=uri.getScheme();
      return ("https".equalsIgnoreCase(scheme)||"http".equalsIgnoreCase(scheme))
          &&uri.getHost()!=null&&uri.getUserInfo()==null?uri:null;
    }catch(java.net.URISyntaxException ex){return null;}
  }
}
