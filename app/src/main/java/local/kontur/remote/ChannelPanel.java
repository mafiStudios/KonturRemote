package local.kontur.remote;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ChannelPanel extends LinearLayout {
 interface Operation {byte[] write(Protocol.Connect connect,Protocol.Log log)throws IOException;}
 interface Apply {void write(ChannelPanel panel,Operation operation);}
 private interface Edit {byte[] write(Protocol.Connect connect,byte[] before,Protocol.Log log)throws IOException;}

 private enum Page {
  CHANNELS("Контур DSP"), MIXER("Микшер"), SETTINGS("Настройка"), COMPRESSOR("Компрессор");
  final String label;
  Page(String label){this.label=label;}
 }

 private static final int PAPER=0xffedf2f7, WHITE=0xffffffff, INK=0xff101f36, MUTED=0xff4b6076;
 private static final int BLUE=0xff0055c4, SKY=0xff007fea, LINE=0xffcbd6e3, SELECTED=0xffdceeff;
 private static final int RED=0xffa4283b, PINK=0xfffde8ec, DISABLED=0xffe6ebf0;
 private static final long UNITY=1<<24;
 private final Apply apply;
 private final Runnable close;
 private final boolean demo;
 private final String listTitle;
 private final Button back;
 private final TextView title,subtitle,feedback;
 private final LinearLayout groups,body;
 private final ScrollView scroll;
 private final Button inputs,outputs,save;
 private final Meter[] meters=new Meter[18];
 private final int[] listPositions=new int[2];
 private byte[] snapshot;
 private Snapshot.Channel[] channels;
 private Protocol.MeterReading sample;
 private Page page=Page.CHANNELS;
 private int group,index,bandIndex,bandScrollX;
 private boolean busy,stale,dirty,previewPending;
 private Runnable commit;

 ChannelPanel(Context context,byte[] snapshot,Snapshot.Channel[] channels,Apply apply,Runnable close,boolean demo,String title){
  super(context);
  this.snapshot=snapshot;this.channels=channels;this.apply=apply;this.close=close;this.demo=demo;
  listTitle=apply==null?title:Page.CHANNELS.label;
  setOrientation(VERTICAL);
  setBackgroundColor(PAPER);
  setFocusableInTouchMode(true);
  LinearLayout header=row();
  header.setPadding(dp(12),dp(8),dp(12),dp(8));
  back=button("‹",false);
  back.setContentDescription("Назад");
  back.setOnClickListener(v->{if(!backToChannels())close.run();});
  header.addView(back,new LayoutParams(dp(48),dp(48)));
  LinearLayout heading=column();
  heading.setGravity(Gravity.CENTER);
  this.title=label("",24,INK,true);
  this.title.setGravity(Gravity.CENTER);
  heading.addView(this.title);
  subtitle=label("",13,MUTED,true);
  subtitle.setGravity(Gravity.CENTER);
  heading.addView(subtitle);
  header.addView(heading,new LayoutParams(0,-2,1));
  header.addView(new View(context),new LayoutParams(dp(48),1));
  addView(header);

  groups=row();groups.setPadding(dp(12),0,dp(12),dp(8));
  inputs=action(groups,"Входы",false,1);
  outputs=action(groups,"Выходы",false,1);
  inputs.setOnClickListener(v->selectGroup(0));outputs.setOnClickListener(v->selectGroup(1));
  addView(groups);

  feedback=label("",13,BLUE,false);
  feedback.setPadding(dp(14),dp(4),dp(14),dp(4));
  feedback.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
  feedback.setVisibility(GONE);addView(feedback);

  scroll=new ScrollView(context);
  scroll.setFillViewport(false);
  body=column();body.setPadding(dp(12),0,dp(12),dp(12));
  scroll.addView(body);
  addView(scroll,new LayoutParams(-1,0,1));

  save=button("Применить",true);
  save.setTextSize(19);
  LayoutParams footer=new LayoutParams(-1,dp(52));
  footer.setMargins(dp(12),dp(4),dp(12),dp(10));
  addView(save,footer);
  save.setOnClickListener(v->{if(commit!=null&&!busy&&!stale)commit.run();});
  render(0);
 }

 private void selectGroup(int next){
  if(group==next||busy)return;
  listPositions[group]=scroll.getScrollY();
  group=next;render(listPositions[group]);
 }

 boolean backToChannels(){
  if(busy)return true;
  if(page==Page.CHANNELS)return false;
  if(dirty&&!stale){
   new AlertDialog.Builder(getContext()).setTitle("Уйти без применения?")
    .setNegativeButton("Остаться",null).setPositiveButton("Уйти",(d,w)->returnToList()).show();
  }else returnToList();
  return true;
 }

 private void returnToList(){
  page=Page.CHANNELS;dirty=false;showFeedback("");render(listPositions[group]);
 }

 private void open(int channel,Page next){
  if(busy)return;
  listPositions[group]=scroll.getScrollY();index=channel;bandIndex=0;bandScrollX=0;
  page=next;dirty=false;showFeedback("");render(0);
 }

 private void render(int position){
  requestFocus();
  boolean list=page==Page.CHANNELS;
  title.setText(list?listTitle:page.label);
  subtitle.setText(list?(demo?"Демо":""):channelLabel(index)+" · "+name(index)+(demo?" · Демо":""));
  subtitle.setVisibility(subtitle.length()==0?GONE:VISIBLE);
  groups.setVisibility(list?VISIBLE:GONE);
  body.removeAllViews();
  java.util.Arrays.fill(meters,null);
  commit=null;
  switch(page){
   case CHANNELS:showChannels();break;
   case MIXER:showMixer();break;
   case SETTINGS:showSettings();break;
   case COMPRESSOR:showCompressor();break;
  }
  save.setVisibility(!list&&apply!=null?VISIBLE:GONE);
  save.setEnabled(commit!=null&&!busy&&!stale);
  scroll.post(()->scroll.scrollTo(0,position));
 }

 private void showChannels(){
  style(inputs,group==0);style(outputs,group==1);
  inputs.setSelected(group==0);outputs.setSelected(group==1);
  int end=group==0?8:channels.length;
  for(int channel=group==0?0:8;channel<end;channel++){
   final int c=channel;
   boolean muted=channels[c].isMuted();
   LinearLayout card=card(body);
   LinearLayout top=row();card.addView(top);
   TextView badge=label(channelLabel(c),12,BLUE,true);
   badge.setPadding(dp(7),dp(7),dp(7),dp(7));
   badge.setBackground(FriendlyUi.surface(getContext(),SELECTED,7,0xffbfd8f6));
   top.addView(badge);
   TextView name=label(name(c)+(editable()?"  ✎":""),16,INK,true);
   name.setPadding(dp(9),0,dp(5),0);name.setMaxLines(2);
   top.addView(name,new LayoutParams(0,-2,1));
   if(editable()){
    name.setContentDescription("Переименовать "+channelLabel(c)+", "+name(c));
    name.setOnClickListener(v->rename(c));
    badge.setOnClickListener(v->rename(c));
   }
   Button mute=new MuteButton(getContext(),muted);
   mute.setStateListAnimator(null);style(mute,!muted);
   if(muted)paintButton(mute,PINK,PINK,RED,0xffefb8c2);
   mute.setContentDescription(channelLabel(c)+(muted?". Звук выключен. Включить звук":". Звук включён. Отключить звук"));
   mute.setEnabled(editable());
   mute.setOnClickListener(v->{byte[] before=snapshot;write((conn,log)->Protocol.setVerifiedMute(conn,before,c,muted?1:0,log));});
   top.addView(mute,new LayoutParams(dp(45),dp(42)));

   Meter meter=new Meter(getContext());
   meters[c]=meter;
   card.addView(meter,new LayoutParams(-1,dp(25)));
   meter.show(sample,c);
   LinearLayout links=row();card.addView(links);
   if(c>=8)action(links,"Микшер",true,1).setOnClickListener(v->open(c,Page.MIXER));
   action(links,c<8?"Настроить":"Настройка",true,1.08f).setOnClickListener(v->open(c,Page.SETTINGS));
   if(OutputControl.supported(c))action(links,"Компрессор",true,1.24f).setOnClickListener(v->open(c,Page.COMPRESSOR));
  }
  if(group==0){
   LinearLayout row=row();card(body).addView(row);
   row.addView(label("Источник входов 5–6",14,INK,true),new LayoutParams(0,-2,1));
   int source=Protocol.digitalInput(snapshot);
   Button select=button(source<0?"—":source==0?"Оптический ▾":"Коаксиальный ▾",true);
   select.setEnabled(editable()&&source>=0);
   row.addView(select,new LayoutParams(-2,dp(44)));
   select.setOnClickListener(v->new AlertDialog.Builder(getContext()).setTitle("Источник входов 5–6")
    .setSingleChoiceItems(new String[]{"Оптический","Коаксиальный"},source,(d,which)->{
     d.dismiss();if(which==source)return;
     byte[] before=snapshot;write((conn,log)->Protocol.setVerifiedDigitalInput(conn,before,which==1,log));
    }).setNegativeButton("Отмена",null).show());
  }
 }

 private void rename(int channel){
  if(!editable())return;
  EditText field=input("");field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
  field.setText(channels[channel].name);field.setSelectAllOnFocus(true);
  LinearLayout form=column();form.setPadding(dp(22),0,dp(22),0);form.addView(field);
  AlertDialog dialog=new AlertDialog.Builder(getContext()).setTitle(channelLabel(channel)+" · название")
   .setView(form).setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null).create();
  dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
   String name=field.getText().toString();
   try{Protocol.channelNamePacket(channel,name);}
   catch(IllegalArgumentException ex){field.setError(ex.getMessage());return;}
   byte[] before=snapshot;dialog.dismiss();write((conn,log)->Protocol.renameChannel(conn,before,channel,name,log));
  }));
  dialog.show();
 }

 private void showMixer(){
  long[] levels;
  try{levels=Snapshot.mixerLevels(snapshot,index);}
  catch(IOException ex){levels=new long[0];}
  if(levels.length!=8){notice("Матрица этого выхода не распознана");return;}
  Numeric[] faders=new Numeric[8];
  boolean[] enabled=new boolean[8];
  String[] remembered=new String[8];
  for(int input=0;input<8;input++){
   final int i=input;
   enabled[i]=levels[i]!=0;
   LinearLayout card=card(body),top=row();card.addView(top);
   TextView number=label(Integer.toString(i+1),15,BLUE,true);
   number.setGravity(Gravity.CENTER);
   number.setBackground(FriendlyUi.surface(getContext(),SELECTED,7,0xffbfd8f6));
   top.addView(number,new LayoutParams(dp(36),dp(33)));
   TextView name=label(name(i),14,INK,true);name.setPadding(dp(8),0,dp(4),0);
   top.addView(name,new LayoutParams(0,-2,1));
   Button toggle=button(enabled[i]?"Вкл":"Выкл",enabled[i]);
   toggle.setEnabled(editable());top.addView(toggle,new LayoutParams(dp(61),dp(39)));
   double db=enabled[i]?round(Snapshot.db(levels[i]),0.25):0;
   remembered[i]=format(db,2);
   faders[i]=new Numeric(card,"дБ",enabled[i]?db:Double.NaN,-80,0,0.25,2,true,editable(),()->{
    enabled[i]=true;toggle.setText("Вкл");style(toggle,true);changed();
   });
   LinearLayout scale=row();scale.setPadding(dp(13),0,dp(13),0);card.addView(scale);
   for(int tick=-80;tick<=0;tick+=20){
    TextView mark=label(Integer.toString(tick),10,MUTED,false);
    mark.setGravity(tick==-80?Gravity.START:tick==0?Gravity.END:Gravity.CENTER);
    scale.addView(mark,new LayoutParams(0,-2,1));
   }
   toggle.setOnClickListener(v->{
    if(enabled[i])remembered[i]=faders[i].field.getText().toString();
    enabled[i]=!enabled[i];toggle.setText(enabled[i]?"Вкл":"Выкл");style(toggle,enabled[i]);
    faders[i].setText(enabled[i]?remembered[i]:"—");
    changed();
   });
  }
  long[] original=levels;
  int output=index;
  commit=()->validated(()->{
   long[] desired=new long[8];
   for(int i=0;i<desired.length;i++){
    if(!enabled[i])continue;
    if(original[i]!=0&&!faders[i].wasEdited()){desired[i]=original[i];continue;}
    double db=faders[i].value();
    desired[i]=original[i]!=0&&db==round(Snapshot.db(original[i]),0.25)?original[i]:Snapshot.encode(round(db,0.25));
   }
   byte[] before=snapshot;
   write((conn,log)->Protocol.setMixerLevels(conn,before,output,desired,log));
  });
 }

 private void showSettings(){
  int channel=index;
  Snapshot.Channel selected=channels[channel];
  boolean editable=editable();
  LinearLayout graphCard=card(body);
  Graph plot=new Graph(getContext(),false);
  plot.channel=selected;
  graphCard.addView(plot,new LayoutParams(-1,dp(190)));
  graphCard.setVisibility(selected.eqBands.length>0||Snapshot.hasCrossover(selected)?VISIBLE:GONE);
  Filter[] filters=new Filter[2];
  Runnable refresh=()->{
   changed();
   if(!previewPending){previewPending=true;plot.post(()->{
    previewPending=false;if(plot.refresh!=null)plot.refresh.run();plot.invalidate();
   });}
  };
  if(OutputControl.supported(channel)){
   LinearLayout crossover=card(body);
   crossover.addView(label("Кроссовер",16,INK,true));
   LinearLayout pair=row();crossover.addView(pair);
   for(int i=0;i<2;i++){
    boolean hp=i==0;
    LinearLayout cell=column();
    LayoutParams size=new LayoutParams(0,-2,1);size.setMarginEnd(dp(i==0?5:0));pair.addView(cell,size);
    filters[i]=new Filter(cell,channel,hp,refresh);
   }
  }
  LinearLayout gainDelay=card(body);
  Numeric gain=new Numeric(gainDelay,"Усиление, дБ",round(selected.gainDb,0.01),-80,12,0.25,2,false,editable,refresh);
  Numeric delay=selected.hasDelay?new Numeric(gainDelay,"Задержка, мс",round(selected.delayRaw/96.0,0.001),0,100,1/96.0,3,false,editable,refresh):null;
  if(channel<16){
   Button polarity=button(selected.inverted?"Полярность −":"Полярность +",selected.inverted);
   polarity.setTag(selected.inverted);polarity.setEnabled(editable);gainDelay.addView(polarity);
   polarity.setOnClickListener(v->{boolean next=!(boolean)polarity.getTag();polarity.setTag(next);polarity.setText(next?"Полярность −":"Полярность +");style(polarity,next);changed();});
   buildEqualizer(selected,plot,filters,refresh,gain,delay,polarity);
  }else{
   buildEqualizer(selected,plot,filters,refresh,gain,delay,null);
  }
 }

 private void buildEqualizer(Snapshot.Channel selected,Graph plot,Filter[] filters,Runnable refresh,Numeric gain,Numeric delay,Button polarity){
  int channel=index;
  Snapshot.EqBand[] bands=selected.eqBands;
  BandDraft[] drafts=new BandDraft[bands.length];
  for(int i=0;i<bands.length;i++)drafts[i]=new BandDraft(bands[i]);
  Numeric[] values=new Numeric[3];
  if(bands.length>0){
   LinearLayout eq=card(body);
   eq.addView(label("Эквалайзер · "+bands.length+" полос",16,INK,true));
   HorizontalScrollView strip=new HorizontalScrollView(getContext());
   strip.setHorizontalScrollBarEnabled(true);strip.setContentDescription("Полосы эквалайзера. Листай вправо");
   LinearLayout keys=row();strip.addView(keys);eq.addView(strip);
   strip.setOnScrollChangeListener((v,x,y,oldX,oldY)->bandScrollX=x);
   int remembered=bandScrollX;strip.post(()->strip.scrollTo(remembered,0));
   Button bypass=button("",true);eq.addView(bypass,new LayoutParams(-1,dp(45)));
   String[] names={"Частота, Гц","Добротность Q","Усиление, дБ"};
   double[] lows={20,0.1,-9},highs={20000,72.134,5},steps={10,0.1,0.25};
   for(int f=0;f<3;f++)values[f]=new Numeric(eq,names[f],0,lows[f],highs[f],steps[f],f==0?1:f==1?3:2,false,false,()->{
    drafts[bandIndex].read(values);refresh.run();
   });
   List<Button> selectors=new ArrayList<>();
   Runnable bindBand=()->{
    BandDraft draft=drafts[bandIndex];
    boolean allowed=editable()&&Snapshot.supportsLivePeq(channel,bands[bandIndex]);
    for(int f=0;f<3;f++){values[f].setText(draft.fields[f]);values[f].allow(allowed);}
    for(int b=0;b<selectors.size();b++)style(selectors.get(b),b==bandIndex);
    bypass.setText(!allowed&&apply!=null?"Режим полосы: просмотр":draft.bypassed?"Bypass · выключена":"Полоса включена");
    style(bypass,!draft.bypassed);bypass.setEnabled(allowed);
    plot.selected=bandIndex;plot.invalidate();
   };
   bypass.setOnClickListener(v->{drafts[bandIndex].bypassed=!drafts[bandIndex].bypassed;bindBand.run();refresh.run();});
   for(int b=0;b<bands.length;b++){
    final int number=b;
    Button key=button(Integer.toString(b+1),false);key.setContentDescription("Полоса "+(b+1)+" из "+bands.length);
    LayoutParams lp=new LayoutParams(dp(45),dp(46));lp.setMarginEnd(dp(4));keys.addView(key,lp);selectors.add(key);
    key.setOnClickListener(v->{bandIndex=number;bindBand.run();});
   }
   if(bandIndex>=bands.length)bandIndex=0;
   bindBand.run();
  }
  plot.refresh=()->{
   try{
    byte[] preview=snapshot;
    for(int i=0;i<drafts.length;i++){
     BandDraft draft=drafts[i];
     if(draft.changedFrom(bands[i])&&Snapshot.supportsLivePeq(channel,bands[i]))
      preview=Snapshot.editPeqPreview(preview,channel,i+1,draft.value(0),draft.value(1),draft.value(2),draft.bypassed);
    }
    for(Filter filter:filters){
     if(filter==null||!filter.changed())continue;
     if(preview==snapshot)preview=snapshot.clone();
     OutputControl.applyFilter(preview,filter.packet(channel));
    }
    plot.channel=preview==snapshot?selected:Snapshot.channels(preview)[channel];
   }catch(IOException|IllegalArgumentException ignored){}
  };
  commit=()->validated(()->{
   List<Edit> changes=new ArrayList<>();
   for(int i=0;i<drafts.length;i++){
    Snapshot.EqBand before=bands[i];BandDraft draft=drafts[i];
    if(!Snapshot.supportsLivePeq(channel,before)||!draft.changedFrom(before))continue;
    double hz=draft.value(0),q=draft.value(1),db=draft.value(2);
    PeqPreview.coefficients(hz,q,db);
    boolean bypass=draft.bypassed;
    changes.add((conn,base,log)->Protocol.setVerifiedPeq(conn,base,channel,before.number,hz,q,db,bypass,log));
   }
   for(Filter filter:filters)if(filter!=null)filter.append(changes,channel);
   if(gain.wasEdited()){
    double db=gain.value();
    changes.add((conn,base,log)->Protocol.setChannelGain(conn,base,channel,db,log));
   }
   if(delay!=null&&delay.wasEdited()){
    int samples=(int)Math.round(delay.value()*96);
    changes.add((conn,base,log)->Protocol.setChannelDelay(conn,base,channel,samples,log));
   }
   if(polarity!=null&&(boolean)polarity.getTag()!=selected.inverted){
    boolean inverted=(boolean)polarity.getTag();
    changes.add((conn,base,log)->Protocol.setVerifiedPolarity(conn,base,channel,inverted,log));
   }
   if(changes.isEmpty()){showFeedback("Изменений нет");return;}
   byte[] before=snapshot;
   write((conn,log)->{
    byte[] base=before;
    for(Edit change:changes)base=change.write(conn,base,log);
    return base;
   });
  });
 }

 private void showCompressor(){
  int channel=index;
  Protocol.CompressorSettings current=Protocol.compressorSettings(snapshot,channel);
  if(current==null){notice("Параметры компрессора этого выхода не распознаны");return;}
  Graph plot=new Graph(getContext(),true);
  card(body).addView(plot,new LayoutParams(-1,dp(220)));
  LinearLayout sliders=card(body);
  Numeric[] controls=new Numeric[3];
  Runnable redraw=()->{
   changed();
   try{plot.compressor=new Protocol.CompressorSettings(controls[0].value(),controls[1].value(),(int)controls[2].value());plot.invalidate();}
   catch(IllegalArgumentException ignored){}
  };
  plot.compressor=current;
  controls[0]=new Numeric(sliders,"Порог, dBu",current.threshold,-20,20,0.25,2,true,editable(),redraw);
  controls[1]=new Numeric(sliders,"Степень сжатия",current.ratio,1,16,1,2,true,editable(),redraw);
  controls[2]=new Numeric(sliders,"Плавно / резко",current.knee,1,20,1,0,true,editable(),redraw);
  double[] times=Protocol.compressorTimes(snapshot,channel);
  String[] names={"Время атаки, мс","Время удержания, мс","Время отпускания, мс"};
  Numeric[] timing=new Numeric[times.length];
  for(int i=0;i<times.length;i++)timing[i]=new Numeric(sliders,names[i],times[i],0.1,1000,10,1,true,editable(),this::changed);
  byte[] before=snapshot;
  commit=()->validated(()->{
   double knee=controls[2].value();
   if(knee!=Math.rint(knee))throw new IllegalArgumentException("Мягкость задаётся целым числом");
   Protocol.CompressorSettings next=new Protocol.CompressorSettings(controls[0].value(),controls[1].value(),(int)knee);
   boolean curveChanged=next.threshold!=current.threshold||next.ratio!=current.ratio||next.knee!=current.knee;
   if(curveChanged)Protocol.compressorPacket(before,channel,next);
   double[] selected=times.clone();
   for(int i=0;i<timing.length;i++)if(timing[i].wasEdited())selected[i]=timing[i].value();
   if(selected.length==3){
    try{Protocol.compressorTimingPackets(before,channel,selected);}
    catch(IOException error){throw new IllegalArgumentException(error.getMessage());}
   }
   if(!curveChanged&&java.util.Arrays.equals(times,selected)){showFeedback("Изменений нет");return;}
   write((conn,log)->{
    byte[] verified=curveChanged?Protocol.setVerifiedCompressor(conn,before,channel,next,log):before;
    return selected.length==3?Protocol.setCompressorTimes(conn,verified,channel,selected,log):verified;
   });
  });
 }

 private final class Filter {
  private final Numeric hz;
  private final boolean hp,available,originalEnabled;
  private final int originalType;
  private int type;
  private boolean on;
  private final String[] types={"Баттерворт 6","Баттерворт 12","Баттерворт 18","Баттерворт 24",
   "Линквиц 12","Линквиц 24","Линквиц 36","Линквиц 48","Бессель 12","Бессель 18","Бессель 24"};

  Filter(LinearLayout cell,int channel,boolean hp,Runnable refresh){
   this.hp=hp;
   available=OutputControl.filterSupported(snapshot,channel,hp);
   boolean editable=available&&editable();
   int family=OutputControl.filterFamily(snapshot,channel,hp),order=OutputControl.filterOrder(snapshot,channel,hp);
   type=originalType=!available?-1:family==OutputControl.LINKWITZ?3+order/2:family==OutputControl.BESSEL?6+order:order-1;
   on=originalEnabled=OutputControl.filterEnabled(snapshot,channel,hp);
   cell.addView(label(hp?"ФВЧ":"ФНЧ",14,INK,true));
   Button kind=button(available?types[type]+" ▾":"Другой тип",false);
   kind.setTextSize(12);kind.setEnabled(editable);cell.addView(kind);
   kind.setOnClickListener(v->new AlertDialog.Builder(getContext()).setTitle(hp?"Тип ФВЧ":"Тип ФНЧ")
    .setSingleChoiceItems(types,type,(d,w)->{type=w;kind.setText(types[type]+" ▾");d.dismiss();refresh.run();})
    .setNegativeButton("Отмена",null).show());
   double original=hp?channels[channel].filterFrequencyAHz:channels[channel].filterFrequencyBHz;
   cell.addView(label("Частота, Гц",12,MUTED,false));
   hz=new Numeric(cell,"",original,10,20000,10,1,false,editable,refresh);
   hz.field.setContentDescription((hp?"ФВЧ":"ФНЧ")+" · частота, Гц");
   Button toggle=button(on?"Включён":"Bypass",on);toggle.setEnabled(editable);cell.addView(toggle);
   toggle.setOnClickListener(v->{on=!on;toggle.setText(on?"Включён":"Bypass");style(toggle,on);refresh.run();});
  }

  boolean changed(){return available&&(type!=originalType||on!=originalEnabled||hz.wasEdited());}
  int family(){return type>=8?OutputControl.BESSEL:type>=4?OutputControl.LINKWITZ:OutputControl.BUTTERWORTH;}
  int order(){return type>=8?type-6:type>=4?2*(type-3):type+1;}
  byte[] packet(int channel){return OutputControl.filter(channel,hp,on,hz.value(),family(),order());}

  void append(List<Edit> edits,int channel){
   if(!changed())return;
   double cutoff=hz.value();boolean enabled=on;
   int family=family(),order=order();packet(channel);
   edits.add((conn,base,log)->Protocol.setVerifiedFilter(conn,base,channel,hp,enabled,cutoff,family,order,log));
  }
 }

 private static final class BandDraft {
  final String[] fields;
  private final String[] initial;
  private final double[] original;
  boolean bypassed;
  BandDraft(Snapshot.EqBand band){
   original=new double[]{band.frequencyHz,band.q,band.gainDb};
   initial=new String[]{format(original[0],1),format(original[1],3),format(original[2],2)};
   fields=initial.clone();bypassed=band.bypassed;
  }
  void read(Numeric[] values){for(int i=0;i<values.length;i++)fields[i]=values[i].field.getText().toString();}
  boolean changedFrom(Snapshot.EqBand band){return bypassed!=band.bypassed||!java.util.Arrays.equals(fields,initial);}
  double value(int index){return initial[index].equals(fields[index])?original[index]:parse(fields[index]);}
 }

 private final class Numeric {
  final EditText field;
  final Button minus,plus;
  final SeekBar slider;
  final String label,initial;
  final double min,max,step;
  final int decimals;
  boolean binding;
  Numeric(LinearLayout parent,String label,double value,double min,double max,double step,int decimals,boolean slider,boolean allowed,Runnable changed){
   this.label=label;this.min=min;this.max=max;this.step=step;this.decimals=decimals;
   LinearLayout line=row();parent.addView(line,new LayoutParams(-1,-2));
   TextView title=label(label,13,INK,true);title.setPadding(0,dp(3),dp(4),dp(3));
   if(!label.isEmpty())line.addView(title,new LayoutParams(0,-2,1));
   minus=button("−",true);minus.setContentDescription("Уменьшить: "+label);
   plus=button("+",true);plus.setContentDescription("Увеличить: "+label);
   field=input(label);field.setTextSize(14);field.setGravity(Gravity.CENTER);
   field.setPadding(dp(3),dp(3),dp(3),dp(3));
   initial=Double.isFinite(value)?format(value,decimals):"—";
   field.setText(initial);
   int buttonWidth=label.isEmpty()?31:38;
   line.addView(minus,new LayoutParams(dp(buttonWidth),dp(40)));
   LayoutParams fieldSize=label.isEmpty()?new LayoutParams(0,dp(38),1):new LayoutParams(dp(70),dp(38));
   fieldSize.setMargins(dp(3),0,dp(3),0);line.addView(field,fieldSize);
   line.addView(plus,new LayoutParams(dp(buttonWidth),dp(40)));
   this.slider=slider?new SeekBar(getContext()):null;
   if(slider){
    this.slider.setMax((int)Math.min(10000,Math.round((max-min)/step)));
    this.slider.setProgressTintList(ColorStateList.valueOf(SKY));this.slider.setThumbTintList(ColorStateList.valueOf(BLUE));
    this.slider.setContentDescription(label);parent.addView(this.slider,new LayoutParams(-1,dp(29)));
    syncSlider(value);
    this.slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
     @Override public void onProgressChanged(SeekBar bar,int progress,boolean user){
      if(user)field.setText(format(min+(max-min)*progress/bar.getMax(),decimals));
     }
     @Override public void onStartTrackingTouch(SeekBar bar){}
     @Override public void onStopTrackingTouch(SeekBar bar){}
    });
   }
   field.addTextChangedListener(new TextWatcher(){
    @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
    @Override public void onTextChanged(CharSequence s,int start,int before,int count){
     if(binding)return;
     try{syncSlider(parse(s.toString()));}catch(IllegalArgumentException ignored){}
     changed.run();
    }
    @Override public void afterTextChanged(Editable s){}
   });
   minus.setOnClickListener(v->bump(-step));plus.setOnClickListener(v->bump(step));allow(allowed);
  }
  void allow(boolean allowed){field.setEnabled(allowed);minus.setEnabled(allowed);plus.setEnabled(allowed);if(slider!=null)slider.setEnabled(allowed);}
  void setText(String value){
   binding=true;field.setText(value);binding=false;
   try{syncSlider(value.equals("—")?min:parse(value));}catch(IllegalArgumentException ignored){}
  }
  boolean wasEdited(){return !field.getText().toString().equals(initial);}
  private void syncSlider(double value){
   if(slider==null||!Double.isFinite(value))return;
   slider.setProgress((int)Math.round((value-min)*slider.getMax()/(max-min)));
  }
  private void bump(double delta){
   double current;
   try{current=parse(field.getText().toString());}catch(IllegalArgumentException e){current=min-delta;}
   field.setText(format(Math.max(min,Math.min(max,current+delta)),decimals));
  }
  double value(){
   double value=parse(field.getText().toString());
   if(value<min||value>max)throw new IllegalArgumentException(label+" · диапазон "+min+"…"+max);
   return value;
  }
 }

 private void changed(){dirty=true;showFeedback("");}
 private boolean editable(){return apply!=null&&!busy&&!stale;}
 private void validated(Runnable action){try{action.run();}
  catch(IllegalArgumentException ex){showFeedback(ex.getMessage()==null?"Проверь значения":ex.getMessage());}}
 private void write(Operation operation){
  if(!editable())return;
  android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
  if(keyboard!=null)keyboard.hideSoftInputFromWindow(getWindowToken(),0);
  requestFocus();
  busy=true;save.setEnabled(false);back.setEnabled(false);
  inputs.setEnabled(false);outputs.setEnabled(false);disableControls(body);
  showFeedback("Применяем…");apply.write(this,operation);
 }

 private void disableControls(ViewGroup parent){
  for(int i=0;i<parent.getChildCount();i++){
   View child=parent.getChildAt(i);
   if(child instanceof ViewGroup)disableControls((ViewGroup)child);
   else if(child.isClickable()||child instanceof EditText||child instanceof SeekBar)child.setEnabled(false);
  }
 }

 void showResult(byte[] actual)throws IOException{
  channels=Snapshot.channels(actual);snapshot=actual;
  busy=false;stale=false;dirty=false;back.setEnabled(true);inputs.setEnabled(true);outputs.setEnabled(true);
  render(scroll.getScrollY());showFeedback("Изменения применены");
 }

 void showFailure(String message){
  stale=true;busy=false;back.setEnabled(true);inputs.setEnabled(true);outputs.setEnabled(true);
  render(scroll.getScrollY());showFeedback((message==null?"Запись не подтверждена":message)+". Обнови настройки на главном экране.");
 }

 void showReading(Protocol.MeterReading reading){sample=reading;for(int i=0;i<meters.length;i++)if(meters[i]!=null)meters[i].show(reading,i);}

 private void showFeedback(String value){feedback.setText(value);feedback.setTextColor(stale?RED:BLUE);feedback.setVisibility(value.isEmpty()?GONE:VISIBLE);}
 private void notice(String notice){card(body).addView(label(notice,14,MUTED,false));}
 private String channelLabel(int channel){return channel<8?"Вход "+(channel+1):"Выход "+(channel-7);}
 private String name(int channel){return channels[channel].name.isEmpty()?channelLabel(channel):channels[channel].name;}
 private int dp(int value){return FriendlyUi.dp(getContext(),value);}
 private LinearLayout column(){return FriendlyUi.column(getContext());}
 private LinearLayout row(){LinearLayout row=new LinearLayout(getContext());row.setGravity(Gravity.CENTER_VERTICAL);return row;}
 private LinearLayout card(LinearLayout parent){
  LinearLayout card=column();card.setPadding(dp(9),dp(8),dp(9),dp(8));
  card.setBackground(gradient(WHITE,0xffedf2f7,11,LINE));
  LayoutParams lp=new LayoutParams(-1,-2);lp.bottomMargin=dp(7);parent.addView(card,lp);return card;
 }
 private TextView label(String value,int size,int color,boolean bold){
  TextView text=FriendlyUi.text(getContext(),value,size,color);
  if(bold)text.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));return text;
 }
 private EditText input(String description){
  EditText view=new EditText(getContext());view.setSingleLine(true);view.setTextColor(INK);view.setSelectAllOnFocus(true);
  view.setContentDescription(description);view.setBackground(FriendlyUi.surface(getContext(),WHITE,6,LINE));
  view.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);return view;
 }
 private Button action(LinearLayout parent,String text,boolean prominent,float weight){
  Button action=button(text,prominent);LayoutParams lp=new LayoutParams(0,dp(43),weight);
  if(parent.getChildCount()>0)lp.setMarginStart(dp(5));parent.addView(action,lp);return action;
 }
 private Button button(String text,boolean primary){
  Button button=FriendlyUi.button(getContext(),text,primary);button.setTextSize(13);
  button.setPadding(dp(3),dp(2),dp(3),dp(2));button.setMinHeight(0);style(button,primary);return button;
 }
 private void style(Button button,boolean primary){paintButton(button,primary?SKY:WHITE,primary?BLUE:0xffe6ebf1,primary?WHITE:INK,primary?BLUE:LINE);}
 private void paintButton(Button button,int top,int bottom,int text,int border){
  StateListDrawable background=new StateListDrawable();
  background.addState(new int[]{-android.R.attr.state_enabled},gradient(DISABLED,DISABLED,8,LINE));
  background.addState(new int[0],gradient(top,bottom,8,border));
  button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x350045ab),background,null));
  button.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[0]},new int[]{MUTED,text}));
 }
 private GradientDrawable gradient(int start,int end,int radius,int border){
  GradientDrawable shape=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{start,end});
  shape.setCornerRadius(dp(radius));shape.setStroke(dp(1),border);return shape;
 }
 private static double parse(String text){
  try{double value=Double.parseDouble(text.trim().replace(',','.'));if(Double.isFinite(value))return value;}
  catch(NumberFormatException ignored){}
  throw new IllegalArgumentException("Введи число");
 }
 private static String format(double value,int decimals){return String.format(Locale.getDefault(),"%."+decimals+"f",value);}
 private static double round(double value,double step){return Double.isFinite(value)?Math.round(value/step)*step:value;}

 private static final class MuteButton extends Button {
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final boolean muted;
  MuteButton(Context context,boolean muted){super(context);this.muted=muted;}
  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   float scale=getResources().getDisplayMetrics().density;
   canvas.save();canvas.translate(getWidth()/2f-12*scale,getHeight()/2f-12*scale);canvas.scale(scale,scale);
   paint.setColor(!isEnabled()?MUTED:muted?RED:WHITE);
   paint.setStyle(Paint.Style.FILL);
   Path speaker=new Path();speaker.moveTo(2,9);speaker.lineTo(6,9);speaker.lineTo(11,5);speaker.lineTo(11,19);
   speaker.lineTo(6,15);speaker.lineTo(2,15);speaker.close();canvas.drawPath(speaker,paint);
   paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.7f);paint.setStrokeCap(Paint.Cap.ROUND);
   if(muted){canvas.drawLine(15,9,21,15,paint);canvas.drawLine(21,9,15,15,paint);}
   else{canvas.drawArc(6,7,18,17,-50,100,false,paint);canvas.drawArc(3,3,23,21,-51,102,false,paint);}
   canvas.restore();
  }
 }

 private static final class Meter extends View {
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float scale;
  private double db=Double.NaN;
  Meter(Context context){super(context);scale=context.getResources().getDisplayMetrics().density;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
  void show(Protocol.MeterReading sample,int index){db=sample==null?Double.NaN:sample.levels[index];invalidate();}
  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   int count=27;
   float right=getWidth()-72*scale,segment=right/count,gap=Math.min(2*scale,segment/3),y=getHeight()/2f;
   if(right<=0)return;
   int lit=Double.isFinite(db)?(int)Math.round(count*Math.max(0,Math.min(1,(db+60)/84))):0;
   for(int i=0;i<count;i++){
    paint.setColor(i<lit?(i>24?0xffef9852:SKY):0xffd4dee8);
    canvas.drawRoundRect(i*segment,y-3.5f*scale,(i+1)*segment-gap,y+3.5f*scale,1.5f*scale,1.5f*scale,paint);
   }
   paint.setColor(MUTED);paint.setTextSize(11*scale);paint.setTextAlign(Paint.Align.RIGHT);
   String value=Double.isNaN(db)?"—":Double.isFinite(db)?format(db,1)+" dBu":"−∞ dBu";
   canvas.drawText(value,getWidth(),y+4*scale,paint);
  }
 }

 private static final class Graph extends View {
  private final boolean dynamics;
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float scale;
  Snapshot.Channel channel;
  Protocol.CompressorSettings compressor;
  Runnable refresh;
  int selected;

  Graph(Context context,boolean dynamics){
   super(context);this.dynamics=dynamics;scale=context.getResources().getDisplayMetrics().density;
   setContentDescription(dynamics?"Кривая компрессии: вход и выход":"Амплитудно-частотная характеристика");
  }

  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   float left=31*scale,right=getWidth()-18*scale,top=24*scale,bottom=getHeight()-28*scale;
   if(right<=left||bottom<=top)return;
   canvas.drawColor(0xfff8fbff);
   paint.setTextSize(10*scale);paint.setColor(INK);
   canvas.drawText(dynamics?"Выход, дБ":"АЧХ · дБ",left,15*scale,paint);
   double high=dynamics?0:12;
   for(int db=(int)high;db>=-60;db-=dynamics?10:12){
    float y=y(db,high,top,bottom);paint.setColor(LINE);canvas.drawLine(left,y,right,y,paint);
    paint.setColor(MUTED);canvas.drawText(Integer.toString(db),1*scale,y+3*scale,paint);
   }
   double[] ticks=dynamics?new double[]{-60,-50,-40,-30,-20,-10,0}:new double[]{10,30,100,300,1000,3000,10000,24000};
   for(double tick:ticks){
    float x=left+(right-left)*(float)(dynamics?(tick+60)/60:Math.log(tick/10)/Math.log(2400));
    paint.setColor(LINE);canvas.drawLine(x,top,x,bottom,paint);
    String label=tick>=1000?(int)(tick/1000)+"k":Integer.toString((int)tick);
    paint.setColor(MUTED);canvas.drawText(label,x-paint.measureText(label)/2,bottom+13*scale,paint);
   }
   if(dynamics&&compressor==null||!dynamics&&channel==null)return;
   Path curve=new Path();
   boolean valid=false;
   for(int p=0;p<=180;p++){
    double fraction=p/180.0;
    double db=dynamics?compOutput(-60+60*fraction,compressor):Snapshot.responseDb(channel,10*Math.pow(2400,fraction),true);
    if(!Double.isFinite(db))continue;
    float x=left+(right-left)*(float)fraction,y=y(db,high,top,bottom);
    if(valid)curve.lineTo(x,y);else curve.moveTo(x,y);
    valid=true;
   }
   if(!valid)return;
   Path fill=new Path(curve);fill.lineTo(right,bottom);fill.lineTo(left,bottom);fill.close();
   paint.setColor(0x4d339bee);canvas.drawPath(fill,paint);
   paint.setColor(BLUE);paint.setStrokeWidth(2.5f*scale);paint.setStyle(Paint.Style.STROKE);
   if(!dynamics&&Snapshot.hasUnresolvedPeqFlags(channel))paint.setPathEffect(new DashPathEffect(new float[]{5*scale,3*scale},0));
   canvas.drawPath(curve,paint);paint.setPathEffect(null);
   paint.setStyle(Paint.Style.FILL);paint.setStrokeWidth(0);
   if(!dynamics&&selected<channel.eqBands.length){
    Snapshot.EqBand eq=channel.eqBands[selected];
    if(Snapshot.plotsBand(eq)&&eq.frequencyHz>=10&&eq.frequencyHz<=24000){
     float x=left+(right-left)*(float)(Math.log(eq.frequencyHz/10)/Math.log(2400));
     canvas.drawCircle(x,y(eq.gainDb,high,top,bottom),4*scale,paint);
    }
   }
  }
  private float y(double value,double high,float top,float bottom){
   return bottom-(bottom-top)*(float)((Math.max(-60,Math.min(high,value))+60)/(high+60));
  }
  private static double compOutput(double input,Protocol.CompressorSettings config){
   double over=input+24.11-config.threshold,half=config.knee/2.0,slope=1/Protocol.effectiveRatio(config.ratio)-1;
   if(over<=-half)return input;
   return input+(over>=half?slope*over:slope*(over+half)*(over+half)/(2*config.knee));
  }
 }
}
