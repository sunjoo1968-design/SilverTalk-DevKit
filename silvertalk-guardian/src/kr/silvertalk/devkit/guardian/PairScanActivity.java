package kr.silvertalk.devkit.guardian;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.zxing.PlanarYUVLuminanceSource;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public final class PairScanActivity extends Activity implements SurfaceHolder.Callback {
  static final String RESULT="pairingQr";
  private final ExecutorService worker=Executors.newSingleThreadExecutor();
  private SurfaceHolder surface;
  private Camera camera;
  private TextView status;

  @Override protected void onCreate(Bundle saved){
    super.onCreate(saved);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    LinearLayout page=new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setBackgroundColor(0xff0b1524);
    status=new TextView(this);
    status.setTextColor(Color.WHITE);
    status.setTextSize(17);
    status.setPadding(18,16,18,16);
    status.setText("부모님 폰 화면의 실버톡 QR을 카메라에 맞춰 주세요.");
    page.addView(status);
    SurfaceView preview=new SurfaceView(this);
    page.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
    setContentView(page);
    preview.getHolder().addCallback(this);
    if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[]{Manifest.permission.CAMERA},1);
  }

  @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] result){
    super.onRequestPermissionsResult(request,permissions,result);
    if(request==1){
      if(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED)start();
      else status.setText("카메라 권한이 필요해요. 뒤로 돌아가 QR 이미지 열기를 사용할 수 있어요.");
    }
  }

  @Override protected void onResume(){super.onResume();start();}
  @Override protected void onPause(){closeCamera();super.onPause();}
  @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
  @Override public void surfaceCreated(SurfaceHolder holder){surface=holder;start();}
  @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){}
  @Override public void surfaceDestroyed(SurfaceHolder holder){surface=null;closeCamera();}

  private void start(){
    if(surface==null||camera!=null||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;
    try{
      Camera.CameraInfo info=new Camera.CameraInfo();
      int index=0;
      for(;index<Camera.getNumberOfCameras();index++){
        Camera.getCameraInfo(index,info);
        if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK)break;
      }
      if(index==Camera.getNumberOfCameras())throw new IllegalStateException("Rear camera unavailable");
      camera=Camera.open(index);
      Camera.Parameters options=camera.getParameters();
      options.setPreviewFormat(android.graphics.ImageFormat.NV21);
      List<String> focus=options.getSupportedFocusModes();
      if(focus!=null&&focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
        options.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
      camera.setParameters(options);
      Camera.Size size=camera.getParameters().getPreviewSize();
      camera.setDisplayOrientation(info.orientation);
      camera.setPreviewDisplay(surface);
      camera.startPreview();
      readFrame(camera,size);
    }catch(Exception failure){
      closeCamera();
      status.setText("카메라를 열 수 없어요. 뒤로 돌아가 QR 이미지 열기를 사용해 주세요.");
    }
  }

  private void readFrame(Camera source,Camera.Size size){
    source.setOneShotPreviewCallback((bytes,device)->{
      if(camera!=source||bytes==null)return;
      worker.execute(()->{
        String text=null;
        try{
          String candidate=PairQr.read(new PlanarYUVLuminanceSource(bytes,size.width,size.height,0,0,size.width,size.height,false));
          PairQr.parse(candidate);
          text=candidate;
        }catch(Exception ignored){}
        String result=text;
        runOnUiThread(()->{
          if(camera!=source||isFinishing())return;
          if(result!=null){
            setResult(RESULT_OK,new Intent().putExtra(RESULT,result));
            finish();
          }else readFrame(source,size);
        });
      });
    });
  }

  private void closeCamera(){
    Camera active=camera;
    camera=null;
    if(active!=null){
      active.setOneShotPreviewCallback(null);
      active.release();
    }
  }
}
