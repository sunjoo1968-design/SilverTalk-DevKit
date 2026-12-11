package kr.silvertalk.devkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class LiveKey {
  private final String alias;
  private final SharedPreferences prefs;

  LiveKey(Context context){this(context,"");}
  LiveKey(Context context,String name){
    String suffix=name.isEmpty()?"":"-"+name;
    alias="silvertalk-live-api"+suffix;
    prefs=context.getSharedPreferences("live-key"+suffix,Context.MODE_PRIVATE);
  }
  boolean configured(){return prefs.contains("sealed");}

  private KeyStore store() throws Exception {
    KeyStore store=KeyStore.getInstance("AndroidKeyStore");
    store.load(null);
    return store;
  }

  String read() throws Exception {
    SecretKey key=(SecretKey)store().getKey(alias,null);
    Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,decode("iv")));
    return new String(cipher.doFinal(decode("sealed")),StandardCharsets.UTF_8);
  }

  void save(String value) throws Exception {
    SecretKey key=(SecretKey)store().getKey(alias,null);
    if(key==null){
      KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
      generator.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
      key=generator.generateKey();
    }
    Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE,key);
    prefs.edit().putString("iv",encode(cipher.getIV()))
        .putString("sealed",encode(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)))).apply();
  }

  void clear(){prefs.edit().clear().apply();}
  private byte[] decode(String field){return Base64.decode(prefs.getString(field,""),Base64.NO_WRAP);}
  private static String encode(byte[] bytes){return Base64.encodeToString(bytes,Base64.NO_WRAP);}
}
