package kr.silvertalk.devkit.guardian;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;

public final class PairImageProvider extends ContentProvider {
  private static final String AUTHORITY="kr.silvertalk.devkit.guardian.pairing";
  private static final long TTL=15*60*1000L;

  static Uri store(Context context,Bitmap image)throws IOException{
    File cache=new File(context.getCacheDir(),"pairing");
    if(!cache.isDirectory()&&!cache.mkdirs())throw new IOException("Pairing cache unavailable");
    File[] existing=cache.listFiles();
    if(existing!=null)for(File file:existing)if(expired(file))file.delete();
    File file=new File(cache,UUID.randomUUID()+".png");
    try(FileOutputStream output=new FileOutputStream(file)){
      if(!image.compress(Bitmap.CompressFormat.PNG,100,output))throw new IOException("QR encoding failed");
    }catch(IOException failure){file.delete();throw failure;}
    return Uri.parse("content://"+AUTHORITY+"/"+file.getName());
  }

  private static boolean expired(File file){return System.currentTimeMillis()-file.lastModified()>=TTL;}

  private File lookup(Uri uri)throws FileNotFoundException{
    String name=uri.getLastPathSegment();
    if(uri.getPathSegments().size()!=1||name==null||!name.matches("[0-9a-f-]{36}\\.png"))throw new FileNotFoundException();
    File file=new File(new File(getContext().getCacheDir(),"pairing"),name);
    if(!file.isFile()||expired(file))throw new FileNotFoundException();
    return file;
  }

  @Override public boolean onCreate(){return true;}
  @Override public String getType(Uri uri){return "image/png";}
  @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
    if(!"r".equals(mode))throw new FileNotFoundException();
    return ParcelFileDescriptor.open(lookup(uri),ParcelFileDescriptor.MODE_READ_ONLY);
  }

  @Override public Cursor query(Uri uri,String[] projection,String selection,String[] arguments,String sort){
    String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
    MatrixCursor cursor=new MatrixCursor(columns);
    try{
      File file=lookup(uri);
      Object[] row=new Object[columns.length];
      for(int i=0;i<columns.length;i++){
        if(OpenableColumns.DISPLAY_NAME.equals(columns[i]))row[i]="SilverTalk-pairing.png";
        if(OpenableColumns.SIZE.equals(columns[i]))row[i]=file.length();
      }
      cursor.addRow(row);
    }catch(FileNotFoundException ignored){}
    return cursor;
  }

  @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
  @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException();}
  @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
}
