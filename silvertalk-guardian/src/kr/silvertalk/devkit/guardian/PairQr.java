package kr.silvertalk.devkit.guardian;

import android.graphics.Bitmap;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.Binarizer;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.LuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import kr.silvertalk.devkit.RemoteWire;
import org.json.JSONException;
import org.json.JSONObject;

final class PairQr {
  final String url;
  final String code;

  private PairQr(String url,String code){
    this.url=RemoteWire.httpsAddress(url);
    if(!code.matches("[A-Za-z0-9_-]{32,100}")||this.url.length()>240)
      throw new IllegalArgumentException("Invalid pairing code");
    this.code=code;
  }

  static PairQr parse(String raw)throws JSONException{
    if(raw.length()>512)throw new IllegalArgumentException("Invalid pairing QR");
    JSONObject payload=new JSONObject(raw);
    if(!"silvertalk-pair-1".equals(payload.getString("type")))throw new IllegalArgumentException("Invalid pairing QR");
    return new PairQr(payload.getString("url"),payload.getString("code"));
  }

  static Bitmap create(String url,String code)throws JSONException,WriterException{
    PairQr pair=new PairQr(url,code);
    String raw=new JSONObject().put("type","silvertalk-pair-1").put("url",pair.url).put("code",pair.code).toString();
    BitMatrix qr=new QRCodeWriter().encode(raw,BarcodeFormat.QR_CODE,640,640);
    int[] pixels=new int[qr.getWidth()*qr.getHeight()];
    for(int y=0;y<qr.getHeight();y++){
      for(int x=0;x<qr.getWidth();x++)pixels[y*qr.getWidth()+x]=qr.get(x,y)?0xff000000:0xffffffff;
    }
    return Bitmap.createBitmap(pixels,qr.getWidth(),qr.getHeight(),Bitmap.Config.ARGB_8888);
  }

  static String read(Bitmap image)throws ReaderException{
    int width=image.getWidth(),height=image.getHeight();
    int[] pixels=new int[width*height];
    image.getPixels(pixels,0,width,0,0,width,height);
    return read(new RGBLuminanceSource(width,height,pixels));
  }

  static String read(LuminanceSource source)throws ReaderException{
    Binarizer binarizer=new HybridBinarizer(source);
    return new QRCodeReader().decode(new BinaryBitmap(binarizer)).getText();
  }
}
