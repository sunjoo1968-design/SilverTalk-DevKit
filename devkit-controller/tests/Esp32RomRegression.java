package kr.silvertalk.devkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

final class Esp32RomRegression {
  private static void check(boolean result){if(!result)throw new AssertionError();}

  private static class SimulatedRom implements Esp32Rom.Serial {
    private final byte[] flash=new byte[1024*1024];
    private byte[] response;
    private int offset, declaredLength, nextBlock;
    private boolean partitionMatches=true, corruptNvs, eraseStarted;

    SimulatedRom(){Arrays.fill(flash,(byte)0xff);}
    @Override public void lines(boolean dtr,boolean rts) {}

    @Override public void write(byte[] encoded){
      ByteArrayOutputStream decoded=new ByteArrayOutputStream();
      check((encoded[0]&255)==0xc0&&(encoded[encoded.length-1]&255)==0xc0);
      for(int i=1;i<encoded.length-1;i++){
        int c=encoded[i]&255;
        if(c==0xdb)c=(encoded[++i]&255)==0xdc?0xc0:0xdb;
        decoded.write(c);
      }
      ByteBuffer in=ByteBuffer.wrap(decoded.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
      check(in.get()==0);
      int op=in.get()&255, count=in.getShort()&0xffff, checksum=in.getInt();
      check(count==in.remaining());
      int value=0;
      byte[] data=new byte[0];
      if(op==0x0a){
        switch(in.getInt()){
          case 0x40001000:value=0x00f01d83;break;
          case 0x3ff42080:value=0x16405e;break;
          case 0x3ff4201c:value=0xc0db0000;break;
          default:break;
        }
      }else if(op==0x02){
        declaredLength=in.getInt();
        check(in.getInt()==(declaredLength+1023)/1024&&in.getInt()==1024);
        check(in.getInt()==Esp32Rom.APP_ADDRESS);
        eraseStarted=true;
      }else if(op==0x03){
        check(eraseStarted&&in.getInt()==1024&&in.getInt()==nextBlock);
        check(in.getInt()==0&&in.getInt()==0);
        int position=Esp32Rom.APP_ADDRESS+nextBlock++*1024;
        int sum=0xef;
        for(int i=0;i<1024;i++){byte b=in.get();flash[position+i]=b;sum^=b&255;}
        check(sum==checksum);
      }else if(op==0x13){
        int address=in.getInt(), length=in.getInt();
        String digest;
        if(address==0x8000&&length==0xc00)
          digest=partitionMatches?"5d61d196adc3dba01928f264eb169be7":"00000000000000000000000000000000";
        else{
          if(address==0x9000&&corruptNvs&&eraseStarted)flash[0x9000]=0;
          digest=Esp32Rom.hex(Esp32Rom.hash("MD5",Arrays.copyOfRange(flash,address,address+length)));
        }
        data=digest.getBytes(StandardCharsets.US_ASCII);
      }
      byte[] reply=ByteBuffer.allocate(12+data.length).order(ByteOrder.LITTLE_ENDIAN)
          .put((byte)1).put((byte)op).putShort((short)(data.length+4)).putInt(value).put(data).array();
      ByteArrayOutputStream wire=new ByteArrayOutputStream();
      wire.write(0xc0);
      for(byte raw:reply){
        int c=raw&255;
        if(c==0xc0||c==0xdb){wire.write(0xdb);wire.write(c==0xc0?0xdc:0xdd);}
        else wire.write(c);
      }
      wire.write(0xc0);
      response=wire.toByteArray();
      offset=0;
    }

    @Override public int read(byte[] out,int timeout){
      if(response==null||offset==response.length)return 0;
      int size=Math.min(7,response.length-offset);
      System.arraycopy(response,offset,out,0,size);
      offset+=size;
      return size;
    }
  }

  public static void main(String[] args) throws Exception {
    byte[] image=Files.readAllBytes(Paths.get(args.length==0?
        "releases/SilverTalk-DevKit-1.9.1-update.bin":args[0]));
    SimulatedRom transport=new SimulatedRom();
    Esp32Rom rom=new Esp32Rom(transport);
    rom.connect();
    rom.checkBoard();
    check(!transport.eraseStarted);
    int[] progress={0};
    rom.install(image,pct->{check(pct>=progress[0]);progress[0]=pct;},s->{});
    check(progress[0]==100&&transport.eraseStarted);
    check(Arrays.equals(image,Arrays.copyOfRange(transport.flash,Esp32Rom.APP_ADDRESS,
        Esp32Rom.APP_ADDRESS+image.length)));
    int paddedEnd=Esp32Rom.APP_ADDRESS+(image.length+1023)/1024*1024;
    for(int i=Esp32Rom.APP_ADDRESS+image.length;i<paddedEnd;i++)check(transport.flash[i]==(byte)0xff);
    rom.restart();

    SimulatedRom wrongTable=new SimulatedRom();
    wrongTable.partitionMatches=false;
    Esp32Rom mismatched=new Esp32Rom(wrongTable);
    mismatched.connect();
    try{mismatched.checkBoard();throw new AssertionError();}
    catch(IOException expected){check(expected.getMessage().contains("파티션")&&!wrongTable.eraseStarted);}

    SimulatedRom changedNvs=new SimulatedRom();
    changedNvs.corruptNvs=true;
    Esp32Rom protectedUpdate=new Esp32Rom(changedNvs);
    protectedUpdate.connect();
    protectedUpdate.checkBoard();
    try{protectedUpdate.install(image,pct->{},s->{});throw new AssertionError();}
    catch(IOException expected){check(expected.getMessage().contains("Wi-Fi 설정"));}
    System.out.println("PASS: read-only probe, SLIP framing, app-only write and padding, partition guard, NVS check");
  }
}
