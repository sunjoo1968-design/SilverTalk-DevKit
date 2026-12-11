package kr.silvertalk.devkit.guardian;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.InputStream;
import java.text.DateFormat;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import kr.silvertalk.devkit.RemoteWire;
import org.json.JSONObject;

public final class RemoteActivity extends Activity {
  private static final int[] CODES={2,1,5,3};
  private static final String[] SERVICES={"Gemini 앱","Sesame","Gemini Live","ChatGPT"};
  private static final String[] MODELS={"Gemini 4 Live","Gemini 3.8 Live"};
  private static final String[] DIRECTIONS={"자동","세로","가로"};
  private static final String[] ONLINE_SERVICES={"google","tavily","news","weather","fx","calendarRead","calendarWrite","calendarVoice"};
  private static final String[] ONLINE_LABELS={"Google 검색","Tavily 웹 검색","연합뉴스 RSS","기상청 날씨","한국수출입은행 환율",
      "Google 캘린더 조회","Google 캘린더 등록·변경","일정 음성 알림"};
  private static final int SCAN_QR=41, OPEN_QR=42;
  private final ExecutorService worker=Executors.newSingleThreadExecutor();
  private RemoteWire.Credentials credentials;
  private LinearLayout page;
  private TextView state;
  private EditText pairAddress,pairCode;

  @Override protected void onCreate(Bundle saved){
    super.onCreate(saved);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    getWindow().setStatusBarColor(0xff0b1524);
    credentials=new RemoteWire.Credentials(this);
    try{if(credentials.read().has("token"))refresh();else pair();}
    catch(Exception ex){pair();}
  }

  @Override protected void onDestroy(){worker.shutdown();super.onDestroy();}

  private void page(){
    pairAddress=pairCode=null;
    page=form();page.setBackgroundColor(0xff0b1524);
    ScrollView scroll=new ScrollView(this);scroll.addView(page);
    scroll.setOnApplyWindowInsetsListener((view,insets)->{
      view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
          insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
    });
    setContentView(scroll);
    label(page,"부모님 기기 원격 관리",24);
    String version="";
    try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
    catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
    label(page,"SunjooAn · "+version,13);
    state=label(page,"",15);
  }

  private void pair(){
    page();
    state.setText("부모님 폰의 QR을 스캔하거나 받은 QR 이미지를 여세요.");
    if(getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA))
      button(page,"카메라로 QR 스캔",()->startActivityForResult(new Intent(this,PairScanActivity.class),SCAN_QR));
    button(page,"받은 QR 이미지 열기",()->{
      Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
      try{startActivityForResult(pick,OPEN_QR);}
      catch(android.content.ActivityNotFoundException failure){state.setText("이미지를 열 수 있는 앱이 없어요.");}
    });
    EditText address=field("중계 서버 HTTPS 주소",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI,240);
    address.setText(RemoteWire.defaultAddress());
    EditText code=field("일회용 연결 코드",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,100);
    pairAddress=address;
    pairCode=code;
    button(page,"기기 연결",()->{
      final String url;
      try{url=RemoteWire.httpsAddress(address.getText().toString());}
      catch(IllegalArgumentException ex){state.setText("올바른 HTTPS 서버 주소를 입력해 주세요.");return;}
      String token=code.getText().toString().trim();
      run(()->{
        JSONObject linked=RemoteWire.request(url,"/v1/link",token,new JSONObject());
        credentials.save(url,linked.getString("guardianToken"));
        return ask("/v1/status",new JSONObject());
      },this::dashboard);
    });
  }

  @Override protected void onActivityResult(int request,int result,Intent data){
    super.onActivityResult(request,result,data);
    if(result!=RESULT_OK||data==null||pairAddress==null)return;
    if(request==SCAN_QR)fillPair(data.getStringExtra(PairScanActivity.RESULT));
    if(request==OPEN_QR&&data.getData()!=null){
      Uri image=data.getData();
      EditText target=pairAddress;
      state.setText("QR 이미지를 읽는 중…");
      worker.execute(()->{
        String text=null;
        try{text=readImage(image);}
        catch(Exception ignored){}
        String raw=text;
        runOnUiThread(()->{
          if(!isFinishing()&&!isDestroyed()&&pairAddress==target)fillPair(raw);
        });
      });
    }
  }

  private String readImage(Uri uri)throws Exception{
    BitmapFactory.Options options=new BitmapFactory.Options();
    options.inJustDecodeBounds=true;
    try(InputStream stream=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(stream,null,options);}
    if(options.outWidth<1||options.outHeight<1)throw new java.io.IOException("Image unavailable");
    options.inSampleSize=1;
    while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>1600)options.inSampleSize*=2;
    options.inJustDecodeBounds=false;
    try(InputStream stream=getContentResolver().openInputStream(uri)){
      Bitmap image=BitmapFactory.decodeStream(stream,null,options);
      if(image==null)throw new java.io.IOException("Image unavailable");
      try{return PairQr.read(image);}
      finally{image.recycle();}
    }
  }

  private void fillPair(String raw){
    try{
      if(raw==null)throw new IllegalArgumentException();
      PairQr pair=PairQr.parse(raw);
      pairAddress.setText(pair.url);
      pairCode.setText(pair.code);
      state.setText("QR을 읽었어요. 서버 주소를 확인하고 ‘기기 연결’을 누르세요.");
    }catch(Exception failure){
      state.setText("실버톡 연결 QR을 읽지 못했어요. QR이 선명한 원본 이미지로 다시 시도해 주세요.");
    }
  }

  private void refresh(){
    if(page==null)page();
    run(()->ask("/v1/status",new JSONObject()),this::dashboard);
  }

  private void dashboard(JSONObject status){
    page();
    JSONObject snapshot=status.optJSONObject("snapshot");
    long last=status.optLong("lastSeen");
    String seen=last==0?"아직 접속 기록 없음":DateFormat.getDateTimeInstance().format(new Date(last*1000));
    state.setText((status.optBoolean("online")?"온라인":"오프라인 · 마지막으로 받은 상태")+"\n마지막 접속 "+seen);
    button(page,"새로고침",this::refresh);
    String change=status.optString("commandState");
    if(!change.isEmpty()){
      String text;
      switch(change){
        case "pending": text="부모님 기기에서 처리 대기";break;
        case "applied": text="기기에 반영됨";break;
        case "expired": text="연결하지 못해 만료됨";break;
        default: text="변경 실패 "+status.optString("commandResult");
      }
      label(page,"최근 설정 변경 · "+text,16);
    }
    if(snapshot!=null&&snapshot.has("version")){
      label(page,"부모님 Live "+snapshot.optString("version")+"\n"+snapshot.optString("board")+
          " · "+(snapshot.optBoolean("connected")?(snapshot.optBoolean("usb")?"USB 연결":"Wi-Fi 연결"):"연결 끊김")+
          "\n박스 제어 "+yes(snapshot,"accessibility")+" · 연결 유지 "+yes(snapshot,"foreground")+
          "\n절전 제외 "+yes(snapshot,"batteryUnrestricted"),16);
      String problem=snapshot.optString("recentError");
      if(!problem.isEmpty())label(page,"최근 오류 · "+problem,15);
      if(snapshot.optBoolean("quotaPaused"))label(page,"Gemini 사용량 한도로 중단됨",15);
      button(page,"A/B 서비스 배정 변경",()->assignment(snapshot));
      button(page,"Gemini Live 모델 변경",()->model(snapshot));
      button(page,"화면 설정 변경",()->screen(snapshot));
      button(page,"박스 다시 연결",()->settings("박스 연결을 다시 시도할까요?",form(),"reconnect",JSONObject::new));
      if(snapshot.has("searchOrder")){
        button(page,"서비스 사용 · 검색 순위",()->services(snapshot));
        button(page,"기본 날씨 지역 · 기상청 격자",()->region(snapshot));
        button(page,"사용량 · API 키 등록 상태",()->usage(snapshot));
        button(page,"캘린더 연결 · 음성 알림",()->calendar(snapshot));
        button(page,"대화 기록 · 기억 설정",()->memory(snapshot));
        button(page,"박스 IP 변경",()->boxIp(snapshot));
      }else label(page,"추가 설정을 쓰려면 부모님 Live와 NAS 중계 파일을 업데이트해 주세요.",14);
    }
    button(page,"이 휴대전화의 연결 삭제",()->new AlertDialog.Builder(this).setTitle("이 휴대전화 연결을 삭제할까요?")
        .setMessage("서버 연결을 철회하려면 부모님 기기에서 원격 연결 해제를 선택하세요.")
        .setNegativeButton("취소",null).setPositiveButton("삭제",(d,i)->{credentials.clear();pair();}).show());
  }

  private void services(JSONObject snapshot){
    LinearLayout view=form();
    CheckBox[] enabled=new CheckBox[ONLINE_SERVICES.length];
    for(int i=0;i<enabled.length;i++)enabled[i]=check(view,ONLINE_LABELS[i],snapshot.optBoolean("service."+ONLINE_SERVICES[i],true));
    SearchOrderForm priority=new SearchOrderForm(this,view,snapshot.optString("searchOrder"));
    settings("서비스 사용 · 검색 순위",view,"services",()->{
      JSONObject values=new JSONObject().put("searchOrder",priority.order());
      for(int i=0;i<enabled.length;i++)values.put(ONLINE_SERVICES[i],enabled[i].isChecked());
      return values;
    });
  }

  private void usage(JSONObject snapshot){
    long tokens=snapshot.optLong("tokens",-1);
    String count=tokens<0?"사용량 집계 대기":"최근 응답 "+tokens+"토큰";
    new AlertDialog.Builder(this).setTitle("사용량 · API 키 등록 상태")
        .setMessage(count+(snapshot.optBoolean("quotaPaused")?" · 한도 도달":"")
            +"\nGemini "+registered(snapshot,"geminiKey")+" · 기상청 "+registered(snapshot,"weatherKey")
            +"\n환율 "+registered(snapshot,"exchangeKey")+" · Tavily "+registered(snapshot,"tavilyKey")
            +"\n전체 사용량과 결제 상태는 각 서비스에서 확인해 주세요.")
        .setPositiveButton("닫기",null).show();
  }

  private void calendar(JSONObject snapshot){
    LinearLayout view=form();
    org.json.JSONArray choices=snapshot.optJSONArray("calendarChoices");
    if(choices==null){
      new AlertDialog.Builder(this).setTitle("캘린더 연결")
          .setMessage("이름을 표시하려면 부모님 Live와 NAS 중계를 업데이트하고 새로고침해 주세요.")
          .setPositiveButton("닫기",null).show();
      return;
    }
    java.util.ArrayList<Long> ids=new java.util.ArrayList<>();
    java.util.ArrayList<String> labels=new java.util.ArrayList<>();
    ids.add(0L);
    labels.add("연결하지 않음");
    long current=snapshot.optLong("calendarId");
    int selected=0;
    for(int i=0;i<choices.length();i++){
      JSONObject entry=choices.optJSONObject(i);
      if(entry==null)continue;
      long id=entry.optLong("id");
      String name=entry.optString("name");
      if(id<=0||name.isEmpty()||ids.contains(id))continue;
      if(id==current)selected=ids.size();
      ids.add(id);
      labels.add(name);
    }
    if(current>0&&selected==0){
      selected=ids.size();
      ids.add(current);
      labels.add("현재 캘린더 · 이름을 확인할 수 없음");
    }
    label(view,"캘린더 권한 · 읽기 "+yes(snapshot,"canReadCalendar")+" · 쓰기 "+yes(snapshot,"canWriteCalendar"),14);
    Spinner list=select(view,"사용할 캘린더",labels.toArray(new String[0]),selected);
    CheckBox remind=check(view,"일정 알림을 음성으로 읽기",snapshot.optBoolean("calendarReminder"));
    settings("캘린더 연결",view,"calendar",()->{
      long id=ids.get(list.getSelectedItemPosition());
      return new JSONObject().put("calendarId",id).put("calendarVoice",id>0&&remind.isChecked());
    });
  }

  private void memory(JSONObject snapshot){
    LinearLayout view=form();
    CheckBox history=check(view,"부모님 기기에 질문과 답변 저장",snapshot.optBoolean("history"));
    CheckBox resume=check(view,"한도 후 최근 대화 이어가기",snapshot.optBoolean("resume"));
    resume.setEnabled(history.isChecked());
    history.setOnCheckedChangeListener((button,on)->{resume.setEnabled(on);if(!on)resume.setChecked(false);});
    CheckBox use=check(view,"기기에 저장된 기억 메모 사용",snapshot.optBoolean("useMemory"));
    button(view,"저장된 대화 전체 삭제",()->settings("부모님 기기의 모든 대화 기록을 삭제할까요?",form(),"clearHistory",JSONObject::new));
    settings("대화 기록 · 기억 설정",view,"memory",()->new JSONObject().put("history",history.isChecked())
        .put("resume",resume.isChecked()).put("useMemory",use.isChecked()));
  }

  private void region(JSONObject snapshot){
    LinearLayout view=form();
    EditText region=field(view,"기본 지역",InputType.TYPE_CLASS_TEXT,60);
    region.setText(snapshot.optString("region"));
    EditText x=field(view,"선택 · 기상청 격자 X",InputType.TYPE_CLASS_NUMBER,3);
    EditText y=field(view,"선택 · 기상청 격자 Y",InputType.TYPE_CLASS_NUMBER,3);
    if(snapshot.optInt("weatherX")>0)x.setText(Integer.toString(snapshot.optInt("weatherX")));
    if(snapshot.optInt("weatherY")>0)y.setText(Integer.toString(snapshot.optInt("weatherY")));
    settings("기본 날씨 지역",view,"region",()->new JSONObject().put("region",region.getText().toString().trim())
        .put("weatherX",x.length()==0?0:Integer.parseInt(x.getText().toString()))
        .put("weatherY",y.length()==0?0:Integer.parseInt(y.getText().toString())));
  }

  private void boxIp(JSONObject snapshot){
    LinearLayout view=form();
    EditText ip=field(view,"박스의 IPv4 주소",InputType.TYPE_CLASS_PHONE,15);
    ip.setText(snapshot.optString("ip"));
    settings("박스 IP 변경",view,"ip",()->new JSONObject().put("ip",ip.getText().toString().trim()));
  }

  private static String registered(JSONObject snapshot,String key){return snapshot.optBoolean(key)?"등록됨":"미등록";}

  private void assignment(JSONObject snapshot){
    LinearLayout view=form();
    Spinner a=select(view,"A",SERVICES,position(snapshot.optInt("a")));
    Spinner b=select(view,"B",SERVICES,position(snapshot.optInt("b")));
    settings("A/B 서비스 배정",view,"assign",()->new JSONObject()
        .put("a",CODES[a.getSelectedItemPosition()]).put("b",CODES[b.getSelectedItemPosition()]));
  }

  private void model(JSONObject snapshot){
    LinearLayout view=form();
    Spinner choice=select(view,"모델",MODELS,snapshot.optInt("model"));
    settings("Gemini Live 모델",view,"model",()->new JSONObject().put("model",choice.getSelectedItemPosition()));
  }

  private void screen(JSONObject snapshot){
    LinearLayout view=form();
    Spinner direction=select(view,"화면 방향",DIRECTIONS,snapshot.optInt("orientation"));
    CheckBox awake=new CheckBox(this);awake.setText("Live 사용 중 화면을 켜 둔다");
    awake.setChecked(snapshot.optBoolean("awake",true));view.addView(awake);
    settings("화면 설정",view,"screen",()->new JSONObject().put("orientation",direction.getSelectedItemPosition())
        .put("awake",awake.isChecked()));
  }

  private void settings(String title,LinearLayout view,String kind,Request values){
    ScrollView scroll=new ScrollView(this);scroll.addView(view);
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("취소",null)
        .setPositiveButton("변경 요청",null).create();
    dialog.setOnShowListener(shown->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
          try{
            JSONObject data=new JSONObject().put("id",UUID.randomUUID().toString()).put("kind",kind).put("values",values.get());
            dialog.dismiss();
            run(()->{ask("/v1/command",data);return ask("/v1/status",new JSONObject());},this::dashboard);
          }catch(Exception ex){
            android.widget.Toast.makeText(this,ex instanceof IllegalArgumentException?ex.getMessage():"설정 값을 확인해 주세요.",
                android.widget.Toast.LENGTH_SHORT).show();
          }
        }));
    dialog.show();
  }

  private interface Request { JSONObject get()throws Exception; }
  private void run(Request request,java.util.function.Consumer<JSONObject> done){
    state.setText("연결 중…");
    worker.execute(()->{
      try{
        JSONObject result=request.get();
        runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())done.accept(result);});
      }catch(Exception ex){
        runOnUiThread(()->{
          if(isFinishing()||isDestroyed())return;
          state.setText(RemoteWire.failureMessage(ex));
          if(page.getChildCount()<=3){button(page,"다시 확인",this::refresh);button(page,"다시 연결",this::pair);}
        });
      }
    });
  }

  private JSONObject ask(String path,JSONObject data)throws Exception{
    JSONObject auth=credentials.read();
    return RemoteWire.request(auth.getString("url"),path,auth.getString("token"),data);
  }

  private static String yes(JSONObject data,String key){return data.optBoolean(key)?"켜짐":"꺼짐";}
  private static int position(int code){for(int i=0;i<CODES.length;i++)if(CODES[i]==code)return i;return 0;}
  private LinearLayout form(){
    LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
    int padding=Math.round(18*getResources().getDisplayMetrics().density);
    layout.setPadding(padding,padding,padding,padding);return layout;
  }
  private TextView label(LinearLayout form,String text,int size){
    TextView view=new TextView(this);view.setText(text);view.setTextColor(Color.WHITE);view.setTextSize(size);
    view.setPadding(0,6,0,8);form.addView(view);return view;
  }
  private Button button(LinearLayout form,String text,Runnable action){
    Button view=new Button(this);view.setText(text);view.setAllCaps(false);view.setOnClickListener(v->action.run());form.addView(view);return view;
  }
  private EditText field(String hint,int type,int limit){
    return field(page,hint,type,limit);
  }
  private EditText field(LinearLayout form,String hint,int type,int limit){
    EditText edit=new EditText(this);edit.setHint(hint);edit.setInputType(type);edit.setSaveEnabled(false);
    edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});form.addView(edit);return edit;
  }
  private CheckBox check(LinearLayout form,String title,boolean enabled){
    CheckBox box=new CheckBox(this);box.setText(title);box.setChecked(enabled);form.addView(box);return box;
  }
  private Spinner select(LinearLayout view,String title,String[] names,int index){
    label(view,title,14);
    Spinner spinner=new Spinner(this);
    ArrayAdapter<String> options=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,names);
    options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    spinner.setAdapter(options);spinner.setSelection(Math.max(0,Math.min(index,names.length-1)));view.addView(spinner);return spinner;
  }
}
