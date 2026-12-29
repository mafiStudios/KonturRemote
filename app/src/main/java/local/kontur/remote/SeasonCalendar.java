package local.kontur.remote;

import java.util.Calendar;

final class SeasonCalendar {
 private SeasonCalendar(){}
 private static final String[] NAMES={"Зима","Весна","Лето","Осень","Новый год"};
 static String label(int season){return "Сезонная · "+NAMES[season];}
 static int current(){
  Calendar c=Calendar.getInstance();
  return forDate(c.get(Calendar.MONTH)+1,c.get(Calendar.DAY_OF_MONTH));
 }
 static int forDate(int month,int day){
  if((month==12&&day>=25)||(month==1&&day<=8))return 4;
  return month==12?0:month/3;
 }
}
