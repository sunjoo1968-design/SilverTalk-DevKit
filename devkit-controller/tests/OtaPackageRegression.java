package kr.silvertalk.devkit;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

final class OtaPackageRegression {
  private static void check(boolean pass){if(!pass)throw new AssertionError();}

  private static void reject(byte[] manifest,byte[] image,byte[] key,String expected) throws IOException {
    ByteArrayOutputStream tampered=new ByteArrayOutputStream();
    try(ZipOutputStream zip=new ZipOutputStream(tampered)){
      zip.putNextEntry(new ZipEntry("manifest.txt"));
      zip.write(manifest);
      zip.putNextEntry(new ZipEntry("firmware.bin"));
      zip.write(image);
    }
    try{
      OtaUpdate.load(new ByteArrayInputStream(tampered.toByteArray()),key);
      throw new AssertionError("Tampered OTA was accepted");
    }catch(IOException error){check(error.getMessage().contains(expected));}
  }

  public static void main(String[] args) throws Exception {
    if(args.length!=1)throw new IllegalArgumentException("Pass the OTA ZIP path as the only argument.");
    String release=args[0];
    byte[] key=Files.readAllBytes(Paths.get("devkit-controller/firmware/main/ota_public_key.der"));
    OtaUpdate.Package valid=OtaUpdate.load(Files.newInputStream(Paths.get(release)),key);
    byte[] manifest;
    try(ZipFile zip=new ZipFile(release)){
      try(java.io.InputStream input=zip.getInputStream(zip.getEntry("manifest.txt"))){
        manifest=OtaUpdate.readBounded(input,320);
      }
    }
    byte[] changed=Arrays.copyOf(valid.image,valid.image.length);
    changed[changed.length-1]^=1;
    reject(manifest,changed,key,"SHA-256");
    byte[] claimedVersion=new String(manifest,StandardCharsets.US_ASCII)
        .replace("STOTA1 "+valid.version,"STOTA1 999.0.0").getBytes(StandardCharsets.US_ASCII);
    reject(claimedVersion,valid.image,key,"OTA 서명");
    System.out.println("PASS: real signed OTA package, modified payload rejected, forged version rejected");
  }
}
