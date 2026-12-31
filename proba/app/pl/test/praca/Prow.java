package pl.test.praca;
import android.net.Uri;import android.content.*;import android.database.*;
public class Prow extends ContentProvider {
  public boolean onCreate(){return true;}
  public Cursor query(Uri u,String[] a,String b,String[] c,String d){MatrixCursor m=new MatrixCursor(new String[]{"a"});m.addRow(new Object[]{1});return m;}
  public String getType(Uri u){return null;} public Uri insert(Uri u,ContentValues v){return null;}
  public int delete(Uri u,String s,String[] a){return 0;} public int update(Uri u,ContentValues v,String s,String[] a){return 0;}
}
