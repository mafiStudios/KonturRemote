package local.kontur.remote;

import java.util.Locale;

public final class MeterPresentationTest {
 public static void main(String[] args){
  long absent=MeterPresentation.key(Double.NaN,false);
  if(absent!=MeterPresentation.MISSING || !MeterPresentation.label(absent,false,Locale.US).equals("Нет данных"))throw new AssertionError("missing data");
  if(MeterPresentation.key(Double.POSITIVE_INFINITY,true)!=absent)throw new AssertionError("invalid data");
  if(MeterPresentation.key(Double.NEGATIVE_INFINITY,false)!=MeterPresentation.SILENT || MeterPresentation.missing(Double.NEGATIVE_INFINITY))throw new AssertionError("silence is measured, not missing");
  if(MeterPresentation.key(-61,true)!=MeterPresentation.BELOW || MeterPresentation.key(-60,true)==MeterPresentation.BELOW)throw new AssertionError("floor");
  if(MeterPresentation.key(-12.31,false)!=MeterPresentation.key(-12.32,false))throw new AssertionError("same displayed reading");
  if(!MeterPresentation.label(MeterPresentation.key(12.32,true),true,Locale.US).equals("+12.3 dBu"))throw new AssertionError("positive caption");
  if(MeterPresentation.key(-12.31,false)==absent)throw new AssertionError("finite recovery");
 }
}
