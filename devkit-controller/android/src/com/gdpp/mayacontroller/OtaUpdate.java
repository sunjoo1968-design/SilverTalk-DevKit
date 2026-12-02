package kr.silvertalk.devkit;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.Timer;
import java.util.TimerTask;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class OtaUpdate implements AutoCloseable {
  private static final int PORT=41727, SLOT_SIZE=0x1f0000, LINE_SIZE=384;
  private static final int TRANSFER_CHUNK=4096, FINAL_REPLY_MS=65000;
  private static final SecureRandom RANDOM=new SecureRandom();
  final String version, slot;
  private final String key, challenge;
  private final Socket socket;
  private final InputStream input;
  private final OutputStream output;

  static final class Package {
    final String version, digest, signature;
    final byte[] image;
    private Package(String version,String digest,String signature,byte[] image){
      this.version=version;this.digest=digest;this.signature=signature;this.image=image;
    }
  }

  static Package load(InputStream archive,byte[] publicKey) throws IOException {
    byte[] image=null, manifest=null;
    try(ZipInputStream zip=new ZipInputStream(archive)){
      ZipEntry entry;
      while((entry=zip.getNextEntry())!=null){
        if(entry.getName().equals("manifest.txt")&&manifest==null)manifest=readBounded(zip,320);
        else if(entry.getName().equals("firmware.bin")&&image==null)image=readBounded(zip,SLOT_SIZE);
        else throw new IOException("SilverTalk OTA ZIP에 예상하지 않은 파일이 있습니다.");
      }
    }
    if(image==null||manifest==null)throw new IOException("서명된 SilverTalk Wi-Fi OTA ZIP을 선택하세요.");
    String[] fields=new String(manifest,StandardCharsets.US_ASCII).trim().split(" ",-1);
    if(fields.length!=5||!fields[0].equals("STOTA1")||versionNumber(fields[1])<0||
       !fields[2].equals(Integer.toString(image.length))||image.length==0||
       !fields[3].matches("[0-9a-f]{64}")||!fields[4].matches("(?:[0-9a-f]{2}){8,72}"))
      throw new IOException("OTA 패키지의 버전이나 형식이 올바르지 않습니다.");
    if(!fields[3].equals(Esp32Rom.hex(Esp32Rom.hash("SHA-256",image))))
      throw new IOException("펌웨어 파일의 SHA-256이 일치하지 않습니다.");
    try{
      Signature verifier=Signature.getInstance("SHA256withECDSA");
      verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(publicKey)));
      verifier.update(String.join(" ",fields[0],fields[1],fields[2],fields[3]).getBytes(StandardCharsets.US_ASCII));
      byte[] signature=new byte[fields[4].length()/2];
      for(int i=0;i<signature.length;i++)signature[i]=(byte)Integer.parseInt(fields[4].substring(i*2,i*2+2),16);
      if(!verifier.verify(signature))throw new IOException("SilverTalk OTA 서명이 일치하지 않습니다.");
    }catch(GeneralSecurityException error){throw new IOException("OTA 서명을 검증하지 못했습니다.",error);}
    return new Package(fields[1],fields[3],fields[4],image);
  }

  OtaUpdate(String host,String key) throws IOException {
    this.key=key;
    socket=new Socket();
    try{
      socket.setSendBufferSize(TRANSFER_CHUNK*2);
      socket.connect(new InetSocketAddress(host,PORT),2500);
      socket.setSoTimeout(4000);
      input=socket.getInputStream();
      output=socket.getOutputStream();
      byte[] bytes=new byte[12];
      RANDOM.nextBytes(bytes);
      String nonce=Esp32Rom.hex(bytes);
      sendSigned("HELLO "+nonce);
      String[] reply=receiveSigned(4000).split(" ",-1);
      if(reply.length!=5||!reply[0].equals("BOX")||!reply[1].equals(nonce)||
          !reply[2].matches("[0-9a-f]{24}")||versionNumber(reply[3])<0||
          !(reply[4].equals("ota_0")||reply[4].equals("ota_1")))
        throw new IOException("박스 OTA 확인 응답이 올바르지 않습니다.");
      challenge=reply[2];
      version=reply[3];
      slot=reply[4];
    }catch(IOException|RuntimeException failure){
      try{socket.close();}catch(IOException close){failure.addSuppressed(close);}
      throw failure;
    }
  }

  boolean upload(Package update,IntConsumer progress,Runnable waiting) throws IOException {
    if(versionNumber(update.version)<=versionNumber(version))
      throw new IOException("현재 "+version+"보다 새로운 펌웨어를 선택하세요.");
    Timer deadline=new Timer("SilverTalkOtaDeadline",true);
    deadline.schedule(new TimerTask(){@Override public void run(){try{close();}catch(IOException ignored){}}},165000);
    try{
      sendSigned("OTA "+challenge+" "+update.version+" "+update.image.length+" "+update.digest+" "+update.signature);
      expect("READY "+challenge,15000);
      for(int start=0;start<update.image.length;start+=TRANSFER_CHUNK){
        int size=Math.min(TRANSFER_CHUNK,update.image.length-start);
        output.write(update.image,start,size);
        progress.accept((start+size)*100/update.image.length);
      }
      output.flush();
      waiting.run();
      try{
        expect("DONE "+challenge+" "+update.version,FINAL_REPLY_MS);
        return true;
      }catch(EOFException|SocketTimeoutException missingReply){
        // A signed status from the new slot can still confirm a successful reboot.
        return false;
      }
    }finally{deadline.cancel();}
  }

  private void expect(String wanted,int timeoutMs) throws IOException {
    String reply=receiveSigned(timeoutMs);
    if(reply.equals(wanted))return;
    if(reply.equals("ERR "+challenge+" BUSY"))throw new IOException("대화를 끝내고 다시 실행하세요.");
    if(reply.equals("ERR "+challenge+" VERSION"))throw new IOException("현재보다 새로운 펌웨어를 선택하세요.");
    if(reply.startsWith("ERR "+challenge+" "))
      throw new IOException("박스가 OTA를 중단했습니다 ("+reply.substring(5+challenge.length())+").");
    throw new IOException("박스의 OTA 상태 응답이 올바르지 않습니다.");
  }

  private void sendSigned(String body) throws IOException {
    output.write((body+" "+hmac(body)+"\n").getBytes(StandardCharsets.US_ASCII));
    output.flush();
  }

  private String receiveSigned(int timeoutMs) throws IOException {
    socket.setSoTimeout(timeoutMs);
    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
    long deadline=System.nanoTime()+timeoutMs*1000000L;
    while(bytes.size()<LINE_SIZE&&System.nanoTime()<deadline){
      int c=input.read();
      if(c<0)throw new EOFException("박스 OTA 연결이 끊겼습니다.");
      if(c=='\n'){
        String line=new String(bytes.toByteArray(),StandardCharsets.US_ASCII);
        int last=line.lastIndexOf(' ');
        if(last<0)break;
        String body=line.substring(0,last);
        if(MessageDigest.isEqual(line.substring(last+1).getBytes(StandardCharsets.US_ASCII),
                                 hmac(body).getBytes(StandardCharsets.US_ASCII)))return body;
        break;
      }
      if(c<32||c>126)break;
      bytes.write(c);
    }
    throw new IOException("박스 OTA 응답을 인증하지 못했습니다.");
  }

  private String hmac(String body) throws IOException {
    try{return ControllerLink.signature(body,key);}
    catch(GeneralSecurityException error){throw new IOException("박스 연결 인증 오류",error);}
  }

  static byte[] readBounded(InputStream input,int limit) throws IOException {
    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
    byte[] buffer=new byte[8192];
    for(int count;(count=input.read(buffer))!=-1;){
      if(bytes.size()+count>limit)throw new IOException("OTA 파일이 허용 크기를 초과했습니다.");
      bytes.write(buffer,0,count);
    }
    return bytes.toByteArray();
  }

  private static int versionNumber(String value){
    if(!value.matches("(?:0|[1-9][0-9]{0,2})\\.(?:0|[1-9][0-9]{0,2})\\.(?:0|[1-9][0-9]{0,2})"))return -1;
    String[] n=value.split("\\.");
    return Integer.parseInt(n[0])*1000000+Integer.parseInt(n[1])*1000+Integer.parseInt(n[2]);
  }

  @Override public void close() throws IOException {socket.close();}
}
