package kr.silvertalk.devkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class LiveUsbPermission extends BroadcastReceiver {
  @Override public void onReceive(Context context,Intent intent){
    // ControllerLink checks UsbManager.hasPermission at the next poll.
  }
}
