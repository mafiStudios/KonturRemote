package local.kontur.remote;

public final class SeasonCalendarTest {
 public static void main(String[] args){
  int[][] dates={{12,24,0},{12,25,4},{12,31,4},{1,1,4},{1,8,4},{1,9,0},{2,28,0},{2,29,0},
   {3,1,1},{5,31,1},{6,1,2},{8,31,2},{9,1,3},{11,30,3},{12,1,0}};
  for(int[] date:dates)if(SeasonCalendar.forDate(date[0],date[1])!=date[2])throw new AssertionError(date[0]+"/"+date[1]);
 }
}
