package kr.silvertalk.devkit;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Map;

/** Displays only links and search suggestions supplied with the current answer. */
final class SearchSourceView extends LinearLayout {
  private final HorizontalScrollView strip;
  private final LinearLayout row;
  private WebView suggestions;
  private String displayedHtml="";

  SearchSourceView(Context context){
    super(context);
    setOrientation(VERTICAL);
    strip=new HorizontalScrollView(context);
    strip.setHorizontalScrollBarEnabled(false);
    row=new LinearLayout(context);
    row.setGravity(android.view.Gravity.CENTER_VERTICAL);
    strip.addView(row);
    addView(strip,new LayoutParams(-1,-2));
    setVisibility(GONE);
  }

  void showSources(SearchSources sources){
    setVisibility(sources.links.isEmpty()&&sources.suggestion.isEmpty()?GONE:VISIBLE);
    strip.setVisibility(sources.links.isEmpty()?GONE:VISIBLE);
    int scroll=strip.getScrollX();
    row.removeAllViews();
    TextView label=linkLabel("출처");
    label.setTextColor(0xffacbcd0);
    row.addView(label);
    for(Map.Entry<String,String> item:sources.links.entrySet()){
      TextView link=linkLabel(item.getValue());
      link.setMaxWidth(dp(200));
      link.setSingleLine();
      link.setEllipsize(TextUtils.TruncateAt.END);
      link.setMinimumHeight(dp(48));
      link.setGravity(android.view.Gravity.CENTER_VERTICAL);
      link.setContentDescription("검색 출처 "+item.getValue());
      String address=item.getKey();
      link.setOnClickListener(view->open(address));
      row.addView(link);
    }
    if(scroll!=0)strip.post(()->strip.scrollTo(scroll,0));
    if(sources.suggestion.equals(displayedHtml))return;
    displayedHtml=sources.suggestion;
    if(displayedHtml.isEmpty()){
      destroySuggestions();
      return;
    }
    try{
      if(suggestions==null)createSuggestions();
      suggestions.loadDataWithBaseURL("https://www.google.com/",displayedHtml,"text/html","UTF-8",null);
    }catch(RuntimeException ex){
      // Keep native source links and voice usable when the device has no WebView provider.
      destroySuggestions();
    }
  }

  private TextView linkLabel(String title){
    TextView link=new TextView(getContext());
    link.setText(title);
    link.setTextColor(0xffacecff);
    link.setTextSize(16);
    link.setPadding(dp(8),0,dp(8),0);
    return link;
  }

  private void createSuggestions(){
    suggestions=new WebView(getContext());
    suggestions.setBackgroundColor(android.graphics.Color.TRANSPARENT);
    suggestions.getSettings().setJavaScriptEnabled(false);
    suggestions.getSettings().setAllowFileAccess(false);
    suggestions.getSettings().setAllowContentAccess(false);
    suggestions.getSettings().setBlockNetworkLoads(true);
    suggestions.setWebViewClient(new WebViewClient(){
      @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
        if(request.isForMainFrame()&&request.hasGesture())open(request.getUrl().toString());
        return true;
      }
    });
    addView(suggestions,new LayoutParams(-1,dp(60)));
  }

  private void open(String address){
    if(SearchSources.webUri(address)==null)return;
    try{
      getContext().startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address))
          .addCategory(Intent.CATEGORY_BROWSABLE));
    }catch(ActivityNotFoundException ex){
      Toast.makeText(getContext(),"링크를 열 브라우저를 찾지 못했어요.",Toast.LENGTH_SHORT).show();
    }
  }

  void destroySuggestions(){
    if(suggestions==null)return;
    View old=suggestions;
    removeView(old);
    suggestions.destroy();
    suggestions=null;
  }

  private int dp(int units){return Math.round(units*getResources().getDisplayMetrics().density);}
}
