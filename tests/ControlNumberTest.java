package local.kontur.remote;
public final class ControlNumberTest {
 private static void slider(double low,double high,double step,int decimals){
  int length=(int)Math.min(10000,Math.round((high-low)/step));
  if(ControlNumber.sliderValue(low,high,length,-1)!=low||ControlNumber.sliderValue(low,high,length,length+1)!=high||ControlNumber.sliderProgress(low,high,length,low-1)!=0||ControlNumber.sliderProgress(low,high,length,high+1)!=length)throw new AssertionError("Clamped travel");
  double previous=low;
  for(int p=0;p<=length;p++){
   double value=ControlNumber.sliderValue(low,high,length,p);
   double shown=ControlNumber.parse(String.format(java.util.Locale.US,"%."+decimals+"f",value));
   if(!ControlNumber.inRange(value,low,high)||!ControlNumber.inRange(shown,low,high)||value<previous||ControlNumber.sliderProgress(low,high,length,value)!=p)throw new AssertionError("Invalid slider position "+p);
   previous=value;
  }
  if(ControlNumber.clamp(low-step,low,high)!=low||ControlNumber.clamp(high+step,low,high)!=high)throw new AssertionError("Button bounds");
 }
 public static void main(String[] args){
  if(ControlNumber.parse("-11,25")!=-11.25||ControlNumber.parse(" 15.00 ")!=15||ControlNumber.parse("0,104")!=.104)throw new AssertionError("Decimal input");
  for(String invalid:new String[]{"", "-", "NaN", "Infinity", "12,3,4", "1e999"})try{ControlNumber.parse(invalid);throw new AssertionError(invalid);}catch(IllegalArgumentException expected){}
  if(!ControlNumber.inRange(-40,-40,15)||!ControlNumber.inRange(15,-40,15)||ControlNumber.inRange(15.01,-40,15))throw new AssertionError("Boundary validation");
  slider(-40,0,.25,2); // mixer
  slider(-20,20,.25,2); // compressor threshold
  slider(1,16,1,2);
  slider(1,20,1,0);
  slider(.1,1000,10,1);
  slider(.2,1000,10,1);
 }
}
