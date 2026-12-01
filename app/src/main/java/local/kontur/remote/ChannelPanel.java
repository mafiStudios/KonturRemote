package local.kontur.remote;

import android.content.Context;
import android.app.AlertDialog;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;
import java.io.IOException;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.DashPathEffect;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.Locale;

final class ChannelPanel extends LinearLayout {
 private Snapshot.Channel[] channels;
 private byte[] draft;
 private final Export export;
 private final Button save;
 private final Button edit;
 interface Export {void save(byte[] snapshot);}
 private final TextView details;
 private final BandPlot plot;

 ChannelPanel(Context context,byte[] snapshot,Snapshot.Channel[] channels,Export export){
  super(context);
  this.channels=channels;
  this.draft=snapshot;
  this.export=export;
  setBackgroundColor(Color.rgb(20,29,42));
  setOrientation(VERTICAL);
  int padding=dp(16);
  setPadding(padding,0,padding,padding);

  int slot=Snapshot.u(snapshot,0)|(Snapshot.u(snapshot,1)<<8);
  TextView preset=new TextView(context);
  preset.setText((slot==0?"Пресет из файла":"Пресет "+slot)+" · "+Snapshot.name(snapshot,2,32));
  preset.setTextSize(15);
  preset.setTextColor(Color.rgb(192,207,223));
  preset.setPadding(0,dp(9),0,dp(5));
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
  addView(picker,new LayoutParams(LayoutParams.MATCH_PARENT,dp(46)));

  LinearLayout actions=new LinearLayout(context);
  actions.setOrientation(HORIZONTAL);
  edit=new Button(context);
  edit.setText("Править PEQ");
  edit.setOnClickListener(v->chooseBand(picker.getSelectedItemPosition()));
  actions.addView(edit,new LayoutParams(0,dp(48),1));
  save=new Button(context);
  save.setText("Сохранить BIN");
  save.setEnabled(false);
  save.setOnClickListener(v->this.export.save(draft));
  actions.addView(save,new LayoutParams(0,dp(48),1));
  addView(actions);

  ScrollView content=new ScrollView(context);
  content.setFillViewport(false);
  LinearLayout body=new LinearLayout(context);
  body.setOrientation(VERTICAL);
  content.addView(body);
  int screenHeight=getResources().getDisplayMetrics().heightPixels;
  addView(content,new LayoutParams(LayoutParams.MATCH_PARENT,Math.min(dp(460),screenHeight*42/100)));

  plot=new BandPlot(context);
  body.addView(plot,new LayoutParams(LayoutParams.MATCH_PARENT,dp(230)));
  details=new TextView(context);
  details.setTextIsSelectable(true);
  details.setTextSize(15);
  details.setTextColor(Color.rgb(227,235,245));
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
  edit.setEnabled(channel.eqBands.length>0);
  StringBuilder text=new StringBuilder();
  text.append(channel.group).append(" · ").append(channel.name).append('\n');
  text.append(String.format(Locale.ROOT,"Gain %+.2f дБ · 0x%08X%n",channel.gainDb,channel.gainRaw));
  text.append("Mute · код ").append(channel.muteRaw).append('\n');
  if(channel.hasDelay)text.append("Задержка · код ").append(channel.delayRaw).append(" (единица уточняется)\n");
  if(channel.hasFilterFrequencyCandidates)
   text.append(String.format(Locale.ROOT,"Фильтры A / B · %.3f / %.3f Гц (предварительно)%n",channel.filterFrequencyAHz,channel.filterFrequencyBHz));
  if(channel.eqBands.length>0){
   if(Snapshot.hasCrossover(channel))text.append("\nБирюзовая — PEQ и кроссовер. Серая — только PEQ.\n");
   else text.append("\nБирюзовая — АЧХ PEQ. Горизонтальная линия означает ровную АЧХ.\n");
   if(Snapshot.hasUnresolvedPeqFlags(channel))text.append("Пунктир — расчёт по коэффициентам. Состояние отдельных полос уточняется.\n");
   text.append("\nПолосы PEQ · предварительные данные\n");
   for(Snapshot.EqBand band:channel.eqBands)
    text.append(String.format(Locale.ROOT,"%02d   %.3f Гц   Q %.3f   %+.2f дБ%n",band.number,band.frequencyHz,band.q,band.gainDb));
  }else text.append("\nДля этого канала полосы PEQ недоступны.\n");
  details.setText(text);
 }

 private void chooseBand(int index){
  if(index<0||index>=channels.length)return;
  Snapshot.EqBand[] bands=channels[index].eqBands;
  String[] labels=new String[bands.length];
  for(int i=0;i<bands.length;i++)
   labels[i]=String.format(Locale.ROOT,"Полоса %d · %.1f Гц · %+.2f дБ",bands[i].number,bands[i].frequencyHz,bands[i].gainDb);
  new AlertDialog.Builder(getContext()).setTitle("Офлайн-правка PEQ")
   .setItems(labels,(dialog,band)->editBand(index,bands[band])).setNegativeButton("Отмена",null).show();
 }

 private void editBand(int index,Snapshot.EqBand band){
  LinearLayout form=new LinearLayout(getContext());
  form.setOrientation(VERTICAL);
  form.setPadding(dp(20),dp(8),dp(20),0);
  EditText frequency=numberField(form,"Частота, Гц",band.frequencyHz);
  EditText quality=numberField(form,"Добротность Q",band.q);
  EditText gain=numberField(form,"Усиление, дБ",band.gainDb);
  AlertDialog dialog=new AlertDialog.Builder(getContext()).setTitle("Полоса "+band.number+" · офлайн")
   .setView(form).setNegativeButton("Отмена",null).setPositiveButton("Применить к графику",null).create();
  dialog.show();
  dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   try{
    byte[] updated=Snapshot.editPeqPreview(draft,index,band.number,number(frequency),number(quality),number(gain));
    Snapshot.Channel[] decoded=Snapshot.channels(updated);
    draft=updated;
    channels=decoded;
    save.setEnabled(true);
    showChannel(index);
    dialog.dismiss();
   }catch(IOException|IllegalArgumentException error){
    Toast.makeText(getContext(),error instanceof IOException?error.getMessage():
     "Введите 20–20 000 Гц, Q 0,1–72,134 и Gain от −9 до +5 дБ",Toast.LENGTH_LONG).show();
   }
  });
 }

 private EditText numberField(LinearLayout form,String label,double value){
  TextView caption=new TextView(getContext());
  caption.setText(label);
  form.addView(caption);
  EditText input=new EditText(getContext());
  input.setInputType(2|4096|8192);
  input.setSingleLine(true);
  input.setText(Double.toString(value));
  input.setSelectAllOnFocus(true);
  form.addView(input);
  return input;
 }

 private double number(EditText field){
  return Double.parseDouble(field.getText().toString().trim().replace(',','.'));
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
   canvas.drawText("АЧХ канала · дБ / Гц",left,18*scale,paint);

   final double upper=12, lower=-60;
   for(int i=0;i<TICKS.length;i++){
    float x=x(TICKS[i],left,right);
    paint.setColor(Color.rgb(49,67,88));
    canvas.drawLine(x,top,x,bottom,paint);
    paint.setColor(Color.rgb(202,214,228));
    canvas.drawText(LABELS[i],x-paint.measureText(LABELS[i])/2,bottom+15*scale,paint);
   }
   for(int db=12;db>=-60;db-=12){
    float y=level(db,top,bottom,lower,upper);
    paint.setColor(Color.rgb(73,95,119));
    canvas.drawLine(left,y,right,y,paint);
    paint.setColor(Color.rgb(202,214,228));
    canvas.drawText(String.valueOf(db),4*scale,y+4*scale,paint);
   }
   if(channel.hasFilterFrequencyCandidates){
    filter(canvas,channel.filterFrequencyAHz,"A",left,right,top,bottom);
    filter(canvas,channel.filterFrequencyBHz,"B",left,right,top,bottom);
   }
   if(Snapshot.hasCrossover(channel))curve(canvas,false,Color.rgb(145,162,183),left,right,top,bottom,lower,upper);
   curve(canvas,true,Color.rgb(94,213,225),left,right,top,bottom,lower,upper);
   for(Snapshot.EqBand band:channel.eqBands){
    if(band.frequencyHz<20||band.frequencyHz>20000)continue;
    float px=x(band.frequencyHz,left,right);
    float py=level(band.gainDb,top,bottom,lower,upper);
    paint.setColor(band.matchesNeutralPattern()?Color.rgb(125,149,175):Color.rgb(94,213,225));
    canvas.drawCircle(px,py,4*scale,paint);
   }
  }
  private float level(double db,float top,float bottom,double lower,double upper){
   return bottom-(float)((Math.max(lower,Math.min(upper,db))-lower)/(upper-lower))*(bottom-top);
  }
  private void curve(Canvas canvas,boolean crossover,int color,float left,float right,float top,float bottom,double lower,double upper){
   Path path=new Path();
   boolean drawing=false;
   for(int i=0;i<=240;i++){
    double ratio=i/240.0;
    double db=Snapshot.responseDb(channel,20*Math.pow(1000,ratio),crossover);
    if(!Double.isFinite(db)){drawing=false;continue;}
    float x=left+(float)ratio*(right-left);
    float y=level(db,top,bottom,lower,upper);
    if(drawing)path.lineTo(x,y);
    else path.moveTo(x,y);
    drawing=true;
   }
   paint.setColor(color);
   paint.setStrokeWidth(2*scale);
   paint.setStyle(Paint.Style.STROKE);
   if(Snapshot.hasUnresolvedPeqFlags(channel))paint.setPathEffect(new DashPathEffect(new float[]{5*scale,4*scale},0));
   canvas.drawPath(path,paint);
   paint.setPathEffect(null);
   paint.setStyle(Paint.Style.FILL);
   paint.setStrokeWidth(0);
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
