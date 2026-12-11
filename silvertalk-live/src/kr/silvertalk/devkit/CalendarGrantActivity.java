package kr.silvertalk.devkit;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class CalendarGrantActivity extends Activity {
  @Override protected void onCreate(Bundle state){
    super.onCreate(state);
    LinearLayout page=new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setPadding(32,32,32,32);
    TextView text=new TextView(this);
    String version="";
    try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
    catch(PackageManager.NameNotFoundException ignored){}
    text.setText("캘린더 일정 접근\nSunjooAn · "+version+"\n읽기를 허용하면 일정을 조회할 수 있습니다. 변경하려면 쓰기 권한도 허용하세요.");
    page.addView(text);
    Button read=new Button(this);
    read.setText("일정 읽기 허용");
    read.setOnClickListener(v->grant(false));
    page.addView(read);
    Button write=new Button(this);
    write.setText("일정 읽기와 변경 허용");
    write.setOnClickListener(v->grant(true));
    page.addView(write);
    setContentView(page);
  }

  private void grant(boolean write){
    if(checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED
        &&(!write||checkSelfPermission(Manifest.permission.WRITE_CALENDAR)==PackageManager.PERMISSION_GRANTED)){
      finish();return;
    }
    requestPermissions(write?new String[]{Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR}
        :new String[]{Manifest.permission.READ_CALENDAR},12);
  }

  @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
    super.onRequestPermissionsResult(code,permissions,results);
    if(code==12)finish();
  }
}
