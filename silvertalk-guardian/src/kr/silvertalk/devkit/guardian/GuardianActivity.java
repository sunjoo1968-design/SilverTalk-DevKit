package kr.silvertalk.devkit.guardian;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class GuardianActivity extends Activity {
  private static final Uri LIVE=Uri.parse("content://kr.silvertalk.devkit.live.guardian");
  private static final String STUDIO="https://aistudio.google.com/";
  private static final int INK=0xffeaf4ff, MUTED=0xffb8c7d9, MINT=0xff6ee6cf;
  private String token="";
  private LinearLayout page;
  private AlertDialog editor;
  private final ExecutorService operations=Executors.newSingleThreadExecutor();

  @Override protected void onCreate(Bundle saved){
    super.onCreate(saved);
    getWindow().setStatusBarColor(0xff0b1524);
    getWindow().setNavigationBarColor(0xff0b1524);
    getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
  }

  @Override protected void onDestroy(){operations.shutdown();super.onDestroy();}

  @Override protected void onStart(){
    super.onStart();
    if(token.isEmpty())login();
  }

  @Override protected void onStop(){
    token="";
    if(editor!=null)editor.dismiss();
    layout("SilverTalk 관리");
    super.onStop();
  }

  private void login(){
    layout("SilverTalk 관리");
    button(page,"다른 장소의 부모님 기기 관리",()->startActivity(new Intent(this,RemoteActivity.class)));
    Bundle hello=call("hello",new Bundle());
    if(hello==null){
      text(page,"같은 갤럭시에 SilverTalk Live 시험판을 업데이트한 뒤 다시 연결하세요.",16,MUTED);
      button(page,"다시 연결",this::login);
      return;
    }
    boolean registered=hello.getBoolean("hasPin");
    text(page,registered?"보호자 PIN":"보호자 PIN 설정",19,MINT);
    text(page,registered?"기존 PIN을 입력하세요.":"자녀만 알 수 있는 숫자 4~8자리를 정하세요.",15,MUTED);
    EditText pin=pinField(page,"PIN");
    EditText repeat=registered?null:pinField(page,"PIN 확인");
    button(page,registered?"잠금 해제":"PIN 저장",()->{
      String value=pin.getText().toString();
      if(!value.matches("[0-9]{4,8}")){pin.setError("숫자 4~8자리를 입력하세요.");return;}
      if(repeat!=null&&!value.contentEquals(repeat.getText())){repeat.setError("같은 PIN을 입력하세요.");return;}
      Bundle data=new Bundle();data.putString("pin",value);
      Bundle granted=call("unlock",data);
      if(granted==null)return;
      token=granted.getString("token","");
      pin.setText("");
      if(repeat!=null)repeat.setText("");
      android.view.inputmethod.InputMethodManager keyboard=getSystemService(android.view.inputmethod.InputMethodManager.class);
      if(keyboard!=null)keyboard.hideSoftInputFromWindow(pin.getWindowToken(),0);
      menu();
    });
  }

  private void menu(){
    Bundle state=state();
    if(state==null)return;
    layout("SilverTalk 관리");
    button(page,"SilverTalk Live 앱 실행",()->openSystem(new Intent(Intent.ACTION_MAIN)
        .setClassName("kr.silvertalk.devkit.live","kr.silvertalk.devkit.LiveActivity")));
    text(page,state.getString("board","박스 연결 대기"),14,MINT);
    text(page,"서비스",16,MINT);
    button(page,"선택 스위치 A/B 배정",this::assignments);
    button(page,"Gemini Live 모델",this::models);
    button(page,"Gemini API 키",this::key);
    button(page,"날씨·환율·인터넷 검색 키",this::dataKeys);
    button(page,"서비스 사용 설정",this::services);
    button(page,"사용량 · 비용",this::usage);
    text(page,"대화",16,MINT);
    button(page,"대화 기록",this::history);
    button(page,"기억 관리 · 한도 후 이어가기",this::memory);
    button(page,"캘린더 연결 · 음성 알림",this::calendar);
    text(page,"기기",16,MINT);
    button(page,"박스 Wi-Fi 검색 및 연결",this::wifi);
    button(page,"박스 상태 · 접근성 · IP",this::board);
    button(page,"화면 방향 · 화면 켜기",this::screen);
    button(page,"보호자 PIN 변경",this::changePin);
    button(page,"부모님 기기의 원격 연결 설정",this::localRemote);
    button(page,"다른 장소의 부모님 기기 관리",()->startActivity(new Intent(this,RemoteActivity.class)));
    button(page,"잠그기",()->{token="";login();});
  }

  private void assignments(){
    Bundle state=state();if(state==null)return;
    int[] codes=state.getIntArray("services");
    String[] labels=state.getStringArray("serviceLabels");
    if(codes==null||labels==null||codes.length==0||codes.length!=labels.length)return;
    LinearLayout form=form();
    Spinner a=select(form,"스위치 A",labels,index(codes,state.getInt("a")));
    Spinner b=select(form,"스위치 B",labels,index(codes,state.getInt("b")));
    saveDialog("선택 스위치 A/B 배정",form,()->{
      Bundle data=new Bundle();
      data.putInt("a",codes[a.getSelectedItemPosition()]);data.putInt("b",codes[b.getSelectedItemPosition()]);
      return save("assign",data);
    });
  }

  private void models(){
    Bundle state=state();if(state==null)return;
    String[] options=state.getStringArray("modelLabels");
    if(options==null||options.length==0)return;
    LinearLayout form=form();
    Spinner model=select(form,"다음 대화에 적용",options,state.getInt("model"));
    text(form,"선택한 모델을 쓸 수 있는 무료 AI Studio 프로젝트 키를 등록하세요.",14,MUTED);
    saveDialog("Gemini Live 모델",form,()->{
      Bundle data=new Bundle();data.putInt("value",model.getSelectedItemPosition());return save("model",data);
    });
  }

  private void key(){
    Bundle state=state();if(state==null)return;
    LinearLayout form=form();
    text(form,state.getBoolean("key")?"API 키 등록됨":"API 키를 등록하면 음성 대화를 할 수 있어요.",14,MINT);
    EditText key=edit(form,"새 API 키",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,100);
    CheckBox free=check(form,"결제가 연결되지 않은 무료 프로젝트의 키입니다.",false);
    button(form,"AI Studio API 키 열기",()->open(STUDIO+"api-keys"));
    saveDialog("Gemini API 키",form,()->{
      Bundle data=new Bundle();data.putString("key",key.getText().toString());data.putBoolean("free",free.isChecked());
      if(!save("key",data))return false;
      key.setText("");return true;
    });
  }

  private void usage(){
    Bundle state=state();if(state==null)return;
    long tokens=state.getLong("tokens",-1);
    String count=tokens<0?"사용량 집계 대기":"최근 응답 "+tokens+"토큰";
    String quota=state.getBoolean("quota")?"\n사용량 한도에서 중단됨":"";
    show(new AlertDialog.Builder(this).setTitle("사용량 · 비용")
        .setMessage(count+" · 무료 등급 기준 0원"+quota+"\n전체 한도와 실제 결제는 AI Studio에서 확인하세요.")
        .setNeutralButton("사용량",(d,i)->open(STUDIO+"usage"))
        .setNegativeButton("결제",(d,i)->open(STUDIO+"billing")).setPositiveButton("닫기",null).create());
  }

  private void dataKeys(){
    Bundle state=state();if(state==null)return;
    LinearLayout form=form();
    int secret=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD;
    text(form,"등록된 키는 빈칸으로 두면 유지됩니다. 연합뉴스 최신 RSS는 별도 키가 없어요.",14,MUTED);
    EditText weather=edit(form,state.getBoolean("weatherKey")?"기상청 키 등록됨":"기상청 무료 API 키",secret,160);
    EditText exchange=edit(form,state.getBoolean("exchangeKey")?"환율 키 등록됨":"한국수출입은행 무료 API 키",secret,120);
    EditText tavily=edit(form,state.getBoolean("tavilyKey")?"Tavily 키 등록됨":"Tavily 무료 API 키",secret,185);
    CheckBox free=check(form,"결제가 연결되지 않은 Tavily 무료 키입니다.",false);
    CheckBox remove=state.getBoolean("tavilyKey")?check(form,"기기에서 Tavily 키 삭제",false):null;
    text(form,"날씨 기본 지역 · 서울, 부산 등. 다른 시·군·구는 기상청 예보 격자 X/Y를 함께 입력하세요.",14,MUTED);
    EditText region=edit(form,"기본 지역",InputType.TYPE_CLASS_TEXT,60);
    region.setText(state.getString("region",""));
    EditText x=edit(form,"선택 · 기상청 격자 X",InputType.TYPE_CLASS_NUMBER,3);
    EditText y=edit(form,"선택 · 기상청 격자 Y",InputType.TYPE_CLASS_NUMBER,3);
    if(state.getInt("weatherX")>0)x.setText(Integer.toString(state.getInt("weatherX")));
    if(state.getInt("weatherY")>0)y.setText(Integer.toString(state.getInt("weatherY")));
    saveDialog("국내 데이터 · 인터넷 검색",form,()->{
      if(remove!=null&&remove.isChecked()&&tavily.length()>0){tavily.setError("키를 바꾸거나 삭제하는 방법 중 하나만 선택하세요.");return false;}
      Bundle data=new Bundle();
      data.putString("weather",weather.getText().toString());data.putString("exchange",exchange.getText().toString());
      data.putString("tavily",tavily.getText().toString());data.putBoolean("tavilyFree",free.isChecked());
      data.putBoolean("removeTavily",remove!=null&&remove.isChecked());data.putString("region",region.getText().toString());
      data.putInt("weatherX",x.length()==0?0:Integer.parseInt(x.getText().toString()));
      data.putInt("weatherY",y.length()==0?0:Integer.parseInt(y.getText().toString()));
      return save("dataKeys",data);
    });
  }

  private void calendar(){
    Bundle state=state();if(state==null)return;
    LinearLayout form=form();
    if(!state.getBoolean("calendarRead")||!state.getBoolean("calendarWrite")){
      text(form,state.getBoolean("calendarRead")?"조회만 허용됨 · 등록과 변경은 쓰기 권한이 필요해요.":"캘린더 읽기 권한이 필요해요.",14,MUTED);
      button(form,"갤럭시 캘린더 권한",()->{
        Intent permission=new Intent().setClassName("kr.silvertalk.devkit.live","kr.silvertalk.devkit.CalendarGrantActivity");
        try{startActivity(permission);}catch(ActivityNotFoundException ex){toast("SilverTalk Live 최신 버전을 설치해 주세요.");}
      });
    }
    ArrayList<String> entries=state.getStringArrayList("calendars");
    int size=entries==null?0:entries.size();
    long[] ids=new long[size+1];
    String[] names=new String[size+1];
    names[0]="연결하지 않음";
    int selected=0;
    for(int i=0;i<size;i++){
      String[] choice=entries.get(i).split("\\t",2);
      ids[i+1]=Long.parseLong(choice[0]);
      names[i+1]=choice[1];
      if(ids[i+1]==state.getLong("calendarId"))selected=i+1;
    }
    Spinner list=select(form,"사용할 Google 캘린더",names,selected);
    CheckBox remind=check(form,"일정 알림을 음성으로 읽기",state.getBoolean("calendarVoice"));
    button(form,"정확한 일정 알림 권한",()->{
      if(android.os.Build.VERSION.SDK_INT>=31)openSystem(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
          Uri.parse("package:kr.silvertalk.devkit.live")));
    });
    saveDialog("캘린더 연결",form,()->{
      long id=ids[list.getSelectedItemPosition()];
      Bundle data=new Bundle();data.putLong("calendarId",id);data.putBoolean("calendarVoice",id>0&&remind.isChecked());
      return save("calendar",data);
    });
  }

  private void services(){
    Bundle state=state();if(state==null)return;
    String[] names=state.getStringArray("usageServiceIds"),labels=state.getStringArray("usageServiceLabels");
    if(names==null||labels==null||names.length!=labels.length){toast("SilverTalk Live 최신 버전을 설치해 주세요.");return;}
    LinearLayout form=form();
    text(form,"꺼도 등록된 키는 기기에 보관됩니다.",14,MUTED);
    CheckBox[] switches=new CheckBox[names.length];
    for(int i=0;i<names.length;i++)switches[i]=check(form,labels[i],state.getBoolean("service."+names[i],true));
    SearchOrderForm order=new SearchOrderForm(this,form,state.getString("searchOrder",""));
    saveDialog("서비스 사용 설정",form,()->{
      Bundle choice=new Bundle();
      for(int i=0;i<names.length;i++)choice.putBoolean(names[i],switches[i].isChecked());
      try{choice.putString("searchOrder",order.order());}
      catch(IllegalArgumentException failure){toast(failure.getMessage());return false;}
      return save("services",choice);
    });
  }

  private void history(){
    Bundle data=call("history",new Bundle());if(data==null)return;
    LinearLayout form=form();
    String text=data.getString("history","");
    text(form,text.isEmpty()?"저장된 대화가 없어요. 기억 관리에서 기록을 켤 수 있어요.":text,16,INK);
    show(new AlertDialog.Builder(this).setTitle("대화 기록 · 최근 30개").setView(scroll(form))
        .setPositiveButton("닫기",null).setNegativeButton(text.isEmpty()?null:"전체 삭제",(d,i)->confirmClear()).create());
  }

  private void confirmClear(){
    show(new AlertDialog.Builder(this).setTitle("대화 기록을 모두 삭제할까요?")
        .setMessage("이 기기의 질문·답변과 한도로 중단된 질문을 지웁니다.")
        .setNegativeButton("취소",null).setPositiveButton("삭제",(d,i)->save("clearHistory",new Bundle())).create());
  }

  private void memory(){
    Bundle state=state();if(state==null)return;
    LinearLayout form=form();
    text(form,"기기 내 기록과 Gemini에 보낼 내용을 정할 수 있습니다.",14,MUTED);
    CheckBox history=check(form,"이 기기에 질문과 답변 저장",state.getBoolean("history"));
    CheckBox resume=check(form,"한도 후 이어가기 · 최근 두 대화와 중단된 질문을 Gemini에 보내기",state.getBoolean("resume"));
    resume.setEnabled(history.isChecked());
    history.setOnCheckedChangeListener((view,on)->{resume.setEnabled(on);if(!on)resume.setChecked(false);});
    CheckBox useMemory=check(form,"아래 기억 메모를 새 대화 시작 시 Gemini에 보내기",state.getBoolean("useMemory"));
    EditText memory=edit(form,"예: 천천히 말하고 존댓말 사용",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE,1200);
    memory.setText(state.getString("memory",""));
    memory.setMinLines(3);
    saveDialog("기억 관리",form,()->{
      Bundle data=new Bundle();
      data.putBoolean("history",history.isChecked());data.putBoolean("resume",resume.isChecked());
      data.putBoolean("useMemory",useMemory.isChecked());data.putString("memory",memory.getText().toString());
      return save("memory",data);
    });
  }

  private void wifi(){
    Bundle state=state();if(state==null)return;
    LinearLayout form=form();
    TextView status=text(form,"",14,MINT);
    String[] noNetworks={"검색된 Wi-Fi 없음"};
    Spinner networks=select(form,"Wi-Fi 네트워크",noNetworks,0);
    EditText password=edit(form,"Wi-Fi 비밀번호",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,64);
    Runnable refresh=()->{
      Bundle latest=state();if(latest==null)return;
      status.setText(latest.getBoolean("usb")?latest.getString("scanStatus","")+"\n"+latest.getString("configStatus","")
          :"박스를 USB에 연결하고 USB 사용을 허용하세요.");
      ArrayList<String> rows=latest.getStringArrayList("networks");
      String old=networks.getItemAtPosition(networks.getSelectedItemPosition())==null?"":networks.getSelectedItem().toString();
      String[] names=rows==null||rows.isEmpty()?noNetworks:rows.toArray(new String[0]);
      networks.setEnabled(names!=noNetworks);
      populate(networks,names,rows==null?0:Math.max(0,rows.indexOf(old)));
    };
    button(form,"USB 사용 허용",()->{call("usb",new Bundle());refresh.run();});
    button(form,"Wi-Fi 검색",()->{call("scan",new Bundle());refresh.run();});
    button(form,"검색 결과 새로고침",refresh);
    refresh.run();
    saveDialog("박스 Wi-Fi",form,()->{
      if(!networks.isEnabled()){toast("Wi-Fi를 검색하고 목록에서 선택하세요.");return false;}
      Bundle data=new Bundle();data.putString("ssid",networks.getSelectedItem().toString());
      data.putString("password",password.getText().toString());
      if(call("wifi",data)==null)return false;
      password.setText("");toast("박스에 연결 요청을 보냈어요.");return true;
    });
  }

  private void board(){
    Bundle state=state();if(state==null)return;
    LinearLayout form=form();
    text(form,state.getString("board","박스 연결 대기"),16,MINT);
    text(form,(state.getBoolean("controllerRunning")?"박스 제어 켜짐":"박스 제어 꺼짐")+" · "+
        (state.getBoolean("foreground")?"연결 유지 실행 중":"연결 유지 미실행")+"\n"+
        (state.getBoolean("batteryUnrestricted")?"배터리 최적화 제외됨":"Android 배터리 최적화 적용 중"),14,MUTED);
    int slot=state.getInt("slot");
    if(slot==1||slot==2)text(form,"현재 스위치 위치 "+(slot==1?"A":"B"),14,MUTED);
    button(form,"접근성 설정",()->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
    button(form,"Live 앱 배터리 설정",()->openSystem(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:kr.silvertalk.devkit.live"))));
    text(form,"접근성에서 ‘SilverTalk Live 박스 제어’를 켜세요.",14,MUTED);
    EditText ip=edit(form,"박스 IPv4 주소",InputType.TYPE_CLASS_PHONE,15);
    ip.setText(state.getString("ip",""));
    saveDialog("박스 상태",form,()->{Bundle data=new Bundle();data.putString("ip",ip.getText().toString());return save("ip",data);});
  }

  private void screen(){
    Bundle state=state();if(state==null)return;
    LinearLayout form=form();
    Spinner direction=select(form,"화면 방향",new String[]{"자동","세로","가로"},state.getInt("orientation"));
    CheckBox awake=check(form,"Live 화면을 켜 둡니다.",state.getBoolean("awake",true));
    saveDialog("화면 방향 · 화면 켜기",form,()->{
      Bundle data=new Bundle();data.putInt("orientation",direction.getSelectedItemPosition());data.putBoolean("awake",awake.isChecked());
      return save("screen",data);
    });
  }

  private void changePin(){
    LinearLayout form=form();
    EditText pin=pinField(form,"새 PIN (숫자 4~8자리)");
    EditText repeat=pinField(form,"새 PIN 확인");
    saveDialog("보호자 PIN 변경",form,()->{
      if(!pin.getText().toString().contentEquals(repeat.getText())){repeat.setError("같은 PIN을 입력하세요.");return false;}
      Bundle data=new Bundle();data.putString("pin",pin.getText().toString());return save("pin",data);
    });
  }

  private void localRemote(){
    Bundle state=state();if(state==null)return;
    LinearLayout form=form();
    if(state.getBoolean("remoteEnabled")){
      String url=state.getString("remoteUrl","");
      text(form,url,15,INK);
      text(form,state.getBoolean("remoteLinked")?"자녀 기기 연결됨":"자녀 연결 대기",14,MINT);
      long last=state.getLong("remoteLast");
      if(last>0)text(form,"최근 통신 "+java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(last)),14,MUTED);
      String error=state.getString("remoteError","");
      if(!error.isEmpty())text(form,error,14,INK);
      button(form,"자녀 연결 코드 다시 발급",()->remoteAction("remotePair",new Bundle()));
      button(form,"원격 연결 해제",()->new AlertDialog.Builder(this).setTitle("자녀의 원격 연결을 해제할까요?")
          .setNegativeButton("취소",null).setPositiveButton("해제",(d,i)->remoteAction("remoteRevoke",new Bundle())).show());
      show(new AlertDialog.Builder(this).setTitle("부모님 기기의 원격 연결").setView(scroll(form))
          .setPositiveButton("닫기",null).create());
      return;
    }
    text(form,"가족이 운영하는 SilverTalk 중계 서버를 등록합니다.",14,MUTED);
    EditText url=edit(form,"중계 서버 HTTPS 주소",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI,240);
    url.setText(kr.silvertalk.devkit.RemoteWire.defaultAddress());
    EditText setup=edit(form,"서버 설정 키",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,100);
    saveDialog("부모님 기기의 원격 연결",form,()->{
      Bundle data=new Bundle();data.putString("url",url.getText().toString());data.putString("setup",setup.getText().toString().trim());
      remoteAction("remoteSetup",data);
      return true;
    });
  }

  private void remoteAction(String method,Bundle data){
    String authorized=token;
    data.putString("token",authorized);
    toast("중계 서버에 연결하는 중이에요.");
    operations.execute(()->{
      Bundle response;
      try{response=getContentResolver().call(LIVE,method,null,data);}
      catch(RuntimeException ex){response=null;}
      Bundle received=response;
      runOnUiThread(()->{
        if(isFinishing()||isDestroyed()||!authorized.equals(token))return;
        if(received==null){toast("중계 서버에 연결하지 못했어요.");return;}
        if(received.getBoolean("locked")){token="";login();return;}
        if(received.containsKey("error")){toast(received.getString("error"));return;}
        if(editor!=null)editor.dismiss();
        String pair=received.getString("pair","");
        if(pair.isEmpty()){toast("원격 연결을 해제했어요.");return;}
        LinearLayout form=form();
        String url=received.getString("url","");
        text(form,"자녀의 관리 앱에서 QR을 스캔하세요. 떨어져 있으면 QR 이미지를 공유할 수 있어요. 코드는 15분 동안 한 번만 사용할 수 있어요.",15,MUTED);
        try{
          Bitmap qr=PairQr.create(url,pair);
          ImageView image=new ImageView(this);
          image.setImageBitmap(qr);
          image.setScaleType(ImageView.ScaleType.FIT_CENTER);
          image.setContentDescription("자녀 기기 연결 QR");
          int height=Math.round(240*getResources().getDisplayMetrics().density);
          form.addView(image,new LinearLayout.LayoutParams(-1,height));
          button(form,"QR 이미지 보내기",()->sharePairQr(qr));
        }catch(Exception ignored){
          text(form,"QR을 만들지 못했어요. 아래 주소와 코드로 연결할 수 있어요.",15,MUTED);
        }
        text(form,url,14,INK).setTextIsSelectable(true);
        text(form,pair,17,MINT).setTextIsSelectable(true);
        show(new AlertDialog.Builder(this).setTitle("자녀 기기 연결 코드").setView(scroll(form))
            .setPositiveButton("닫기",null).create());
      });
    });
  }

  private void sharePairQr(Bitmap qr){
    try{
      Uri image=PairImageProvider.store(this,qr);
      Intent share=new Intent(Intent.ACTION_SEND).setType("image/png");
      share.putExtra(Intent.EXTRA_STREAM,image);
      share.setClipData(ClipData.newRawUri("SilverTalk QR",image));
      share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      startActivity(Intent.createChooser(share,"자녀에게 연결 QR 보내기"));
    }catch(Exception failure){toast("QR 이미지를 공유할 수 없어요.");}
  }

  private Bundle state(){return call("settings",new Bundle());}
  private boolean save(String method,Bundle data){
    if(call(method,data)==null)return false;
    toast("저장했습니다.");return true;
  }

  private Bundle call(String method,Bundle request){
    request.putString("token",token);
    Bundle result;
    try{result=getContentResolver().call(LIVE,method,null,request);}
    catch(IllegalArgumentException|SecurityException ex){
      if(!method.equals("hello"))toast("SilverTalk Live 최신 시험판을 확인해 주세요.");
      return null;
    }
    if(result==null)return null;
    if(result.getBoolean("locked")){
      token="";
      if(editor!=null)editor.dismiss();
      login();
      toast("보호자 PIN을 다시 입력하세요.");
      return null;
    }
    String problem=result.getString("error","");
    if(!problem.isEmpty()){toast(problem);return null;}
    return result;
  }

  private void layout(String heading){
    page=form();page.setPadding(dp(22),dp(20),dp(22),dp(22));
    ScrollView screen=scroll(page);
    screen.setBackgroundColor(0xff0b1524);
    screen.setOnApplyWindowInsetsListener((view,insets)->{
      view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
          insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
    });
    setContentView(screen);
    text(page,heading,25,Color.WHITE).setTypeface(Typeface.DEFAULT_BOLD);
    String version="";
    try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
    catch(PackageManager.NameNotFoundException ignored){}
    text(page,"SunjooAn · "+version,13,MUTED);
  }

  private LinearLayout form(){
    LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
    layout.setPadding(dp(18),dp(8),dp(18),dp(8));return layout;
  }

  private ScrollView scroll(LinearLayout content){
    ScrollView scroll=new ScrollView(this);
    scroll.addView(content,new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
    return scroll;
  }

  private TextView text(LinearLayout parent,String value,int size,int color){
    TextView text=new TextView(this);text.setText(value);text.setTextSize(size);text.setTextColor(color);
    text.setPadding(0,dp(5),0,dp(5));parent.addView(text);return text;
  }

  private void button(LinearLayout parent,String label,Runnable click){
    Button button=new Button(this);button.setText(label);button.setAllCaps(false);
    button.setMinHeight(dp(48));button.setOnClickListener(view->click.run());
    parent.addView(button,new LinearLayout.LayoutParams(-1,-2));
  }

  private EditText edit(LinearLayout form,String hint,int kind,int limit){
    EditText input=new EditText(this);input.setHint(hint);input.setInputType(kind);
    input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
    input.setSaveEnabled(false);form.addView(input,new LinearLayout.LayoutParams(-1,-2));return input;
  }

  private EditText pinField(LinearLayout form,String label){
    return edit(form,label,InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD,8);
  }

  private CheckBox check(LinearLayout form,String label,boolean value){
    CheckBox check=new CheckBox(this);check.setText(label);check.setChecked(value);form.addView(check);return check;
  }

  private Spinner select(LinearLayout form,String label,String[] choices,int index){
    text(form,label,14,MUTED);Spinner spinner=new Spinner(this);
    spinner.setMinimumHeight(dp(45));form.addView(spinner,new LinearLayout.LayoutParams(-1,-2));
    populate(spinner,choices,index);return spinner;
  }

  private void populate(Spinner spinner,String[] choices,int index){
    ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,choices);
    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    spinner.setAdapter(adapter);spinner.setSelection(Math.max(0,Math.min(index,choices.length-1)));
  }

  private static int index(int[] values,int selected){
    for(int i=0;i<values.length;i++)if(values[i]==selected)return i;
    return 0;
  }

  private void saveDialog(String title,LinearLayout form,BooleanSupplier save){
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(scroll(form))
        .setNegativeButton("취소",null).setPositiveButton("저장",null).create();
    show(dialog);
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{if(save.getAsBoolean())dialog.dismiss();});
  }

  private void show(AlertDialog dialog){
    editor=dialog;
    dialog.setOnDismissListener(ignored->{if(editor==dialog)editor=null;});
    dialog.show();
  }

  private void open(String url){
    try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
    catch(ActivityNotFoundException ex){toast("웹브라우저를 설치해 주세요.");}
  }

  private void openSystem(Intent intent){
    try{startActivity(intent);}catch(ActivityNotFoundException ex){toast("기기 설정에서 해당 항목을 찾아 주세요.");}
  }

  private void toast(String value){Toast.makeText(this,value,Toast.LENGTH_LONG).show();}
  private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
