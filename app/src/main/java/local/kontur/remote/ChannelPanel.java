package local.kontur.remote;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ChannelPanel extends LinearLayout {
 interface Operation {byte[] write(Protocol.Connect connect,Protocol.Log log)throws IOException;}
 interface Apply {void write(ChannelPanel panel,Operation operation);}

 private static final int BACKGROUND=0xff0c1520;
 private static final int CARD=0xff152434;
 private static final int TEXT=Color.rgb(232,239,247);
 private static final int SECONDARY=Color.rgb(171,188,207);
 private static final int ACCENT=0xff72e2cb;

 private final Apply apply;
 private final Spinner picker;
 private final SignalMeter channelMeter;
 private Protocol.MeterReading meterReading;
 private final LinearLayout[] pages=new LinearLayout[4];
 private final Button[] tabs=new Button[4];
 private final ScrollView scroll;
 private int section,pendingMuteChannel=-1;
 private boolean pendingMuteState,stale;
 private final LinearLayout routing;
 private final Button rename,polarity,compressor,digitalSource;
 private final TextView feedback,summary,bandStatus;
 private final Button mute,applyBand,applyDelay,outputGain;
 private final NumberControl delay;
 private final LinearLayout bandButtons,bandFields;
 private final List<Button> bands=new ArrayList<>();
 private final NumberControl frequency,quality,gain;
 private final FilterControls highPass,lowPass;
 private final BandPlot plot;
 private byte[] snapshot;
 private Snapshot.Channel[] channels;
 private int channelIndex,bandIndex;
 private boolean busy;

 ChannelPanel(Context context,byte[] snapshot,Snapshot.Channel[] channels,Apply apply){
  super(context);
  this.snapshot=snapshot;
  this.channels=channels;
  this.apply=apply;
  channelIndex=apply!=null&&channels.length>8?8:0;
  setOrientation(VERTICAL);
  setBackgroundColor(BACKGROUND);
  setPadding(dp(16),0,dp(16),dp(10));

  LinearLayout header=new LinearLayout(context);
  header.setGravity(Gravity.CENTER_VERTICAL);
  picker=new Spinner(context);
  picker.setContentDescription("Выбрать канал");
  bindPicker();
  header.addView(picker,new LayoutParams(0,dp(52),1));
  addView(header);

  LinearLayout channelCard=card(this,"");
  LinearLayout stateRow=new LinearLayout(context);
  stateRow.setGravity(Gravity.CENTER_VERTICAL);
  summary=label("",14,SECONDARY);
  summary.setPadding(0,0,dp(8),0);
  stateRow.addView(summary,new LayoutParams(0,-2,1));
  mute=button("Mute");
  mute.setMinHeight(dp(48));
  mute.setOnClickListener(v->toggleMute());
  stateRow.addView(mute);
  channelCard.addView(stateRow);
  channelMeter=new SignalMeter(context,"Уровень сигнала",false);
  if(apply!=null)channelCard.addView(channelMeter);

  feedback=label("",13,SECONDARY);
  feedback.setPadding(dp(6),dp(4),dp(6),dp(4));
  feedback.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
  feedback.setVisibility(GONE);
  if(apply!=null)addView(feedback);

  LinearLayout sections=new LinearLayout(context);
  String[] names={"Канал","PEQ","Фильтры","Микшер"};
  for(int i=0;i<tabs.length;i++){
   final int page=i;
   Button tab=button(names[i]);
   tab.setTextSize(12);
   tab.setMinimumWidth(0);tab.setMinWidth(0);tab.setPadding(0,0,0,0);
   tab.setOnClickListener(v->showSection(page,true));
   tabs[i]=tab;
   sections.addView(tab,new LayoutParams(0,dp(48),1));
  }
  addView(sections);

  scroll=new ScrollView(context);
  scroll.setFillViewport(true);
  LinearLayout body=column();
  scroll.addView(body);
  for(int i=0;i<pages.length;i++){
   pages[i]=column();
   body.addView(pages[i]);
  }
  addView(scroll,new LayoutParams(LayoutParams.MATCH_PARENT,0,1));

  LinearLayout overview=card(pages[0],"Параметры канала");
  polarity=button("Переключить полярность");
  polarity.setOnClickListener(v->{
   int index=channelIndex;
   byte[] displayed=snapshot;
   boolean invert=!channels[index].inverted;
   write((connect,logger)->Protocol.setVerifiedPolarity(connect,displayed,index,invert,logger));
  });
  if(apply!=null)overview.addView(polarity);
  compressor=button("Порог компрессора OUT1");
  compressor.setOnClickListener(v->chooseCompressorThreshold());
  if(apply!=null)overview.addView(compressor);
  digitalSource=button("Источник IN5/6");
  digitalSource.setOnClickListener(v->chooseDigitalSource());
  if(apply!=null)overview.addView(digitalSource);
  rename=button("Переименовать канал");
  rename.setOnClickListener(v->renameChannel());
  if(apply!=null)overview.addView(rename);
  outputGain=button("Изменить Gain");
  outputGain.setOnClickListener(v->chooseOutputGain());
  if(apply!=null)overview.addView(outputGain);
  LinearLayout delayCard=card(overview,"Задержка");
  delay=new NumberControl(delayCard,"Значение A8",1,0);
  applyDelay=button("Записать задержку");
  applyDelay.setOnClickListener(v->commitDelay());
  if(apply!=null)delayCard.addView(applyDelay);
  plot=new BandPlot(context);
  pages[1].addView(plot,new LayoutParams(LayoutParams.MATCH_PARENT,dp(212)));

  LinearLayout eqCard=card(pages[1],"Параметрический эквалайзер");
  HorizontalScrollView bandScroll=new HorizontalScrollView(context);
  bandScroll.setHorizontalScrollBarEnabled(false);
  bandButtons=new LinearLayout(context);
  bandScroll.addView(bandButtons);
  eqCard.addView(bandScroll);
  bandStatus=label("",13,SECONDARY);
  eqCard.addView(bandStatus);
  bandFields=column();
  frequency=new NumberControl(bandFields,"Частота, Гц",10,0);
  quality=new NumberControl(bandFields,"Добротность Q",0.1,3);
  gain=new NumberControl(bandFields,"Усиление, дБ",0.25,2);
  applyBand=button("Записать PEQ на A8");
  applyBand.setBackgroundTintList(ColorStateList.valueOf(ACCENT));
  applyBand.setTextColor(BACKGROUND);
  applyBand.setOnClickListener(v->commitBand());
  if(apply!=null)bandFields.addView(applyBand);
  eqCard.addView(bandFields);

  LinearLayout filterCard=card(pages[2],"Кроссовер");
  highPass=new FilterControls(filterCard,true);
  lowPass=new FilterControls(filterCard,false);
  routing=card(pages[3],"Микшер входов");

  picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
   @Override public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
    if(position==channelIndex)return;
    channelIndex=position;
    bandIndex=0;
    showChannel();
    if(!busy&&!stale)showFeedback("");
    scroll.scrollTo(0,0);
   }
   @Override public void onNothingSelected(AdapterView<?> parent){}
  });
  showChannel();
 }

 private void bindPicker(){
  String[] labels=new String[channels.length];
  for(int i=0;i<channels.length;i++){
   String number=i<8?"Вход "+(i+1):"Выход "+(i-7);
   labels[i]=channels[i].name.isEmpty()?number:number+" · "+channels[i].name;
  }
  ArrayAdapter<String> adapter=new ArrayAdapter<>(getContext(),android.R.layout.simple_spinner_item,labels);
  adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
  picker.setAdapter(adapter);
  picker.setSelection(channelIndex);
 }

 private void showChannel(){
  Snapshot.Channel selected=channels[channelIndex];
  int slot=Snapshot.u(snapshot,0)|(Snapshot.u(snapshot,1)<<8);
  String preset=slot==0?"Пресет из файла":"Пресет "+slot;
  String level=selected.gainRaw==0?"−∞":String.format(Locale.getDefault(),"%+.2f",selected.gainDb);
  summary.setText(preset+" · "+level+" дБ\n"+(selected.inverted?"Полярность −":"Полярность +"));
  refreshMute();
  channelMeter.update(meterReading,channelIndex);
  polarity.setText(selected.inverted?"Полярность − · переключить":"Полярность + · переключить");
  polarity.setVisibility(channelIndex==0||OutputControl.supported(channelIndex)?VISIBLE:GONE);
  polarity.setEnabled(apply!=null&&!busy&&!stale);
  Protocol.CompressorSettings dynamics=Protocol.compressorSettings(snapshot,channelIndex);
  compressor.setVisibility(dynamics!=null?VISIBLE:GONE);
  compressor.setEnabled(apply!=null&&!busy&&dynamics!=null);
  if(dynamics!=null)compressor.setText(String.format(Locale.getDefault(),"Компрессор · %.2f dBu · %.2f:1",dynamics.threshold,dynamics.ratio));
  int source=Protocol.digitalInput(snapshot);
  boolean digitalChannel=channelIndex==4||channelIndex==5;
  digitalSource.setVisibility(digitalChannel&&source>=0?VISIBLE:GONE);
  digitalSource.setEnabled(apply!=null&&!busy&&digitalChannel&&source>=0);
  digitalSource.setText(source==1?"IN5/6 · Коаксиальный":"IN5/6 · Оптический");
  rename.setVisibility(channelIndex==0||channelIndex==8?VISIBLE:GONE);
  rename.setEnabled(apply!=null&&!busy);
  bindMixer();
  outputGain.setText("Усиление канала");
  outputGain.setVisibility(channelIndex==0||channelIndex==8||channelIndex==9?VISIBLE:GONE);
  outputGain.setEnabled(apply!=null&&!busy);
  boolean editableDelay=apply!=null&&!busy&&selected.hasDelay&&(channelIndex==8||channelIndex==9);
  delay.bind(selected.hasDelay?selected.delayRaw:Double.NaN,editableDelay);
  applyDelay.setEnabled(editableDelay);

  bandButtons.removeAllViews();
  bands.clear();
  for(int i=0;i<selected.eqBands.length;i++){
   final int index=i;
   Button key=button(Integer.toString(i+1));
   key.setContentDescription("Полоса "+(i+1));
   key.setPadding(0,0,0,0);
   key.setMinWidth(0);
   key.setMinimumWidth(0);
   LayoutParams size=new LayoutParams(dp(42),dp(44));
   size.setMarginEnd(dp(3));
   bandButtons.addView(key,size);
   bands.add(key);
   key.setOnClickListener(v->{bandIndex=index;showBand();});
  }
  if(bandIndex>=selected.eqBands.length)bandIndex=0;
  showBand();
  highPass.bind(selected);
  lowPass.bind(selected);
  boolean filters=OutputControl.supported(channelIndex);
  tabs[1].setEnabled(selected.eqBands.length>0||Snapshot.hasCrossover(selected));
  tabs[2].setEnabled(filters);
  tabs[3].setEnabled(routing.getVisibility()==VISIBLE);
  showSection(tabs[section].isEnabled()?section:0,false);
 }

 private void showSection(int index,boolean scrollTop){
  section=index;
  for(int i=0;i<tabs.length;i++){
   pages[i].setVisibility(i==index?VISIBLE:GONE);
   tabs[i].setSelected(i==index);
   tabs[i].setBackgroundTintList(ColorStateList.valueOf(i==index?ACCENT:0xff24384b));
   tabs[i].setTextColor(i==index?BACKGROUND:tabs[i].isEnabled()?TEXT:0xff77899a);
  }
  if(scrollTop)scroll.scrollTo(0,0);
 }

 void showReading(Protocol.MeterReading reading){
  meterReading=reading;
  channelMeter.update(reading,channelIndex);
 }

 private void refreshMute(){
  boolean supported=apply!=null&&(channelIndex==0||OutputControl.supported(channelIndex));
  boolean muted=channels[channelIndex].isMuted();
  String state=muted?"Mute вкл.":"Mute выкл.";
  if(stale)state="Mute · ?";
  else if(channelIndex==pendingMuteChannel)state=pendingMuteState?"Отключаю…":"Включаю…";
  mute.setText(state);
  mute.setContentDescription(stale?"Состояние Mute не подтверждено":channelIndex==pendingMuteChannel?state:
   muted?(supported?"Mute включён. Нажми, чтобы включить звук.":"Mute включён"):
    (supported?"Mute выключен. Нажми, чтобы отключить звук.":"Mute выключен"));
  mute.setSelected(muted&&!stale);
  mute.setEnabled(supported&&!busy&&!stale);
  mute.setBackgroundTintList(ColorStateList.valueOf(stale||channelIndex==pendingMuteChannel?0xff314458:muted?0xff803846:0xff244d47));
  mute.setTextColor(TEXT);
 }

 private void showBand(){
  Snapshot.Channel selected=channels[channelIndex];
  plot.setChannel(selected,bandIndex);
  if(selected.eqBands.length==0){
   bandFields.setVisibility(GONE);
   bandStatus.setText("Полосы PEQ для этого канала не считаны");
   return;
  }
  bandFields.setVisibility(VISIBLE);
  for(int i=0;i<bands.size();i++){
   Button key=bands.get(i);
   key.setEnabled(true);
   key.setSelected(i==bandIndex);
   key.setBackgroundTintList(ColorStateList.valueOf(i==bandIndex?ACCENT:Color.rgb(52,68,88)));
   key.setTextColor(i==bandIndex?BACKGROUND:TEXT);
  }
  Snapshot.EqBand band=selected.eqBands[bandIndex];
  boolean editable=apply!=null&&!busy&&Snapshot.supportsLivePeq(channelIndex,band);
  frequency.bind(band.frequencyHz,editable);
  quality.bind(band.q,editable);
  gain.bind(band.gainDb,editable);
  applyBand.setEnabled(editable);
  bandStatus.setText("Полоса "+band.number+(apply!=null&&!Snapshot.supportsLivePeq(channelIndex,band)?" · просмотр":""));
 }

 private void commitBand(){
  int index=channelIndex;
  int number=channels[index].eqBands[bandIndex].number;
  try{
   double hz=frequency.value(),q=quality.value(),db=gain.value();
   PeqPreview.coefficients(hz,q,db);
   byte[] displayed=snapshot;
   write((connect,logger)->Protocol.setVerifiedPeq(connect,displayed,index,number,hz,q,db,logger));
  }catch(IllegalArgumentException error){
   Toast.makeText(getContext(),"Диапазон: 20–20 000 Гц, Q 0,1–72,134 и Gain от −9 до +5 дБ",Toast.LENGTH_LONG).show();
  }
 }

 private void chooseCompressorThreshold(){
  byte[] displayed=snapshot;
  int index=channelIndex;
  Protocol.CompressorSettings current=Protocol.compressorSettings(displayed,index);
  if(current==null)return;
  LinearLayout fields=column();
  fields.setPadding(dp(16),dp(8),dp(16),0);
  NumberControl threshold=new NumberControl(fields,"Порог, dBu",0.25,2);
  NumberControl ratio=new NumberControl(fields,"Степень сжатия",1,2);
  NumberControl knee=new NumberControl(fields,"Мягкость, дБ",1,0);
  threshold.bind(current.threshold,true);ratio.bind(current.ratio,true);knee.bind(current.knee,true);
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(getContext()).setTitle("Компрессор OUT"+(index-7))
   .setView(fields).setPositiveButton("Записать",null).setNegativeButton("Отмена",null).create();
  dialog.setOnShowListener(event->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   try{
    double width=knee.value();
    if(width!=Math.rint(width))throw new IllegalArgumentException("Мягкость задаётся целым числом");
    Protocol.CompressorSettings target=new Protocol.CompressorSettings(threshold.value(),ratio.value(),(int)width);
    Protocol.compressorPacket(displayed,index,target);
    dialog.dismiss();
    write((connect,logger)->Protocol.setVerifiedCompressor(connect,displayed,index,target,logger));
   }catch(IllegalArgumentException error){
    Toast.makeText(getContext(),error.getMessage(),Toast.LENGTH_LONG).show();
   }
  }));
  dialog.show();
 }

 private void chooseDigitalSource(){
  byte[] displayed=snapshot;
  int current=Protocol.digitalInput(displayed);
  if(current<0)return;
  new android.app.AlertDialog.Builder(getContext()).setTitle("Цифровой источник IN5/6")
   .setSingleChoiceItems(new String[]{"Оптический","Коаксиальный"},current,(dialog,choice)->{
    dialog.dismiss();
    if(choice!=current)write((connect,logger)->Protocol.setVerifiedDigitalInput(connect,displayed,choice==1,logger));
   }).setNegativeButton("Отмена",null).show();
 }

 private void renameChannel(){
  int index=channelIndex;
  byte[] displayed=snapshot;
  EditText field=new EditText(getContext());
  field.setSingleLine(true);
  field.setText(channels[index].name);
  field.setSelectAllOnFocus(true);
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(getContext()).setTitle("Название канала")
   .setView(field).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
  dialog.setOnShowListener(event->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
   String name=field.getText().toString();
   try{
    Protocol.channelNamePacket(index,name);
    dialog.dismiss();
    write((connect,logger)->Protocol.renameChannel(connect,displayed,index,name,logger));
   }catch(IllegalArgumentException error){
    field.setError(error.getMessage());
   }
  }));
  dialog.show();
 }

 private void bindMixer(){
  while(routing.getChildCount()>1)routing.removeViewAt(1);
  long[] levels;
  try{levels=Snapshot.mixerLevels(snapshot,channelIndex);}
  catch(IOException error){levels=new long[0];}
  routing.setVisibility(levels.length==0?GONE:VISIBLE);
  for(int i=0;i<levels.length;i++){
   final int input=i;
   long raw=levels[i];
   CheckBox route=new CheckBox(getContext());
   String inputName=channels[i].name.isEmpty()?"Вход "+(i+1):channels[i].name;
   String level=raw==0?"выкл.":String.format(Locale.ROOT,"%+.2f дБ",20*Math.log10(raw/16777216.0));
   route.setText(inputName+" · "+level);
   route.setTextColor(TEXT);
   route.setButtonTintList(ColorStateList.valueOf(ACCENT));
   route.setChecked(raw!=0);
   route.setEnabled(!busy&&apply!=null&&channelIndex==8&&(raw==0||raw==0x01000000L));
   route.setOnClickListener(view->{
    boolean enabled=route.isChecked();
    route.setChecked(raw!=0);
    byte[] displayed=snapshot;
    write((connect,logger)->Protocol.setMixerRoute(connect,displayed,input,enabled,logger));
   });
   routing.addView(route);
  }
 }

 private void chooseOutputGain(){
  int index=channelIndex;
  byte[] displayed=snapshot;
  if(index==0){
   new android.app.AlertDialog.Builder(getContext()).setTitle("Усиление входа 1")
    .setItems(new String[]{"+2,75 дБ","+3,00 дБ"},(dialog,item)->{
     long level=item==0?Protocol.IN1_GAIN_275:Protocol.IN1_GAIN_300;
     write((connect,logger)->Protocol.setVerifiedIn1Gain(connect,displayed,level,logger));
    }).setNegativeButton("Отмена",null).show();
   return;
  }
  new android.app.AlertDialog.Builder(getContext()).setTitle("Усиление выхода "+(index-7))
   .setItems(new String[]{"+1,75 дБ","+2,00 дБ"},(dialog,item)->{
    double db=item==0?1.75:2.00;
    write((connect,logger)->Protocol.setVerifiedOutputGain(connect,displayed,index,db,logger));
   }).setNegativeButton("Отмена",null).show();
 }

 private void commitDelay(){
  int index=channelIndex;
  byte[] displayed=snapshot;
  try{
   double value=delay.value();
   if(value!=0&&value!=1&&value!=2)throw new IllegalArgumentException();
   write((connect,logger)->Protocol.setVerifiedDelay(connect,displayed,index,(int)value,logger));
  }catch(IllegalArgumentException error){
   Toast.makeText(getContext(),"Доступны значения 0, 1 и 2 в единицах A8",Toast.LENGTH_LONG).show();
  }
 }

 private void toggleMute(){
  int index=channelIndex;
  byte[] displayed=snapshot;
  if(busy||stale)return;
  int value=channels[index].isMuted()?1:0;
  pendingMuteChannel=index;
  pendingMuteState=value==0;
  write((connect,logger)->Protocol.setVerifiedMute(connect,displayed,index,value,logger));
 }

 private void write(Operation operation){
  if(busy||stale||apply==null)return;
  setBusy(true);
  showFeedback("Запись · ожидаем подтверждение A8…");
  apply.write(this,operation);
 }

 private void setBusy(boolean value){
  busy=value;
  refreshMute();
  if(value){
   mute.setEnabled(false);
   polarity.setEnabled(false);
   compressor.setEnabled(false);
   digitalSource.setEnabled(false);
   applyDelay.setEnabled(false);
   outputGain.setEnabled(false);
   rename.setEnabled(false);
   for(int i=1;i<routing.getChildCount();i++)routing.getChildAt(i).setEnabled(false);
   delay.allow(false);
   applyBand.setEnabled(false);
   frequency.allow(false);quality.allow(false);gain.allow(false);
   highPass.allow(false);lowPass.allow(false);

  }
 }

 void showResult(byte[] actual)throws IOException{
  Snapshot.Channel[] updated=Snapshot.channels(actual);
  boolean labelsChanged=false;
  for(int i=0;i<updated.length;i++)labelsChanged|=!updated[i].name.equals(channels[i].name);
  pendingMuteChannel=-1;
  stale=false;
  channels=updated;
  if(labelsChanged)bindPicker();
  snapshot=actual;
  setBusy(false);
  showChannel();
  showFeedback("Изменение проверено чтением с A8");
 }

 void showFailure(String message){
  stale=true;
  pendingMuteChannel=-1;
  setBusy(true);
  showFeedback((message==null?"Запись не подтверждена":message)+" · считай настройки заново");
 }

 private void showFeedback(String message){
  feedback.setText(message);
  feedback.setVisibility(message.isEmpty()?GONE:VISIBLE);
 }

 private final class FilterControls {
  private final boolean hp;
  private final NumberControl cutoff;
  private final CheckBox enabled;
  private final Spinner slope;
  private final Button commit;

  FilterControls(LinearLayout card,boolean high){
   hp=high;
   LinearLayout row=new LinearLayout(getContext());
   row.setGravity(Gravity.CENTER_VERTICAL);
   TextView title=label(hp?"ФВЧ · срез снизу":"ФНЧ · срез сверху",15,TEXT);
   row.addView(title,new LayoutParams(0,-2,1));
   enabled=new CheckBox(getContext());
   enabled.setText("Вкл.");
   row.addView(enabled);
   card.addView(row);
   slope=new Spinner(getContext());
   slope.setContentDescription(hp?"Крутизна ФВЧ":"Крутизна ФНЧ");
   ArrayAdapter<String> slopes=new ArrayAdapter<>(getContext(),android.R.layout.simple_spinner_item,
    new String[]{"Butterworth · 12 дБ/окт","Butterworth · 18 дБ/окт","Butterworth · 24 дБ/окт"});
   slopes.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
   slope.setAdapter(slopes);
   card.addView(slope,new LayoutParams(LayoutParams.MATCH_PARENT,dp(42)));
   cutoff=new NumberControl(card,"Частота, Гц",10,0);
   commit=button("Записать срез");
   commit.setOnClickListener(v->commit());
   if(apply!=null)card.addView(commit);
  }

  void bind(Snapshot.Channel data){
   int order=OutputControl.filterOrder(snapshot,channelIndex,hp);
   enabled.setChecked(OutputControl.filterSupported(snapshot,channelIndex,hp)
    ?OutputControl.filterEnabled(snapshot,channelIndex,hp)
    :hp?Snapshot.hasHighPass(data):Snapshot.hasLowPass(data));
   slope.setSelection(order>=2&&order<=4?order-2:0);
   boolean editable=apply!=null&&!busy&&OutputControl.filterSupported(snapshot,channelIndex,hp);
   double hz=hp?data.filterFrequencyAHz:data.filterFrequencyBHz;
   cutoff.bind(data.hasFilterFrequencyCandidates?hz:Double.NaN,editable);
   allow(editable);
  }
  void allow(boolean value){
   enabled.setEnabled(value);
   slope.setEnabled(value);
   cutoff.allow(value);
   commit.setEnabled(value);
  }
  private void commit(){
   int index=channelIndex;
   try{
    double hz=cutoff.value();
    boolean on=enabled.isChecked();
    int order=slope.getSelectedItemPosition()+2;
    if(order>4){Toast.makeText(getContext(),"Этот тип фильтра пока не поддерживается. Выберите Butterworth 12, 18 или 24 дБ/окт.",Toast.LENGTH_LONG).show();return;}
    OutputControl.filter(index,hp,on,hz,order);
    byte[] displayed=snapshot;
    write((connect,logger)->Protocol.setVerifiedFilter(connect,displayed,index,hp,on,hz,order,logger));
   }catch(IllegalArgumentException error){
    Toast.makeText(getContext(),"Проверь частоту выбранного среза",Toast.LENGTH_LONG).show();
   }
  }
 }

 private final class NumberControl {
  private final EditText field;
  private final Button minus,plus;
  private final double step;
  private final int decimals;

  NumberControl(LinearLayout parent,String name,double increment,int precision){
   step=increment;
   decimals=precision;
   LinearLayout row=new LinearLayout(getContext());
   row.setGravity(Gravity.CENTER_VERTICAL);
   row.addView(label(name,14,SECONDARY),new LayoutParams(0,-2,1));
   minus=button("−");
   plus=button("+");
   minus.setContentDescription("Уменьшить "+name);
   plus.setContentDescription("Увеличить "+name);
   field=new EditText(getContext());
   field.setContentDescription(name);
   field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_SIGNED|InputType.TYPE_NUMBER_FLAG_DECIMAL);
   field.setSingleLine(true);
   field.setSelectAllOnFocus(true);
   field.setGravity(Gravity.CENTER);
   field.setTextSize(15);
   minus.setOnClickListener(v->step(-1));
   plus.setOnClickListener(v->step(1));
   row.addView(minus,new LayoutParams(dp(42),dp(44)));
   row.addView(field,new LayoutParams(dp(76),dp(44)));
   row.addView(plus,new LayoutParams(dp(42),dp(44)));
   parent.addView(row);
  }
  void bind(double value,boolean editable){
   field.setText(Double.isFinite(value)?Double.toString(value):"");
   allow(editable);
  }
  void allow(boolean editable){
   field.setEnabled(editable);
   minus.setEnabled(editable);
   plus.setEnabled(editable);
  }
  double value(){return Double.parseDouble(field.getText().toString().trim().replace(',','.'));}
  private void step(int direction){
   try{
    field.setText(String.format(Locale.ROOT,"%."+decimals+"f",value()+direction*step));
   }catch(NumberFormatException ignored){}
  }
 }

 private LinearLayout card(LinearLayout body,String heading){
  LinearLayout card=column();
  GradientDrawable shape=new GradientDrawable();
  shape.setColor(CARD);shape.setCornerRadius(dp(12));
  card.setBackground(shape);
  card.setPadding(dp(12),dp(8),dp(12),dp(10));
  LayoutParams lp=new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT);
  lp.topMargin=dp(12);
  body.addView(card,lp);
  if(!heading.isEmpty())card.addView(label(heading,17,TEXT));
  return card;
 }

 private LinearLayout column(){
  LinearLayout column=new LinearLayout(getContext());
  column.setOrientation(VERTICAL);
  return column;
 }
 private TextView label(String content,int size,int color){
  TextView view=new TextView(getContext());
  view.setText(content);view.setTextSize(size);view.setTextColor(color);
  return view;
 }
 private Button button(String text){
  Button button=new Button(getContext());
  button.setText(text);button.setAllCaps(false);
  button.setBackgroundTintList(ColorStateList.valueOf(0xff263c50));
  button.setTextColor(TEXT);
  return button;
 }
 private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}

 private static final class BandPlot extends View {
  private static final float[] TICKS={10,30,100,300,1000,3000,10000,24000};
  private static final String[] LABELS={"10","30","100","300","1k","3k","10k","24k"};
  private static final double LOW_HZ=10, HIGH_HZ=24000;
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float scale;
  private Snapshot.Channel channel;
  private int selectedBand;
  private final double[] response=new double[241],equalizer=new double[241];

  BandPlot(Context context){
   super(context);
   scale=getResources().getDisplayMetrics().density;
  }
  void setChannel(Snapshot.Channel data,int selected){
   selectedBand=selected;
   if(channel!=data){
    channel=data;
    for(int i=0;i<response.length;i++){
     double hz=LOW_HZ*Math.pow(HIGH_HZ/LOW_HZ,i/240.0);
     response[i]=Snapshot.responseDb(channel,hz,true);
     equalizer[i]=Snapshot.hasCrossover(channel)?Snapshot.responseDb(channel,hz,false):Double.NaN;
    }
   }
   boolean available=data.eqBands.length>0||Snapshot.hasCrossover(data);
   setVisibility(available?VISIBLE:GONE);
   setContentDescription("АЧХ канала. Бирюзовая кривая учитывает PEQ и включённые срезы. Настройки доступны под графиком.");
   invalidate();
  }
  private float x(double hz,float left,float right){
   return left+(float)(Math.log(hz/LOW_HZ)/Math.log(HIGH_HZ/LOW_HZ))*(right-left);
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
   if(Snapshot.hasHighPass(channel))filter(canvas,channel.filterFrequencyAHz,"HP",left,right,top,bottom);
   if(Snapshot.hasLowPass(channel))filter(canvas,channel.filterFrequencyBHz,"LP",left,right,top,bottom);
   if(Snapshot.hasCrossover(channel))curve(canvas,false,Color.rgb(145,162,183),left,right,top,bottom,lower,upper);
   curve(canvas,true,Color.rgb(94,213,225),left,right,top,bottom,lower,upper);
   for(Snapshot.EqBand band:channel.eqBands){
    if(!Snapshot.plotsBand(band)||band.frequencyHz<LOW_HZ||band.frequencyHz>HIGH_HZ)continue;
    float px=x(band.frequencyHz,left,right);
    float py=level(band.gainDb,top,bottom,lower,upper);
    paint.setColor(band.matchesNeutralPattern()?Color.rgb(125,149,175):Color.rgb(94,213,225));
    canvas.drawCircle(px,py,(band.number==selectedBand+1?6:3)*scale,paint);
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
    double db=(crossover?response:equalizer)[i];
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
   if(hz<LOW_HZ||hz>HIGH_HZ)return;
   float px=x(hz,left,right);
   paint.setColor(Color.rgb(255,195,114));
   canvas.drawLine(px,top,px,bottom,paint);
   canvas.drawText(label,px-4*scale,top-3*scale,paint);
  }
 }
}


