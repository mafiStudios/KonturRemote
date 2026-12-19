package local.kontur.diagnostics;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

public final class DiagnosticsShareProvider extends ContentProvider {
 @Override public boolean onCreate(){return true;}

 static boolean validName(String name){
  return name!=null&&name.matches("Kontur-[0-9]+\\.zip");
 }

 private File archive(Uri uri)throws FileNotFoundException{
  String name=uri.getLastPathSegment();
  if(uri.getPathSegments().size()!=1||!validName(name))throw new FileNotFoundException();
  File file=new File(getContext().getCacheDir(),name);
  if(!file.isFile())throw new FileNotFoundException();
  return file;
 }

 @Override public String getType(Uri uri){return "application/zip";}

 @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
  if(!"r".equals(mode))throw new FileNotFoundException();
  return ParcelFileDescriptor.open(archive(uri),ParcelFileDescriptor.MODE_READ_ONLY);
 }

 @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){
  String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
  MatrixCursor result=new MatrixCursor(columns);
  try{
   File file=archive(uri);
   MatrixCursor.RowBuilder row=result.newRow();
   for(String column:columns){
    if(OpenableColumns.DISPLAY_NAME.equals(column))row.add("Kontur-Diagnostics.zip");
    else if(OpenableColumns.SIZE.equals(column))row.add(file.length());
    else row.add(null);
   }
  }catch(FileNotFoundException ignored){}
  return result;
 }

 @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
 @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException();}
 @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
}
