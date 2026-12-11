package kr.silvertalk.devkit;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.function.Consumer;

/** Captures a visible user's explicitly enabled camera stream at up to one frame per second. */
final class LiveCamera {
  private final HandlerThread thread=new HandlerThread("SilverTalk camera");
  private final Handler worker,main;
  private final CameraManager manager;
  private final Consumer<byte[]> frame;
  private final Runnable ready,failed;
  private final int facing,displayDegrees;
  private int jpegRotation;
  private CameraDevice device;
  private CameraCaptureSession session;
  private ImageReader reader;
  private CaptureRequest request;
  private volatile boolean closed;

  LiveCamera(Context context,Handler main,boolean front,int displayDegrees,Consumer<byte[]> frame,Runnable ready,Runnable failed){
    manager=context.getSystemService(CameraManager.class);
    this.main=main;
    this.frame=frame;
    this.ready=ready;
    this.failed=failed;
    facing=front?CameraCharacteristics.LENS_FACING_FRONT:CameraCharacteristics.LENS_FACING_BACK;
    this.displayDegrees=displayDegrees;
    thread.start();
    worker=new Handler(thread.getLooper());
  }

  void start(){worker.post(this::open);}

  private void open(){
    if(closed)return;
    try{
      String selected=null;
      CameraCharacteristics camera=null;
      for(String id:manager.getCameraIdList()){
        CameraCharacteristics candidate=manager.getCameraCharacteristics(id);
        if(Integer.valueOf(facing).equals(candidate.get(CameraCharacteristics.LENS_FACING))){
          selected=id;
          camera=candidate;
          break;
        }
      }
      if(camera==null){reportFailure();return;}
      Integer sensor=camera.get(CameraCharacteristics.SENSOR_ORIENTATION);
      jpegRotation=((sensor==null?0:sensor)+(facing==CameraCharacteristics.LENS_FACING_FRONT?displayDegrees:-displayDegrees)+360)%360;
      StreamConfigurationMap map=camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
      Size size=chooseSize(map==null?null:map.getOutputSizes(ImageFormat.JPEG));
      if(size==null){reportFailure();return;}
      reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.JPEG,2);
      reader.setOnImageAvailableListener(this::readFrame,worker);
      manager.openCamera(selected,new CameraDevice.StateCallback(){
        @Override public void onOpened(CameraDevice opened){
          if(closed){opened.close();return;}
          device=opened;
          createSession();
        }
        @Override public void onDisconnected(CameraDevice disconnected){disconnected.close();reportFailure();}
        @Override public void onError(CameraDevice camera,int error){camera.close();reportFailure();}
      },worker);
    }catch(Exception ex){reportFailure();}
  }

  private static Size chooseSize(Size[] sizes){
    if(sizes==null||sizes.length==0)return null;
    Size best=sizes[0];
    long distance=Long.MAX_VALUE;
    for(Size size:sizes){
      long pixels=(long)size.getHeight()*size.getWidth();
      long next=Math.abs(pixels-640L*480)+(pixels>640L*480?pixels:0);
      if(next<distance){best=size;distance=next;}
    }
    return best;
  }

  private void createSession(){
    try{
      CaptureRequest.Builder builder=device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
      builder.addTarget(reader.getSurface());
      builder.set(CaptureRequest.JPEG_QUALITY,(byte)65);
      builder.set(CaptureRequest.JPEG_ORIENTATION,jpegRotation);
      request=builder.build();
      device.createCaptureSession(Collections.singletonList(reader.getSurface()),new CameraCaptureSession.StateCallback(){
        @Override public void onConfigured(CameraCaptureSession configured){
          if(closed){configured.close();return;}
          session=configured;
          main.post(()->{if(!closed)ready.run();});
          capture();
        }
        @Override public void onConfigureFailed(CameraCaptureSession configured){reportFailure();}
      },worker);
    }catch(Exception ex){reportFailure();}
  }

  private void capture(){
    if(closed||session==null)return;
    try{
      session.capture(request,null,worker);
      worker.postDelayed(this::capture,1000);
    }catch(Exception ex){reportFailure();}
  }

  private void readFrame(ImageReader source){
    try(Image image=source.acquireLatestImage()){
      if(image==null||closed)return;
      ByteBuffer buffer=image.getPlanes()[0].getBuffer();
      if(buffer.remaining()>80000)return;
      byte[] bytes=new byte[buffer.remaining()];
      buffer.get(bytes);
      main.post(()->{if(!closed)frame.accept(bytes);});
    }catch(IllegalStateException ignored){}
  }

  private void reportFailure(){main.post(()->{if(!closed)failed.run();});}

  void close(){close(null);}

  void close(Runnable afterClose){
    if(closed)return;
    closed=true;
    worker.post(()->{
      if(session!=null)session.close();
      if(device!=null)device.close();
      if(reader!=null)reader.close();
      if(afterClose!=null)main.postDelayed(afterClose,300);
      // Camera2 may deliver an onOpened callback after a cancellation.
      worker.postDelayed(thread::quitSafely,1200);
    });
  }
}
