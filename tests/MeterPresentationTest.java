package local.kontur.remote;

import java.util.Locale;

public final class MeterPresentationTest {
 public static void main(String[] args){
  for(double db:new double[]{Double.NaN,Double.NEGATIVE_INFINITY,Double.POSITIVE_INFINITY,-60,-40})
   if(MeterPresentation.segments(db)!=0)throw new AssertionError("Invalid signal "+db);
  double[] levels={-0.01,0,0.01,14.99,15,15.01,24};
  int[] colors={MeterPresentation.BLUE,MeterPresentation.BLUE,MeterPresentation.YELLOW,MeterPresentation.YELLOW,
   MeterPresentation.YELLOW,MeterPresentation.RED,MeterPresentation.RED};
  for(int i=0;i<levels.length;i++)
   if(MeterPresentation.color(MeterPresentation.segments(levels[i])-1)!=colors[i])throw new AssertionError("Meter "+levels[i]);
  PeakHold hold=new PeakHold();
  if(hold.update(24,false,0)!=24||hold.update(8,false,799)!=24||hold.update(8,false,800)!=8||
     hold.update(8,true,810)!=0)throw new AssertionError("peak");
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
