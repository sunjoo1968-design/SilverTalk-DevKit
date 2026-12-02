package kr.silvertalk.devkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** UART ROM protocol for the original ESP32 with the SilverTalk 4 MB partition table. */
final class Esp32Rom {
  interface Serial {
    void lines(boolean dtr, boolean rts) throws IOException;
    void write(byte[] data) throws IOException;
    int read(byte[] data, int timeoutMs) throws IOException;
  }

  static final int APP_ADDRESS=0x10000, APP_LIMIT=0x100000, FLASH_SIZE=0x400000;
  private static final int PARTITION_ADDRESS=0x8000, PARTITION_LENGTH=0xc00;
  private static final int NVS_ADDRESS=0x9000, NVS_LENGTH=0x6000, BLOCK_SIZE=0x400;
  private static final String PARTITION_MD5="5d61d196adc3dba01928f264eb169be7";
  private static final int SYNC=0x08, READ_REG=0x0a, WRITE_REG=0x09, SPI_ATTACH=0x0d,
      SPI_SET_PARAMS=0x0b, FLASH_BEGIN=0x02, FLASH_DATA=0x03, FLASH_MD5=0x13;
  private static final int SPI=0x3ff42000, SPI_USR=SPI+0x1c, SPI_USR2=SPI+0x24,
      SPI_MISO_DLEN=SPI+0x2c, SPI_W0=SPI+0x80, SPI_CMD_USR=1<<18;
  private final Serial serial;
  private final byte[] input=new byte[256];
  private final byte[] frame=new byte[64];
  private int nextByte, inputLength, frameLength;
  private boolean framed, escaped;

  Esp32Rom(Serial serial){this.serial=serial;}

  void connect() throws IOException {
    byte[] sync=new byte[36];
    Arrays.fill(sync,(byte)0x55);
    sync[0]=7;sync[1]=7;sync[2]=0x12;sync[3]=0x20;
    IOException last=null;
    String bootState="부팅 로그 없음";
    int[] resetDelays={65,550,90,550};
    for(int attempt=0;attempt<resetDelays.length;attempt++){
      serial.lines(false,false);
      serial.lines(false,true);
      pause(105);
      // Try the sequential esptool reset before the single-transfer variant.
      if(attempt<2)serial.lines(true,true);
      serial.lines(true,false);
      pause(resetDelays[attempt]);
      serial.lines(false,false);
      String banner=drain();
      if(banner.contains("waiting for download")||banner.contains("DOWNLOAD_BOOT"))bootState="다운로드 모드 부팅 로그 확인";
      else if(banner.contains("SPI_FAST_FLASH_BOOT")||banner.contains("app_init:"))bootState="일반 모드로 재부팅됨";
      try{
        command(SYNC,sync,0,0,450);
      }catch(IOException notSynced){last=notSynced;continue;}
      if(readRegister(0x40001000)!=0x00f01d83)throw new IOException("지원 대상 ESP32-WROOM-32가 아닙니다");
      return;
    }
    throw new IOException("부트로더 응답 없음 · "+bootState,last);
  }

  void checkBoard() throws IOException {
    int crypt=readRegister(0x3ff5a000)&(0x7f<<20);
    int secure=readRegister(0x3ff5a018)&0x30;
    if((Integer.bitCount(crypt)&1)!=0||secure!=0)
      throw new IOException("보안 부팅 또는 플래시 암호화를 사용 중인 보드입니다");
    command(SPI_ATTACH,words(0,0),0,0,1200);
    int id=flashId();
    if(((id>>>16)&255)!=0x16||(id&255)==0||(id&255)==0xff)
      throw new IOException("지원 대상 4 MB 플래시를 확인하지 못했습니다");
    command(SPI_SET_PARAMS,words(0,FLASH_SIZE,0x10000,0x1000,256,0xffff),0,0,1200);
    if(!PARTITION_MD5.equals(flashDigest(PARTITION_ADDRESS,PARTITION_LENGTH)))
      throw new IOException("SilverTalk 파티션이 일치하지 않습니다. 펌웨어 기록을 중단했습니다");
  }

  void install(byte[] image, IntConsumer progress, Consumer<String> status) throws IOException {
    if(image.length==0||image.length>APP_LIMIT)throw new IOException("앱 영역에 맞지 않는 펌웨어 크기입니다");
    String before=flashDigest(NVS_ADDRESS,NVS_LENGTH);
    String expected=hex(hash("MD5",image));
    int blocks=(image.length+BLOCK_SIZE-1)/BLOCK_SIZE;
    status.accept("앱 영역을 준비하는 중입니다");
    command(FLASH_BEGIN,words(image.length,blocks,BLOCK_SIZE,APP_ADDRESS),0,0,25000);
    byte[] block=new byte[16+BLOCK_SIZE];
    for(int i=0;i<blocks;i++){
      ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN).putInt(BLOCK_SIZE).putInt(i);
      Arrays.fill(block,16,block.length,(byte)0xff);
      int start=i*BLOCK_SIZE;
      System.arraycopy(image,start,block,16,Math.min(BLOCK_SIZE,image.length-start));
      int checksum=0xef;
      for(int b=16;b<block.length;b++)checksum^=block[b]&255;
      command(FLASH_DATA,block,checksum,0,3000);
      if((i&7)==7||i+1==blocks)progress.accept(100*(i+1)/blocks);
    }
    status.accept("기록한 펌웨어와 Wi-Fi 설정을 확인하는 중입니다");
    if(!expected.equals(flashDigest(APP_ADDRESS,image.length)))
      throw new IOException("기록한 펌웨어가 원본과 일치하지 않습니다. 다시 기록하세요");
    if(!before.equals(flashDigest(NVS_ADDRESS,NVS_LENGTH)))
      throw new IOException("Wi-Fi 설정 영역 검증에 실패했습니다");
  }

  void restart() throws IOException {
    serial.lines(false,true);
    pause(105);
    serial.lines(false,false);
  }

  private int flashId() throws IOException {
    int user=readRegister(SPI_USR), command=readRegister(SPI_USR2), length=readRegister(SPI_MISO_DLEN);
    try{
      writeRegister(SPI_MISO_DLEN,23);
      writeRegister(SPI_USR,0x90000000);
      writeRegister(SPI_USR2,0x7000009f); // JEDEC RDID
      writeRegister(SPI_W0,0);
      writeRegister(SPI,SPI_CMD_USR);
      for(int i=0;i<10;i++)if((readRegister(SPI)&SPI_CMD_USR)==0)return readRegister(SPI_W0);
      throw new IOException("플래시 ID 읽기 시간이 초과됐습니다");
    }finally{
      writeRegister(SPI_USR,user);
      writeRegister(SPI_USR2,command);
      writeRegister(SPI_MISO_DLEN,length);
    }
  }

  private int readRegister(int address) throws IOException {
    return ByteBuffer.wrap(command(READ_REG,words(address),0,0,900),4,4)
        .order(ByteOrder.LITTLE_ENDIAN).getInt();
  }

  private void writeRegister(int address,int value) throws IOException {
    command(WRITE_REG,words(address,value,-1,0),0,0,900);
  }

  private String flashDigest(int address,int length) throws IOException {
    byte[] response=command(FLASH_MD5,words(address,length,0,0),0,32,12000);
    String digest=new String(response,8,32,StandardCharsets.US_ASCII);
    if(!digest.matches("[0-9a-f]{32}"))throw new IOException("ESP32의 플래시 검증 응답이 잘못됐습니다");
    return digest;
  }

  private byte[] command(int op,byte[] data,int checksum,int resultLength,int timeoutMs) throws IOException {
    byte[] request=ByteBuffer.allocate(8+data.length).order(ByteOrder.LITTLE_ENDIAN)
        .put((byte)0).put((byte)op).putShort((short)data.length).putInt(checksum).put(data).array();
    ByteArrayOutputStream slip=new ByteArrayOutputStream(request.length+12);
    slip.write(0xc0);
    for(byte b:request){
      int value=b&255;
      if(value==0xc0||value==0xdb){slip.write(0xdb);slip.write(value==0xc0?0xdc:0xdd);}
      else slip.write(value);
    }
    slip.write(0xc0);
    serial.write(slip.toByteArray());
    long deadline=System.nanoTime()+timeoutMs*1000000L;
    byte[] reply;
    while((reply=readFrame(deadline))!=null){
      if(reply.length<8||reply[0]!=1||(reply[1]&255)!=op)continue;
      if(op==SYNC)return reply;
      int statusAt=8+resultLength;
      if(reply.length<statusAt+2||reply[statusAt]!=0)
        throw new IOException(String.format(java.util.Locale.ROOT,"ESP32 명령 %02X 실패",op));
      return reply;
    }
    throw new IOException(String.format(java.util.Locale.ROOT,"ESP32 명령 %02X 응답 시간 초과",op));
  }

  private byte[] readFrame(long deadline) throws IOException {
    while(System.nanoTime()<deadline){
      if(nextByte==inputLength){
        inputLength=serial.read(input,Math.max(1,(int)Math.min(50,(deadline-System.nanoTime())/1000000L)));
        nextByte=0;
        if(inputLength<=0){inputLength=0;continue;}
      }
      int value=input[nextByte++]&255;
      if(value==0xc0){
        byte[] packet=framed&&!escaped&&frameLength>0?Arrays.copyOf(frame,frameLength):null;
        framed=true;escaped=false;frameLength=0;
        if(packet!=null)return packet;
      }else if(framed){
        if(escaped){
          escaped=false;
          if(value==0xdc)value=0xc0;
          else if(value==0xdd)value=0xdb;
          else {framed=false;continue;}
        }else if(value==0xdb){escaped=true;continue;}
        if(frameLength==frame.length){framed=false;continue;}
        frame[frameLength++]=(byte)value;
      }
    }
    return null;
  }

  private String drain() throws IOException {
    framed=escaped=false;
    frameLength=nextByte=inputLength=0;
    ByteArrayOutputStream banner=new ByteArrayOutputStream();
    for(int i=0;i<20;i++){
      int size=serial.read(input,15);
      if(size==0)break;
      banner.write(input,0,size);
    }
    return new String(banner.toByteArray(),StandardCharsets.US_ASCII);
  }

  private static byte[] words(int... values){
    ByteBuffer bytes=ByteBuffer.allocate(values.length*4).order(ByteOrder.LITTLE_ENDIAN);
    for(int value:values)bytes.putInt(value);
    return bytes.array();
  }

  private static void pause(int millis) throws IOException {
    try{Thread.sleep(millis);}
    catch(InterruptedException error){Thread.currentThread().interrupt();throw new IOException("ESP32 연결 작업이 중단됐습니다",error);}
  }

  static byte[] hash(String algorithm,byte[] bytes) {
    try{return MessageDigest.getInstance(algorithm).digest(bytes);}
    catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
  }

  static String hex(byte[] bytes){
    final String digits="0123456789abcdef";
    StringBuilder value=new StringBuilder(bytes.length*2);
    for(byte b:bytes)value.append(digits.charAt((b&255)>>>4)).append(digits.charAt(b&15));
    return value.toString();
  }
}
