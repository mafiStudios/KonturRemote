package local.kontur.remote;

/** Locale-tolerant numeric field parsing, shared by every numeric control. */
final class ControlNumber {
 private ControlNumber(){}
 static double parse(String text){
  try{double value=Double.parseDouble(text.trim().replace(',','.'));if(Double.isFinite(value))return value;}
  catch(NumberFormatException ignored){}
  throw new IllegalArgumentException("Введи число");
 }
 static boolean inRange(double number,double min,double max){return Double.isFinite(number)&&number>=min&&number<=max;}
 static double clamp(double value,double min,double max){return Math.max(min,Math.min(max,value));}
 static double sliderValue(double min,double max,int length,int progress){
  if(length<=0||progress<=0)return min;
  if(progress>=length)return max;
  return clamp(min+(max-min)*progress/length,min,max);
 }
 static int sliderProgress(double min,double max,int length,double value){
  if(length<=0||max<=min||value<=min)return 0;
  if(value>=max)return length;
  return (int)Math.round((value-min)*length/(max-min));
 }
}
