package kr.silvertalk.devkit;

import java.util.ArrayDeque;

/** 50 ms frames, a short lead-in and an end-of-speech pause for hands-free mode. */
final class ContinuousSpeech {
  interface Sink {void start();void audio(byte[] pcm);void end();}
  private final ArrayDeque<byte[]> prefix=new ArrayDeque<>();
  private int speech,silence,frames;
  private double floor=65;
  private double low,peak;
  private boolean active;

  void accept(byte[] pcm,Sink sink){
    if(pcm.length<2)return;
    long sum=0;
    for(int i=0;i+1<pcm.length;i+=2){int sample=(short)((pcm[i]&255)|(pcm[i+1]<<8));sum+=(long)sample*sample;}
    double rms=Math.sqrt(sum/(pcm.length/2.0));
    boolean voiced=rms>=Math.max(150,floor*2.5);
    if(!active){
      if(prefix.size()==5)prefix.removeFirst();
      prefix.addLast(pcm);
      if(!voiced){speech=0;floor=floor*.94+rms*.06;return;}
      low=speech==0?rms:Math.min(low,rms);
      peak=speech==0?rms:Math.max(peak,rms);
      if(++speech<4)return;
      if(peak<low*1.12){floor=Math.max(floor,low);speech=0;return;}
      active=true;
      sink.start();
      while(!prefix.isEmpty())sink.audio(prefix.removeFirst());
      return;
    }
    sink.audio(pcm);
    silence=voiced?0:silence+1;
    if(silence>=20||++frames>=400)finish(sink);
  }

  void finish(Sink sink){
    if(active)sink.end();
    reset();
  }

  void newSession(){reset();floor=65;}
  void reset(){prefix.clear();speech=silence=frames=0;active=false;}
}
