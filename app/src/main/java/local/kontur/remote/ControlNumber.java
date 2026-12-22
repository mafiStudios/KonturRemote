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
}
