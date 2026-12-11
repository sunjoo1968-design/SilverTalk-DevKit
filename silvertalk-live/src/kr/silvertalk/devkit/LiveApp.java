package kr.silvertalk.devkit;

import android.app.Application;
import android.content.Context;
import android.content.Intent;

public final class LiveApp extends Application {
  RemoteDevice remote;
  GuardianProvider guardianSettings;
  @Override public void onCreate(){
    super.onCreate();
    remote=new RemoteDevice(this);
    remote.schedule();
    NativeVoiceBridge.current=new NativeVoiceBridge(){
      @Override Intent launch(Context context){return new Intent(context,LiveActivity.class);}
      @Override Snapshot snapshot(){
        LiveActivity activity=LiveActivity.visible;
        return activity==null?null:activity.controlSnapshot;
      }
      @Override void start(){
        LiveActivity activity=LiveActivity.visible;
        if(activity!=null)activity.startSession();
      }
      @Override void stop(){
        LiveActivity activity=LiveActivity.visible;
        if(activity!=null)activity.endSession();
      }
      @Override void input(boolean muted,boolean continuous){
        LiveActivity activity=LiveActivity.visible;
        if(activity!=null)activity.controllerInput(muted,continuous);
      }
      @Override void camera(){
        LiveActivity activity=LiveActivity.visible;
        if(activity!=null)activity.toggleCamera();
      }
      @Override int assignments(int stored){return new LivePanelAssignments(stored).packed();}
      @Override void maintenance(){remote.tick(null);}
    };
  }
}
