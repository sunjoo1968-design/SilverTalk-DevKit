package kr.silvertalk.devkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.view.Surface;
import android.view.WindowManager;

final class CallOrientation {
  static final String ENABLED="landscapeCalls";
  static final String ALWAYS="landscapeAlways";
  private final Context context;
  CallOrientation(Context context){this.context=context;}

  private SharedPreferences prefs(){return context.getSharedPreferences(ControllerLink.SETTINGS,0);}

  void apply(){
    SharedPreferences prefs=prefs();
    if((!prefs.getBoolean(ENABLED,false)&&!prefs.getBoolean(ALWAYS,false))||!Settings.System.canWrite(context))return;
    try{
      if(prefs.contains("callRotation")){
        int requested=prefs.getInt("callRotation",Surface.ROTATION_90);
        Settings.System.putInt(context.getContentResolver(),Settings.System.USER_ROTATION,requested);
        Settings.System.putInt(context.getContentResolver(),Settings.System.ACCELEROMETER_ROTATION,0);
        return;
      }
      WindowManager windows=context.getSystemService(WindowManager.class);
      int current=windows==null?Surface.ROTATION_90:windows.getDefaultDisplay().getRotation();
      int landscape=current==Surface.ROTATION_270?Surface.ROTATION_270:Surface.ROTATION_90;
      int auto=Settings.System.getInt(context.getContentResolver(),Settings.System.ACCELEROMETER_ROTATION,1);
      int rotation=Settings.System.getInt(context.getContentResolver(),Settings.System.USER_ROTATION,Surface.ROTATION_0);
      if(!prefs.edit().putInt("callRotation",landscape).putInt("priorRotation",rotation).putInt("priorAutoRotation",auto).commit())return;
      boolean written=Settings.System.putInt(context.getContentResolver(),Settings.System.USER_ROTATION,landscape);
      if(!written||!Settings.System.putInt(context.getContentResolver(),Settings.System.ACCELEROMETER_ROTATION,0)){
        if(written)Settings.System.putInt(context.getContentResolver(),Settings.System.USER_ROTATION,rotation);
        clear(prefs);
      }
    }catch(SecurityException ignored){}
  }

  void idle(){
    SharedPreferences prefs=prefs();
    if(prefs.getBoolean(ALWAYS,false)){
      if(!prefs.contains("callRotation"))apply();
    }else restore();
  }

  void restore(){
    SharedPreferences prefs=prefs();
    if(!prefs.contains("callRotation")||!Settings.System.canWrite(context))return;
    try{
      int current=Settings.System.getInt(context.getContentResolver(),Settings.System.USER_ROTATION,-1);
      int auto=Settings.System.getInt(context.getContentResolver(),Settings.System.ACCELEROMETER_ROTATION,1);
      int priorAuto=prefs.getInt("priorAutoRotation",1);
      if((auto==0||auto==priorAuto)&&current==prefs.getInt("callRotation",-1)){
        if(!Settings.System.putInt(context.getContentResolver(),Settings.System.ACCELEROMETER_ROTATION,priorAuto))return;
        if(!Settings.System.putInt(context.getContentResolver(),Settings.System.USER_ROTATION,prefs.getInt("priorRotation",0)))return;
      }
      clear(prefs);
    }catch(SecurityException ignored){}
  }

  private void clear(SharedPreferences prefs){
    prefs.edit().remove("callRotation").remove("priorRotation").remove("priorAutoRotation").apply();
  }
}
