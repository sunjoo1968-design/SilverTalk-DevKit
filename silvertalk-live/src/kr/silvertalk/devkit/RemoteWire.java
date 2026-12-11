package kr.silvertalk.devkit;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import javax.net.ssl.SSLContext;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.json.JSONObject;

public final class RemoteWire {
  public static final String NAS_PATH="/silvertalk/index.php";
  public static String defaultAddress(){
    return RemoteNasProfile.HOST.isEmpty()?"":"https://"+RemoteNasProfile.HOST+":"+RemoteNasProfile.PORT+NAS_PATH;
  }
  private RemoteWire(){}

  public static final class Credentials {
    private final LiveKey storage;
    public Credentials(Context context){storage=new LiveKey(context,"remote");}
    public JSONObject read()throws Exception{return storage.configured()?new JSONObject(storage.read()):new JSONObject();}
    public void save(String url,String token)throws Exception{
      storage.save(new JSONObject().put("url",url).put("token",token).toString());
    }
    public void clear(){storage.clear();}
  }

  public static String httpsAddress(String value){
    URI uri=URI.create(value.trim());
    if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null
        ||uri.getRawQuery()!=null||uri.getRawFragment()!=null
        ||!(uri.getRawPath().isEmpty()||"/".equals(uri.getRawPath())||NAS_PATH.equals(uri.getRawPath())))
      throw new IllegalArgumentException("중계 서버의 HTTPS 주소를 입력해 주세요.");
    return "https://"+uri.getRawAuthority()+(NAS_PATH.equals(uri.getRawPath())?NAS_PATH:"");
  }

  public static String failureMessage(Exception failure){
    if(failure instanceof javax.net.ssl.SSLException)return "NAS의 HTTPS 인증서와 중계 주소를 확인해 주세요.";
    if(failure instanceof java.net.SocketTimeoutException)return "중계 서버 응답이 늦어요. NAS와 공유기 연결을 확인해 주세요.";
    if(failure instanceof IOException && failure.getClass()==IOException.class)return failure.getMessage();
    return "중계 서버와 연결 정보를 확인해 주세요.";
  }

  public static JSONObject request(String url,String path,String token,JSONObject data)throws Exception{
    if(!token.matches("[A-Za-z0-9_-]{32,100}"))throw new IOException("연결 코드 또는 인증 키를 확인해 주세요.");
    URI base=URI.create(httpsAddress(url));
    boolean php=NAS_PATH.equals(base.getRawPath());
    HttpsURLConnection connection=(HttpsURLConnection)URI.create(base+(php?"?route=":"")+path).toURL().openConnection();
    if(php&&!RemoteNasProfile.SHA256.isEmpty()&&RemoteNasProfile.HOST.equalsIgnoreCase(base.getHost())){
      SSLContext ssl=SSLContext.getInstance("TLS");
      ssl.init(null,new TrustManager[]{new NasTrust()},null);
      connection.setSSLSocketFactory(ssl.getSocketFactory());
    }
    connection.setConnectTimeout(6000);
    connection.setReadTimeout(6000);
    connection.setInstanceFollowRedirects(false);
    connection.setUseCaches(false);
    connection.setRequestMethod("POST");
    connection.setRequestProperty(php?"X-SilverTalk-Token":"Authorization",php?token:"Bearer "+token);
    connection.setRequestProperty("Content-Type","application/json; charset=utf-8");
    connection.setDoOutput(true);
    byte[] bytes=data.toString().getBytes(StandardCharsets.UTF_8);
    connection.setFixedLengthStreamingMode(bytes.length);
    try{
      try(java.io.OutputStream body=connection.getOutputStream()){body.write(bytes);}
      int status=connection.getResponseCode();
      try(InputStream stream=status==200?connection.getInputStream():connection.getErrorStream()){
        if(stream==null)throw new IOException("중계 서버가 응답하지 않았어요.");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buffer=new byte[2048];
        int count;
        while((count=stream.read(buffer))!=-1){
          if(out.size()+count>16384)throw new IOException("중계 서버 응답이 너무 커요.");
          out.write(buffer,0,count);
        }
        JSONObject result;
        try{result=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));}
        catch(org.json.JSONException ex){throw new IOException("중계 주소와 NAS의 실버톡 설치 상태를 확인해 주세요.");}
        if(status!=200)throw new IOException(result.optString("error","중계 서버에 연결할 수 없어요."));
        return result;
      }
    }finally{connection.disconnect();}
  }

  private static final class NasTrust implements X509TrustManager {
    @Override public void checkServerTrusted(X509Certificate[] chain,String authType)throws CertificateException{
      if(chain==null||chain.length==0)throw new CertificateException("NAS certificate missing");
      X509Certificate leaf=chain[0];
      leaf.checkValidity();
      try{
        String fingerprint=RemoteNasProfile.SHA256;
        byte[] expected=new byte[fingerprint.length()/2];
        for(int i=0;i<expected.length;i++)expected[i]=(byte)Integer.parseInt(fingerprint.substring(i*2,i*2+2),16);
        byte[] actual=MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded());
        if(!MessageDigest.isEqual(expected,actual))throw new CertificateException("NAS certificate changed");
      }catch(java.security.NoSuchAlgorithmException ex){throw new CertificateException(ex);}
    }
    @Override public void checkClientTrusted(X509Certificate[] chain,String authType)throws CertificateException{
      throw new CertificateException("Client certificate is not supported");
    }
    @Override public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
  }
}
