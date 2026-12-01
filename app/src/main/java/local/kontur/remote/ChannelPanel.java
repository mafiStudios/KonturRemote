package local.kontur.remote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.Locale;

final class ChannelPanel extends LinearLayout {
 private final Snapshot.Channel[] channels;
 private final TextView details;
 private final BandPlot plot;

 ChannelPanel(Context context,byte[] snapshot,Snapshot.Channel[] channels){
  super(context);
  this.channels=channels;
  setOrientation(VERTICAL);
  int padding=dp(16);
  setPadding(padding,0,padding,padding);

  int slot=Snapshot.u(snapshot,0)|(Snapshot.u(snapshot,1)<<8);
  TextView preset=new TextView(context);
  preset.setText((slot==0?"Пресет из файла":"Пресет "+slot)+" · "+Snapshot.name(snapshot,2,32));
  addView(preset);

  Spinner picker=new Spinner(context);
  picker.setContentDescription("Вход или выход");
  String[] labels=new String[channels.length];
  for(int i=0;i<channels.length;i++){
   String number=i<8?"Вход "+(i+1):"Выход "+(i-7);
   labels[i]=channels[i].name.isEmpty()?number:number+" · "+channels[i].name;
  }
  ArrayAdapter<String> adapter=new ArrayAdapter<>(context,android.R.layout.simple_spinner_item,labels);
  adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
  picker.setAdapter(adapter);
  addView(picker);

  ScrollView content=new ScrollView(context);
  content.setFillViewport(false);
  LinearLayout body=new LinearLayout(context);
  body.setOrientation(VERTICAL);
  content.addView(body);
  int screenHeight=getResources().getDisplayMetrics().heightPixels;
  addView(content,new LayoutParams(LayoutParams.MATCH_PARENT,Math.min(dp(420),screenHeight/2)));

  plot=new BandPlot(context);
  body.addView(plot,new LayoutParams(LayoutParams.MATCH_PARENT,dp(190)));
  details=new TextView(context);
  details.setTextIsSelectable(true);
  details.setTextSize(15);
  details.setPadding(0,dp(12),0,0);
  body.addView(details);
  picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
   @Override public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
    showChannel(position);
    content.scrollTo(0,0);
   }
   @Override public void onNothingSelected(AdapterView<?> parent){}
  });
  showChannel(0);
 }

 private void showChannel(int index){
  Snapshot.Channel channel=channels[index];
  plot.setChannel(channel);
  StringBuilder text=new StringBuilder();
  text.append(channel.group).append(" · ").append(channel.name).append('\n');
  text.append(String.format(Locale.ROOT,"Gain %+.2f дБ · 0x%08X%n",channel.gainDb,channel.gainRaw));
  text.append("Mute · код ").append(channel.muteRaw).append('\n');
  if(channel.hasDelay)text.append("Задержка · код ").append(channel.delayRaw).append(" (единица уточняется)\n");
  if(channel.hasFilterFrequencyCandidates)
   text.append(String.format(Locale.ROOT,"Фильтры A / B · %.3f / %.3f Гц (предварительно)%n",channel.filterFrequencyAHz,channel.filterFrequencyBHz));
  if(channel.eqBands.length>0){
   if(Double.isFinite(Snapshot.peqResponseDb(channel,1000)))
    text.append("\nЛиния — АЧХ PEQ по коэффициентам из BIN. Точки — настройки полос. Линии A/B — частоты фильтров-кандидатов.\n");
   else text.append("\nДоступны точки полос PEQ. Для кривой не хватает подтверждённых данных.\n");
   text.append("\nПолосы PEQ · предварительные данные\n");
   for(Snapshot.EqBand band:channel.eqBands)
    text.append(String.format(Locale.ROOT,"%02d   %.3f Гц   Q %.3f   %+.2f дБ%n",band.number,band.frequencyHz,band.q,band.gainDb));
  }else text.append("\nДля этого канала полосы PEQ недоступны.\n");
  details.setText(text);
 }

 private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}

 private static final class BandPlot extends View {
  private static final float[] TICKS={20,100,1000,10000,20000};
  private static final String[] LABELS={"20","100","1k","10k","20k"};
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float scale;
  private Snapshot.Channel channel;

  BandPlot(Context context){
   super(context);
   scale=getResources().getDisplayMetrics().density;
  }
  void setChannel(Snapshot.Channel data){
   channel=data;
   boolean available=data.eqBands.length>0||data.hasFilterFrequencyCandidates;
   setVisibility(available?VISIBLE:GONE);
   setContentDescription("График настроек PEQ. Точки показывают частоту и Gain полосы. Вертикальные линии показывают частоты фильтров-кандидатов. Значения доступны под графиком.");
   invalidate();
  }
  private float x(double hz,float left,float right){
   return left+(float)(Math.log10(hz/20)/3)*(right-left);
  }
  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   if(channel==null)return;
   float left=38*scale,right=getWidth()-22*scale,top=32*scale,bottom=getHeight()-24*scale;
   if(right<=left||bottom<=top)return;
   canvas.drawColor(Color.rgb(17,26,38));
   paint.setTextSize(11*scale);
   paint.setColor(Color.rgb(226,236,248));
   canvas.drawText("Полосы PEQ · Гц / дБ",left,18*scale,paint);

   double[] response=new double[181];
   double limit=6;
   for(int i=0;i<response.length;i++){
    response[i]=Snapshot.peqResponseDb(channel,20*Math.pow(1000,i/(double)(response.length-1)));
    if(Double.isFinite(response[i]))limit=Math.max(limit,Math.min(120,Math.ceil(Math.abs(response[i])/6)*6));
   }
   for(Snapshot.EqBand band:channel.eqBands)limit=Math.max(limit,Math.ceil(Math.abs(band.gainDb)/6)*6);
   for(int i=0;i<TICKS.length;i++){
    float x=x(TICKS[i],left,right);
    paint.setColor(Color.rgb(49,67,88));
    canvas.drawLine(x,top,x,bottom,paint);
    paint.setColor(Color.rgb(202,214,228));
    canvas.drawText(LABELS[i],x-paint.measureText(LABELS[i])/2,bottom+15*scale,paint);
   }
   for(int row=-1;row<=1;row++){
    float y=(top+bottom)/2-row*(bottom-top)/2;
    paint.setColor(Color.rgb(73,95,119));
    canvas.drawLine(left,y,right,y,paint);
    paint.setColor(Color.rgb(202,214,228));
    canvas.drawText(String.valueOf((int)(row*limit)),4*scale,y+4*scale,paint);
   }
   if(channel.hasFilterFrequencyCandidates){
    filter(canvas,channel.filterFrequencyAHz,"A",left,right,top,bottom);
    filter(canvas,channel.filterFrequencyBHz,"B",left,right,top,bottom);
   }
   Path responsePath=new Path();
   boolean drawing=false;
   for(int i=0;i<response.length;i++){
    if(!Double.isFinite(response[i])){drawing=false;continue;}
    float px=left+i*(right-left)/(response.length-1);
    float py=(top+bottom)/2-(float)(Math.max(-limit,Math.min(limit,response[i]))/limit)*(bottom-top)/2;
    if(drawing)responsePath.lineTo(px,py);
    else responsePath.moveTo(px,py);
    drawing=true;
   }
   paint.setColor(Color.rgb(94,213,225));
   paint.setStrokeWidth(2*scale);
   paint.setStyle(Paint.Style.STROKE);
   canvas.drawPath(responsePath,paint);
   paint.setStyle(Paint.Style.FILL);
   paint.setStrokeWidth(0);
   for(Snapshot.EqBand band:channel.eqBands){
    if(band.frequencyHz<20||band.frequencyHz>20000)continue;
    float px=x(band.frequencyHz,left,right);
    float py=(top+bottom)/2-(float)(band.gainDb/limit)*(bottom-top)/2;
    paint.setColor(band.matchesNeutralPattern()?Color.rgb(125,149,175):Color.rgb(94,213,225));
    canvas.drawCircle(px,py,4*scale,paint);
   }
  }
  private void filter(Canvas canvas,double hz,String label,float left,float right,float top,float bottom){
   if(hz<20||hz>20000)return;
   float px=x(hz,left,right);
   paint.setColor(Color.rgb(255,195,114));
   canvas.drawLine(px,top,px,bottom,paint);
   canvas.drawText(label,px-4*scale,top-3*scale,paint);
  }
 }
}
