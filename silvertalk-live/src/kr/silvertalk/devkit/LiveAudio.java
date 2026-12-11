package kr.silvertalk.devkit;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.PlaybackParams;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import java.util.ArrayDeque;

/** Nonblocking Android audio I/O, driven by the visible activity's main thread. */
final class LiveAudio {
  private static final int INPUT=16000, OUTPUT=24000, PCM=AudioFormat.ENCODING_PCM_16BIT;
  private final short[] capture=new short[800];
  private int captured;
  private AudioRecord record;
  private AcousticEchoCanceler echo;
  private NoiseSuppressor noise;
  private AudioTrack track;
  private final ArrayDeque<byte[]> pending=new ArrayDeque<>();
  private int offset,queued;
  private long framesWritten;
  private float amplitude;
  private float speed=1f;

  void setSpeed(float value){
    speed=value;
    applySpeed();
  }

  private void applySpeed(){
    if(track==null)return;
    try{track.setPlaybackParams(new PlaybackParams().setSpeed(speed).setPitch(1f));}
    catch(IllegalArgumentException|IllegalStateException ignored){}
  }

  boolean capturing(){return record!=null;}
  void startCapture(){
    if(record!=null)return;
    int minimum=AudioRecord.getMinBufferSize(INPUT,AudioFormat.CHANNEL_IN_MONO,PCM);
    if(minimum<=0)throw new IllegalStateException();
    record=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,INPUT,AudioFormat.CHANNEL_IN_MONO,
        PCM,Math.max(minimum,3200));
    if(record.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException();
    try{
      if(AcousticEchoCanceler.isAvailable()){
        echo=AcousticEchoCanceler.create(record.getAudioSessionId());
        if(echo!=null)echo.setEnabled(true);
      }
      if(NoiseSuppressor.isAvailable()){
        noise=NoiseSuppressor.create(record.getAudioSessionId());
        if(noise!=null)noise.setEnabled(true);
      }
    }catch(RuntimeException ignored){/* Effects are optional on some Galaxy models. */}
    record.startRecording();
    if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException();
  }

  byte[] read(){
    if(record==null)return null;
    int size=record.read(capture,captured,capture.length-captured,AudioRecord.READ_NON_BLOCKING);
    if(size<0)throw new IllegalStateException();
    captured+=size;
    return captured==capture.length?takeCaptured():null;
  }

  byte[] stopCapture(){
    AudioRecord source=record;
    record=null;
    if(source!=null){
      try{source.stop();}catch(RuntimeException ignored){}
      if(echo!=null){echo.release();echo=null;}
      if(noise!=null){noise.release();noise=null;}
      source.release();
    }
    return takeCaptured();
  }

  private byte[] takeCaptured(){
    byte[] bytes=new byte[captured*2];
    for(int i=0;i<captured;i++){
      bytes[i*2]=(byte)capture[i];
      bytes[i*2+1]=(byte)(capture[i]>>8);
    }
    captured=0;
    return bytes;
  }

  void enqueue(byte[] bytes){
    if(bytes.length==0)return;
    if((bytes.length&1)!=0||bytes.length>OUTPUT*2*30-queued)throw new IllegalStateException();
    pending.add(bytes);
    queued+=bytes.length;
    if(track!=null)return;
    int minimum=AudioTrack.getMinBufferSize(OUTPUT,AudioFormat.CHANNEL_OUT_MONO,PCM);
    if(minimum<=0)throw new IllegalStateException();
    track=new AudioTrack.Builder()
        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(new AudioFormat.Builder().setSampleRate(OUTPUT).setEncoding(PCM)
          .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(Math.max(minimum,1920)).setTransferMode(AudioTrack.MODE_STREAM).build();
    if(track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IllegalStateException();
    // Preload one portion before starting the track.
    write();
    track.play();
    applySpeed();
  }

  void write(){
    if(track==null)return;
    amplitude*=0.79f;
    for(int i=0;i<4&&!pending.isEmpty();i++){
      byte[] next=pending.peek();
      int wrote=track.write(next,offset,Math.min(960,next.length-offset),AudioTrack.WRITE_NON_BLOCKING);
      if(wrote<0)throw new IllegalStateException();
      if(wrote==0)return;
      long energy=0;
      for(int n=offset;n+1<offset+wrote;n+=2){
        int sample=(short)((next[n]&255)|(next[n+1]<<8));
        energy+=(long)sample*sample;
      }
      amplitude=Math.max(amplitude,Math.min(1f,(float)Math.sqrt(energy/Math.max(1,wrote/2))/9500f));
      offset+=wrote;
      queued-=wrote;
      framesWritten+=wrote/2;
      if(offset==next.length){pending.remove();offset=0;}
    }
  }

  boolean playing(){
    return track!=null&&(!pending.isEmpty()||Integer.toUnsignedLong(track.getPlaybackHeadPosition())<framesWritten);
  }

  float amplitude(){return amplitude;}

  void clearPlayback(){
    if(track!=null){
      try{track.pause();track.flush();}catch(RuntimeException ignored){}
      track.release();
      track=null;
    }
    pending.clear();
    queued=offset=0;
    framesWritten=0;
    amplitude=0;
  }
}
