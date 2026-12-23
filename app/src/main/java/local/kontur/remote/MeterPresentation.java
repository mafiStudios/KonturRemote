package local.kontur.remote;

import java.util.Locale;

/** Presentation state only: unavailable readings are not a measured zero level. */
final class MeterPresentation {
 static final long MISSING=Long.MIN_VALUE,SILENT=Long.MIN_VALUE+1,BELOW=Long.MIN_VALUE+2;
 private MeterPresentation(){}
 static long key(double db,boolean floor){
  if(db==Double.NEGATIVE_INFINITY)return floor?BELOW:SILENT;
  if(!Double.isFinite(db))return MISSING;
  if(floor&&db<-60)return BELOW;
  return Math.round(Math.max(-10000,Math.min(10000,db))*10);
 }
 static String label(long key,boolean signed,Locale locale){
  if(key==MISSING)return "Нет данных";
  if(key==SILENT)return "−∞ dBu";
  if(key==BELOW)return "< −60 dBu";
  return String.format(locale,signed?"%+.1f dBu":"%.1f dBu",key/10.0);
 }
 static boolean missing(double db){return Double.isNaN(db)||db==Double.POSITIVE_INFINITY;}
}
