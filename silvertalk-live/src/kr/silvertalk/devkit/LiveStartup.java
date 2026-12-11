package kr.silvertalk.devkit;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

public final class LiveStartup extends BroadcastReceiver {
  @Override public void onReceive(Context context,Intent intent){
    if(Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())||Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))
      keepReady(context);
  }

  static void keepReady(Context context){
    ComponentName service=new ComponentName(context,SesameControlService.class);
    String enabled=Settings.Secure.getString(context.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
    if(enabled==null)return;
    for(String component:enabled.split(":")){
      if(!service.equals(ComponentName.unflattenFromString(component)))continue;
      SesameControlService current=SesameControlService.current;
      if(current!=null){current.requestForegroundSession();return;}
      try{context.startForegroundService(new Intent(context,SesameControlService.class));}
      catch(RuntimeException ignored){}
      return;
    }
  }
}
