package local.kontur.remote;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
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
import static local.kontur.remote.FriendlyUi.*;

final class ChannelPanel extends LinearLayout {
 interface Operation {byte[] write(Protocol.Connect connect,Protocol.Log log)throws IOException;}
 interface Apply {void write(ChannelPanel panel,Operation operation);}

 private final Apply apply;
 private final SignalMeter channelMeter;
 private final Button inputGroup,outputGroup;
 private final LinearLayout channelStrip;
 private final HorizontalScrollView channelScroll;
 private final TextView channelTitle,soundStatus,gainOverview;
 private final LinearLayout delayCard,advanced;
 private final Button disclosure;
 private boolean expanded;
 private Protocol.MeterReading meterReading;
 private final LinearLayout[] pages=new LinearLayout[4];
 private final Button[] tabs=new Button[4];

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
  setBackgroundColor(PAPER);

  ScrollView scroll=new ScrollView(context);
  scroll.setFillViewport(true);
  scroll.setClipToPadding(false);
  LinearLayout body=column();
  body.setPadding(dp(16),dp(3),dp(16),dp(20));
  scroll.addView(body);
  addView(scroll,new LayoutParams(LayoutParams.MATCH_PARENT,0,1));

  LinearLayout selector=card(body,"Выбери канал");
  LinearLayout groups=new LinearLayout(context);
  inputGroup=button("Входы");
  outputGroup=button("Выходы");
  inputGroup.setOnClickListener(v->{if(channelIndex>=8)selectChannel(0);});
  outputGroup.setOnClickListener(v->{if(channelIndex<8)selectChannel(8);});
  for(Button group:new Button[]{inputGroup,outputGroup}){
   LayoutParams size=new LayoutParams(0,dp(48),1);
   size.setMarginEnd(dp(4));
   groups.addView(group,size);
  }
  selector.addView(groups);
  channelScroll=new HorizontalScrollView(context);
  channelScroll.setHorizontalScrollBarEnabled(false);
  channelScroll.setContentDescription("Номера каналов");
  channelStrip=new LinearLayout(context);
  channelScroll.addView(channelStrip);
  LayoutParams stripSize=new LayoutParams(-1,-2);
  stripSize.topMargin=dp(8);
  selector.addView(channelScroll,stripSize);

  LinearLayout channelCard=card(body,"");
  channelTitle=label("",22,INK);
  channelTitle.setMaxLines(2);
  channelCard.addView(channelTitle);
  summary=label("",13,MUTED);
  channelCard.addView(summary);
  LinearLayout stateRow=new LinearLayout(context);
  stateRow.setGravity(Gravity.CENTER_VERTICAL);
  soundStatus=label("",15,INK);
  soundStatus.setPadding(0,0,dp(6),0);
  stateRow.addView(soundStatus,new LayoutParams(0,-2,1));
  mute=button("Отключить звук");
  mute.setTextSize(13);
  mute.setOnClickListener(v->toggleMute());
  if(apply!=null)stateRow.addView(mute);
  LayoutParams stateSize=new LayoutParams(-1,-2);
  stateSize.topMargin=dp(8);
  channelCard.addView(stateRow,stateSize);
  channelMeter=new SignalMeter(context,"Сигнал сейчас",false);
  if(apply!=null)channelCard.addView(channelMeter);

  feedback=label("",14,TEAL);
  feedback.setPadding(dp(10),dp(8),dp(10),dp(8));
  feedback.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
  feedback.setVisibility(GONE);
  if(apply!=null)body.addView(feedback);

  LinearLayout sections=new LinearLayout(context);
  String[] names={"Основное","Эквалайзер","Фильтры","Микшер"};
  for(int i=0;i<tabs.length;i++){
   final int page=i;
   Button tab=button(names[i]);
   tab.setTextSize(12);
   tab.setMaxLines(2);
   tab.setPadding(dp(3),dp(3),dp(3),dp(3));
   tab.setOnClickListener(v->showSection(page));
   tabs[i]=tab;
   LayoutParams size=new LayoutParams(0,-1,1);
   if(i<tabs.length-1)size.setMarginEnd(dp(4));
   sections.addView(tab,size);
  }
  LayoutParams sectionSize=new LayoutParams(-1,-2);
  sectionSize.topMargin=dp(16);
  body.addView(sections,sectionSize);

  for(int i=0;i<pages.length;i++){
   pages[i]=column();
   body.addView(pages[i]);
  }

  LinearLayout overview=card(pages[0],"Усиление и время");
  gainOverview=label("",15,MUTED);
  overview.addView(gainOverview);
  outputGain=button("Настроить усиление");
  outputGain.setOnClickListener(v->chooseOutputGain());
  if(apply!=null)addAction(overview,outputGain);
  delayCard=column();
  overview.addView(delayCard);
  delay=new NumberControl(delayCard,"Задержка",1,0);
  delayCard.addView(label("Значение в единицах A8",12,MUTED));
  applyDelay=button("Сохранить задержку");
  applyDelay.setOnClickListener(v->commitDelay());
  if(apply!=null)addAction(delayCard,applyDelay);

  disclosure=button("Дополнительные настройки");
  disclosure.setOnClickListener(v->{expanded=!expanded;showAdvanced();});
  if(apply!=null)addAction(pages[0],disclosure);
  advanced=card(pages[0],"");
  polarity=button("Переключить полярность");
  polarity.setOnClickListener(v->{
   int index=channelIndex;
   byte[] displayed=snapshot;
   boolean invert=!channels[index].inverted;
   write((connect,logger)->Protocol.setVerifiedPolarity(connect,displayed,index,invert,logger));
  });
  if(apply!=null)addAction(advanced,polarity);
  compressor=button("Порог компрессора OUT1");
  compressor.setOnClickListener(v->chooseCompressorThreshold());
  if(apply!=null)addAction(advanced,compressor);
  digitalSource=button("Источник IN5/6");
  digitalSource.setOnClickListener(v->chooseDigitalSource());
  if(apply!=null)addAction(advanced,digitalSource);
  rename=button("Переименовать канал");
  rename.setOnClickListener(v->renameChannel());
  if(apply!=null)addAction(advanced,rename);
  plot=new BandPlot(context);
  LinearLayout eqCard=card(pages[1],"Эквалайзер");
  eqCard.addView(plot,new LayoutParams(LayoutParams.MATCH_PARENT,dp(202)));
  TextView chooseBand=label("Выбери полосу, чтобы изменить частоту и усиление.",14,MUTED);
  chooseBand.setPadding(0,dp(5),0,dp(5));
  eqCard.addView(chooseBand);
  HorizontalScrollView bandScroll=new HorizontalScrollView(context);
  bandScroll.setHorizontalScrollBarEnabled(false);
  bandButtons=new LinearLayout(context);
  bandScroll.addView(bandButtons);
  eqCard.addView(bandScroll);
  bandStatus=label("",14,MUTED);
  eqCard.addView(bandStatus);
  bandFields=column();
  frequency=new NumberControl(bandFields,"Частота, Гц",10,0);
  quality=new NumberControl(bandFields,"Добротность Q",0.1,3);
  gain=new NumberControl(bandFields,"Усиление, дБ",0.25,2);
  applyBand=FriendlyUi.button(context,"Сохранить полосу",true);
  applyBand.setOnClickListener(v->commitBand());
  if(apply!=null)addAction(bandFields,applyBand);
  eqCard.addView(bandFields);

  LinearLayout filterCard=card(pages[2],"Частотные срезы");
  filterCard.addView(label("ФВЧ убирает низкие частоты, ФНЧ — высокие.",14,MUTED));
  highPass=new FilterControls(filterCard,true);
  lowPass=new FilterControls(filterCard,false);
  routing=card(pages[3],"Источники этого выхода");

  showChannel();
 }

 private void selectChannel(int next){
  if(next==channelIndex||next>=channels.length)return;
  channelIndex=next;bandIndex=0;
  if(!busy&&!stale)showFeedback("");
  showChannel();
 }

 private void bindChannelPicker(){
  boolean inputs=channelIndex<8;
  selectButton(inputGroup,inputs);
  selectButton(outputGroup,!inputs);
  channelStrip.removeAllViews();
  int start=inputs?0:8,end=inputs?Math.min(8,channels.length):channels.length;
  for(int index=start;index<end;index++){
   final int target=index;
   Button chip=button(Integer.toString(inputs?index+1:index-7));
   chip.setContentDescription(channelLabel(index)+(channels[index].name.isEmpty()?"":": "+channels[index].name));
   selectButton(chip,index==channelIndex);
   LayoutParams size=new LayoutParams(dp(49),dp(48));size.setMarginEnd(dp(6));
   channelStrip.addView(chip,size);
   chip.setOnClickListener(v->selectChannel(target));
   if(index==channelIndex)channelScroll.post(()->channelScroll.smoothScrollTo(
    Math.max(0,chip.getLeft()-(channelScroll.getWidth()-chip.getWidth())/2),0));
  }
 }

 private String channelLabel(int index){return index<8?"Вход "+(index+1):"Выход "+(index-7);}

 private void selectButton(Button button,boolean selected){
  button.setSelected(selected);
  FriendlyUi.colorButton(button,selected?TEAL:TEAL_SOFT,selected?WHITE:TEAL,12);
 }

 private void showAdvanced(){
  boolean available=apply!=null&&(rename.getVisibility()==VISIBLE||polarity.getVisibility()==VISIBLE||
   digitalSource.getVisibility()==VISIBLE||compressor.getVisibility()==VISIBLE);
  disclosure.setVisibility(available?VISIBLE:GONE);
  disclosure.setText(expanded?"Скрыть дополнительные настройки":"Дополнительные настройки  ▾");
  disclosure.setSelected(expanded);
  advanced.setVisibility(available&&expanded?VISIBLE:GONE);
 }

 private void showChannel(){
  Snapshot.Channel selected=channels[channelIndex];
  int slot=Snapshot.u(snapshot,0)|(Snapshot.u(snapshot,1)<<8);
  bindChannelPicker();
  String preset=slot==0?"Пресет из файла":"Пресет "+slot;
  String level=selected.gainRaw==0?"−∞":String.format(Locale.getDefault(),"%+.2f",selected.gainDb);
  channelTitle.setText(selected.name.isEmpty()?channelLabel(channelIndex):selected.name);
  summary.setText(channelLabel(channelIndex)+"  ·  "+preset);
  gainOverview.setText("Усиление: "+level+" дБ");
  refreshMute();
  channelMeter.update(meterReading,channelIndex);
  polarity.setText(selected.inverted?"Полярность: обратная":"Полярность: прямая");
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
  outputGain.setText("Настроить усиление");
  outputGain.setVisibility(channelIndex==0||channelIndex==8||channelIndex==9?VISIBLE:GONE);
  outputGain.setEnabled(apply!=null&&!busy);
  boolean editableDelay=apply!=null&&!busy&&selected.hasDelay&&(channelIndex==8||channelIndex==9);
  delayCard.setVisibility(selected.hasDelay?VISIBLE:GONE);
  delay.bind(selected.hasDelay?selected.delayRaw:Double.NaN,editableDelay);
  applyDelay.setEnabled(editableDelay);
  showAdvanced();

  bandButtons.removeAllViews();
  bands.clear();
  for(int i=0;i<selected.eqBands.length;i++){
   final int index=i;
   Button key=button(Integer.toString(i+1));
   key.setContentDescription("Полоса "+(i+1));
   key.setPadding(0,0,0,0);
   key.setMinWidth(0);
   key.setMinimumWidth(0);
   LayoutParams size=new LayoutParams(dp(46),dp(48));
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
  showSection(tabs[section].isEnabled()?section:0);
 }

 private void showSection(int index){
  section=index;
  for(int i=0;i<tabs.length;i++){
   pages[i].setVisibility(i==index?VISIBLE:GONE);
   selectButton(tabs[i],i==index);
  }
 }

 void showReading(Protocol.MeterReading reading){
  meterReading=reading;
  channelMeter.update(reading,channelIndex);
 }

 private void refreshMute(){
  boolean supported=apply!=null&&(channelIndex==0||OutputControl.supported(channelIndex));
  boolean muted=channels[channelIndex].isMuted();
  boolean pending=channelIndex==pendingMuteChannel;
  String state=stale?"Состояние звука неизвестно":muted?"Звук выключен":"Звук включён";
  soundStatus.setText(state);
  soundStatus.setTextColor(stale?MUTED:muted?RED:TEAL);
  String action=stale?"Нет данных":pending?(pendingMuteState?"Отключаем…":"Включаем…"):
   muted?"Включить звук":"Отключить звук";
  mute.setText(action);
  mute.setContentDescription(state+". "+action);
  mute.setVisibility(supported?VISIBLE:GONE);
  mute.setEnabled(supported&&!busy&&!stale);
  FriendlyUi.colorButton(mute,muted?TEAL_SOFT:ROSE,muted?TEAL:RED,14);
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
   selectButton(key,i==bandIndex);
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
   route.setTextColor(INK);
   route.setButtonTintList(ColorStateList.valueOf(TEAL));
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
  pendingMuteChannel=-1;
  stale=false;
  channels=updated;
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
  feedback.setTextColor(stale?RED:TEAL);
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
   TextView title=label(hp?"ФВЧ · срез снизу":"ФНЧ · срез сверху",15,INK);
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
   if(apply!=null)addAction(card,commit);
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
   row.addView(label(name,14,MUTED),new LayoutParams(0,-2,1));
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
   row.addView(minus,new LayoutParams(dp(48),dp(48)));
   row.addView(field,new LayoutParams(dp(76),dp(44)));
   row.addView(plus,new LayoutParams(dp(48),dp(48)));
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
  card.setBackground(FriendlyUi.surface(getContext(),WHITE,20,LINE));
  card.setPadding(dp(14),dp(10),dp(14),dp(12));
  LayoutParams size=new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT);
  size.topMargin=dp(10);
  body.addView(card,size);
  if(!heading.isEmpty()){
   TextView title=label(heading,18,INK);
   title.setPadding(0,0,0,dp(7));
   card.addView(title);
  }
  return card;
 }

 private void addAction(LinearLayout parent,Button action){
  LayoutParams size=new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT);
  size.topMargin=dp(7);
  parent.addView(action,size);
 }

 private LinearLayout column(){return FriendlyUi.column(getContext());}

 private TextView label(String content,int size,int color){
  return FriendlyUi.text(getContext(),content,size,color);
 }

 private Button button(String text){return FriendlyUi.button(getContext(),text,false);}

 private int dp(int value){return FriendlyUi.dp(getContext(),value);}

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
   canvas.drawColor(PAPER);
   paint.setTextSize(11*scale);
   paint.setColor(INK);
   canvas.drawText("АЧХ канала · дБ / Гц",left,18*scale,paint);

   final double upper=12, lower=-60;
   for(int i=0;i<TICKS.length;i++){
    float x=x(TICKS[i],left,right);
    paint.setColor(LINE);
    canvas.drawLine(x,top,x,bottom,paint);
    paint.setColor(MUTED);
    canvas.drawText(LABELS[i],x-paint.measureText(LABELS[i])/2,bottom+15*scale,paint);
   }
   for(int db=12;db>=-60;db-=12){
    float y=level(db,top,bottom,lower,upper);
    paint.setColor(0xffcad9d0);
    canvas.drawLine(left,y,right,y,paint);
    paint.setColor(MUTED);
    canvas.drawText(String.valueOf(db),4*scale,y+4*scale,paint);
   }
   if(Snapshot.hasHighPass(channel))filter(canvas,channel.filterFrequencyAHz,"HP",left,right,top,bottom);
   if(Snapshot.hasLowPass(channel))filter(canvas,channel.filterFrequencyBHz,"LP",left,right,top,bottom);
   if(Snapshot.hasCrossover(channel))curve(canvas,false,0xff769585,left,right,top,bottom,lower,upper);
   curve(canvas,true,TEAL,left,right,top,bottom,lower,upper);
   for(Snapshot.EqBand band:channel.eqBands){
    if(!Snapshot.plotsBand(band)||band.frequencyHz<LOW_HZ||band.frequencyHz>HIGH_HZ)continue;
    float px=x(band.frequencyHz,left,right);
    float py=level(band.gainDb,top,bottom,lower,upper);
    paint.setColor(band.matchesNeutralPattern()?0xff758e83:TEAL);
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
   paint.setColor(0xff9a5c1e);
   canvas.drawLine(px,top,px,bottom,paint);
   canvas.drawText(label,px-4*scale,top-3*scale,paint);
  }
 }
}


