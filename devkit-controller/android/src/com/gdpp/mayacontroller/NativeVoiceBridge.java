package kr.silvertalk.devkit;

import android.content.Context;
import android.content.Intent;

/** The box service can operate a native voice screen without accessibility clicks. */
abstract class NativeVoiceBridge {
  static volatile NativeVoiceBridge current;

  static final class Snapshot {
    final AppSequence.Screen screen;
    final int mic;
    Snapshot(AppSequence.Screen screen,int mic){
      this.screen=screen;
      this.mic=mic;
    }
  }

  abstract Intent launch(Context context);
  abstract Snapshot snapshot();
  abstract void start();
  abstract void stop();
  abstract void input(boolean muted,boolean continuous);
  abstract void camera();
  abstract int assignments(int stored);
  void maintenance(){}
}
