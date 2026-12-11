package kr.silvertalk.devkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import kr.silvertalk.live.ConversationState.Mode;

/** A vector face driven by actual playback and microphone state. */
final class LiveFace extends View {
  private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF box=new RectF();
  Mode mode=Mode.OFF;
  float level;
  boolean listening;
  private final float[] microphoneWave=new float[17];

  void microphoneSamples(byte[] pcm){
    int samples=pcm.length/2;
    for(int bar=0;bar<microphoneWave.length;bar++){
      int first=samples*bar/microphoneWave.length,last=samples*(bar+1)/microphoneWave.length;
      long sum=0;
      for(int i=first;i<last;i++){
        int value=(short)((pcm[2*i]&255)|(pcm[2*i+1]<<8));
        sum+=(long)value*value;
      }
      float rms=last==first?0:(float)Math.sqrt(sum/(double)(last-first));
      float amplitude=Math.max(0f,rms-55f);
      float next=Math.min(1f,(float)(Math.log1p(amplitude/180f)/Math.log1p(3000f/180f)));
      microphoneWave[bar]=Math.max(next,microphoneWave[bar]*0.54f);
    }
    invalidate();
  }

  void clearMicrophone(){java.util.Arrays.fill(microphoneWave,0f);}

  LiveFace(Context context){
    super(context);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  @Override protected void onDraw(Canvas c){
    float scale=Math.min(getWidth(),getHeight())/280f;
    float seconds=(SystemClock.uptimeMillis()%600000)/1000f;
    boolean sleeping=mode==Mode.OFF;
    int accent=sleeping?0xffaaa5e9:mode==Mode.ERROR?0xffffab98:mode==Mode.CONNECTING?0xffffd189:
        mode==Mode.SPEAKING?0xffacecff:0xff78f2cf;
    c.save();
    c.translate(getWidth()/2f,getHeight()/2f);
    c.scale(scale,scale);
    fill(sleeping?0xff22223e:0xff14263c);
    c.drawCircle(0,0,113,ink);
    float pulse=(float)Math.sin(seconds*3);
    ink.setStyle(Paint.Style.STROKE);
    ink.setStrokeWidth(2);
    ink.setColor(accent);
    ink.setAlpha(mode==Mode.OFF?65:145);
    c.drawCircle(0,0,121+(mode==Mode.SPEAKING?7*level:listening?4*pulse:2*pulse),ink);
    if(listening){
      ink.setAlpha(90);
      c.drawCircle(0,0,130+3*pulse,ink);
    }

    fill(accent);
    ink.setAlpha(sleeping?85:145);
    rounded(c,-98,-16,-84,19,7);
    rounded(c,84,-16,98,19,7);
    fill(accent);
    float blink=seconds%4.3f>4.17f?2:listening?31:23;
    float glance=mode==Mode.CONNECTING?6*pulse:0;
    if(sleeping){
      ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(4);ink.setStrokeCap(Paint.Cap.ROUND);
      arc(c,-57,-32,-18,-9,24,132);
      arc(c,18,-32,57,-9,24,132);
      float breath=1+pulse*0.14f;
      arc(c,-10*breath,19,10*breath,34,0,360);
    }else{
      rounded(c,-55+glance,-22-blink/2,-21+glance,-22+blink/2,blink/2);
      rounded(c,21+glance,-22-blink/2,55+glance,-22+blink/2,blink/2);
      if(mode==Mode.SPEAKING){
        float height=5+38*level,width=19+5*pulse-7*level;
        rounded(c,-width,26-height/2,width,26+height/2,Math.min(width,height/2));
      }else{
        ink.setStyle(Paint.Style.STROKE);ink.setStrokeCap(Paint.Cap.ROUND);ink.setStrokeWidth(4);
        if(mode==Mode.ERROR)c.drawLine(-12,25,12,25,ink);
        else if(listening)arc(c,-12,18,12,32,15,150);
        else arc(c,-21,10,21,35,20,140);
      }
    }
    if(listening){
      ink.setColor(accent);ink.setStyle(Paint.Style.STROKE);ink.setStrokeCap(Paint.Cap.ROUND);ink.setStrokeWidth(4f);
      for(int i=0;i<microphoneWave.length;i++){
        float offset=i-(microphoneWave.length-1)/2f;
        float x=offset*8f;
        float height=1f+(33f-Math.abs(offset)*1.5f)*microphoneWave[i];
        c.drawLine(x,68-height,x,68+height,ink);
      }
    }
    c.restore();
    postInvalidateDelayed(mode==Mode.SPEAKING?30:60);
  }

  private void fill(int color){ink.setStyle(Paint.Style.FILL);ink.setColor(color);}
  private void arc(Canvas canvas,float left,float top,float right,float bottom,float start,float sweep){
    box.set(left,top,right,bottom);
    canvas.drawArc(box,start,sweep,false,ink);
  }
  private void rounded(Canvas canvas,float left,float top,float right,float bottom,float radius){
    box.set(left,top,right,bottom);
    canvas.drawRoundRect(box,radius,radius,ink);
  }
}
