package local.kontur.remote;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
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
import java.util.Map;
import local.kontur.remote.ChannelLinks.Parameter;

final class ChannelPanel extends LinearLayout {
 interface Operation {byte[] write(Protocol.Connect connect,Protocol.Log log)throws IOException;}
 interface FastEdit {
  void prepare(Protocol.EditSet changes)throws IOException;
  default boolean resetsEq(){return false;}
 }
 interface Apply {void write(ChannelPanel panel,byte[] before,Operation operation,FastEdit fast);}
 private interface LinkedEdit {void prepare(Protocol.EditSet changes,int channel)throws IOException;}
 private interface Edit {byte[] write(Protocol.Connect connect,byte[] before,Protocol.Log log)throws IOException;}

 private enum Page {
  CHANNELS("Kontur Remote"), MIXER("Микшер"), SETTINGS("Настройка"), COMPRESSOR("Компрессор"), VOLUME("Пульт");
  final String label;
  Page(String label){this.label=label;}
 }

 private final FriendlyUi.Colors colors;
 private final Apply apply;
 private final Runnable close;
 private final boolean demo,tabletMode,c8;
 interface MuteTest {void run(ChannelPanel panel,byte[] before,int channel);}
 private MuteTest muteTest;
 void setMuteTest(MuteTest test){muteTest=test;updateChannelRows();}
 private boolean canTestMute(int channel){return muteTest!=null&&!busy&&!stale&&channel>=8&&channel<16&&!channels[channel].inverted;}
 private final android.content.SharedPreferences linkPreferences;
 private final String linkKey;
 private final ChannelLinks links;
 private final Map<Integer,Double> mixerMemory;
 private final String listTitle;
 private final Button back;
 private Button volumeMute,volumeOptions,masterMode;
 private final TextView title,subtitle,feedback;
 private final LinearLayout header,groups,body,workspace,graphPane;
 private final View headerSpacer;
 private LinearLayout graphCard,channelControls;
 private int channelControlsPosition;
 private boolean wide;
 private final ScrollView scroll;
 private final Button inputs,outputs,retryButton;
 private final Meter[] meters=new Meter[26];
 private final MuteButton[] mutes=new MuteButton[26];
 private final TextView[] channelNames=new TextView[26];
 private Button digitalSource;
 private final int[] listPositions=new int[2];
 private Runnable returnToLevels;

 void setReturnToLevels(Runnable action){returnToLevels=action;}
 private final android.util.SparseIntArray selectedBands=new android.util.SparseIntArray();
 private final android.util.SparseIntArray stripOffsets=new android.util.SparseIntArray();
 private final int OUTPUTS_MASK,inputCount;
 private final boolean pa;
 private PaProtocol.State paState;
 private int activePreset(){return pa?(snapshot[0]&255):Protocol.activeSlot(snapshot);}
 private long[] levelsFor(int channel)throws IOException{
  if(!pa)return Snapshot.mixerLevels(snapshot,channel);
  long[] levels=new long[inputCount];
  for(int j=0;j<inputCount;j++)levels[j]=Snapshot.value(snapshot,PaEditor.tag(channel)+944+4*j);
  return levels;
 }
 private boolean directPa(){return pa&&!demo&&!PaProtocol.bench(paState);}
 private boolean supportsBand(int channel,Snapshot.EqBand b){
  return pa?b.type!=null:Snapshot.supportsLivePeq(channel,b);
 }
 void paResult(PaProtocol.State s)throws IOException{paState=s;showResult(s.settings,demo);}

 private static final int NO_VOLUME_REQUEST=VolumeSession.NO_REQUEST;
 private final VolumeSession volumeSession=new VolumeSession();
 private final VolumeControl[] volumeControls=new VolumeControl[2];
 private final boolean[] draggingVolume=new boolean[2];
 private String volumeKey,muteFirmware;
 private PlaybackCard player;
 private Runnable volumePresets;
 void setVolumePresets(Runnable action){volumePresets=action;if(page==Page.VOLUME)render(scroll.getScrollY());}
 private boolean compactVolume,gainWrite,volumeScheduled;
 private final Runnable sendVolume=this::flushVolume;
 private GlobalMute activeMute,queuedMute,retryMute;
 private VolumeSession.Ticket volumeTicket,retryVolume;
 private final Runnable delayedSending=this::showSendingIfBusy;
 private byte[] snapshot;
 private Snapshot.Channel[] channels;
 private Protocol.MeterReading sample;
 private Page page=Page.CHANNELS;
 private int group,index,bandIndex,bandScrollX;
 private boolean busy,stale,dirty,previewPending;
 private Runnable commit;
 private FastEdit retry;
 private Runnable reconnect;
 private boolean reconnectInProgress;
 private boolean leaveAfterWrite,submitScheduled;
 private EditText typing;
 private boolean keyboardVisible,trackingSlider;
 private final android.view.ViewTreeObserver.OnGlobalLayoutListener keyboardLayout=()->{
  if(android.os.Build.VERSION.SDK_INT>=30)return;
  android.graphics.Rect visible=new android.graphics.Rect();
  getWindowVisibleDisplayFrame(visible);
  int height=getRootView().getHeight();
  if(height>0)keyboardVisibility(height-visible.height()>Math.max(dp(80),height/6));
 };

 private void keyboardVisibility(boolean visible){
  boolean closed=keyboardVisible&&!visible;
  keyboardVisible=visible;
  if(closed&&typing!=null)finishInput();
 }

 private void finishInput(){
  typing=null;
  requestFocus();
  hideKeyboard();
  flushSoon();
 }
 @Override public android.view.WindowInsets onApplyWindowInsets(android.view.WindowInsets insets){
  if(android.os.Build.VERSION.SDK_INT>=30)
   keyboardVisibility(insets.isVisible(android.view.WindowInsets.Type.ime()));
  return super.onApplyWindowInsets(insets);
 }
 @Override protected void onAttachedToWindow(){
  super.onAttachedToWindow();
  if(android.os.Build.VERSION.SDK_INT<30)getViewTreeObserver().addOnGlobalLayoutListener(keyboardLayout);
 }
 private final Runnable submit=()->{
  submitScheduled=false;
  if(!dirty||busy||stale||commit==null||trackingSlider||typing!=null)return;
  dirty=false;
  commit.run();
  if(!busy)finishNavigation();
 };

 ChannelPanel(Context context,byte[] snapshot,Snapshot.Channel[] channels,Apply apply,Runnable close,boolean demo,String title,Map<Integer,Double> mixerMemory,String linkKey,boolean tabletMode,boolean c8){
  this(context,snapshot,channels,apply,close,demo,title,mixerMemory,linkKey,tabletMode,c8,null);
 }
 ChannelPanel(Context context,byte[] snapshot,Snapshot.Channel[] channels,Apply apply,Runnable close,boolean demo,String title,Map<Integer,Double> mixerMemory,String linkKey,boolean tabletMode,boolean c8,PaProtocol.State state){
  super(context);
  paState=state;pa=state!=null;inputCount=pa?14:8;
  OUTPUTS_MASK=((1<<channels.length)-1)^((1<<inputCount)-1);
  colors=FriendlyUi.colors(context);
  this.snapshot=snapshot;this.channels=channels;this.apply=apply;this.close=close;this.demo=demo;this.mixerMemory=mixerMemory;
  this.linkKey=linkKey;this.tabletMode=tabletMode;this.c8=c8;
  linkPreferences=context.getSharedPreferences("channel-links",Context.MODE_PRIVATE);
  links=new ChannelLinks(linkPreferences.getString(linkKey,""),inputCount,channels.length);
  listTitle=apply==null||c8?title:Page.CHANNELS.label;
  setOrientation(VERTICAL);
  setBackgroundColor(colors.backdrop());
  setFocusableInTouchMode(true);
  header=row();
  header.setPadding(dp(12),dp(8),dp(12),dp(8));
  back=button("‹",false);
  back.setContentDescription("Назад");
  back.setOnClickListener(v->{if(!backToChannels())close.run();});
  header.addView(back,new LayoutParams(controlSize(),controlSize()));
  LinearLayout heading=column();
  heading.setGravity(Gravity.CENTER);
  this.title=label("",24,colors.ink,true);
  this.title.setGravity(Gravity.CENTER);
  heading.addView(this.title);
  subtitle=label("",13,colors.muted,true);
  subtitle.setGravity(Gravity.CENTER);
  subtitle.setOnClickListener(v->chooseChannel());
  heading.addView(subtitle);
  header.addView(heading,new LayoutParams(0,-2,1));
  headerSpacer=new View(context);
  header.addView(headerSpacer,new LayoutParams(controlSize(),1));
  volumeOptions=button("⚙",false);volumeOptions.setContentDescription("Настроить пульт");volumeOptions.setVisibility(GONE);
  header.addView(volumeOptions,new LayoutParams(controlSize(),controlSize()));volumeOptions.setOnClickListener(v->showVolumeOptions());
  volumeMute=button("🔊",false);volumeMute.setVisibility(GONE);
  header.addView(volumeMute,new LayoutParams(controlSize(),controlSize()));
  addView(header);

  groups=row();groups.setPadding(dp(12),0,dp(12),dp(8));
  inputs=action(groups,"Входы",false,1);
  outputs=action(groups,"Выходы",false,1);
  inputs.setOnClickListener(v->selectGroup(0));outputs.setOnClickListener(v->selectGroup(1));
  addView(groups);

  feedback=label("",13,colors.accent,false);
  feedback.setPadding(dp(14),dp(4),dp(14),dp(4));
  feedback.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
  feedback.setSingleLine(true);
  feedback.setEllipsize(android.text.TextUtils.TruncateAt.END);
  feedback.setMinHeight(dp(24));
  feedback.setOnClickListener(v->new AlertDialog.Builder(getContext()).setMessage(feedback.getText())
   .setPositiveButton("Закрыть",null).show());
  feedback.setVisibility(INVISIBLE);addView(feedback,new LayoutParams(-1,-2));

  workspace=row();workspace.setGravity(Gravity.TOP);
  graphPane=column();graphPane.setPadding(dp(12),0,0,dp(8));
  graphPane.setVisibility(GONE);
  workspace.addView(graphPane,new LayoutParams(0,-1,1));
  scroll=new ScrollView(context);
  scroll.setFillViewport(false);scroll.setContentDescription("Настройки канала");
  body=column();body.setPadding(dp(12),0,dp(12),dp(12));
  scroll.addView(body);
  workspace.addView(scroll,new LayoutParams(0,-1,1.45f));
  addView(workspace,new LayoutParams(-1,0,1));

  retryButton=button("Повторить отправку",false);
  LayoutParams footer=new LayoutParams(-1,dp(52));
  footer.setMargins(dp(12),dp(4),dp(12),dp(10));
  addView(retryButton,footer);
  retryButton.setOnClickListener(v->{
   if(reconnect!=null){reconnect.run();return;}
   if(busy||stale||retry==null)return;
   activeMute=retryMute;
   if(retryVolume!=null){
    volumeTicket=volumeSession.resume(retryVolume);
    gainWrite=true;
   }
   FastEdit pending=retry;
   clearRetry();
   write(null,pending);
  });
  render(0);
 }

 private void selectGroup(int next){
  if(group==next||busy)return;
  listPositions[group]=scroll.getScrollY();
  group=next;render(listPositions[group]);
 }

 void setDisconnectAction(Runnable disconnect){
  Button menu=button("⋮",false);
  menu.setContentDescription("Управление соединением");
  header.addView(menu,header.indexOfChild(volumeMute),new LayoutParams(controlSize(),controlSize()));
  headerSpacer.setVisibility(GONE);
  menu.setOnClickListener(v->{
   android.widget.PopupMenu options=new android.widget.PopupMenu(getContext(),menu);
   options.getMenu().add("Отключиться");
   options.setOnMenuItemClickListener(item->{disconnect.run();return true;});
   options.show();
  });
 }

 @Override protected void onDetachedFromWindow(){
  getViewTreeObserver().removeOnGlobalLayoutListener(keyboardLayout);
  keyboardVisible=false;typing=null;trackingSlider=false;
  cancelSubmit();
  cancelVolume();
  removeCallbacks(delayedSending);
  dirty=false;
  super.onDetachedFromWindow();
 }

 boolean backToChannels(){
  if(page==Page.VOLUME)return busy;
  if(page==Page.CHANNELS)return busy;
  if(typing!=null){finishInput();return true;}
  if(trackingSlider)return true;
  requestFocus();
  leaveAfterWrite=true;
  cancelSubmit();
  if(!busy&&dirty)submit.run();
  if(!busy)finishNavigation();
  return true;
 }

 private void finishNavigation(){
  if(leaveAfterWrite){leaveAfterWrite=false;returnToList();}
 }

 private void returnToList(){
  if(returnToLevels!=null){returnToLevels.run();return;}
  page=Page.CHANNELS;dirty=false;showFeedback("");render(listPositions[group]);
 }

 private void open(int channel,Page next){
  if(busy)return;
  if(page==Page.CHANNELS)listPositions[group]=scroll.getScrollY();
  index=channel;
  bandIndex=selectedBands.get(channel);bandScrollX=stripOffsets.get(channel);
  page=next;dirty=false;showFeedback("");render(0);
 }

 private void chooseChannel(){
  if(page!=Page.SETTINGS&&page!=Page.MIXER&&page!=Page.COMPRESSOR)return;
  requestFocus();
  if(busy||dirty){showFeedback("Дождись отправки изменений");return;}
  final int first=group==0?0:inputCount;
  int end=group==0?inputCount:channels.length;
  java.util.ArrayList<String> labels=new java.util.ArrayList<>();
  java.util.ArrayList<Integer> indices=new java.util.ArrayList<>();
  for(int i=first;i<end;i++){
   if(page==Page.COMPRESSOR&&!OutputControl.supported(i))continue;
   labels.add(channelLabel(i)+" · "+name(i));indices.add(i);
  }
  new AlertDialog.Builder(getContext()).setTitle("Перейти к каналу")
   .setSingleChoiceItems(labels.toArray(new String[0]),indices.indexOf(index),(dialog,which)->{
    dialog.dismiss();if(!busy&&!dirty)open(indices.get(which),page);
   }).setNegativeButton("Отмена",null).show();
 }

 void setVolumeScope(String key,String firmware){
  volumeKey=key;muteFirmware=firmware;
  reconcileMute();
 }
 void openVolume(){
  page=Page.VOLUME;
  restoreVolumeHistory();
  showFeedback("");
  player=new PlaybackCard(getContext(),demo);
  render(0);
 }

 static final class Location{
  private final Page page;
  private final int group,index,band,bandScroll,scroll;
  Location(int channel){this(channel,8);}
  Location(int channel,int count){
   page=Page.SETTINGS;group=channel<count?0:1;index=channel;band=0;bandScroll=0;scroll=0;
  }
  private Location(ChannelPanel panel){
   page=panel.page;group=panel.group;index=panel.index;band=panel.bandIndex;
   bandScroll=panel.bandScrollX;scroll=panel.scroll.getScrollY();
  }
 }

 Location location(){return new Location(this);}

 void restoreLocation(Location place){
  if(place==null||place.page==Page.VOLUME)return;
  page=place.page;group=place.group;index=place.index;bandIndex=place.band;bandScrollX=place.bandScroll;
  render(place.scroll);
 }

 void showConnectionLost(Runnable connect,String message,boolean inProgress){
  boolean firstLoss=reconnect==null;
  reconnect=connect;reconnectInProgress=inProgress;
  if(firstLoss){
   stale=true;busy=false;dirty=false;leaveAfterWrite=false;cancelVolume();
   showReading(null);
   if(page==Page.CHANNELS)updateChannelRows();else render(scroll.getScrollY());
  }
  // Subsequent status changes are text/button updates, not a reconstruction of the channel controls.
  String action=inProgress?"Отменить подключение":"Подключиться";
  if(!action.contentEquals(retryButton.getText()))retryButton.setText(action);
  if(retryButton.getVisibility()!=VISIBLE)retryButton.setVisibility(VISIBLE);
  showFeedback(message);
 }

 private void clearRetry(){
  retry=null;retryMute=null;retryVolume=null;retryButton.setVisibility(GONE);
 }

 private void render(int position){
  typing=null;trackingSlider=false;
  if(page!=Page.VOLUME||stale)clearRetry();
  retryButton.setText("Повторить отправку");
  if(reconnect!=null){
   retryButton.setText(reconnectInProgress?"Отменить подключение":"Подключиться");
   retryButton.setVisibility(VISIBLE);
  }
  cancelSubmit();
  requestFocus();
  boolean list=page==Page.CHANNELS;
  title.setText(list?listTitle:page.label);
  subtitle.setText(list||page==Page.VOLUME?(demo?"Демо":""):channelLabel(index)+" · "+name(index)+(demo?" · Демо":""));
  subtitle.setVisibility(subtitle.length()==0?GONE:VISIBLE);
  boolean canChoose=!list&&page!=Page.VOLUME;
  subtitle.setClickable(canChoose);
  if(canChoose)subtitle.append("  ▾");
  groups.setVisibility(list?VISIBLE:GONE);
  sizeHeader();
  body.removeAllViews();graphPane.removeAllViews();graphCard=null;channelControls=null;masterMode=null;
  java.util.Arrays.fill(meters,null);java.util.Arrays.fill(mutes,null);java.util.Arrays.fill(channelNames,null);digitalSource=null;
  commit=null;
  switch(page){
   case CHANNELS:showChannels();break;
   case MIXER:showMixer();break;
   case SETTINGS:showSettings();break;
   case COMPRESSOR:showCompressor();break;
   case VOLUME:showVolumeControls();break;
  }
  positionGraph();
  scroll.post(()->scroll.scrollTo(0,position));
 }

 private void showVolumeControls(){
  LinearLayout primary=body,levels=body;
  if(wide){
   LinearLayout pair=row();
   pair.setGravity(Gravity.TOP);body.addView(pair,new LayoutParams(-1,-2));
   primary=column();LayoutParams primarySize=new LayoutParams(0,-2,1);
   primarySize.setMarginEnd(dp(8));pair.addView(primary,primarySize);
   levels=column();pair.addView(levels,new LayoutParams(0,-2,1.35f));
  }
  if(player.getParent()!=null)((android.view.ViewGroup)player.getParent()).removeView(player);
  player.setCompact(compactVolume);
  LayoutParams playerSize=new LayoutParams(-1,-2);playerSize.bottomMargin=dp(2);
  primary.addView(player,playerSize);
  if(volumePresets!=null){Button presets=button("Пресеты ▾",false);presets.setContentDescription("Быстрые пресеты");
   addSpaced(primary,presets,-1,dp(compactVolume?40:44),2);presets.setOnClickListener(v->{if(!busy&&!volumePending())volumePresets.run();});}
  LinearLayout controls=card(primary);
  controls.setPadding(dp(6),dp(4),dp(6),dp(4));
  int subwoofer=subwooferMask();
  boolean selected=confirmedSubwooferMask()!=0;
  int masterMask=masterOutputMask();
  volumeControls[0]=volumeControls[1]=null;masterMode=null;
  if(selected){
   masterMode=button(masterIncludesSubwoofer()?"Общая + саб":"Общая без саба",masterIncludesSubwoofer());
   masterMode.setSelected(masterIncludesSubwoofer());
   masterMode.setContentDescription("Режим общей громкости");
   addSpaced(controls,masterMode,-1,dp(compactVolume?40:44),2);
   refreshMasterMode();
   masterMode.setOnClickListener(v->{
    if(!canRetargetVolume())return;
    clearRetry();
    linkPreferences.edit().putBoolean(masterModeKey(),!masterIncludesSubwoofer()).apply();
    // Only the scope of future adjustments changes; never send a volume write here.
    render(scroll.getScrollY());
   });
  }
  if(wide){
   LinearLayout master=column();controls.addView(master,new LayoutParams(-1,-2));
   volumeFader(master,"Общая громкость",0,masterMask);
   LinearLayout bass=column();addSpaced(controls,bass,-1,-2,4);
   if(selected)volumeFader(bass,"Сабвуфер",1,subwoofer);else subwooferChoice(bass,subwoofer);
  }else if(selected){
   LinearLayout[] faders=twoColumns(controls);
   volumeFader(faders[0],"Общая громкость",0,masterMask);
   volumeFader(faders[1],"Сабвуфер",1,subwoofer);
  }else{
   volumeFader(controls,"Общая громкость",0,masterMask);
  }
  refreshGlobalMute();
  LinearLayout levelCard=card(levels);
  levelCard.addView(label("Уровни выходов",16,colors.ink,true));
  LinearLayout rows=column();levelCard.addView(rows,new LayoutParams(-1,-2));
  LinearLayout[] outputColumns=wide?twoColumns(rows):null;
  java.util.List<Integer> shown=volumeLayout().shown();
  int rowsPerColumn=Math.max(1,(shown.size()+1)/2);
  // Share the remaining height across real outputs, keeping a readable minimum in short windows.
  int levelHeight=wide?Math.max(dp(46),Math.min(dp(86),(getHeight()-dp(138))/rowsPerColumn-dp(2))):dp(34);
  int barHeight=wide?Math.max(dp(22),levelHeight-dp(23)):dp(27);
  if(shown.isEmpty())rows.addView(label("Индикаторы скрыты · настрой пульт",12,colors.muted,false));
  for(int position=0;position<shown.size();position++){
   int channel=inputCount+shown.get(position);
   LinearLayout line=wide?column():row();
   line.setBackground(FriendlyUi.surface(getContext(),(subwoofer&(1<<channel))==0?colors.cardEnd:colors.tint,7,colors.line));
   line.setPadding(dp(6),0,dp(6),0);
   LinearLayout destination=wide?outputColumns[Math.min(1,position/rowsPerColumn)]:rows;
   line.setGravity(Gravity.CENTER_VERTICAL);
   addSpaced(destination,line,-1,levelHeight,2);
   TextView name=label((channel-inputCount+1)+"  "+name(channel),wide?14:13,colors.ink,true);
   name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
   line.addView(name,wide?new LayoutParams(-1,-2):new LayoutParams(0,-2,0.8f));
   Meter meter=new Meter(getContext(),activeColors());
   meters[channel]=meter;
   line.addView(meter,wide?new LayoutParams(-1,barHeight):new LayoutParams(0,barHeight,1.5f));
   meter.show(sample,channel);
  }
 }

 private String volumeLayoutKey(){return volumeKey+"-meter-layout";}
 private VolumeLayout volumeLayout(){return new VolumeLayout(channels.length-inputCount,linkPreferences.getString(volumeLayoutKey(),""));}
 private void showVolumeOptions(){
  VolumeLayout draft=volumeLayout();
  ScrollView optionScroll=new ScrollView(getContext());LinearLayout list=column();list.setPadding(dp(12),0,dp(12),0);optionScroll.addView(list);
  Runnable[] redraw=new Runnable[1];redraw[0]=()->{
   list.removeAllViews();
   for(int position=0;position<draft.order.size();position++){
    int n=draft.order.get(position),at=position;
    LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);list.addView(line,new LayoutParams(-1,-2));
    android.widget.CheckBox checked=new android.widget.CheckBox(getContext());
    checked.setText((n+1)+" · "+name(inputCount+n));checked.setTextColor(colors.ink);checked.setChecked(draft.visible[n]);
    checked.setOnCheckedChangeListener((button,visible)->draft.visible[n]=visible);line.addView(checked,new LayoutParams(0,-2,1));
    Button up=button("↑",false),down=button("↓",false);up.setContentDescription("Выше · "+name(inputCount+n));down.setContentDescription("Ниже · "+name(inputCount+n));
    up.setEnabled(position>0);down.setEnabled(position+1<draft.order.size());line.addView(up,new LayoutParams(dp(42),controlSize()));line.addView(down,new LayoutParams(dp(42),controlSize()));
    up.setOnClickListener(v->{draft.move(at,-1);redraw[0].run();});down.setOnClickListener(v->{draft.move(at,1);redraw[0].run();});
   }
  };redraw[0].run();
  new AlertDialog.Builder(getContext()).setTitle("Индикаторы пульта").setView(optionScroll)
   .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{
    linkPreferences.edit().putString(volumeLayoutKey(),draft.encode()).apply();render(scroll.getScrollY());
   }).show();
 }

 private void subwooferChoice(LinearLayout host,int mask){
  Button select=button("Сабвуфер · "+(mask==0?"Нет":"Выбери выходы")+" ▾",false);
  select.setContentDescription("Выходы сабвуфера");select.setEnabled(editable());
  addSpaced(host,select,-1,controlSize(),4);select.setOnClickListener(v->chooseSubwoofer(mask));
 }

 private int subwooferMask(){return linkPreferences.getInt(volumeKey+"-subwoofer",0)&OUTPUTS_MASK;}
 private int confirmedSubwooferMask(){
  int mask=subwooferMask();
  return mask!=0&&subwooferSignature(mask).equals(linkPreferences.getString(volumeKey+"-subwoofer-signature",""))?mask:0;
 }
 private String masterModeKey(){return volumeKey+"-master-includes-subwoofer";}
 private boolean masterIncludesSubwoofer(){return linkPreferences.getBoolean(masterModeKey(),true);}
 private int masterOutputMask(){return VolumeSession.masterTargets(OUTPUTS_MASK,subwooferMask(),confirmedSubwooferMask(),masterIncludesSubwoofer());}
 private boolean canRetargetVolume(){return editable()&&!busy&&volumeSession.canRetarget()&&!draggingVolume[0]&&!draggingVolume[1];}
 private void refreshMasterMode(){if(masterMode!=null)masterMode.setEnabled(canRetargetVolume());}

 private String volumeHistoryKey(){
  String scope=VolumeHistory.historyScope(volumeKey,pa,demo);
  return scope+"-volume-history-"+muteFirmware+"-"+activePreset();
 }

 private String volumeHistorySignature(){
  long[] gains=new long[channels.length-inputCount];
  for(int n=0;n<gains.length;n++)gains[n]=channels[inputCount+n].gainRaw;
  return VolumeHistory.signature(subwooferMask(),gains);
 }

 private void restoreVolumeHistory(){
  int[] restored=muteFirmware==null?null:
   VolumeHistory.confirmed(linkPreferences.getString(volumeHistoryKey(),null),volumeHistorySignature());
  if(demo&&restored==null)restored=new int[2];
  volumeSession.restore(restored);
 }

 private void saveVolumeHistory(){
  if(muteFirmware!=null&&volumeSession.hasReference())linkPreferences.edit().putString(volumeHistoryKey(),
   VolumeHistory.encode(volumeSession.offset(0),volumeSession.offset(1),volumeHistorySignature())).apply();
 }

 private String subwooferSignature(int mask){
  StringBuilder signature=new StringBuilder();
  for(int channel=inputCount;channel<channels.length;channel++){
   if((mask&(1<<channel))==0)continue;
   String title=channels[channel].name;
   signature.append(channel).append(':').append(title.length()).append(':').append(title);
  }
  return signature.toString();
 }

 private final class VolumeRange{
  int floor,ceiling,limiting=-1,lowerLimiting=-1,invalid=-1;
  boolean adjustable;
  String reason="Нет доступных выходов";
  VolumeRange(int fader,int mask){
   double[] gains=new double[channels.length];
   for(int c=0;c<channels.length;c++)gains[c]=channels[c].gainDb;
   VolumeLimits result=VolumeLimits.calculate(volumeSession.offset(fader),gains,mask,inputCount,ControlBounds.minGain(pa),ControlBounds.maxGain(pa));
   floor=result.floor;ceiling=result.ceiling;limiting=result.upperLimiting;lowerLimiting=result.lowerLimiting;invalid=result.invalidChannel;adjustable=result.adjustable;
   if(invalid>=0)reason="Вне диапазона: "+name(invalid);
   else if(result.hasChannels&&!adjustable)reason="Предел: "+(lowerLimiting<0?"":name(lowerLimiting))+(limiting<0||limiting==lowerLimiting?"":" / "+name(limiting));
  }
 }

 private final class VolumeControl {
  final int fader,mask;
  final TextView value;
  final Button more,less;
  final SeekBar slider;
  VolumeRange range;
  VolumeControl(int fader,int mask,TextView value,Button more,Button less,SeekBar slider){
   this.fader=fader;this.mask=mask;this.value=value;this.more=more;this.less=less;this.slider=slider;
  }
  int bounded(int next){return Math.max(range.floor,Math.min(range.ceiling,next));}
  void preview(int next){
   slider.setProgress(VolumeScale.progress(range.floor,range.ceiling,next));value.setText(volumeLabel(next));
  }
  void update(){
   if(draggingVolume[fader])return;
   range=new VolumeRange(fader,mask);
   slider.setMax(VolumeScale.length(range.floor,range.ceiling));
   int shown=bounded(volumeSession.position(fader));
   boolean enabled=editable()&&range.adjustable;
   preview(shown);slider.setEnabled(enabled);
   if(!volumeSession.hasReference()&&volumeSession.requested(fader)==NO_VOLUME_REQUEST)value.setText("—");
   more.setEnabled(enabled&&shown<range.ceiling);less.setEnabled(enabled&&shown>range.floor);
   if(mask==0)value.setText(fader==0&&confirmedSubwooferMask()==OUTPUTS_MASK?"Нет выходов без саба":"Выбери выходы");
   else if(!range.adjustable)value.setText(value.getText()+"\n"+range.reason);
  }
 }

 private void refreshVolumeControls(){
  for(VolumeControl control:volumeControls)if(control!=null)control.update();
  refreshMasterMode();
 }

 private void volumeFader(LinearLayout host,String title,int fader,int mask){
  host.setGravity(Gravity.CENTER_HORIZONTAL);
  host.setBackground(FriendlyUi.surface(getContext(),activeColors().cardEnd,10,activeColors().line));
  host.setPadding(dp(4),dp(compactVolume?3:6),dp(4),dp(compactVolume?3:6));
  boolean solo=!wide&&confirmedSubwooferMask()==0;
  TextView caption=label(title,compactVolume?13:14,colors.ink,true);
  TextView value=label("",compactVolume||!wide&&!solo?16:19,colors.accent,true);
  if(!wide)value.setMinHeight(dp(34));
  caption.setGravity(Gravity.CENTER);value.setGravity(Gravity.CENTER);
  if(fader==1){caption.setText(title+" ▾");caption.setContentDescription("Выходы сабвуфера");caption.setOnClickListener(v->chooseSubwoofer(subwooferMask()));}
  Button more=button("+",false),less=button("−",false);
  more.setContentDescription("Прибавить · "+title);less.setContentDescription("Убавить · "+title);
  SeekBar slider=new SeekBar(getContext());
  slider.setContentDescription(title);
  tintSlider(slider);
  slider.setMax(0);
  slider.setKeyProgressIncrement(4);
  if(wide){
   LinearLayout top=row();top.setGravity(Gravity.CENTER_VERTICAL);host.addView(top,new LayoutParams(-1,-2));
   top.addView(caption,new LayoutParams(0,-2,1));top.addView(value,new LayoutParams(-2,-2));
   LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);host.addView(line,new LayoutParams(-1,-2));
   int target=dp(compactVolume?40:48);
   line.addView(less,new LayoutParams(target,target));
   line.addView(slider,new LayoutParams(0,target,1));
   line.addView(more,new LayoutParams(target,target));
  }else{
   int length=dp(solo?150:164);
   LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);host.addView(line,new LayoutParams(-1,-2));
   android.widget.FrameLayout track=new android.widget.FrameLayout(getContext());
   track.setClipChildren(false);track.setClipToPadding(false);
   line.addView(track,new LayoutParams(dp(46),length));
   slider.setRotation(-90);track.addView(slider,new android.widget.FrameLayout.LayoutParams(length,dp(46),Gravity.CENTER));
   LinearLayout right=column();right.setGravity(Gravity.CENTER);line.addView(right,new LayoutParams(0,-2,1));
   right.addView(caption,new LayoutParams(-1,-2));right.addView(value,new LayoutParams(-1,-2));
   if(solo){
    LinearLayout steps=row();addSpaced(right,steps,-1,-2,2);
    steps.addView(less,new LayoutParams(0,dp(44),1));
    LayoutParams next=new LayoutParams(0,dp(44),1);next.setMarginStart(dp(6));
    steps.addView(more,next);
    subwooferChoice(right,subwooferMask());
   }else{
    addSpaced(right,more,dp(58),dp(44),3);addSpaced(right,less,dp(58),dp(44),4);
   }
  }
  VolumeControl control=new VolumeControl(fader,mask,value,more,less,slider);
  volumeControls[fader]=control;
  control.update();
  value.setContentDescription("Ввести · "+title);
  value.setOnClickListener(v->{
   if(!editable()||busy)return;
   if(!control.range.adjustable){new AlertDialog.Builder(getContext()).setTitle(title).setMessage(control.range.reason).setPositiveButton("Закрыть",null).show();return;}
   EditText field=input(title);
   if(volumeSession.hasReference()||volumeSession.requested(fader)!=NO_VOLUME_REQUEST)
    field.setText(String.format(Locale.getDefault(),"%.2f",volumeSession.position(fader)/4.0));
   AlertDialog dialog=new AlertDialog.Builder(getContext()).setTitle(title+" · дБ").setView(field)
    .setNegativeButton("Отмена",null).setPositiveButton("Готово",null).create();
   dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
    try{double db=parse(field.getText().toString());double step=db*4;
     if(!Double.isFinite(step)||step<control.range.floor||step>control.range.ceiling)throw new IllegalArgumentException();
     int next=control.bounded((int)Math.round(step));control.preview(next);requestVolume(fader,next);dialog.dismiss();
    }catch(IllegalArgumentException ex){field.setError("Диапазон: "+volumeLabel(control.range.floor)+" … "+volumeLabel(control.range.ceiling));}
   }));
   field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
   field.setOnEditorActionListener((editor,action,event)->{
    if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
    return dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
   });
   dialog.show();
  });
  relativeDrag(slider,new DragListener(){
   int lastRaw,shown;
   public void onStartTrackingTouch(SeekBar bar){
    lastRaw=shown=VolumeScale.value(control.range.floor,control.range.ceiling,bar.getProgress());
    draggingVolume[fader]=true;refreshMasterMode();}
   public void onProgressChanged(SeekBar bar,int progress,boolean user){
    if(!user)return;
    int next=VolumeScale.value(control.range.floor,control.range.ceiling,progress);
    if(draggingVolume[fader]){
     if(next!=lastRaw){
      shown=VolumeScale.dragStep(control.range.floor,control.range.ceiling,lastRaw,next);
      lastRaw=next;
     }
     next=shown;
    }
    control.preview(next);
    if(!draggingVolume[fader])requestVolume(fader,next);
   }
   public void onStopTrackingTouch(SeekBar bar){
    draggingVolume[fader]=false;
    if(cancelled){
     control.update();refreshMasterMode();return;
    }
    requestVolume(fader,VolumeScale.value(control.range.floor,control.range.ceiling,bar.getProgress()));
   }
  });
  View.OnClickListener step=view->{
   int stepSize=view==more?4:-4; // Quarter-dB units.
   int current=volumeSession.position(fader);
   int next=control.bounded(current+stepSize);
   if(next==current)return;
   control.preview(next);
   requestVolume(fader,next);
  };
  more.setOnClickListener(step);less.setOnClickListener(step);
  slider.setOnKeyListener((view,key,event)->{
   if(event.getAction()!=android.view.KeyEvent.ACTION_DOWN)return false;
   if(key==android.view.KeyEvent.KEYCODE_DPAD_UP||key==android.view.KeyEvent.KEYCODE_DPAD_DOWN){
    int destination=fader+(key==android.view.KeyEvent.KEYCODE_DPAD_UP?-1:1);
    if(destination<0||destination>=volumeControls.length)return false;
    VolumeControl other=volumeControls[destination];
    return other!=null&&other.slider.isEnabled()&&other.slider.requestFocus();
   }
   if(key==android.view.KeyEvent.KEYCODE_DPAD_RIGHT){step.onClick(more);return true;}
   if(key==android.view.KeyEvent.KEYCODE_DPAD_LEFT){step.onClick(less);return true;}
   return false;
  });
 }

 private String volumeLabel(int offset){
  return String.format(Locale.getDefault(),"%+.2f дБ",offset/4.0);
 }

 private void requestVolume(int fader,int value){
  if(!editable()||!isAttachedToWindow())return;
  clearRetry();
  volumeSession.request(fader,value);refreshMasterMode();
  removeCallbacks(sendVolume);volumeScheduled=false;
  scheduleVolume(0);
 }

 private boolean volumePending(){return queuedMute!=null||volumeSession.pending();}

 private void scheduleVolume(int delay){
  if(!volumeScheduled&&volumePending()&&!busy&&isAttachedToWindow()){
   volumeScheduled=true;
   postDelayed(sendVolume,delay);
  }
 }

 private void cancelVolume(){
  queuedMute=null;
  removeCallbacks(sendVolume);volumeScheduled=false;
  volumeSession.cancel();
  java.util.Arrays.fill(draggingVolume,false);
 }

 private void flushVolume(){
  volumeScheduled=false;
  if(busy||!editable()||!isAttachedToWindow())return;
  // The host releases its write flag only after showResult returns.
  if(queuedMute!=null){
   GlobalMute action=queuedMute;
   queuedMute=null;
   if(action.matches(globalMuteKey(),mutedOutputs())){
    sendMute(action);
    if(busy)return;
   }else refreshGlobalMute();
  }
  for(int fader=0;fader<2;fader++){
   int requested=volumeSession.consume(fader);
   if(requested==NO_VOLUME_REQUEST)continue;
   int mask=fader==0?masterOutputMask():confirmedSubwooferMask();
   if(mask==0)continue;
   VolumeRange range=new VolumeRange(fader,mask);
   int next=Math.max(range.floor,Math.min(range.ceiling,requested));
   int delta=next-volumeSession.offset(fader);
   if(delta==0)continue;
   Snapshot.Channel[] initial=channels;
   volumeTicket=volumeSession.begin(fader,next);
   gainWrite=true;
   write(null,edits->{
    for(int channel=inputCount;channel<initial.length;channel++){
     double gain=initial[channel].gainDb;
     if((mask&(1<<channel))!=0&&Double.isFinite(gain))
      edits.gain(channel,Math.max(ControlBounds.minGain(pa),Math.min(ControlBounds.maxGain(pa),gain+delta/4.0)));
    }
   });
   return;
  }
  if(!draggingVolume[0]&&!draggingVolume[1])refreshVolumeControls();
 }

 private void chooseSubwoofer(int mask){
  if(!canRetargetVolume())return;
  CharSequence[] labels=new CharSequence[channels.length-inputCount];
  boolean[] checked=new boolean[labels.length];
  for(int i=0;i<labels.length;i++){
   labels[i]=channelLabel(i+inputCount)+" · "+name(i+inputCount);
   checked[i]=(mask&(1<<(i+inputCount)))!=0;
  }
  new AlertDialog.Builder(getContext()).setTitle("Выходы сабвуфера")
   .setMultiChoiceItems(labels,checked,(dialog,i,value)->checked[i]=value)
   .setNegativeButton("Отмена",null).setNeutralButton("Нет",(dialog,which)->setSubwooferSelection(0)).setPositiveButton("Сохранить",(dialog,which)->{
    if(busy||!editable()||!isAttachedToWindow())return;
    int selected=0;
    for(int i=0;i<checked.length;i++)if(checked[i])selected|=1<<(i+inputCount);
    setSubwooferSelection(selected);
   }).show();
 }

 private void setSubwooferSelection(int selected){
  if(!canRetargetVolume()||!isAttachedToWindow())return;
  if(selected==subwooferMask()&&selected==confirmedSubwooferMask())return;
  clearRetry();
  linkPreferences.edit().putInt(volumeKey+"-subwoofer",selected)
   .putString(volumeKey+"-subwoofer-signature",subwooferSignature(selected)).apply();
  if(selected==0)linkPreferences.edit().putBoolean(masterModeKey(),true).apply();
  volumeSession.resetBass();saveVolumeHistory();render(scroll.getScrollY());
  if(getContext() instanceof MainActivity)((MainActivity)getContext()).refreshWidget();
 }

 private String globalMuteKey(){
  return volumeKey+"-global-mute-"+muteFirmware+"-"+activePreset();
 }

 private int mutedOutputs(){
  int muted=0;
  for(int c=inputCount;c<channels.length;c++)if(channels[c].isMuted())muted|=1<<c;
  return muted;
 }

 private void reconcileMute(){
  if(muteFirmware!=null&&mutedOutputs()!=OUTPUTS_MASK&&linkPreferences.contains(globalMuteKey()))
   linkPreferences.edit().remove(globalMuteKey()).apply();
 }

 private void refreshGlobalMute(){
  boolean restore=mutedOutputs()==OUTPUTS_MASK&&linkPreferences.contains(globalMuteKey());
  String muteText=restore?"Снять глобальный Mute":"Глобальный Mute";
  volumeMute.setText(restore?"🔇":"🔊");style(volumeMute,restore);
  if(restore)FriendlyUi.paintButton(volumeMute,colors.rose,colors.rose,colors.red,colors.line);
  volumeMute.setContentDescription(muteText);
  volumeMute.setEnabled(editable()&&muteFirmware!=null&&(!busy||gainWrite)&&queuedMute==null);
  volumeMute.setOnClickListener(v->toggleGlobalMute());
 }

 private void toggleGlobalMute(){
  if(!editable()||queuedMute!=null)return;
  String key=globalMuteKey();
  GlobalMute action=new GlobalMute(key,OUTPUTS_MASK,mutedOutputs(),linkPreferences.getInt(key,-1));
  clearRetry();
  if(busy){
   if(gainWrite)queuedMute=action;
   volumeMute.setEnabled(false);
   return;
  }
  sendMute(action);
 }

 private void confirmMute(GlobalMute action){
  if(!action.confirmed(globalMuteKey(),mutedOutputs()))return;
  if(action.restore)linkPreferences.edit().remove(action.key).apply();
  else linkPreferences.edit().putInt(action.key,action.previous).apply();
 }

 private void sendMute(GlobalMute action){
  if(action.changes==0){
   confirmMute(action);
   refreshGlobalMute();
   return;
  }
  activeMute=action;
  write(null,edits->{
   for(int c=inputCount;c<channels.length;c++)if((action.changes&(1<<c))!=0)edits.mute(c,!action.restore);
  });
 }

 private boolean showGroups;
 private static final int[] GROUP_COLORS={0xff79b5d9,0xff52998f,0xff8586b1,0xff3c6488,0xffc5cbd2};
 private int groupColor(int number){return GROUP_COLORS[number-1];}
 private int groupBorder(int number){return number==4&&colors.dark?0xffa4c4e0:groupColor(number);}
 private int groupInk(int number){return number==4?FriendlyUi.WHITE:0xff08101b;}

 private void selectGroup(int c,int group){
  byte[] before=snapshot;
  if(!sameChannelView(before))return;
  int choice=links.group(c)==group?0:group;
  List<Integer> conflicts=links.conflicts(c);
  Runnable applyGroup=()->{
   if(!sameChannelView(before))return;
   if(choice!=0&&!conflicts.isEmpty()){
    for(int rule:conflicts)links.sync.get(rule).enabled=false;
   }
   links.assign(c,choice);
   saveLinks();
   render(scroll.getScrollY());
  };
  if(choice==0||conflicts.isEmpty()){applyGroup.run();return;}
  List<String> numbers=new ArrayList<>();
  for(int i:conflicts)numbers.add("№"+(i+1));
  new AlertDialog.Builder(getContext()).setTitle("Включить Г"+group+"?")
   .setMessage(channelLabel(c)+" входит в синхронизацию "+android.text.TextUtils.join(", ",numbers)+
    ". Эти связи будут выключены для всех их участников. Настройки звука не изменятся.")
   .setNegativeButton("Отмена",null).setPositiveButton("Отключить и связать",(d,n)->applyGroup.run()).show();
 }

 private void showChannels(){
  groups.setPadding(dp(12),0,dp(12),dp(group==1?14:8));
  style(inputs,group==0);style(outputs,group==1);
  inputs.setSelected(group==0);outputs.setSelected(group==1);
  while(groups.getChildCount()>2)groups.removeViewAt(2);
  if(apply!=null){
   LinearLayout tools=groups;
   if(!wide){
    tools=row();
    LayoutParams toolbarSize=new LayoutParams(-1,-2);
    toolbarSize.bottomMargin=dp(12);
    body.addView(tools,toolbarSize);
   }
   Button linkToggle=action(tools,showGroups?"Линк ▴":"Линк ▾",showGroups,wide?0.86f:0.72f);
   linkToggle.setContentDescription("Линк");
   linkToggle.setOnClickListener(v->{if(editable()){showGroups=!showGroups;render(scroll.getScrollY());}});
   action(tools,"Синхронизация",false,wide?1.45f:1).setOnClickListener(v->{if(editable())showLinks();});
  }
  int start=group==0?0:inputCount,end=group==0?inputCount:channels.length;
  LinearLayout[] columns=wide?twoColumns(body):null;
  for(int channel=start;channel<end;channel++){
   final int c=channel;
   LinearLayout host=wide?columns[c-start<(end-start+1)/2?0:1]:body;
   LinearLayout card=card(host);
   LinearLayout top=row();card.addView(top);
   TextView badge=label(channelLabel(c)+(links.group(c)==0?"":" · Г"+links.group(c)),12,colors.accent,true);
   int badgePad=wide?2:7;
   badge.setPadding(dp(badgePad),dp(badgePad),dp(badgePad),dp(badgePad));
   if(links.group(c)!=0){
    int color=groupColor(links.group(c));
    badge.setBackground(FriendlyUi.surface(getContext(),color,7,groupBorder(links.group(c))));
    badge.setTextColor(groupInk(links.group(c)));
    if(wide)badge.setPadding(dp(6),dp(4),dp(6),dp(4));
   }else if(!wide)badge.setBackground(FriendlyUi.surface(getContext(),colors.tint,7,colors.line));
   top.addView(badge);
   TextView name=label(displayName(c),wide?13:16,colors.ink,true);
   channelNames[c]=name;
   name.setPadding(dp(9),0,dp(5),0);name.setMaxLines(wide?1:2);
   name.setEllipsize(android.text.TextUtils.TruncateAt.END);
   top.addView(name,new LayoutParams(0,-2,1));
   if(editable()){
    name.setOnClickListener(v->channelActions(c));
    badge.setOnClickListener(v->channelActions(c));
   }
   MuteButton mute=new MuteButton(getContext(),activeColors(),wide);mutes[c]=mute;
   mute.setOnClickListener(v->{
    if(canTestMute(c)){
     new AlertDialog.Builder(getContext()).setTitle("Тест Mute · "+channelLabel(c))
      .setMessage("Выключи усилители. Будет отправлена одна команда выбранному выходу, затем приложение перечитает настройки.")
      .setNegativeButton("Отмена",null).setPositiveButton("Проверить",(d,w)->{
       if(!canTestMute(c))return;
       busy=true;mute.pending(channelLabel(c));muteTest.run(this,snapshot,c);
      }).show();
     return;
    }
    if(!editable())return;
    byte[] before=snapshot;int value=channels[c].isMuted()?1:0;
    mute.pending(channelLabel(c));
    int targets=links.synchronizedChannels(c,Parameter.MUTE);
    write(targets==0?(conn,log)->Protocol.setVerifiedMute(conn,before,c,value,log):null,
     changes->forChannels(changes,targets|(1<<c),(batch,target)->batch.mute(target,value==0)));
   });
   if(!wide)top.addView(mute,new LayoutParams(controlSize(),controlSize()));

   Meter meter=new Meter(getContext(),activeColors());
   meters[c]=meter;
   if(wide)top.addView(meter,new LayoutParams(dp(narrow(780)?100:180),dp(20)));
   else card.addView(meter,new LayoutParams(-1,dp(25)));
   meter.show(sample,c);
   if(showGroups&&apply!=null){
    LinearLayout groupRow=row();addSpaced(card,groupRow,-1,-2,4);
    for(int i=1;i<=ChannelLinks.GROUP_COUNT;i++){
     final int number=i;
     Button b=action(groupRow,"Г"+i,links.group(c)==i,1);
     if(links.group(c)==i)FriendlyUi.paintButton(b,groupColor(i),groupColor(i),groupInk(i),groupBorder(i));
     b.setSelected(links.group(c)==i);
     b.setContentDescription(channelLabel(c)+" · Г"+i);
     b.setOnClickListener(v->selectGroup(c,number));
    }
   }
   LinearLayout links=row();addSpaced(card,links,-1,-2,4);
   if(c>=inputCount)action(links,"Микшер",true,1).setOnClickListener(v->open(c,Page.MIXER));
   Button configure=action(links,c<inputCount?"Настроить":"Настройка",true,1.08f);
   configure.setContentDescription("Настройка · "+channelLabel(c));
   configure.setOnClickListener(v->open(c,Page.SETTINGS));
   if(!pa&&OutputControl.supported(c)){
    if(!wide&&narrow(345)){links=row();addSpaced(card,links,-1,-2,8);}
    action(links,"Компрессор",true,1.24f).setOnClickListener(v->open(c,Page.COMPRESSOR));
   }else if(wide&&c>=inputCount)links.addView(new View(getContext()),new LayoutParams(0,1,1.24f));
   if(wide){
    LayoutParams muteSize=new LayoutParams(controlSize(),controlSize());
    muteSize.setMarginStart(dp(6));links.addView(mute,muteSize);
   }
  }
  if(group==0){
   LinearLayout row=row();card(body).addView(row);
   row.addView(label(pa?"Источник SPDIF":"Источник входов 5–6",14,colors.ink,true),new LayoutParams(0,-2,1));
   digitalSource=button("",true);row.addView(digitalSource,new LayoutParams(-2,controlSize()));
   digitalSource.setOnClickListener(v->chooseSource());
  }
  updateChannelRows();
 }

 private void saveLinks(){linkPreferences.edit().putString(linkKey,links.encode()).apply();}

 private void showLinks(){
  LinearLayout list=column();list.setPadding(dp(12),dp(4),dp(12),dp(8));
  ScrollView container=new ScrollView(getContext());container.addView(list,new android.widget.FrameLayout.LayoutParams(-1,-2));
  AlertDialog dialog=new AlertDialog.Builder(getContext()).setTitle("Синхронизация каналов").setView(container).setNegativeButton("Закрыть",null).create();
  if(links.sync.isEmpty())list.addView(label("Нет активных связей",14,colors.muted,false));
  for(int i=0;i<links.sync.size();i++){
   final int index=i;
   ChannelLinks.Link link=links.sync.get(i);LinearLayout item=card(list);
   LinearLayout top=row();item.addView(top,new LayoutParams(-1,-2));
   top.addView(label("Связь "+(i+1),16,colors.ink,true),new LayoutParams(0,-2,1));
   TextView state=label(link.enabled?"Включена":"Выключена",12,link.enabled?colors.accent:colors.muted,true);top.addView(state);
   java.util.List<String> members=new java.util.ArrayList<>(),parameters=new java.util.ArrayList<>();
   for(int c=0;c<channels.length;c++)if((link.channels&(1<<c))!=0)members.add(channelLabel(c)+" · "+name(c));
   for(Parameter parameter:Parameter.values())if((link.parameters&(1<<parameter.ordinal()))!=0)parameters.add(parameter.label);
   addSpaced(item,label(members.isEmpty()?"Каналы не выбраны":android.text.TextUtils.join("  /  ",members),13,colors.ink,false),-1,-2,5);
   addSpaced(item,label(parameters.isEmpty()?"Параметры не выбраны":android.text.TextUtils.join(", ",parameters),12,colors.muted,false),-1,-2,4);
   Button edit=button("Настроить связь",false);addSpaced(item,edit,-1,controlSize(),6);
   edit.setOnClickListener(v->{dialog.dismiss();editLink(index);});
  }
  Button add=button("Добавить связь",true);addSpaced(list,add,-1,controlSize(),6);
  add.setOnClickListener(v->{dialog.dismiss();editLink(links.sync.size());});dialog.show();
 }

 private boolean linkedFilterAvailable(int c,boolean hp){
  if(!pa)return OutputControl.filterSupported(snapshot,c,hp);
  if(c<inputCount)return false;
  int pos=PaEditor.tag(c)+(hp?833:926);
  return OutputControl.supportedFilterType(Snapshot.u(snapshot,pos+1),Snapshot.u(snapshot,pos+2));
 }
 private String linkRestrictions(ChannelLinks.Link draft){
  int[] bands=new int[channels.length];
  for(int c=0;c<channels.length;c++)if((draft.channels&(1<<c))!=0)
   for(Snapshot.EqBand band:channels[c].eqBands)if(supportsBand(c,band))bands[c]|=1<<(band.number-1);
  List<String> rows=new java.util.ArrayList<>();
  for(int c=0;c<channels.length;c++){
   if((draft.channels&(1<<c))==0)continue;
   List<String> skipped=new java.util.ArrayList<>();
   for(Parameter p:Parameter.values()){
    if((draft.parameters&(1<<p.ordinal()))==0)continue;
    switch(p){
     case EQ:
      int missing=ChannelLinks.missingBands(draft.channels,bands,c);
      if(bands[c]==0)skipped.add(p.label);
      else if(missing!=0)skipped.add("EQ "+ChannelLinks.bandRanges(missing));
      break;
     case DELAY:if(!channels[c].hasDelay)skipped.add(p.label);break;
     case POLARITY:if(!pa&&c>=16)skipped.add(p.label);break;
     case COMPRESSOR:if(pa||!OutputControl.supported(c))skipped.add(p.label);break;
     case CROSSOVER:
      boolean hp=linkedFilterAvailable(c,true),lp=linkedFilterAvailable(c,false);
      if(!hp||!lp)skipped.add(!hp&&!lp?p.label:hp?"ФНЧ":"ФВЧ");
      break;
     default:break;
    }
   }
   if(!skipped.isEmpty())rows.add(channelLabel(c)+" — "+android.text.TextUtils.join(", ",skipped));
  }
  return rows.isEmpty()?"":"Не синхронизируются\n"+android.text.TextUtils.join("\n",rows);
 }

 private void editLink(int index){
  boolean exists=index<links.sync.size();
  ChannelLinks.Link draft=new ChannelLinks.Link(exists?links.sync.get(index).encode():"0,0,1",(1<<channels.length)-1);
  LinearLayout fields=column();fields.setPadding(dp(18),0,dp(18),dp(10));
  LinearLayout state=card(fields);check(state,"Связь включена",draft.enabled,checked->draft.enabled=checked);
  TextView restrictions=label("",13,colors.ink,false);
  Runnable updateRestrictions=()->{
   String warning=linkRestrictions(draft);
   restrictions.setText(warning);restrictions.setVisibility(warning.isEmpty()?GONE:VISIBLE);
  };
  LinearLayout members=card(fields);members.addView(label("Каналы",16,colors.ink,true));
  for(int c=0;c<channels.length;c++){
   int bit=1<<c;
   if(c==0||c==inputCount)members.addView(label(c==0?"Входы":"Выходы",13,colors.accent,true));
   check(members,channelLabel(c)+" · "+name(c),(draft.channels&bit)!=0,
    checked->{draft.channels=checked?draft.channels|bit:draft.channels&~bit;updateRestrictions.run();});
  }
  LinearLayout parameters=card(fields);parameters.addView(label("Копировать при изменении",16,colors.ink,true));
  parameters.addView(label("Сохранение связи не меняет текущие настройки каналов.",13,colors.muted,false));
  for(Parameter parameter:Parameter.values()){
   if(pa&&parameter==Parameter.COMPRESSOR){
    draft.parameters&=~(1<<parameter.ordinal());
    continue;
   }
   int bit=1<<parameter.ordinal();
   check(parameters,parameter.label,(draft.parameters&bit)!=0,
    checked->{draft.parameters=checked?draft.parameters|bit:draft.parameters&~bit;updateRestrictions.run();});
  }
  parameters.addView(restrictions);updateRestrictions.run();
  ScrollView form=new ScrollView(getContext());form.addView(fields);
  AlertDialog.Builder editor=new AlertDialog.Builder(getContext()).setTitle("Связанные параметры")
   .setView(form).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null);
  if(exists)editor.setNeutralButton("Удалить",(dialog,which)->{links.sync.remove(index);saveLinks();});
  AlertDialog dialog=editor.create();
  dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
   if(draft.enabled&&(Integer.bitCount(draft.channels)<2||draft.parameters==0)){
    android.widget.Toast.makeText(getContext(),"Выбери минимум два канала и один параметр",android.widget.Toast.LENGTH_SHORT).show();
    return;
   }
   int conflict=draft.enabled?links.grouped(draft.channels):0;
   Runnable save=()->{
    if(!editable()||!isAttachedToWindow())return;
    for(int c=0;c<channels.length;c++)if((conflict&(1<<c))!=0)links.assign(c,0);
    if(exists)links.sync.set(index,draft);else links.sync.add(draft);
    saveLinks();dialog.dismiss();
    if(conflict!=0)render(scroll.getScrollY());
   };
   if(conflict==0){save.run();return;}
   List<String> affected=new ArrayList<>();
   for(int c=0;c<channels.length;c++)if((conflict&(1<<c))!=0)affected.add(channelLabel(c)+" · Г"+links.group(c));
   new AlertDialog.Builder(getContext()).setTitle("Отключить линк?")
    .setMessage("Для включения синхронизации из групп будут удалены: "+android.text.TextUtils.join(", ",affected))
    .setNegativeButton("Отмена",null).setPositiveButton("Отключить линк",(d,n)->save.run()).show();
  }));
  dialog.show();
 }

 private interface Toggle {void changed(boolean checked);}
 private void check(LinearLayout parent,String text,boolean checked,Toggle action){
  android.widget.CheckBox box=new android.widget.CheckBox(getContext());
  box.setText(text);box.setTextColor(colors.ink);box.setButtonTintList(ColorStateList.valueOf(colors.accent));box.setMinHeight(dp(44));box.setChecked(checked);
  box.setOnCheckedChangeListener((v,next)->action.changed(next));parent.addView(box);
 }

 private static void forChannels(Protocol.EditSet changes,int mask,LinkedEdit edit)throws IOException{
  for(int channel=0;mask!=0;channel++,mask>>>=1)if((mask&1)!=0)edit.prepare(changes,channel);
 }

 private boolean linked(int channel,Parameter parameter,LinkedEdit edit,List<FastEdit> fast){
  int targets=links.synchronizedChannels(channel,parameter);
  fast.add(batch->forChannels(batch,targets|(1<<channel),edit));
  return targets!=0;
 }

 private void updateChannelRows(){
  for(int c=0;c<mutes.length;c++){
   if(mutes[c]==null)continue;
   TextView label=channelNames[c];
   String newName=displayName(c);
   if(!newName.contentEquals(label.getText()))label.setText(newName);
   label.setContentDescription(editable()?"Действия · "+channelLabel(c)+", "+name(c):name(c));
   mutes[c].bind(channelLabel(c),channels[c].isMuted(),editable()||canTestMute(c));
  }
  if(digitalSource!=null){
   int source=pa?PaEditor.digitalInput(snapshot):Protocol.digitalInput(snapshot);
   String value=source<0?"—":source==0?"Оптический ▾":"Коаксиальный ▾";
   if(!value.contentEquals(digitalSource.getText()))digitalSource.setText(value);
   if(digitalSource.isEnabled()!=(editable()&&source>=0))digitalSource.setEnabled(editable()&&source>=0);
  }
 }

 private void chooseSource(){
  int source=pa?PaEditor.digitalInput(snapshot):Protocol.digitalInput(snapshot);
  if(!editable()||source<0)return;
  new AlertDialog.Builder(getContext()).setTitle(pa?"Источник SPDIF":"Источник входов 5–6")
    .setSingleChoiceItems(new String[]{"Оптический","Коаксиальный"},source,(d,which)->{
     d.dismiss();if(which==source)return;
     byte[] before=snapshot;write((conn,log)->Protocol.setVerifiedDigitalInput(conn,before,which==1,log),changes->changes.digitalInput(which==1));
    }).setNegativeButton("Отмена",null).show();
 }

 // The clipboard belongs to this panel and this exact settings revision.
 private byte[] copiedRevision;
 private int copiedChannel=-1;

 private boolean sameChannelView(byte[] before){
  return isAttachedToWindow()&&page==Page.CHANNELS&&editable()&&!busy&&snapshot==before;
 }

 private void channelActions(int target){
  byte[] before=snapshot;
  if(!sameChannelView(before))return;
  int source=copiedRevision==before?copiedChannel:-1;
  boolean paste=source>=0&&source!=target&&(source<inputCount)==(target<inputCount);
  String[] choices=paste?new String[]{"Переименовать","Копировать настройки",
    "Вставить из «"+channelLabel(source)+" · "+name(source)+"»"}:
    new String[]{"Переименовать","Копировать настройки"};
  new AlertDialog.Builder(getContext()).setTitle(channelLabel(target)+" · "+name(target))
   .setItems(choices,(dialog,which)->{
    if(!sameChannelView(before))return;
    if(which==0){rename(target);return;}
    if(which==1){
     copiedRevision=before;copiedChannel=target;
     android.widget.Toast.makeText(getContext(),channelLabel(target)+" скопирован. Нажми на название другого "+
       (target<inputCount?"входа":"выхода")+".",android.widget.Toast.LENGTH_LONG).show();
     return;
    }
    confirmCopy(before,source,target);
   }).setNegativeButton("Отмена",null).show();
 }

 private void confirmCopy(byte[] before,int source,int target){
  try{
   ChannelCopy plan=ChannelCopy.plan(before,paState,c8,source,target);
   AlertDialog.Builder question=new AlertDialog.Builder(getContext())
    .setTitle(channelLabel(source)+" → "+channelLabel(target))
    .setMessage(name(source)+" → "+name(target)+"\n\n"+plan.description()+
     (plan.isEmpty()?"":"\n\nИзменится только выбранный канал. Отключи усилители. При обрыве часть изменений может сохраниться."))
    .setNegativeButton(plan.isEmpty()?"Закрыть":"Отмена",null);
   if(!plan.isEmpty())question.setPositiveButton("Вставить",(dialog,which)->{
    if(!sameChannelView(before)||copiedRevision!=before||copiedChannel!=source){
     android.widget.Toast.makeText(getContext(),"Настройки изменились. Скопируй канал заново.",android.widget.Toast.LENGTH_LONG).show();
     return;
    }
    write(null,new FastEdit(){
     public void prepare(Protocol.EditSet changes)throws IOException{plan.prepare(changes);}
     public boolean resetsEq(){return true;}
    });
   });
   question.show();
  }catch(IOException|IllegalArgumentException error){
   new AlertDialog.Builder(getContext()).setTitle("Канал не скопирован")
    .setMessage(error.getMessage()).setPositiveButton("Закрыть",null).show();
  }
 }

 private void rename(int channel){
  if(!editable())return;
  EditText field=input("");field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
  field.setText(directPa()?linkPreferences.getString(aliasKey(channel),channels[channel].name):channels[channel].name);
  field.setSelectAllOnFocus(true);
  LinearLayout form=column();form.setPadding(dp(22),0,dp(22),0);form.addView(field);
  AlertDialog dialog=new AlertDialog.Builder(getContext()).setTitle(channelLabel(channel)+(directPa()?" · название на телефоне":" · название"))
   .setView(form).setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null).create();
  dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
   String name=field.getText().toString();
   if(directPa()){
    String alias=name.trim();
    if(alias.length()>32){field.setError("До 32 символов");return;}
    android.content.SharedPreferences.Editor aliases=linkPreferences.edit();
    if(alias.isEmpty())aliases.remove(aliasKey(channel));else aliases.putString(aliasKey(channel),alias);
    aliases.apply();dialog.dismiss();updateChannelRows();return;
   }
   try{Protocol.channelNamePacket(channel,name);}
   catch(IllegalArgumentException ex){field.setError(ex.getMessage());return;}
   byte[] before=snapshot;dialog.dismiss();write((conn,log)->Protocol.renameChannel(conn,before,channel,name,log),changes->changes.rename(channel,name));
  }));
  dialog.show();
 }

 private void showMixer(){
  long[] levels;
  try{levels=levelsFor(index);}
  catch(IOException ex){levels=new long[0];}
  if(levels.length!=inputCount){notice("Матрица этого выхода не распознана");return;}
  Numeric[] faders=new Numeric[inputCount];
  Button[] toggles=new Button[inputCount];
  boolean[] enabled=new boolean[inputCount];
  String[] remembered=new String[inputCount];
  int[] routes=new int[inputCount];
  LinearLayout[] columns=wide?twoColumns(body):null;
  for(int input=0;input<inputCount;input++){
   final int i=input;
   final int route=routes[i]=MixerRouting.key(activePreset(),channels.length-inputCount,index-inputCount,inputCount,i);
   enabled[i]=levels[i]!=0;
   LinearLayout card=card(wide?columns[i/(inputCount/2)]:body),top=row();card.addView(top);
   card.setPadding(dp(6),dp(3),dp(6),dp(4));
   TextView number=label(Integer.toString(i+1),15,colors.accent,true);
   number.setGravity(Gravity.CENTER);
   number.setBackground(FriendlyUi.surface(getContext(),colors.tint,7,colors.line));
   top.addView(number,new LayoutParams(dp(30),dp(24)));
   TextView name=label(name(i),14,colors.ink,true);name.setPadding(dp(8),0,dp(4),0);
   top.addView(name,new LayoutParams(0,-2,1));
   Button toggle=button(enabled[i]?"Вкл":"Выкл",enabled[i]);toggles[i]=toggle;
   toggle.setContentDescription(channelLabel(i)+" · включение маршрута");
   toggle.setEnabled(editable());
   Double savedLevel=mixerMemory.get(route);
   double db=enabled[i]?round(Snapshot.db(levels[i]),0.01):MixerRouting.resume(savedLevel);
   remembered[i]=format(MixerRouting.resume(db),2);
   faders[i]=new Numeric(card,"",enabled[i]?db:Double.NaN,Protocol.MIXER_MIN_DB,0,0.25,2,true,editable(),()->{
    if(!enabled[i]){enabled[i]=true;toggle.setText("Вкл");style(toggle,true);}
    changed();
   });
   faders[i].field.setContentDescription(channelLabel(i)+" · уровень маршрута, дБ");
   faders[i].minus.setContentDescription(channelLabel(i)+" · уменьшить уровень маршрута");
   faders[i].plus.setContentDescription(channelLabel(i)+" · увеличить уровень маршрута");
   faders[i].slider.setContentDescription(channelLabel(i)+" · регулятор уровня маршрута");
   TextView unit=label("дБ",13,colors.muted,false);
   unit.setPadding(0,0,dp(6),0);
   top.addView(unit);
   boolean stacked=narrow(wide?680:390);
   if(stacked){
    toggle.setTextSize(12);
    top.addView(toggle,new LayoutParams(dp(61),dp(43)));
   }
   faders[i].inlineSlider(1,true);
   if(!stacked){
    LayoutParams toggleSize=new LayoutParams(dp(wide?46:60),controlSize());toggleSize.setMarginStart(dp(8));
    faders[i].line.addView(toggle,toggleSize);
   }
   LinearLayout scale=row();scale.setPadding(dp(13),0,dp(13),0);card.addView(scale);
   scale.setVisibility(INVISIBLE);
   for(int tick=(int)Protocol.MIXER_MIN_DB;tick<=0;tick+=10){
    TextView mark=label(tick==Protocol.MIXER_MIN_DB?"Выкл":Integer.toString(tick),10,colors.muted,false);
    mark.setSingleLine(true);
    mark.setGravity(tick==Protocol.MIXER_MIN_DB?Gravity.START:tick==0?Gravity.END:Gravity.CENTER);
    scale.addView(mark,new LayoutParams(0,-2,tick==Protocol.MIXER_MIN_DB||tick==0?1:2));
   }
   // Align labels with the measured slider track, not with the entire row of buttons.
   Runnable alignScale=()->{
    SeekBar bar=faders[i].slider;
    if(bar.getWidth()<=0||scale.getWidth()<=0)return;
    int start=bar.getLeft()+faders[i].line.getLeft()-scale.getLeft()+bar.getPaddingLeft();
    int end=scale.getWidth()-(bar.getRight()+faders[i].line.getLeft()-scale.getLeft()-bar.getPaddingRight());
    start=Math.max(0,start);end=Math.max(0,end);
    int available=scale.getWidth()-start-end;
    scale.setVisibility(VISIBLE);
    for(int tick=0;tick<scale.getChildCount();tick++)
     scale.getChildAt(tick).setVisibility(available<dp(200)&&tick>0&&tick<scale.getChildCount()-1?GONE:VISIBLE);
    if(start+end<scale.getWidth()&&(scale.getPaddingLeft()!=start||scale.getPaddingRight()!=end))scale.setPadding(start,0,end,0);
   };
   faders[i].slider.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->scale.post(alignScale));
   scale.post(alignScale);

   toggle.setOnClickListener(v->{
    if(!editable())return;
    if(enabled[i]){
     try{
      double value=faders[i].value();
      if(value>Protocol.MIXER_MIN_DB){remembered[i]=format(value,2);mixerMemory.put(route,value);}
     }
     catch(IllegalArgumentException ignored){}
    }
    enabled[i]=!enabled[i];toggle.setText(enabled[i]?"Вкл":"Выкл");style(toggle,enabled[i]);
    faders[i].setText(enabled[i]?remembered[i]:"—");
    changed();
   });
  }

  int output=index;
  commit=()->validated(()->{
   long[] desired=new long[inputCount];
   boolean[] offAtMin=new boolean[inputCount];
   long[] actual;
   try{actual=levelsFor(output);}
   catch(IOException error){throw new IllegalArgumentException(error.getMessage());}
   for(int i=0;i<desired.length;i++){
    if(!enabled[i])continue;
    double db=faders[i].value();
    // A8, C8, PA6 and PA8 KADSP demo presets treat the bottom position as off.
    // Use the existing off state
    // only after an explicit edit; never reinterpret an untouched route.
    if(faders[i].wasEdited()&&db<=Protocol.MIXER_MIN_DB){
     if(actual[i]!=0){
      double previous=MixerRouting.resume(round(Snapshot.db(actual[i]),0.01));
      remembered[i]=format(previous,2);mixerMemory.put(routes[i],previous);
     }
     offAtMin[i]=true;continue;
    }
    desired[i]=actual[i]!=0&&db==round(Snapshot.db(actual[i]),0.01)?actual[i]:Snapshot.encode(round(db,0.01));
   }
   for(int i=0;i<offAtMin.length;i++)if(offAtMin[i]){
    enabled[i]=false;toggles[i].setText("Выкл");style(toggles[i],false);faders[i].setText("—");
   }
   if(java.util.Arrays.equals(actual,desired))return;
   byte[] before=snapshot;
   write((conn,log)->Protocol.setMixerLevels(conn,before,output,desired,log),changes->changes.mixer(output,desired));
  });
 }

 private void showSettings(){
  int channel=index;
  Snapshot.Channel selected=channels[channel];
  boolean editable=editable();
  Graph plot=channelGraph(false);
  plot.channel=selected;plot.gainDb=selected.gainDb;
  Filter[] filters=new Filter[2];
  Runnable refresh=()->{
   changed();
   if(!previewPending){previewPending=true;plot.post(()->{
    previewPending=false;if(plot.refresh!=null)plot.refresh.run();plot.invalidate();
   });}
  };
  LinearLayout crossover=null;
  if(pa?channel>=inputCount:OutputControl.supported(channel)){
   crossover=card(body);
   crossover.addView(label("Кроссовер",16,colors.ink,true));
   LinearLayout pair=column();crossover.addView(pair);
   for(int i=0;i<2;i++){
    LinearLayout cell=column();addSpaced(pair,cell,-1,-2,4);
    filters[i]=new Filter(cell,channel,i==0,refresh);
   }
  }
  LinearLayout gainDelay=card(body);channelControls=gainDelay;
  channelControlsPosition=body.indexOfChild(gainDelay);
  Numeric gain=new Numeric(gainDelay,"Усиление, дБ",round(selected.gainDb,0.01),ControlBounds.minGain(pa),ControlBounds.maxGain(pa),1,2,false,editable,refresh);
  int affected=links.synchronizedChannels(channel,Parameter.GAIN)&~(1<<channel);
  if(affected!=0){
   java.util.List<String> targets=new java.util.ArrayList<>();
   for(int i=0;i<channels.length;i++)if((affected&(1<<i))!=0)targets.add(channelLabel(i));
   gainDelay.addView(label("Усиление также изменится на каналах: "+android.text.TextUtils.join(", ",targets),12,colors.muted,false));
  }
  Numeric delay=selected.hasDelay?new Numeric(gainDelay,"Задержка, мс",round(selected.delayRaw/96.0,0.001),0,ControlBounds.delayMax(pa,channel>=inputCount,c8),1/96.0,3,false,editable,refresh):null;
  Button polarity=null;
  if(pa||channel<16){
   Button toggle=button(selected.inverted?"Полярность −":"Полярность +",!selected.inverted);
   toggle.setTag(selected.inverted);toggle.setEnabled(editable);
   addSpaced(gainDelay,toggle,-1,controlSize(),8);
   toggle.setOnClickListener(v->{
    if(!editable())return;
    boolean next=!(boolean)toggle.getTag();toggle.setTag(next);toggle.setText(next?"Полярность −":"Полярность +");style(toggle,!next);changed();
   });
   polarity=toggle;
  }
  if(crossover!=null){int before=body.indexOfChild(crossover);body.removeView(gainDelay);body.addView(gainDelay,before);channelControlsPosition=body.indexOfChild(gainDelay);}
  buildEqualizer(selected,plot,filters,refresh,gain,delay,polarity);
 }

 private final EqSwitch eqSwitch=new EqSwitch();
 private EqSwitch.Plan pendingEq;

 private void switchEq(int channel,int band,BandDraft[] drafts){
  if(!editable()||busy||dirty||typing!=null||trackingSlider){
   showFeedback("Сначала заверши текущее изменение");return;
  }
  validated(()->{
   eqSwitch.reconcile(activePreset(),channels);
   int linked=links.synchronizedChannels(channel,Parameter.EQ);
   EqSwitch.Plan plan=eqSwitch.plan(channels,channel,linked,band,pa);
   if(plan.source.isEmpty()){showFeedback("Все полосы отключены отдельно. Включи нужную полосу.");return;}
   byte[] before=snapshot;
   // Keep any subsequent edit made during the ACK on the requested bypass state.
   // The visible state and history are refreshed from the confirmed snapshot.
   for(Protocol.PeqEdit edit:plan.source)drafts[edit.band-1].bypassed=edit.bypass;
   pendingEq=plan;
   write(plan.affected==(1<<channel)?(conn,log)->Protocol.setVerifiedPeqBands(conn,before,channel,plan.source,log):null,
         plan::prepare);
  });
 }

 private void buildEqualizer(Snapshot.Channel selected,Graph plot,Filter[] filters,Runnable refresh,Numeric gain,Numeric delay,Button polarity){
  int channel=index;
  Snapshot.EqBand[] bands=selected.eqBands;
  BandDraft[] drafts=new BandDraft[bands.length];
  for(int i=0;i<bands.length;i++)drafts[i]=new BandDraft(bands[i]);
  Numeric[] values=new Numeric[3];
  if(bands.length>0){
   LinearLayout eq=card(body);
   TextView bandHeading=label("",16,colors.ink,true);
   LinearLayout heading=row();heading.setGravity(Gravity.CENTER_VERTICAL);eq.addView(heading);
   heading.addView(bandHeading,new LayoutParams(0,-2,1));
   Button bypass=button("",true);
   Button allBands=button("Все полосы",false);
   // Each supported band uses its own mapped command.
   eqSwitch.reconcile(activePreset(),channels);
   addSpaced(eq,allBands,-1,controlSize(),6);
   HorizontalScrollView strip=new HorizontalScrollView(getContext());
   strip.setHorizontalScrollBarEnabled(true);strip.setContentDescription("Полосы эквалайзера. Листай вправо");
   LinearLayout keys=row();strip.addView(keys);addSpaced(eq,strip,-1,-2,8);
   final int stripChannel=index;
   strip.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
    if(v.isAttachedToWindow()&&index==stripChannel){
     bandScrollX=x;stripOffsets.put(stripChannel,x);
    }
   });
   int remembered=bandScrollX;strip.post(()->strip.scrollTo(remembered,0));
   LinearLayout bandActions=row();addSpaced(eq,bandActions,-1,-2,8);
   Button type=action(bandActions,"",false,1);
   LayoutParams bandSwitchSize=new LayoutParams(dp(wide?102:112),controlSize());bandSwitchSize.setMarginStart(dp(6));
   bandActions.addView(bypass,bandSwitchSize);
   TextView phase=label("All-Pass меняет фазу, сохраняя уровень сигнала.",12,colors.muted,false);
   eq.addView(phase);
   String[] names={"Частота, Гц","Добротность Q","Усиление, дБ"};
   double[] lows={PeqPreview.MIN_HZ,PeqPreview.MIN_Q,PeqPreview.MIN_GAIN};
   double[] highs={PeqPreview.MAX_HZ,PeqPreview.MAX_Q,PeqPreview.MAX_GAIN},steps={1,0.1,1};
   boolean inline=wide&&!narrow(500);
   LinearLayout parameters=inline?row():eq;
   if(inline){parameters.setGravity(Gravity.TOP);addSpaced(eq,parameters,-1,-2,4);}
   for(int f=0;f<values.length;f++){
    LinearLayout fieldGroup=eq;
    if(inline){
     fieldGroup=column();
     fieldGroup.addView(label(names[f],12,colors.muted,true));
     LayoutParams size=new LayoutParams(0,-2,1);
     if(f>0)size.setMarginStart(dp(6));
     parameters.addView(fieldGroup,size);
    }
    values[f]=new Numeric(fieldGroup,inline?"":names[f],0,lows[f],highs[f],steps[f],f==0?1:f==1?3:2,false,false,()->{
     drafts[bandIndex].read(values);refresh.run();
    });
    if(inline)values[f].field.setContentDescription(names[f]+" · полоса эквалайзера");
   }
   List<Button> selectors=new ArrayList<>();
   Runnable bindBand=()->{
    BandDraft draft=drafts[bandIndex];
    boolean allowed=editable()&&draft.type!=null&&supportsBand(channel,bands[bandIndex]);
    bandHeading.setText("Эквалайзер · полоса "+(bandIndex+1)+" из "+bands.length+" · "+draft.fields[0]+" Гц");
    for(int f=0;f<3;f++)values[f].setText(draft.fields[f]);
    values[0].allow(allowed);values[1].allow(allowed&&draft.type.usesQuality());values[2].allow(allowed&&draft.type.usesGain());
    for(int b=0;b<selectors.size();b++){
     Button selector=selectors.get(b);
     boolean active=b==bandIndex;
     selector.setSelected(active);style(selector,active);
     selector.setAlpha(!active&&drafts[b].bypassed?0.65f:1f);
     if(android.os.Build.VERSION.SDK_INT>=30)
      selector.setStateDescription(drafts[b].bypassed?"Выключена":"Включена");
    }
    type.setText(draft.type==null?"Тип неизвестен":"Тип: "+draft.type.label+" ▾");type.setEnabled(allowed);
    phase.setVisibility(draft.type!=null&&!draft.type.usesGain()?VISIBLE:GONE);
    bypass.setText(draft.bypassed?"Полоса выкл":"Полоса вкл");
    bypass.setContentDescription(draft.bypassed?"Полоса выключена":"Полоса включена");
    style(bypass,!draft.bypassed);bypass.setEnabled(allowed);
    boolean any=false,allSupported=true;
    for(int b=0;b<drafts.length;b++){any|=!drafts[b].bypassed;allSupported&=drafts[b].type!=null&&supportsBand(channel,bands[b]);}
    boolean suspended=eqSwitch.suspended(channel);
    allBands.setText(any?"Выключить EQ":suspended?"Включить EQ":"EQ выкл · все полосы выключены");
    allBands.setEnabled(editable()&&allSupported&&(any||suspended));
    plot.selected=bandIndex;plot.invalidate();
   };
   bypass.setOnClickListener(v->switchEq(channel,bandIndex,drafts));
   allBands.setOnClickListener(v->switchEq(channel,-1,drafts));
   PeqPreview.Type[] types=PeqPreview.Type.values();
   String[] labels=new String[types.length];
   for(int t=0;t<types.length;t++)labels[t]=types[t].label;
   type.setOnClickListener(v->{
    if(!editable())return;
    BandDraft draft=drafts[bandIndex];
    new AlertDialog.Builder(getContext()).setTitle("Тип полосы "+(bandIndex+1))
     .setSingleChoiceItems(labels,draft.type.ordinal(),(dialog,choice)->{
      dialog.dismiss();draft.type=types[choice];draft.edited=true;bindBand.run();refresh.run();
     }).setNegativeButton("Отмена",null).show();
   });
   for(int b=0;b<bands.length;b++){
    final int number=b;
    Button key=button(Integer.toString(b+1),false);key.setContentDescription("Полоса "+(b+1)+" из "+bands.length);
    LayoutParams lp=new LayoutParams(dp(wide?28:32),dp(wide?30:34));
    lp.setMarginEnd(dp(3));keys.addView(key,lp);selectors.add(key);
    key.setOnClickListener(v->{requestFocus();bandIndex=number;selectedBands.put(index,number);bindBand.run();});
   }
   if(bandIndex>=bands.length)bandIndex=0;
   bindBand.run();
   Button reset=button("Сбросить EQ",false);
   addSpaced(eq,reset,-1,controlSize(),8);
   reset.setEnabled(editable());
   Runnable resetBands=()->{
    for(int i=0;i<drafts.length;i++)if(supportsBand(channel,bands[i]))drafts[i].reset();
    bindBand.run();refresh.run();
   };
   reset.setOnClickListener(v->{
    if(!editable())return;
    confirmEqReset(channel,resetBands);
   });
  }
  plot.refresh=()->{
   try{plot.gainDb=gain.wasEdited()?gain.value():selected.gainDb;}
   catch(IllegalArgumentException ignored){}
   try{
    byte[] preview=snapshot;
    for(int i=0;i<drafts.length;i++){
     BandDraft draft=drafts[i];
     if(draft.changed()&&supportsBand(channel,bands[i]))
     {
      if(preview==snapshot)preview=snapshot.clone();
      if(pa)preview=new PaEditor(new PaEditor(paState).copy(preview)).eq(channel,i,draft.value(0),draft.value(1),draft.value(2),draft.type.ordinal(),draft.bypassed).data;
      else PeqPreview.applyPacket(preview,PeqPreview.bandPayload(snapshot,channel,i+1,draft.value(0),draft.value(1),draft.value(2),draft.type,draft.bypassed));
     }
    }
    for(Filter filter:filters){
     if(filter==null||!filter.changed())continue;
     if(preview==snapshot)preview=snapshot.clone();
     if(pa)preview=new PaEditor(new PaEditor(paState).copy(preview)).filter(channel,filter.hp,filter.hz.value(),filter.family(),filter.order(),filter.on).data;
     else OutputControl.applyFilter(preview,filter.packet(channel));
    }
    plot.channel=preview==snapshot?selected:pa?Snapshot.paChannels(preview,channels.length)[channel]:Snapshot.channel(preview,channel);
   }catch(IOException|IllegalArgumentException ignored){}
  };
  commit=()->validated(()->{
   Snapshot.Channel[] currentChannels=channels;
   List<Edit> changes=new ArrayList<>();
   List<FastEdit> fast=new ArrayList<>();
   boolean multi=false;
   List<Protocol.PeqEdit> eqEdits=new ArrayList<>();
   byte[] eqPreview=null;
   for(int i=0;i<drafts.length;i++){
    Snapshot.EqBand before=bands[i];BandDraft draft=drafts[i];
    if(!supportsBand(channel,before)||!draft.changed())continue;
    Protocol.PeqEdit edit=new Protocol.PeqEdit(before.number,draft.value(0),draft.value(1),draft.value(2),draft.type,draft.bypassed);
    if(pa){eqEdits.add(edit);continue;}
    if(eqPreview==null)eqPreview=snapshot.clone();
    PeqPreview.applyPacket(eqPreview,edit.packet(snapshot,channel));
    if(!Snapshot.samePeqBand(snapshot,eqPreview,channel,edit.band))eqEdits.add(edit);
   }
   if(!eqEdits.isEmpty()){
    changes.add((conn,base,log)->Protocol.setVerifiedPeqBands(conn,base,channel,eqEdits,log));
    multi|=linked(channel,Parameter.EQ,(batch,target)->{
     for(Protocol.PeqEdit edit:eqEdits)
      if(target==channel||edit.band<=currentChannels[target].eqBands.length&&supportsBand(target,currentChannels[target].eqBands[edit.band-1]))
       batch.equalizer(target,edit);
    },fast);
   }
   for(Filter filter:filters)if(filter!=null)multi|=filter.append(changes,fast,channel);
   if(gain.wasEdited()&&gain.value()!=round(channels[channel].gainDb,0.01)){
    double db=gain.value();
    changes.add((conn,base,log)->Protocol.setChannelGain(conn,base,channel,db,log));
    int synced=links.synchronizedChannels(channel,Parameter.GAIN);
    multi|=synced!=0;
    boolean relative=links.group(channel)!=0;
    fast.add(batch->forChannels(batch,synced|(1<<channel),(items,target)->{
     double value=relative&&target!=channel?ChannelLinks.shiftedGain(pa,currentChannels[channel].gainDb,
       currentChannels[target].gainDb,db):db;
     items.gain(target,value);
    }));
   }
   if(delay!=null&&delay.wasEdited()&&Math.round(delay.value()*96)!=channels[channel].delayRaw){
    int samples=(int)Math.round(delay.value()*96);
    changes.add((conn,base,log)->Protocol.setChannelDelay(conn,base,channel,samples,log));
    boolean relative=links.group(channel)!=0;
    multi|=linked(channel,Parameter.DELAY,(batch,target)->{
     if(currentChannels[target].hasDelay)batch.delay(target,relative&&target!=channel?
      ChannelLinks.shiftedDelay(pa,target>=inputCount,c8,currentChannels[channel].delayRaw,currentChannels[target].delayRaw,samples):samples);
    },fast);
   }
   if(polarity!=null&&(boolean)polarity.getTag()!=channels[channel].inverted){
    boolean inverted=(boolean)polarity.getTag();
    changes.add((conn,base,log)->Protocol.setVerifiedPolarity(conn,base,channel,inverted,log));
    multi|=linked(channel,Parameter.POLARITY,(batch,target)->{
     if(pa||target<16)batch.polarity(target,inverted);
    },fast);
   }
   if(changes.isEmpty())return;
   byte[] before=snapshot;
   write(multi?null:(conn,log)->{
    byte[] base=before;
    for(Edit change:changes)base=change.write(conn,base,log);
    return base;
   },new FastEdit(){
    public void prepare(Protocol.EditSet batch)throws IOException{for(FastEdit item:fast)item.prepare(batch);}
    public boolean resetsEq(){
     for(BandDraft draft:drafts)if(draft.reset)return true;
     return false;
    }
   });
  });
 }

 private void showCompressor(){
  int channel=index;
  Protocol.CompressorSettings current=Protocol.compressorSettings(snapshot,channel);
  if(current==null){notice("Параметры компрессора этого выхода не распознаны");return;}
  Graph plot=channelGraph(true);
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
  for(int i=0;i<times.length;i++)timing[i]=new Numeric(sliders,names[i],times[i],ControlBounds.timingMin(i),ControlBounds.timingMax(i),10,1,true,editable(),this::changed);
  boolean labelsAbove=narrow(420);
  for(Numeric control:controls)control.inlineSlider(labelsAbove?1:2,labelsAbove);
  for(Numeric control:timing)control.inlineSlider(labelsAbove?1:2,labelsAbove);
  commit=()->validated(()->{
   byte[] before=snapshot;
   Protocol.CompressorSettings actual=Protocol.compressorSettings(before,channel);
   double[] actualTimes=Protocol.compressorTimes(before,channel);
   double knee=controls[2].value();
   if(knee!=Math.rint(knee))throw new IllegalArgumentException("Мягкость задаётся целым числом");
   Protocol.CompressorSettings next=new Protocol.CompressorSettings(controls[0].value(),controls[1].value(),(int)knee);
   boolean curveChanged=next.threshold!=actual.threshold||next.ratio!=actual.ratio||next.knee!=actual.knee;
   if(curveChanged)Protocol.compressorPacket(before,channel,next);
   double[] selected=actualTimes.clone();
   for(int i=0;i<timing.length;i++)if(timing[i].wasEdited())selected[i]=timing[i].value();
   if(selected.length==3){
    try{Protocol.compressorTimingPackets(before,channel,selected);}
    catch(IOException error){throw new IllegalArgumentException(error.getMessage());}
   }
   boolean timesChanged=!java.util.Arrays.equals(actualTimes,selected);
   if(!curveChanged&&!timesChanged)return;
   int targets=links.synchronizedChannels(channel,Parameter.COMPRESSOR);
   write(targets==0?(conn,log)->{
    byte[] verified=curveChanged?Protocol.setVerifiedCompressor(conn,before,channel,next,log):before;
    return timesChanged?Protocol.setCompressorTimes(conn,verified,channel,selected,log):verified;
   }:null,batch->forChannels(batch,targets|(1<<channel),(items,target)->{
    if(!OutputControl.supported(target))return;
    if(curveChanged)items.compressor(target,next);
    if(timesChanged)items.compressorTime(target,selected);
   }));
  });
 }

 private final class Filter {
  private final Numeric hz;
  private final boolean hp,available;
  private final Button toggle,kind;
  private final String filterLabel;
  private boolean edited;
  private int type;
  private boolean on;
  private final String[] types={"Баттерворт 6","Баттерворт 12","Баттерворт 18","Баттерворт 24",
   "Линквиц 12","Линквиц 24","Линквиц 36","Линквиц 48","Бессель 12","Бессель 18","Бессель 24"};
  private final String[] shortTypes={"БВ 6","БВ 12","БВ 18","БВ 24","ЛР 12","ЛР 24","ЛР 36","ЛР 48","БС 12","БС 18","БС 24"};

  Filter(LinearLayout cell,int channel,boolean hp,Runnable refresh){
   this.hp=hp;
   int pos=pa?PaEditor.tag(channel)+(hp?833:926):0;
   int family=pa?Snapshot.u(snapshot,pos+1):OutputControl.filterFamily(snapshot,channel,hp),order=pa?Snapshot.u(snapshot,pos+2):OutputControl.filterOrder(snapshot,channel,hp);
   available=pa?channel>=inputCount&&OutputControl.supportedFilterType(family,order):OutputControl.filterSupported(snapshot,channel,hp);
   boolean editable=available&&editable();
   type=!available?-1:family==OutputControl.LINKWITZ?3+order/2:family==OutputControl.BESSEL?6+order:order-1;
   on=available&&Snapshot.u(snapshot,pa?pos:OutputControl.offset(channel,hp)+82)==0;
   filterLabel=hp?"ФВЧ":"ФНЧ";
   cell.addView(label(filterLabel,14,colors.ink,true));
   kind=button(available?shortTypes[type]+" ▾":"Другой тип",false);
   kind.setContentDescription(filterLabel+" · тип фильтра");
   kind.setTextSize(12);kind.setEnabled(editable);
   kind.setOnClickListener(v->{
    if(!ChannelPanel.this.editable())return;
    new AlertDialog.Builder(getContext()).setTitle(hp?"Тип ФВЧ":"Тип ФНЧ")
     .setSingleChoiceItems(types,type,(d,w)->{type=w;edited=true;kind.setText(shortTypes[type]+" ▾");d.dismiss();refresh.run();})
     .setNegativeButton("Отмена",null).show();
   });
   double original=hp?channels[channel].filterFrequencyAHz:channels[channel].filterFrequencyBHz;
   hz=new Numeric(cell,"",original,PeqPreview.MIN_HZ,PeqPreview.MAX_HZ,1,1,false,editable,refresh);
   hz.field.setContentDescription((hp?"ФВЧ":"ФНЧ")+" · частота, Гц");
   View.OnClickListener changeEnabled=v->{
    if(ChannelPanel.this.editable()){on=!on;edited=true;refreshToggle();refresh.run();}
   };
   toggle=button("",on);toggle.setEnabled(editable);
   toggle.setOnClickListener(changeEnabled);
   hz.line.removeView(hz.minus);hz.line.removeView(hz.plus);
   hz.line.addView(toggle,0,new LayoutParams(dp(48),controlSize()));
   TextView unit=label("Гц",12,colors.muted,false);
   hz.line.addView(unit,new LayoutParams(-2,-2));
   LayoutParams typeSize=new LayoutParams(dp(72),controlSize());typeSize.setMarginStart(dp(5));
   hz.line.addView(kind,typeSize);
   refreshToggle();
  }

  private void refreshToggle(){
   String state=on?"Срез включён":"Срез выключен";
   toggle.setText(on?"Вкл":"Выкл");toggle.setContentDescription(filterLabel+" · "+state);
   toggle.setSelected(on);style(toggle,on);
  }
  boolean changed(){return available&&(edited||hz.wasEdited());}
  int family(){return type>=8?OutputControl.BESSEL:type>=4?OutputControl.LINKWITZ:OutputControl.BUTTERWORTH;}
  int order(){return type>=8?type-6:type>=4?2*(type-3):type+1;}
  byte[] packet(int channel){return OutputControl.filter(snapshot,channel,hp,on,hz.value(),family(),order());}

  boolean append(List<Edit> edits,List<FastEdit> fast,int channel){
   if(!changed())return false;
   double cutoff=hz.value();boolean enabled=on;
   int family=family(),order=order();
   try{if(!pa&&OutputControl.matchesFilter(snapshot,packet(channel),channel,hp))return false;}
   catch(IOException error){throw new IllegalArgumentException(error.getMessage());}
   edits.add((conn,base,log)->Protocol.setVerifiedFilter(conn,base,channel,hp,enabled,cutoff,family,order,log));
   byte[] before=snapshot;
   return linked(channel,Parameter.CROSSOVER,(batch,target)->{
    if(pa?target>=inputCount:OutputControl.filterSupported(before,target,hp))batch.filter(target,hp,enabled,cutoff,family,order);
   },fast);
  }
 }

 private static final class BandDraft {
  final String[] fields;
  private final String[] initial;
  private final double[] original;
  boolean bypassed;
  PeqPreview.Type type;
  private boolean reset,edited;
  BandDraft(Snapshot.EqBand band){
   original=new double[]{band.frequencyHz,band.q,band.gainDb};
   initial=new String[]{format(original[0],1),format(original[1],3),format(original[2],2)};
   fields=initial.clone();bypassed=band.bypassed;type=band.type;
  }
  void read(Numeric[] values){edited=true;for(int i=0;i<values.length;i++)fields[i]=values[i].field.getText().toString();}
  boolean changed(){return reset||edited;}
  double value(int index){
   if(!reset&&(initial[index].equals(fields[index])||index==1&&!type.usesQuality()||index==2&&!type.usesGain()))return original[index];
   return parse(fields[index]);
  }
  void reset(){
   fields[0]=format(1000,1);fields[1]=format(4.362,3);fields[2]=format(0,2);
   bypassed=false;type=PeqPreview.Type.PEQ;reset=true;
  }
 }

 // Native keyboard and accessibility actions still use SeekBar. Touch is relative
 // to the drag origin, so tapping anywhere on the track cannot change a parameter.
 private abstract static class DragListener implements SeekBar.OnSeekBarChangeListener {
  boolean cancelled;
 }
 private void tintSlider(SeekBar bar){
  bar.setProgressTintList(ColorStateList.valueOf(colors.accent));
  bar.setProgressBackgroundTintList(ColorStateList.valueOf(colors.track));
  bar.setThumbTintList(ColorStateList.valueOf(colors.accent));
 }
 private void relativeDrag(SeekBar bar,DragListener listener){
  int slop=android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
  bar.setOnSeekBarChangeListener(listener);
  bar.setOnTouchListener(new View.OnTouchListener(){
   float origin;
   int initial,pointer=-1;
   boolean started;
   private void finish(boolean cancel){
    pointer=-1;
    bar.setPressed(false);
    if(!started)return;
    started=false;
    listener.cancelled=cancel||bar.getProgress()==initial;
    listener.onStopTrackingTouch(bar);
   }
   @Override public boolean onTouch(View view,android.view.MotionEvent e){
    int action=e.getActionMasked();
    if(action==android.view.MotionEvent.ACTION_DOWN){
     if(!bar.isEnabled()||!editable()||trackingSlider||draggingVolume[0]||draggingVolume[1])return true;
     origin=e.getX();pointer=e.getPointerId(0);initial=bar.getProgress();
     bar.getParent().requestDisallowInterceptTouchEvent(true);
     return true;
    }
    int index=e.findPointerIndex(pointer);
    if(action==android.view.MotionEvent.ACTION_CANCEL||index<0||e.getPointerCount()!=1||!bar.isEnabled()||!editable()){
     finish(true);return true;
    }
    float dx=e.getX(index)-origin;
    if(bar.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)dx=-dx;
    if(!started&&Math.abs(dx)>slop){
     if(trackingSlider||draggingVolume[0]||draggingVolume[1]){finish(true);return true;}
     started=true;bar.setPressed(true);
     listener.cancelled=false;listener.onStartTrackingTouch(bar);
    }
    if(started){
     int track=Math.max(1,bar.getWidth()-bar.getPaddingLeft()-bar.getPaddingRight());
     int next=Math.max(0,Math.min(bar.getMax(),initial+Math.round(dx*bar.getMax()/track)));
     if(next!=bar.getProgress()){
      bar.setProgress(next);
      listener.onProgressChanged(bar,next,true);
     }
    }
    if(action==android.view.MotionEvent.ACTION_UP)finish(false);
    return true;
   }
  });
 }

 private final class Numeric {
  final EditText field;
  final LinearLayout line;
  final Button minus,plus;
  final SeekBar slider;
  final String label,initial;
  final double min,max,step;
  final int decimals;
  boolean binding,edited,dragging;
  String dragStart;
  Numeric(LinearLayout parent,String label,double value,double min,double max,double step,int decimals,boolean slider,boolean allowed,Runnable changed){
   this.label=label;this.min=min;this.max=max;this.step=step;this.decimals=decimals;
   line=row();
   TextView title=label(label,13,colors.ink,true);title.setPadding(0,dp(3),dp(4),dp(3));
   boolean above=!label.isEmpty()&&narrow(page==Page.COMPRESSOR?420:345);
   if(above)addSpaced(parent,title,-1,-2,8);
   addSpaced(parent,line,-1,-2,page==Page.MIXER||above?2:8);
   if(!label.isEmpty()&&!above)line.addView(title,new LayoutParams(0,-2,1));
   minus=button("−",true);minus.setContentDescription("Уменьшить: "+label);
   plus=button("+",true);plus.setContentDescription("Увеличить: "+label);
   field=input(label);field.setTextSize(14);field.setGravity(Gravity.CENTER);

   field.setPadding(dp(3),dp(3),dp(3),dp(3));
   initial=Double.isFinite(value)?format(value,decimals):"—";
   field.setText(initial);
   line.addView(minus,new LayoutParams(controlSize(),controlSize()));
   LayoutParams fieldSize=label.isEmpty()||above?new LayoutParams(0,controlSize(),1):new LayoutParams(dp(wide?64:76),controlSize());
   fieldSize.setMargins(dp(wide?4:8),0,dp(wide?4:8),0);line.addView(field,fieldSize);
   line.addView(plus,new LayoutParams(controlSize(),controlSize()));
   this.slider=slider?new SeekBar(getContext()):null;
   if(slider){
    this.slider.setMax((int)Math.min(10000,Math.round((max-min)/step)));
    tintSlider(this.slider);

    this.slider.setContentDescription(label);addSpaced(parent,this.slider,-1,controlSize(),4);
    syncSlider(value);
    relativeDrag(this.slider,new DragListener(){
     @Override public void onProgressChanged(SeekBar bar,int progress,boolean user){
      if(!user||!editable())return;
      String next=format(ControlNumber.sliderValue(min,max,bar.getMax(),progress),decimals);
      if(dragging)setText(next);else field.setText(next);
     }
     @Override public void onStartTrackingTouch(SeekBar bar){
      trackingSlider=dragging=true;
      dragStart=field.getText().toString();
      cancelSubmit();
      ChannelPanel.this.requestFocus();
      hideKeyboard();
     }
     @Override public void onStopTrackingTouch(SeekBar bar){
      trackingSlider=dragging=false;
      String next=field.getText().toString();
      if(cancelled)setText(dragStart);
      else if(!next.equals(dragStart))field.setText(next);
      flushSoon();
     }
    });
   }
   field.addTextChangedListener(new TextWatcher(){
    @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
    @Override public void onTextChanged(CharSequence s,int start,int before,int count){
     if(binding||!editable())return;
     edited=true;
     try{syncSlider(parse(s.toString()));}catch(IllegalArgumentException ignored){}
     if(field.hasFocus()){typing=field;cancelSubmit();}
     changed.run();
    }
    @Override public void afterTextChanged(Editable s){}
   });
   field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
   field.setOnFocusChangeListener((v,focused)->{
    if(!focused&&typing==field&&!keyboardVisible){typing=null;flushSoon();}
   });
   field.setOnEditorActionListener((v,action,event)->{
    boolean enter=event!=null&&(event.getKeyCode()==android.view.KeyEvent.KEYCODE_ENTER||
     event.getKeyCode()==android.view.KeyEvent.KEYCODE_NUMPAD_ENTER);
    if(!enter&&action!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
    if(!enter||event.getAction()==android.view.KeyEvent.ACTION_UP)finishInput();
    return true;
   });
   double buttonStep=page==Page.MIXER?1:step;
   minus.setOnClickListener(v->bump(-buttonStep));plus.setOnClickListener(v->bump(buttonStep));allow(allowed);
  }
  void inlineSlider(int position,boolean compactField){
   LayoutParams fieldSize=(LayoutParams)field.getLayoutParams();
   fieldSize.width=dp(compactField&&page==Page.MIXER?56:64);fieldSize.weight=0;
   fieldSize.setMargins(dp(3),0,dp(3),0);
   field.setLayoutParams(fieldSize);
   ((LinearLayout)slider.getParent()).removeView(slider);
   slider.setPadding(dp(6),0,dp(6),0);
   if(!compactField){
    View title=line.getChildAt(0);
    title.setLayoutParams(new LayoutParams(0,-2,1));
   }
   LayoutParams sliderSize=new LayoutParams(0,controlSize(),2);
   sliderSize.setMarginStart(dp(5));
   sliderSize.setMarginEnd(dp(5));
   line.addView(slider,position,sliderSize);
  }
  void allow(boolean allowed){field.setEnabled(allowed);minus.setEnabled(allowed);plus.setEnabled(allowed);if(slider!=null)slider.setEnabled(allowed);}
  void setText(String value){
   binding=true;field.setText(value);binding=false;
   try{syncSlider(value.equals("—")?min:parse(value));}catch(IllegalArgumentException ignored){}
  }
  boolean wasEdited(){return edited;}
  private void syncSlider(double value){
   if(slider==null||!Double.isFinite(value))return;
   slider.setProgress(ControlNumber.sliderProgress(min,max,slider.getMax(),value));
  }
  private void bump(double delta){
   if(!editable())return;
   requestFocus();hideKeyboard();
   double current;
   try{current=parse(field.getText().toString());}catch(IllegalArgumentException e){current=page==Page.MIXER?min:min-delta;}
   field.setText(format(ControlNumber.clamp(current+delta,min,max),decimals));
  }
  double value(){
   double value=parse(field.getText().toString());
   if(!ControlNumber.inRange(value,min,max))throw new IllegalArgumentException(label+" · диапазон "+min+"…"+max);
   return value;
  }
 }

 private void changed(){
  dirty=true;retry=null;retryButton.setVisibility(GONE);
  if(!busy){
   showFeedback("");
   if(typing==null&&!trackingSlider&&!submitScheduled){submitScheduled=true;postDelayed(submit,120);}
  }
 }
 private void cancelSubmit(){removeCallbacks(submit);submitScheduled=false;}
 private void flushSoon(){cancelSubmit();if(dirty&&!busy&&typing==null&&!trackingSlider){submitScheduled=true;post(submit);}}
 private boolean editable(){return apply!=null&&!stale&&(page!=Page.CHANNELS||!busy);}
 private void confirmEqReset(int source,Runnable reset){
  int affected=(1<<source)|links.synchronizedChannels(source,Parameter.EQ);
  StringBuilder summary=new StringBuilder("Будут сброшены доступные полосы EQ после применения изменений.");
  for(int target=0;target<channels.length;target++){
   if((affected&(1<<target))==0)continue;
   int count=0;
   for(Snapshot.EqBand band:channels[source].eqBands){
    if(!supportsBand(source,band)||band.number>channels[target].eqBands.length)continue;
    if(supportsBand(target,channels[target].eqBands[band.number-1]))count++;
   }
   if(count>0)summary.append("\n").append(channelLabel(target)).append(" · ").append(count);
  }
  byte[] before=snapshot;
  new AlertDialog.Builder(getContext()).setTitle("Сбросить эквалайзер?")
   .setMessage(summary.toString())
   .setNegativeButton("Отмена",null).setPositiveButton("Сбросить",(dialog,which)->{
    if(editable()&&page==Page.SETTINGS&&index==source&&snapshot==before)reset.run();
   }).show();
 }
 private void validated(Runnable action){try{action.run();}
  catch(IllegalArgumentException ex){
   leaveAfterWrite=false;
   showFeedback(ex.getMessage()==null?"Проверь значения":ex.getMessage());
  }}
 private void hideKeyboard(){
  android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
  if(keyboard!=null)keyboard.hideSoftInputFromWindow(getWindowToken(),0);
 }
 private void write(Operation operation,FastEdit fast){
  if(!editable()||busy)return;
  busy=true;
  if(page==Page.VOLUME&&!gainWrite)volumeMute.setEnabled(false);
  showFeedback("");
  postDelayed(delayedSending,500);
  apply.write(this,snapshot,operation,fast);
 }

 void showReconnecting(){showFeedback("Восстанавливаю связь…");}

 void showWriteRejected(){showNotSent("Команда не отправлена · обнови соединение");}
 void showNotSent(String message){
  pendingEq=null;
  boolean discarded=dirty||volumePending();
  busy=false;dirty=false;leaveAfterWrite=false;activeMute=null;volumeTicket=null;gainWrite=false;cancelVolume();
  if(page==Page.CHANNELS)updateChannelRows();else render(scroll.getScrollY());
  showFeedback(discarded?message+" Последние правки нужно ввести снова.":message);
 }

 void showResult(byte[] actual,boolean verified)throws IOException{
  String previousVolume=page==Page.VOLUME?volumeHistorySignature():null;
  channels=pa?Snapshot.paChannels(actual,channels.length):Snapshot.channels(actual);snapshot=actual;
  reconcileMute();
  boolean eqChanged=pendingEq!=null;
  eqSwitch.confirm(pendingEq,activePreset(),channels);pendingEq=null;
  busy=false;stale=false;
  if(eqChanged&&!dirty&&!leaveAfterWrite)render(scroll.getScrollY());
  String feedback=verified||demo?"Изменения применены":"Процессор принял команду";
  if(page==Page.VOLUME){
   boolean acceptedGain=gainWrite&&volumeSession.confirm(volumeTicket);
   volumeTicket=null;
   if(activeMute!=null)confirmMute(activeMute);
   activeMute=null;
   if(!acceptedGain&&!java.util.Objects.equals(previousVolume,volumeHistorySignature())){
    // A changed snapshot without a current ticket must not inherit stale relative gain.
    restoreVolumeHistory();
   }
   saveVolumeHistory();
   gainWrite=false;
   if(!acceptedGain)queuedMute=null;
   refreshGlobalMute();
   refreshVolumeControls();showFeedback("");scheduleVolume(0);return;
  }
  if(page==Page.CHANNELS){
   updateChannelRows();
   showFeedback(c8?feedback:"");
   return;
  }
  if(dirty)flushSoon();else{showFeedback(feedback);finishNavigation();}
 }

 void showFailure(String message){
  pendingEq=null;
  forgetPendingMute();
  stale=true;busy=false;leaveAfterWrite=false;dirty=false;
  gainWrite=false;volumeTicket=null;cancelVolume();
  if(page==Page.CHANNELS)updateChannelRows();else render(scroll.getScrollY());
  showFeedback((message==null?"Запись не подтверждена":message)+". Обнови настройки на главном экране.");
 }

 void forgetPendingMute(){
  if(activeMute!=null)linkPreferences.edit().remove(activeMute.key).apply();
  activeMute=null;queuedMute=null;
 }

 void showRecovered(byte[] actual,FastEdit pending,String message)throws IOException{
  pendingEq=null;
  boolean unsent=dirty||volumePending();
  GlobalMute interrupted=activeMute;
  VolumeSession.Ticket interruptedGain=volumeTicket;
  activeMute=null;
  channels=pa?Snapshot.paChannels(actual,channels.length):Snapshot.channels(actual);snapshot=actual;
  reconcileMute();
  busy=false;stale=false;dirty=false;leaveAfterWrite=false;
  gainWrite=false;volumeTicket=null;cancelVolume();
  clearRetry();
  if(page==Page.VOLUME)restoreVolumeHistory();
  if(page==Page.CHANNELS)updateChannelRows();
  else render(scroll.getScrollY());
  if(pending!=null){
   if(interrupted!=null&&interrupted.key.equals(globalMuteKey()))retryMute=interrupted;
   retryVolume=interruptedGain;
   retry=pending;retryButton.setVisibility(VISIBLE);
  }
  showFeedback(unsent?message+" Последние правки нужно ввести снова.":message);
 }

 void showReading(Protocol.MeterReading reading){sample=reading;for(int i=0;i<meters.length;i++)if(meters[i]!=null)meters[i].show(reading,i);}

 private void showSendingIfBusy(){if(busy)showFeedback("Отправляется…");}
 private void showFeedback(String value){
  removeCallbacks(delayedSending);
  int color=stale?colors.red:colors.accent;
  int visibility=value.isEmpty()?INVISIBLE:VISIBLE;
  if(!value.contentEquals(feedback.getText()))feedback.setText(value);
  if(feedback.getCurrentTextColor()!=color)feedback.setTextColor(color);
  if(feedback.getVisibility()!=visibility)feedback.setVisibility(visibility);
 }
 private void notice(String notice){card(body).addView(label(notice,14,colors.muted,false));}
 private String channelLabel(int channel){return channel<inputCount?"Вход "+(channel+1):"Выход "+(channel-inputCount+1);}
 private String displayName(int channel){return name(channel)+(editable()&&!wide?"  ✎":"");}
 private String aliasKey(int channel){return linkKey+"-alias-"+activePreset()+"-"+channel;}
 private String name(int channel){
  String label=channels[channel].name.isEmpty()?channelLabel(channel):channels[channel].name;
  return directPa()?linkPreferences.getString(aliasKey(channel),label):label;
 }
 private int dp(int value){return FriendlyUi.dp(getContext(),value);}
 @Override protected void onSizeChanged(int width,int height,int oldWidth,int oldHeight){
  super.onSizeChanged(width,height,oldWidth,oldHeight);
  if(width==oldWidth&&height==oldHeight)return;
  post(()->{
   if(page==Page.VOLUME){
    boolean nextWide=getWidth()>getHeight()&&getWidth()>=dp(500);
    boolean nextCompact=getHeight()<dp(510)&&nextWide;
    if(wide!=nextWide||compactVolume!=nextCompact){
     wide=nextWide;compactVolume=nextCompact;
     View focused=findFocus();
     VolumeControl[] previous=volumeControls.clone();
     java.util.Arrays.fill(draggingVolume,false);
     render(scroll.getScrollY());
     for(int i=0;i<previous.length;i++){
      VolumeControl current=volumeControls[i];
      if(previous[i]==null||current==null)continue;
      if(focused==previous[i].slider)current.slider.requestFocus();
      else if(focused==previous[i].more)current.more.requestFocus();
      else if(focused==previous[i].less)current.less.requestFocus();
     }
     scheduleVolume(0);
    }
    return;
   }
   boolean next=tabletMode&&getWidth()>getHeight()&&getWidth()>=dp(600)
    &&getResources().getConfiguration().fontScale<1.2f;
   if(wide==next){if(graphCard!=null&&wide)positionGraph();return;}
   wide=next;
   if(page==Page.CHANNELS||(!dirty&&!busy&&typing==null&&!trackingSlider))render(scroll.getScrollY());else{sizeHeader();positionGraph();}
  });
 }
 private int controlSize(){return dp(!wide?48:page==Page.VOLUME?44:36);}
 private void sizeHeader(){
  setBackgroundColor(activeColors().backdrop());
  style(back,false);
  header.setPadding(dp(12),dp(wide?4:8),dp(12),dp(wide?4:8));
  groups.setPadding(dp(12),0,dp(12),dp(wide?4:8));
  back.setLayoutParams(new LayoutParams(controlSize(),controlSize()));
  headerSpacer.setLayoutParams(new LayoutParams(controlSize(),1));
  volumeMute.setLayoutParams(new LayoutParams(controlSize(),controlSize()));
  volumeMute.setVisibility(page==Page.VOLUME?VISIBLE:GONE);
  volumeOptions.setLayoutParams(new LayoutParams(controlSize(),controlSize()));
  volumeOptions.setVisibility(page==Page.VOLUME?VISIBLE:GONE);
  if(page==Page.VOLUME)headerSpacer.setVisibility(GONE);
  inputs.getLayoutParams().height=controlSize();
  outputs.getLayoutParams().height=controlSize();
  title.setTextSize(wide?20:24);
 }
 private LinearLayout[] twoColumns(LinearLayout parent){
  LinearLayout pair=row();pair.setGravity(Gravity.TOP);parent.addView(pair);
  LinearLayout left=column(),right=column();
  LayoutParams first=new LayoutParams(0,-2,1);first.setMarginEnd(dp(8));
  pair.addView(left,first);
  pair.addView(right,new LayoutParams(0,-2,1));
  return new LinearLayout[]{left,right};
 }

 private Graph channelGraph(boolean dynamics){
  graphCard=card(body);
  Graph plot=new Graph(getContext(),dynamics);
  graphCard.addView(plot,new LayoutParams(-1,dp(dynamics?220:190)));
  graphCard.addView(label("Уровень сигнала",13,colors.ink,true));
  Meter level=new Meter(getContext(),activeColors());
  graphCard.addView(level,new LayoutParams(-1,dp(24)));
  meters[index]=level;level.show(sample,index);
  return plot;
 }

 private void positionGraph(){
  if(graphCard!=null){
   ((Graph)graphCard.getChildAt(0)).colors=activeColors();
   styleCard(graphCard);
   ((LinearLayout)graphCard.getParent()).removeView(graphCard);
   LayoutParams graphSpacing=new LayoutParams(-1,-2);graphSpacing.bottomMargin=dp(10);
   (wide?graphPane:body).addView(graphCard,0,graphSpacing);
   int panelHeight=(int)(getHeight()/getResources().getDisplayMetrics().density);
   int visibleHeight=workspace.getHeight()>0?(int)(workspace.getHeight()/getResources().getDisplayMetrics().density):panelHeight-80;
   int availableHeight=Math.min(panelHeight/2,visibleHeight-65);
   graphCard.getChildAt(0).getLayoutParams().height=dp(wide?Math.max(100,Math.min(page==Page.SETTINGS?230:260,availableHeight)):page==Page.COMPRESSOR?220:190);
  }
  if(channelControls!=null){
   ((LinearLayout)channelControls.getParent()).removeView(channelControls);
   // Keep the left pane stationary: all editable controls belong in the
   // same right-hand scrolling column as the crossover and equalizer.
   LinearLayout parent=body;
   int position=wide?0:Math.min(channelControlsPosition,body.getChildCount());
   LayoutParams size=new LayoutParams(-1,-2);size.bottomMargin=dp(wide?4:7);
   parent.addView(channelControls,position,size);
  }
  graphPane.setVisibility(wide&&graphCard!=null?VISIBLE:GONE);
 }
 private boolean narrow(int width){
  android.content.res.Configuration config=getResources().getConfiguration();
  int widthDp=getWidth()>0?Math.round(getWidth()/getResources().getDisplayMetrics().density):config.screenWidthDp;
  int available=wide&&graphCard!=null?(int)(widthDp*1.45f/2.45f):widthDp;
  return available<width||config.fontScale>=1.2f;
 }
 private void addSpaced(LinearLayout parent,View child,int width,int height,int gap){
  LayoutParams lp=new LayoutParams(width,height);lp.topMargin=dp(wide?Math.min(gap,4):gap);parent.addView(child,lp);
 }
 private LinearLayout column(){return FriendlyUi.column(getContext());}
 private LinearLayout row(){LinearLayout row=new LinearLayout(getContext());row.setGravity(Gravity.CENTER_VERTICAL);return row;}
 private LinearLayout card(LinearLayout parent){
  LinearLayout card=column();card.setPadding(dp(wide?7:9),dp(wide?3:8),dp(wide?7:9),dp(wide?3:8));
  styleCard(card);
  LayoutParams lp=new LayoutParams(-1,-2);lp.bottomMargin=dp(wide?4:7);parent.addView(card,lp);return card;
 }
 private FriendlyUi.Colors activeColors(){return colors;}
 private void styleCard(LinearLayout card){
  FriendlyUi.Colors palette=activeColors();
  card.setBackground(FriendlyUi.gradient(getContext(),palette.surface,palette.cardEnd,11,palette.line));
 }
 private TextView label(String value,int size,int color,boolean bold){
  TextView text=FriendlyUi.text(getContext(),value,size,color);
  if(bold)text.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));return text;
 }
 private EditText input(String description){
  EditText view=new EditText(getContext());view.setSingleLine(true);view.setTextColor(colors.ink);view.setSelectAllOnFocus(true);
  view.setContentDescription(description);view.setBackground(FriendlyUi.surface(getContext(),activeColors().cardEnd,6,activeColors().line));
  view.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);return view;
 }
 private Button action(LinearLayout parent,String text,boolean prominent,float weight){
  Button action=button(text,prominent);LayoutParams lp=new LayoutParams(0,controlSize(),weight);
  if(parent.getChildCount()>0)lp.setMarginStart(dp(8));parent.addView(action,lp);return action;
 }
 private Button button(String text,boolean primary){
  Button button=FriendlyUi.button(getContext(),text,primary);button.setTextSize(wide?12:13);
  button.setPadding(dp(3),dp(2),dp(3),dp(2));button.setMinHeight(0);style(button,primary);return button;
 }
 private void style(Button button,boolean primary){
  FriendlyUi.styleButton(button,primary);
 }
 private static double parse(String text){return ControlNumber.parse(text);}

 private static String format(double value,int decimals){return String.format(Locale.getDefault(),"%."+decimals+"f",value);}
 private static double round(double value,double step){return Double.isFinite(value)?Math.round(value/step)*step:value;}

 private static final class MuteButton extends FriendlyUi.StyledButton {
  private final FriendlyUi.Colors colors;
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  private boolean muted,initialized,pending;
  private final boolean compact;
  MuteButton(Context context,FriendlyUi.Colors colors,boolean compact){
   super(context);this.colors=colors;this.compact=compact;setStateListAnimator(null);
  }
  void pending(String name){
   pending=true;setText("…");setContentDescription(name+". Отправка команды звука");invalidate();
  }
  void bind(String name,boolean next,boolean enabled){
   if(pending){pending=false;setText("");invalidate();}
   if(!initialized||muted!=next){
    initialized=true;muted=next;
    if(muted)FriendlyUi.paintButton(this,colors.rose,colors.rose,colors.red,colors.line);
    else if(compact)FriendlyUi.paintButton(this,colors.surface,colors.cardEnd,colors.ink,colors.line);
    else FriendlyUi.styleButton(this,true);
    invalidate();
   }
   if(isEnabled()!=enabled)setEnabled(enabled);
   setContentDescription(name+(muted?". Звук выключен. Включить звук":". Звук включён. Отключить звук"));
  }
  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   if(pending)return;
   float scale=getResources().getDisplayMetrics().density;
   canvas.save();canvas.translate(getWidth()/2f-12*scale,getHeight()/2f-12*scale);canvas.scale(scale,scale);
   paint.setColor(!isEnabled()?colors.muted:muted?colors.red:compact?colors.ink:FriendlyUi.WHITE);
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
  private final PeakHold hold=new PeakHold();
  private int peak,lit;
  private static final int count=MeterPresentation.SEGMENTS;
  private final FriendlyUi.Colors colors;
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float scale;
  private long valueKey=MeterPresentation.MISSING;
  private String caption="Нет данных";
  Meter(Context context,FriendlyUi.Colors colors){super(context);this.colors=colors;scale=context.getResources().getDisplayMetrics().density;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
  void show(Protocol.MeterReading sample,int index){
   double db=sample==null||index<0||index>=sample.levels.length?Double.NaN:sample.levels[index];
   int nextLit=MeterPresentation.segments(db);
   int nextPeak=hold.update(nextLit,MeterPresentation.missing(db),android.os.SystemClock.elapsedRealtime());
   long nextKey=MeterPresentation.key(db,false);
   if(nextLit==lit&&nextPeak==peak&&nextKey==valueKey)return;
   if(nextKey!=valueKey){valueKey=nextKey;caption=MeterPresentation.label(nextKey,false,Locale.getDefault());}
   lit=nextLit;peak=nextPeak;invalidate();
  }
  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   float right=getWidth()-Math.min(72*scale,0.53f*getWidth()),segment=right/count,gap=Math.min(2*scale,segment/3),y=getHeight()/2f;
   if(right<=0)return;
   for(int i=0;i<count;i++){
    paint.setColor(i<lit||i==peak-1?MeterPresentation.color(i):colors.track);
    float half=Math.min(getHeight()*0.32f,8*scale);
    canvas.drawRoundRect(i*segment,y-half,(i+1)*segment-gap,y+half,1.5f*scale,1.5f*scale,paint);
   }
   paint.setColor(colors.muted);paint.setTextSize(11*scale);paint.setTextAlign(Paint.Align.RIGHT);
   canvas.drawText(caption,getWidth(),y+4*scale,paint);
  }
 }

 private static final class Graph extends View {
  private FriendlyUi.Colors colors;
  private final boolean dynamics;
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float scale;
  Snapshot.Channel channel;
  double gainDb;
  Protocol.CompressorSettings compressor;
  Runnable refresh;
  int selected;

  Graph(Context context,boolean dynamics){
   super(context);colors=FriendlyUi.colors(context);this.dynamics=dynamics;scale=context.getResources().getDisplayMetrics().density;
   setContentDescription(dynamics?"Кривая компрессии: вход и выход":"Амплитудно-частотная характеристика");
  }

  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   float left=31*scale,right=getWidth()-18*scale,top=24*scale,bottom=getHeight()-28*scale;
   if(right<=left||bottom<=top)return;
   canvas.drawColor(colors.graph);
   paint.setTextSize(10*scale);paint.setColor(colors.ink);
   canvas.drawText(dynamics?"Выход, дБ":"АЧХ · дБ",left,15*scale,paint);
   double high=dynamics?0:24;
   for(int db=(int)high;db>=-60;db-=dynamics?10:12){
    float y=y(db,high,top,bottom);paint.setColor(colors.line);canvas.drawLine(left,y,right,y,paint);
    paint.setColor(colors.muted);canvas.drawText(Integer.toString(db),1*scale,y+3*scale,paint);
   }
   double[] ticks=dynamics?new double[]{-60,-50,-40,-30,-20,-10,0}:new double[]{5,20,100,500,2000,10000,22000};
   for(double tick:ticks){
    float x=left+(right-left)*(float)(dynamics?(tick+60)/60:Math.log(tick/PeqPreview.MIN_HZ)/Math.log(PeqPreview.MAX_HZ/PeqPreview.MIN_HZ));
    paint.setColor(colors.line);canvas.drawLine(x,top,x,bottom,paint);
    String label=tick>=1000?(int)(tick/1000)+"k":Integer.toString((int)tick);
    paint.setColor(colors.muted);canvas.drawText(label,x-paint.measureText(label)/2,bottom+13*scale,paint);
   }
   if(dynamics&&compressor==null||!dynamics&&channel==null)return;
   Path curve=new Path();
   boolean valid=false;
   for(int p=0;p<=180;p++){
    double fraction=p/180.0;
    double frequency=PeqPreview.MIN_HZ*Math.pow(PeqPreview.MAX_HZ/PeqPreview.MIN_HZ,fraction);
    double db=dynamics?compOutput(-60+60*fraction,compressor):Snapshot.channelResponseDb(channel,frequency,gainDb);
    if(Double.isNaN(db))continue;
    float x=left+(right-left)*(float)fraction,y=y(db,high,top,bottom);
    if(valid)curve.lineTo(x,y);else curve.moveTo(x,y);
    valid=true;
   }
   if(!valid)return;
   Path fill=new Path(curve);fill.lineTo(right,bottom);fill.lineTo(left,bottom);fill.close();
   paint.setColor((colors.primary&0x00ffffff)|0x60000000);canvas.drawPath(fill,paint);
   paint.setColor(colors.accent);paint.setStrokeWidth(2.5f*scale);paint.setStyle(Paint.Style.STROKE);
   if(!dynamics&&Snapshot.hasUnresolvedPeqFlags(channel))paint.setPathEffect(new DashPathEffect(new float[]{5*scale,3*scale},0));
   canvas.drawPath(curve,paint);paint.setPathEffect(null);
   paint.setStyle(Paint.Style.FILL);paint.setStrokeWidth(0);
   if(!dynamics&&selected<channel.eqBands.length){
    Snapshot.EqBand eq=channel.eqBands[selected];
    if(Snapshot.plotsBand(eq)&&eq.frequencyHz>=PeqPreview.MIN_HZ&&eq.frequencyHz<=PeqPreview.MAX_HZ){
     float x=left+(right-left)*(float)(Math.log(eq.frequencyHz/PeqPreview.MIN_HZ)/Math.log(PeqPreview.MAX_HZ/PeqPreview.MIN_HZ));
     canvas.drawCircle(x,y(Snapshot.channelResponseDb(channel,eq.frequencyHz,gainDb),high,top,bottom),4*scale,paint);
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
