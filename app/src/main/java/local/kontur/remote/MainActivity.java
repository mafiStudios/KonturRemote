package local.kontur.remote;
import android.app.Activity;
import android.os.Bundle;
import android.content.*;
import android.content.res.Configuration;
import android.net.*;
import android.widget.*;
import java.net.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.view.Gravity;
import android.view.View;
import static local.kontur.remote.FriendlyUi.*;

public class MainActivity extends Activity implements FriendlyUi.PaletteOwner {
 private static final int SAVE=41, ORIGINAL=42, COMPARE=43, OPEN_BIN=46, SAVE_LOG=47, SAVE_KAPA=48, OPEN_PRESET=49, SAVE_PRESET_BACKUP=50, OPEN_KAPA_BATCH=51;
 private static final int SAVE_FULL_LOG=52;
 private static final int SAVE_RULES=53, LOAD_RULES=54;
 private String rulesTarget;
 private DeviceTarget presetFileTarget;
 private byte[] presetFileSnapshot;

 private String rulesProfile(){
  return demo==null&&settings!=null&&deviceSerial>0?channelProfile(c8Connected,deviceSerial):null;
 }
 private String rulesVolumeKey(){return (c8Connected?"c8":"a8")+"-volume-"+deviceSerial;}

 private void chooseRulesFile(){
  String profile=rulesProfile();
  if(profile==null)return;
  new android.app.AlertDialog.Builder(this).setTitle("Синхронизация и сабвуфер")
   .setItems(new String[]{"Сохранить в файл","Загрузить из файла"},(dialog,which)->{
    if(!profile.equals(rulesProfile()))return;
    rulesTarget=profile;
    if(which==0)createFile("text/plain","KonturRemote-"+profile.replace(':','-')+"-links.txt",SAVE_RULES);
    else startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
     .setType("text/*"),LOAD_RULES);
   }).show();
 }

 private void transferRules(android.net.Uri uri,boolean save){
  String target=rulesTarget;rulesTarget=null;
  if(uri==null)return;
  if(target==null||!target.equals(rulesProfile())){toast("Подключи нужный процессор и выбери файл снова");return;}
  SharedPreferences prefs=getSharedPreferences("channel-links",MODE_PRIVATE);
  String volume=rulesVolumeKey();
  if(save){
   String text="KonturRemote groups 1\n"+target+"\n"+new ChannelLinks(prefs.getString(target,"0,0,0")).encode()+"\n"+prefs.getInt(volume+"-subwoofer",0)+"\n";
   saveBytes(uri,text.getBytes(java.nio.charset.StandardCharsets.UTF_8),()->toast("Связи сохранены"));
   return;
  }
  fileJob(()->{
   try(InputStream in=getContentResolver().openInputStream(uri)){
    if(in==null)throw new IOException("Не удалось открыть файл");
    ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[1024];
    for(int n;(n=in.read(buffer))!=-1;){
     if(bytes.size()+n>65536)throw new IOException("Файл связей слишком велик");
     bytes.write(buffer,0,n);
    }
    return LocalRules.parse(bytes.toString("UTF-8"));
   }
  },rules->{
   if(!target.equals(rulesProfile())){toast("Подключение изменилось");return;}
   new android.app.AlertDialog.Builder(this).setTitle("Заменить локальные настройки?")
    .setMessage("Из файла "+rules.source+" → "+target+". Будут заменены связи каналов и выбор выходов сабвуфера.")
    .setNegativeButton("Отмена",null).setPositiveButton("Загрузить",(dialog,which)->{
     if(!target.equals(rulesProfile())){toast("Подключение изменилось");return;}
     prefs.edit().putString(target,rules.links).putInt(volume+"-subwoofer",rules.subwoofer)
      .remove(volume+"-subwoofer-signature").apply();
     toast(rules.subwoofer==0?"Связи загружены":"Связи загружены. Подтверди выходы сабвуфера на пульте");
    }).show();
  },this::fileError);
 }
 private String ip,firmware="";
 private long deviceSerial;
 private volatile ExchangeTrace exchangeTrace;
 private ExchangeTrace selectedLog;
 private File traceRoot(){return new File(getNoBackupFilesDir(),"kontur-traces");}
 private ExchangeTrace createTrace()throws IOException{
  File root=traceRoot();
  if(!root.isDirectory()&&!root.mkdirs()&&!root.isDirectory())throw new IOException("Нет доступа к журналам");
  return new ExchangeTrace(root);
 }
 private static final class TraceEntry {
  final File dir;
  final long time;
  TraceEntry(File dir){this.dir=dir;time=ExchangeTrace.lastActivity(dir);}
 }
 private void chooseTrace(){
  ExchangeTrace current=exchangeTrace;
  fileJob(()->{
   File root=traceRoot();
   File[] dirs=root.listFiles(f->ExchangeTrace.sessionFolder(root,f)&&
    (new File(f,"exchange.bin").length()>0||new File(f,"journal.txt").length()>0)&&(current==null||!f.equals(current.directory())));
   TraceEntry[] entries=new TraceEntry[dirs==null?0:dirs.length];
   for(int i=0;i<entries.length;i++)entries[i]=new TraceEntry(dirs[i]);
   java.util.Arrays.sort(entries,(a,b)->Long.compare(b.time,a.time));
   return entries;
  },entries->{
   if(entries.length==0){exportTrace(current);return;}
   String[] labels=new String[entries.length+1];labels[0]="Текущий сеанс";
   for(int i=0;i<entries.length;i++)labels[i+1]=android.text.format.DateFormat.format("dd.MM.yyyy HH:mm:ss",entries[i].time).toString();
   new android.app.AlertDialog.Builder(this).setTitle("Экспорт диагностики").setItems(labels,(dialog,i)->{
    if(i==0){exportTrace(current);return;}
    fileJob(()->ExchangeTrace.archived(entries[i-1].dir),this::exportTrace,this::fileError);
   }).show();
  },this::fileError);
 }
 private void exportTrace(ExchangeTrace trace){
  if(trace==null){toast("Журнал недоступен");return;}
  selectedLog=trace;createFile("application/zip","KonturRemote-diagnostics.zip",SAVE_FULL_LOG);
 }
 private FriendlyUi.Colors colors;
 private interface DeviceTarget {Protocol.Connect connect(boolean meters)throws IOException;}
 private volatile DeviceTarget settingsTarget,c8Target;
 private volatile boolean c8Connected;
 private volatile boolean writableLayout;
 private InetAddress settingsAddress;
 private LinearLayout homeColumns;
 private DemoDevice demo;
 private String logToSave;
 private byte[] kapaToSave;
 private int restoreSlot=-1;
 private String backupToSave;
 private boolean demoFileToSave;
 private TextView status,homeTitle,activePreset,firmwareLabel;
 private ProgressBar connecting;
 private LinearLayout homeActions,firstConnection;
 private final StringBuilder journal=new StringBuilder();
 private static final int JOURNAL_LIMIT=100000;

 private final ScheduledThreadPoolExecutor deviceWorker=new ScheduledThreadPoolExecutor(1);
 private final ExecutorService fileWorker=Executors.newSingleThreadExecutor();
 private interface FileTask<T>{T run()throws IOException;}
 private interface FileResult<T>{void accept(T result);}
 // Owned by deviceWorker. The UI receives copies of the latest settings.
 private Protocol.LiveChannels live;
 private DeviceTarget liveTarget,legacyTarget;
 private final Map<Integer,Double> mixerMemory=new HashMap<>();
 private interface MeterUpdates {void update(Protocol.MeterReading sample);}
 private MeterMonitor monitor;
 private boolean foreground=true, channelWrite;
 private Button showLevels,showVolume;
 private Button offlineVolume,stopConnection;
 private android.app.Dialog volumeDialog;
 private android.app.Dialog reconnectDialog;
 private ChannelPanel reconnectPanel;
 private ChannelPanel.Location reconnectLocation;
 private long reconnectSerial;
 private boolean reconnectC8;
 private Button volumeConnect;
 private TextView volumeStatus;
 private volatile ConnectionAttempt connectingDevice;
 private Button read,demoMode,disconnectButton,save,original,compareFile,showSettings,showPresets,retryPresets;
 private volatile boolean disconnecting;
 private boolean writeUnconfirmed;
 private int reopenRemotePreset;
 private volatile boolean writesBlocked;
 private static final String WRITE_BLOCKED="writeBlocked-1.3.1", FAILURE_LOG="lastWriteFailure";
 private static final String PENDING_WRITE="pendingDeviceWrite";
 private static final String C8_RECONNECT_CHECK="c8ReconnectCheck";
 private byte[] settings;
 private String[] presetNames;
 private volatile boolean closing;

 // Keep previous stored choices: 0 seasonal, 1 light, 2 dark. Missing means follow Android.
 private static final int FOLLOW_SYSTEM=3;
 private static final String APPEARANCE="appearance", THEME_MODE="themeMode", TABLET_MODE="tabletMode";
 private static final String START_WITH_PLAYER="startWithPlayer", PLAYER_STAY_AWAKE="playerStayAwake";

 private static final class ConnectionAttempt{
  private final java.util.List<Socket> sockets=new java.util.ArrayList<>();
  private boolean cancelled,finished;
  private Thread fallbackReader;
  private String networkLabel="",model="";

  Protocol.ReadSnapshot readFallback(Protocol.Connect connect,Protocol.Log log)throws IOException{
   synchronized(this){
    if(cancelled)throw new IOException("Подключение отменено");
    fallbackReader=Thread.currentThread();
   }
   try{return Protocol.downloadForDisplay(connect,log);}
   finally{
    synchronized(this){fallbackReader=null;}
   }
  }
  synchronized void track(Socket socket)throws IOException{
   if(cancelled)throw new IOException("Подключение отменено");
   if(!finished)sockets.add(socket);
  }
  synchronized void cancel(){
   cancelled=true;
   // The fallback reader may be sleeping between attempts with no open socket.
   if(fallbackReader!=null)fallbackReader.interrupt();
   for(Socket socket:sockets)try{socket.close();}catch(IOException ignored){}
   sockets.clear();
  }
  synchronized void finish(){finished=true;sockets.clear();}
 }

 @Override protected void attachBaseContext(Context base){
  int mode=base.getSharedPreferences(APPEARANCE,MODE_PRIVATE).getInt(THEME_MODE,FOLLOW_SYSTEM);

  if(mode==FOLLOW_SYSTEM){super.attachBaseContext(base);return;}
  Configuration config=new Configuration();
  config.uiMode=(config.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|(mode==1?Configuration.UI_MODE_NIGHT_NO:Configuration.UI_MODE_NIGHT_YES);
  super.attachBaseContext(base.createConfigurationContext(config));
 }

 private static final class LastSession {
  final byte[] settings;
  final boolean c8Connected;
  final boolean writableLayout;
  final String firmware;
  final long serial;
  final String[] presets;
  final DemoDevice demo;
  final InetAddress address;
  final String journal;
  final Map<Integer,Double> mixerMemory;
  LastSession(MainActivity activity){
   c8Connected=activity.c8Connected;
   writableLayout=activity.writableLayout;
   firmware=activity.firmware;
   serial=activity.deviceSerial;
   settings=activity.settings;presets=activity.presetNames;demo=activity.demo;address=activity.settingsAddress;
   journal=activity.journalText();mixerMemory=new HashMap<>(activity.mixerMemory);
  }
 }

 @Override public Object onRetainNonConfigurationInstance(){
  return read!=null&&read.isEnabled()?new LastSession(this):null;
 }

 public void onCreate(Bundle state){
  super.onCreate(state);
  try{exchangeTrace=createTrace();}
  catch(IOException error){line("Полный журнал недоступен: "+error.getMessage());}
  writesBlocked=getPreferences(MODE_PRIVATE).getBoolean(WRITE_BLOCKED,false);
  String interruptedWrite=getPreferences(MODE_PRIVATE).getString(PENDING_WRITE,"");
  if(state!=null)rulesTarget=state.getString("rulesTarget");
  colors=selectedPalette();
  deviceWorker.setRemoveOnCancelPolicy(true);
  if(state!=null){paExport=state.getByteArray("paExport");logToSave=state.getString("logToSave");kapaToSave=state.getByteArray("kapaToSave");restoreSlot=state.getInt("restoreSlot",-1);backupToSave=state.getString("backupToSave");demoFileToSave=state.getBoolean("demoFileToSave");}
  LinearLayout root=FriendlyUi.column(this);
  root.setPadding(dp(20),dp(14),dp(20),dp(20));
  homeRoot=root;
  root.setFocusableInTouchMode(true);
  ScrollView scroll=new ScrollView(this);
  homeScroll=scroll;
  scroll.setFillViewport(true);
  // Reserve the system bars in the scrolling viewport, not at the end of
  // the scrolling content. Otherwise a partly visible home button can sit
  // behind the tablet navigation controls (especially on Android 15).
  scroll.setClipToPadding(true);
  scroll.addView(root);
  scroll.setOnApplyWindowInsetsListener((view,insets)->{
   insetDecor(view,insets);
   view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
   return insets;
  });
  homeFrame=new FrameLayout(this);
  homeFrame.addView(scroll);
  setContentView(homeFrame);
  applyBars(getWindow());
  scroll.requestApplyInsets();

  LinearLayout header=new LinearLayout(this);
  header.setGravity(Gravity.CENTER_VERTICAL);
  brand=homeLabel("Kontur Remote",24,colors.ink);
  brand.setSingleLine(true);
  if(android.os.Build.VERSION.SDK_INT>=26)brand.setAutoSizeTextTypeUniformWithConfiguration(14,24,1,android.util.TypedValue.COMPLEX_UNIT_SP);
  LinearLayout brandSpace=new LinearLayout(this);
  brandSpace.addView(brand,new LinearLayout.LayoutParams(-2,-2));
  header.addView(brandSpace,new LinearLayout.LayoutParams(0,-2,1));
  Button options=homeButton("Ещё",false);
  options.setContentDescription("Ещё: оформление, файлы и диагностика");
  header.addView(options,new LinearLayout.LayoutParams(-2,dp(48)));
  root.addView(header);
  setHomeBackground();

  homeColumns=FriendlyUi.column(this);
  homeColumns.setGravity(android.view.Gravity.TOP);
  root.addView(homeColumns);
  LinearLayout device=homeSection(homeColumns,"");
  device.setPadding(dp(18),dp(16),dp(18),dp(16));
  device.setBackground(FriendlyUi.gradient(this,colors.tint,colors.surface,12,colors.line));
  homeTitle=homeLabel("Подключи Контур",29,colors.ink);
  device.addView(homeTitle);
  activePreset=homeLabel("",15,colors.accent);
  activePreset.setPadding(0,dp(3),0,0);
  device.addView(activePreset);
  status=homeLabel("Телефон и процессор должны быть в одной Wi‑Fi сети.",15,colors.muted);
  status.setPadding(0,dp(6),0,dp(12));
  status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  device.addView(status);
  firmwareLabel=homeLabel("",14,colors.muted);
  device.addView(firmwareLabel);
  connecting=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
  connecting.setIndeterminate(true);
  connecting.setVisibility(View.GONE);
  connecting.setContentDescription("Чтение настроек");
  device.addView(connecting,new LinearLayout.LayoutParams(-1,dp(6)));

  firstConnection=FriendlyUi.column(this);
  Button wifi=homeButton("Открыть настройки Wi‑Fi",false);
  wifi.setOnClickListener(v->{
   try{startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));}
   catch(ActivityNotFoundException error){Toast.makeText(this,"Открой Wi‑Fi в настройках телефона",Toast.LENGTH_SHORT).show();}
  });
  firstConnection.addView(wifi,new LinearLayout.LayoutParams(-1,-2));
  device.addView(firstConnection);
  ip=getPreferences(MODE_PRIVATE).getString("address","192.168.1.10");

  read=homeButton("Подключиться",true);
  addHomeAction(device,read);
  read.setOnClickListener(v->{if(pa!=null){
   int model=pa.demo()?(pa.state.outputs==12?3:2):-1;
   leavePa(()->{if(model<0)start();else enterDemo(model);});
  }else if(demo==null)start();else loadDemo();});
  stopConnection=homeButton("Отменить подключение",false);
  addHomeAction(device,stopConnection);stopConnection.setVisibility(View.GONE);
  stopConnection.setOnClickListener(v->cancelConnection());
  offlineVolume=homeButton("Пульт",false);
  addHomeAction(device,offlineVolume);
  offlineVolume.setOnClickListener(v->openVolume());
  disconnectButton=homeButton("Отключиться",false);
  addHomeAction(device,disconnectButton);
  disconnectButton.setOnClickListener(v->{if(pa!=null)leavePa(()->{});else disconnectDevice(null,false);});
  demoMode=homeButton("Попробовать демо",false);
  addHomeAction(device,demoMode);
  demoMode.setOnClickListener(v->{if(pa!=null){boolean local=pa.demo();leavePa(()->{if(!local)chooseDemo();});}else if(demo==null)chooseDemo();else exitDemo();});

  homeActions=homeSection(homeColumns,"Настройка звука");
  layoutHomeColumns();
  TextView description=homeLabel("Выбери канал, чтобы настроить усиление, эквалайзер и срезы.",15,colors.muted);
  description.setPadding(0,dp(3),0,dp(8));
  homeActions.addView(description);
  showSettings=homeButton("Настроить каналы  ›",true);
  addHomeAction(homeActions,showSettings);
  LinearLayout secondary=new LinearLayout(this);
  LinearLayout.LayoutParams pair=new LinearLayout.LayoutParams(-1,-2);
  pair.topMargin=dp(10);
  homeActions.addView(secondary,pair);
  showLevels=homeButton("Уровни сигнала",false);
  showVolume=homeButton("Пульт",false);
  showPresets=homeButton("Пресеты",false);
  showPresets.setContentDescription("Пресеты: сохранённые настройки звука");
  LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-1,1);
  left.setMarginEnd(dp(6));
  secondary.addView(showLevels,left);
  LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-1,1);
  right.setMarginStart(dp(6));
  secondary.addView(showVolume,right);
  addHomeAction(homeActions,showPresets);
  retryPresets=homeButton("Повторить загрузку списка пресетов",false);
  addHomeAction(homeActions,retryPresets);
  retryPresets.setVisibility(View.GONE);
  retryPresets.setOnClickListener(v->reloadPresets());
  for(Button action:new Button[]{showSettings,showLevels,showVolume,showPresets})action.setEnabled(false);
  showSettings.setOnClickListener(v->showSettings());
  showLevels.setOnClickListener(v->showLevels());
  showVolume.setOnClickListener(v->openVolume());
  showPresets.setOnClickListener(v->showPresets());

  // These actions appear in the overflow menu and keep their enabled state during I/O.
  save=homeButton("Экспорт текущего BIN",false);
  original=homeButton("Экспорт исходного ZIP",false);
  compareFile=homeButton("Сравнить с текущим снимком",false);
  for(Button action:new Button[]{save,original,compareFile})action.setEnabled(false);
  save.setOnClickListener(v->createFile("application/octet-stream",demo==null?"Kontur_settings.bin":"Kontur_Demo_settings.bin",SAVE));
  original.setOnClickListener(v->{
   demoFileToSave=demo!=null;
   createFile("application/zip",demoFileToSave?"Kontur_Demo_ORIGINAL.zip":"Kontur_ORIGINAL.zip",ORIGINAL);
  });
  compareFile.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
   .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),COMPARE));
  Object retained=getLastNonConfigurationInstance();
  if(retained instanceof LastSession){
   LastSession previous=(LastSession)retained;
   c8Connected=previous.c8Connected;
   writableLayout=previous.writableLayout;
   firmware=previous.firmware;
   deviceSerial=previous.serial;
   settings=previous.settings;presetNames=previous.presets;demo=previous.demo;settingsAddress=previous.address;
   journal.append(previous.journal);
   mixerMemory.putAll(previous.mixerMemory);
   if(demo!=null){DemoDevice local=demo;settingsTarget=meters->local::open;if(c8Connected)c8Target=settingsTarget;}
   else if(settingsAddress!=null){
    InetAddress address=settingsAddress;
    DeviceTarget target=meters->connection(address,meters);
    if(c8Connected)c8Target=target;else settingsTarget=target;
   }
   if(settings!=null){status.setText(demo!=null?demoStatus():c8Connected?"C8 подключён · настройки считаны":"Настройки считаны. Можно менять звук.");setPresetControls(true);}
  }
  try{if(demo!=null){Backup.load(backupFolder(true));original.setEnabled(true);}}catch(IOException ignored){}
  options.setOnClickListener(v->showTools(options));
  refreshHome();
  if(!interruptedWrite.isEmpty()){
   stopWrites("Обнаружена незавершённая запись",new IOException(interruptedWrite));
  }else if(writesBlocked&&demo==null){
   status.setText("Запись заблокирована · проверь настройки в KADSP");
  }
  boolean restorePlayer=retained instanceof LastSession&&state!=null
   ?state.getBoolean("volumeOpen"):startWithPlayer();
  boolean resumePlayer=interruptedWrite.isEmpty()&&(restorePlayer||RemoteWidget.OPEN_REMOTE.equals(getIntent().getAction()));
  Runnable next=()->{if(resumePlayer&&!closing)openVolume();};
  if(firstAppearance())showAppearance(true,next);
  else if(resumePlayer)root.post(next);
 }

 @Override protected void onNewIntent(Intent intent){
  super.onNewIntent(intent);setIntent(intent);
  if(RemoteWidget.OPEN_REMOTE.equals(intent.getAction())&&!closing&&!channelWrite&&!disconnecting){
   if(volumeDialog==null&&(monitor!=null||paScreen!=null))toast("Закрой открытые настройки для перехода к пульту");
   else openVolume();
  }
 }

 private TextView homeLabel(String value,int sp,int color){return FriendlyUi.text(this,value,sp,color);}

 private Button homeButton(String title,boolean primary){return FriendlyUi.button(this,title,primary);}

 private void addHomeAction(LinearLayout parent,Button button){
  LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
  size.topMargin=dp(8);
  parent.addView(button,size);
 }

 private void refreshHome(){
  boolean ready=settings!=null||pa!=null;
  boolean preview=demo!=null||pa!=null&&pa.demo();
  homeTitle.setText(preview?"Демо-режим":ready?"Твой звук":"Подключи Контур");
  firstConnection.setVisibility(ready||preview?View.GONE:View.VISIBLE);
  activePreset.setVisibility(ready?View.VISIBLE:View.GONE);
  homeActions.setVisibility(ready?View.VISIBLE:View.GONE);
  offlineVolume.setVisibility(ready||preview?View.GONE:View.VISIBLE);
  stopConnection.setVisibility(connectingDevice==null?View.GONE:View.VISIBLE);
  read.setText(preview?"Обновить демо":ready?"Обновить настройки":"Подключиться");
  disconnectButton.setVisibility(!preview&&(pa!=null||viewTarget()!=null)?View.VISIBLE:View.GONE);
  disconnectButton.setEnabled(!disconnecting&&(read.isEnabled()||channelWrite));
  FriendlyUi.styleButton(read,!ready);
  demoMode.setText(preview?"Выйти из демо":"Попробовать демо · без процессора");
  if(pa!=null){
   int slot=pa.state.settings[0]&255;
   activePreset.setText(slot>=1&&slot<=pa.state.names.length?"Пресет "+slot+" · "+pa.state.names[slot-1]:"Активные настройки");
  }else if(ready){
   int slot=Protocol.activeSlot(settings);
   String name=slot>=1&&presetNames!=null&&slot<=presetNames.length?presetNames[slot-1]:
    Snapshot.name(settings,2,32);
   activePreset.setText(slot<=0?"Активные настройки":
    "Пресет "+slot+(name==null||name.isEmpty()?"":" · "+name));
  }
  refreshWidget();
 }

 void refreshWidget(){
  if(!RemoteWidget.hasWidgets(this))return;
  if(settings==null&&pa==null){RemoteWidget.publish(this,"Kontur Remote","Нет актуального снимка","Громкость — · Саб —");return;}
  try{
   boolean isPa=pa!=null,isDemo=demo!=null||isPa&&pa.demo();
   Snapshot.Channel[] parsed=isPa?Snapshot.paChannels(pa.state.settings,14+pa.state.outputs):Snapshot.channels(settings);
   String model=isPa?pa.state.model:"Контур "+(c8Connected?"C8":"A8");
   String version=isPa?pa.state.firmware:firmware;
   int slot=isPa?pa.state.settings[0]&255:Protocol.activeSlot(settings);
   int inputs=isPa?14:8;
   String scope,volumeKey;
   if(isPa){
    String key=pa.volumeScope();
    volumeKey=key+"-volume";scope=VolumeHistory.historyScope(volumeKey,true,isDemo);
   }else{
    volumeKey=isDemo?(c8Connected?"demo-c8-volume":"demo-volume"):(c8Connected?"c8":"a8")+"-volume-"+deviceSerial;
    scope=volumeKey;
   }
   SharedPreferences prefs=getSharedPreferences("channel-links",MODE_PRIVATE);
   int mask=prefs.getInt(volumeKey+"-subwoofer",0)&(((1<<parsed.length)-1)^((1<<inputs)-1));
   long[] gains=new long[parsed.length-inputs];for(int i=0;i<gains.length;i++)gains[i]=parsed[i+inputs].gainRaw;
   String key=scope+"-volume-history-"+(isDemo&&!isPa?"demo":version)+"-"+slot;
   int[] offsets=(!isDemo&&!isPa&&deviceSerial==0)?null:
    VolumeHistory.confirmed(prefs.getString(key,null),VolumeHistory.signature(mask,gains));
   String values=offsets==null?"Громкость — · Саб —":String.format(java.util.Locale.getDefault(),"Общая %+.2f дБ · Саб %s",offsets[0]/4.0,mask==0?"нет":String.format(java.util.Locale.getDefault(),"%+.2f дБ",offsets[1]/4.0));
   RemoteWidget.publish(this,model+(isDemo?" · Демо":" · Последние данные"),activePreset.getText().toString(),values);
  }catch(IOException|RuntimeException invalid){RemoteWidget.publish(this,"Kontur Remote","Нет подтверждённых данных","Громкость — · Саб —");}
 }

 private android.content.SharedPreferences recentDevices(){
  return getSharedPreferences("recent-processors",MODE_PRIVATE);
 }

 private void rememberDevice(boolean c8,long serial,InetAddress address){
  if(serial<=0||demo!=null)return;
  android.content.SharedPreferences prefs=recentDevices();
  String key=channelProfile(c8,serial);
  java.util.LinkedHashSet<String> keys=new java.util.LinkedHashSet<>();
  keys.add(key);
  android.content.SharedPreferences.Editor edit=prefs.edit();
  for(String previous:prefs.getString("order","").split(",")){
   if(previous.isEmpty()||keys.contains(previous))continue;
   if(keys.size()<8)keys.add(previous);
   else edit.remove(previous).remove(previous+"-alias");
  }
  edit.putString(key,address.getHostAddress()).putString("order",android.text.TextUtils.join(",",keys)).apply();
 }

 private void showRecentDevice(EditText address){
  android.content.SharedPreferences prefs=recentDevices();
  String[] keys=prefs.getString("order","").split(",");
  String[] labels=new String[keys.length];
  for(int i=0;i<keys.length;i++){
   String id=keys[i].toUpperCase(java.util.Locale.ROOT).replace(":"," №");
   String alias=prefs.getString(keys[i]+"-alias","");
   labels[i]=(alias.isEmpty()?id:alias+" · "+id)+" · "+prefs.getString(keys[i],"");
  }
  new android.app.AlertDialog.Builder(this).setTitle("Недавние процессоры").setItems(labels,(list,i)->{
   String key=keys[i],host=prefs.getString(key,"");
   EditText alias=new EditText(this);
   alias.setSingleLine(true);alias.setHint("Например, моя машина");
   alias.setText(prefs.getString(key+"-alias",""));
   alias.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(48)});
   new android.app.AlertDialog.Builder(this).setTitle("Название на этом телефоне").setMessage(labels[i])
    .setView(alias).setPositiveButton("Выбрать",(detail,which)->{
     prefs.edit().putString(key+"-alias",alias.getText().toString().trim()).apply();
     address.setText(host);
    }).setNegativeButton("Отмена",null).show();
  }).show();
 }

 private void showAddress(){
  LinearLayout form=FriendlyUi.column(this);
  form.setPadding(dp(24),dp(8),dp(24),0);
  form.addView(homeLabel("По умолчанию используется 192.168.1.10. Измени адрес, если он другой у твоего процессора.",14,colors.muted));
  EditText address=new EditText(this);
  address.setSingleLine(true);
  address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
  address.setContentDescription("IP-адрес процессора");
  address.setText(ip);
  form.addView(address);
  if(!recentDevices().getString("order","").isEmpty()){
   Button recent=homeButton("Недавние процессоры",false);
   form.addView(recent);recent.setOnClickListener(v->showRecentDevice(address));
  }
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Адрес процессора")
   .setView(form).setPositiveButton("Готово",null).setNegativeButton("Отмена",null).create();
  dialog.setOnShowListener(v->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
   String next=address.getText().toString().trim();
   try{Ipv4Address.parse(next);}
   catch(IOException error){address.setError("Проверь IP-адрес");return;}
   ip=next;
   getPreferences(MODE_PRIVATE).edit().putString("address",next).apply();
   dialog.dismiss();
  }));
  dialog.show();
 }

 private void createFile(String mime,String name,int request){
  startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
   .setType(mime).putExtra(Intent.EXTRA_TITLE,name),request);
 }

 private <T> void fileJob(FileTask<T> task,FileResult<T> success,FileResult<IOException> failure){
  fileWorker.execute(()->{
   try{
    T result=task.run();
    runOnUiThread(()->{if(!closing)success.accept(result);});
   }catch(IOException|SecurityException error){
    IOException problem=error instanceof IOException?(IOException)error:new IOException("Android не дал доступ к файлу",error);
    runOnUiThread(()->{if(!closing)failure.accept(problem);});
   }
  });
 }

 private void fileError(IOException error){
  Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show();
 }

 private byte[][] readPresets(android.net.Uri uri)throws IOException{
  try(InputStream input=getContentResolver().openInputStream(uri)){
   if(input==null)throw new IOException("Не удалось открыть файл");
   byte[][] records=PresetArchive.read(input);
   for(byte[] record:records)Snapshot.channels(record);
   return records;
  }
 }

 private void saveBytes(android.net.Uri uri, byte[] bytes, Runnable saved){
  fileJob(()->{
   try(OutputStream out=getContentResolver().openOutputStream(uri)){
    if(out==null)throw new IOException("Не удалось открыть файл");
    out.write(bytes);
   }
   return null;
  },result->saved.run(),this::fileError);
 }

 private String externalRemoteKey(){
  String profile=rulesProfile();
  return profile==null||deviceSerial==0xffffffffL?null:"external-remote-"+profile;
 }

 private void externalRemoteChoice(boolean first){
  String key=externalRemoteKey();
  SharedPreferences prefs=getPreferences(MODE_PRIVATE);
  if(key==null||(first&&prefs.contains(key))){
   if(first)offerLinkMigration();
   return;
  }
  android.content.DialogInterface.OnClickListener save=(dialog,button)->{
   if(!key.equals(externalRemoteKey()))return;
   prefs.edit().putBoolean(key,button==android.content.DialogInterface.BUTTON_POSITIVE).apply();
   if(first)offerLinkMigration();
  };
  new android.app.AlertDialog.Builder(this).setTitle("Есть внешний пульт DSP, который переключает пресеты?")
   .setMessage("С пультом после обрыва проверим настройки перед первой командой. Без пульта подключение восстановится быстрее, но смену пресета другим устройством можно пропустить. Ответ можно изменить в «Ещё».")
   .setPositiveButton("Да",save).setNegativeButton("Нет",save).setCancelable(!first).show();
 }

 private void showTools(android.view.View anchor){
  PopupMenu menu=new PopupMenu(this,anchor);
  String[] labels={"Экспорт логов ZIP","Журнал диагностики","Адрес процессора","Оформление",
    "Режим планшета","Полная проверка записи A8/C8","Запускать с плеера","Держать экран включённым на пульте","Перенос связей"};
  for(int i=0;i<labels.length;i++)menu.getMenu().add(0,i,i,labels[i]);
  // Archived logs remain available even if opening a new trace failed.
  menu.getMenu().findItem(2).setEnabled(demo==null);
  menu.getMenu().findItem(3).setEnabled(read.isEnabled());
  menu.getMenu().findItem(4).setCheckable(true).setChecked(tabletMode());
  menu.getMenu().findItem(5).setCheckable(true).setChecked(pa==null&&fullWriteVerification()).setEnabled(pa==null&&!channelWrite);
  menu.getMenu().findItem(6).setCheckable(true).setChecked(startWithPlayer());
  menu.getMenu().findItem(7).setCheckable(true).setChecked(playerStayAwake());
  menu.getMenu().findItem(8).setEnabled(rulesProfile()!=null);
  String remoteKey=externalRemoteKey();
  if(remoteKey!=null)menu.getMenu().add(0,9,9,"Внешний пульт DSP")
    .setCheckable(true).setChecked(getPreferences(MODE_PRIVATE).getBoolean(remoteKey,false));
  menu.setOnMenuItemClickListener(item->{
   switch(item.getItemId()){
    case 9:externalRemoteChoice(false);break;
    case 0:chooseTrace();break;
    case 1:showJournal();break;
    case 2:showAddress();break;
    case 3:showAppearance();break;
    case 4:setTabletMode(!tabletMode());break;
    case 5:
     boolean enabled=!fullWriteVerification();
     getPreferences(MODE_PRIVATE).edit().putBoolean("fullWriteVerification",enabled).apply();
     toast(enabled?"Полная проверка записи включена":"Быстрый режим записи включён");
     break;
    case 6:
     if(!getPreferences(MODE_PRIVATE).edit().putBoolean(START_WITH_PLAYER,!startWithPlayer()).commit())
      toast("Не удалось сохранить экран запуска");
     break;
    case 7:getPreferences(MODE_PRIVATE).edit().putBoolean(PLAYER_STAY_AWAKE,!playerStayAwake()).apply();break;
    case 8:chooseRulesFile();break;
    default:return false;
   }
   return true;
  });
  menu.show();
 }

 private boolean fullWriteVerification(){return getPreferences(MODE_PRIVATE).getBoolean("fullWriteVerification",false);}
 private boolean startWithPlayer(){return getPreferences(MODE_PRIVATE).getBoolean(START_WITH_PLAYER,false);}
 private boolean playerStayAwake(){return getPreferences(MODE_PRIVATE).getBoolean(PLAYER_STAY_AWAKE,false);}

 private boolean tabletMode(){
  return getSharedPreferences(APPEARANCE,MODE_PRIVATE).getBoolean(TABLET_MODE,true);
 }

 private void setTabletMode(boolean enabled){
  getSharedPreferences(APPEARANCE,MODE_PRIVATE).edit().putBoolean(TABLET_MODE,enabled).apply();
  if(homeColumns!=null){layoutHomeColumns();applyHomeAppearance();}
 }

 private LinearLayout homeRoot;
 private ScrollView homeScroll;
 private FrameLayout homeFrame;
 private TextView brand;
 private SeasonDecor homeDecor;
 private final java.util.Set<SeasonDecor> decorations=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<SeasonDecor,Boolean>());

 @Override public FriendlyUi.Colors activePalette(){return colors!=null?colors:selectedPalette();}
 private FriendlyUi.Colors selectedPalette(){
  int mode=getSharedPreferences(APPEARANCE,MODE_PRIVATE).getInt(THEME_MODE,FOLLOW_SYSTEM);
  if(mode==FOLLOW_SYSTEM){
   int night=getApplicationContext().getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK;
   mode=night==Configuration.UI_MODE_NIGHT_YES?2:1;
  }
  return FriendlyUi.palette(mode,SeasonCalendar.current());
 }
 private void applyBars(android.view.Window window){
  if(window==null)return;
  boolean light=!colors.dark;
  int sdk=android.os.Build.VERSION.SDK_INT;
  window.setStatusBarColor(colors.paper);
  window.setNavigationBarColor(light&&sdk<26?0xff10243b:colors.paper);
  View decor=window.getDecorView();
  if(sdk>=30&&window.getInsetsController()!=null){
   int mask=android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|
    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
   window.getInsetsController().setSystemBarsAppearance(light?mask:0,mask);
  }else{
   int mask=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
   if(sdk>=26)mask|=View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
   decor.setSystemUiVisibility((decor.getSystemUiVisibility()&~mask)|(light?mask:0));
  }
 }
 private SeasonDecor addDecor(FrameLayout frame){
  frame.setBackgroundColor(colors.paper);
  if(colors.season<0)return null;
  SeasonDecor layer=new SeasonDecor(this,colors.season);
  frame.addView(layer,0,new FrameLayout.LayoutParams(-1,-1));
  decorations.add(layer);layer.setRunning(foreground);
  return layer;
 }
 private void insetDecor(View content,android.view.WindowInsets insets){
  if(!(content.getParent() instanceof FrameLayout))return;
  View child=((FrameLayout)content.getParent()).getChildAt(0);
  if(!(child instanceof SeasonDecor))return;
  FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)child.getLayoutParams();
  params.setMargins(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
  child.setLayoutParams(params);
 }
 private void setHomeBackground(){
  if(homeDecor!=null){homeDecor.setRunning(false);decorations.remove(homeDecor);homeFrame.removeView(homeDecor);}
  homeDecor=addDecor(homeFrame);
  brand.setCompoundDrawablePadding(dp(5));
  brand.setCompoundDrawables(null,null,colors.season==4?SeasonDecor.hat(this):null,null);
  brand.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);

  homeScroll.requestApplyInsets();
 }
 private void recolorHome(View view,FriendlyUi.Colors old){
  if(view instanceof FriendlyUi.StyledButton){
   FriendlyUi.StyledButton b=(FriendlyUi.StyledButton)view;
   FriendlyUi.styleButton(b,b.primary);
  }else if(view instanceof TextView){
   TextView t=(TextView)view;
   int color=t.getCurrentTextColor();
   t.setTextColor(color==old.muted?colors.muted:color==old.accent?colors.accent:colors.ink);
  }else if(view instanceof android.view.ViewGroup){
   android.view.ViewGroup group=(android.view.ViewGroup)view;
   for(int i=0;i<group.getChildCount();i++)recolorHome(group.getChildAt(i),old);
  }
 }
 // Appearance changes only touch the home views. An existing editor keeps its
 // palette, scroll, pending text and session until it is dismissed.
 private void applyHomeAppearance(){
  if(homeFrame==null||homeColumns==null||closing)return;
  FriendlyUi.Colors next=selectedPalette();
  if(next==colors)return;
  FriendlyUi.Colors old=colors;colors=next;
  setHomeBackground();
  recolorHome(homeRoot,old);
  homeColumns.getChildAt(0).setBackground(FriendlyUi.gradient(this,colors.tint,colors.surface,12,colors.line));
  homeActions.setBackground(FriendlyUi.gradient(this,colors.surface,colors.cardEnd,12,colors.line));
  applyBars(getWindow());
 }
 @Override public void onWindowFocusChanged(boolean focused){
  super.onWindowFocusChanged(focused);
  if(focused&&foreground)applyHomeAppearance();
 }

 private boolean firstAppearance(){
  SharedPreferences prefs=getSharedPreferences(APPEARANCE,MODE_PRIVATE);
  if(prefs.contains(THEME_MODE))return false;
  try{
   android.content.pm.PackageInfo info=getPackageManager().getPackageInfo(getPackageName(),0);
   if(info.firstInstallTime==info.lastUpdateTime)return true;
  }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
  return false;
 }

 private void showAppearance(){showAppearance(false,null);}
 private void showAppearance(boolean first,Runnable after){
  SharedPreferences prefs=getSharedPreferences(APPEARANCE,MODE_PRIVATE);
  int mode=prefs.getInt(THEME_MODE,FOLLOW_SYSTEM);
  int[] modes={FOLLOW_SYSTEM,1,2,0};
  int selected=mode==0?3:mode==1?1:mode==2?2:0;
  android.app.AlertDialog.Builder picker=new android.app.AlertDialog.Builder(this)
   .setTitle(first?"Какую тему включить?":"Оформление")
   .setSingleChoiceItems(new String[]{"По умолчанию · как на телефоне","Светлая","Тёмная",
      SeasonCalendar.label(SeasonCalendar.current())},selected,(dialog,index)->{
    prefs.edit().putInt(THEME_MODE,modes[index]).apply();
    dialog.dismiss();
    applyHomeAppearance();
    if(after!=null)after.run();
   });
  if(first)picker.setCancelable(false);
  else picker.setNegativeButton("Закрыть",null);
  picker.show();
 }

 private String diagnosticReport(){
  return diagnosticHeader()+"\n\n"+journalText();
 }

 private String diagnosticVersion(){
  String version="";
  try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName+" ";}
  catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
  return "Kontur Remote "+version+"· Android "+android.os.Build.VERSION.RELEASE;
 }
 private String diagnosticHeader(){
  return diagnosticVersion()+"\n"
   +(pa!=null?pa.label()+" · "+PaProtocol.describe(pa.state.identity):demo!=null?"Демо":c8Connected?"Контур C8":settingsTarget!=null?"Контур A8":"Подключение не установлено")
   +(pa!=null||firmware.isEmpty()?"":" · HW / выходной протокол "+firmware);
 }

 private void shareDiagnostics(){
  String previous=getPreferences(MODE_PRIVATE).getString(FAILURE_LOG,"");
  Intent report=new Intent(Intent.ACTION_SEND).setType("text/plain")
   .putExtra(Intent.EXTRA_SUBJECT,"Диагностика Kontur Remote")
   .putExtra(Intent.EXTRA_TEXT,writesBlocked&&!previous.isEmpty()?previous:diagnosticReport());
  startActivity(Intent.createChooser(report,"Поделиться диагностикой"));
 }

 private void showJournal(){
  String previous=getPreferences(MODE_PRIVATE).getString(FAILURE_LOG,"");
  String journal=writesBlocked&&!previous.isEmpty()?previous+"\n\nТекущий сеанс\n"+diagnosticReport():diagnosticReport();
  LinearLayout layout=FriendlyUi.column(this);
  android.app.Dialog screen=fullScreen(layout);
  addToolbar(layout,screen,"Журнал диагностики");
  TextView text=homeLabel(journal,12,colors.muted);
  text.setTypeface(android.graphics.Typeface.MONOSPACE);
  text.setTextIsSelectable(true);
  text.setContentDescription("Записи диагностики");
  text.setPadding(dp(18),dp(10),dp(18),dp(10));
  ScrollView scroll=new ScrollView(this);scroll.addView(text);
  layout.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  boolean stacked=getResources().getConfiguration().screenWidthDp<345||getResources().getConfiguration().fontScale>=1.2f;
  LinearLayout actions=new LinearLayout(this);
  actions.setOrientation(stacked?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
  actions.setPadding(dp(16),dp(8),dp(16),dp(12));
  Button copy=homeButton("Копировать",false);
  Button export=homeButton("Сохранить TXT",true);
  copy.setOnClickListener(button->{
   ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
   clipboard.setPrimaryClip(ClipData.newPlainText("Kontur Remote",journal));
   toast("Журнал скопирован");
  });
  export.setOnClickListener(button->{
   logToSave=journal;
   createFile("text/plain","KonturRemote-log.txt",SAVE_LOG);
  });
  if(stacked){
   actions.addView(copy,new LinearLayout.LayoutParams(-1,-2));
   addHomeAction(actions,export);
  }else{
   actions.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
   LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(0,-2,1);
   spacing.setMarginStart(dp(8));
   actions.addView(export,spacing);
  }
  layout.addView(actions);
  showFullScreen(screen);
 }

 private int dp(int size){return FriendlyUi.dp(this,size);}

 @Override public void onConfigurationChanged(android.content.res.Configuration config){
  super.onConfigurationChanged(config);
  if(homeColumns!=null){layoutHomeColumns();applyHomeAppearance();}
 }

 private void layoutHomeColumns(){
  android.content.res.Configuration config=getResources().getConfiguration();
  boolean wide=tabletMode()&&config.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
   &&config.screenWidthDp>=600;
  homeColumns.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
  for(int i=0;i<homeColumns.getChildCount();i++){
   View card=homeColumns.getChildAt(i);
   LinearLayout.LayoutParams size=(LinearLayout.LayoutParams)card.getLayoutParams();
   size.width=wide?0:-1;size.weight=wide?1:0;
   size.setMarginStart(wide&&i>0?dp(12):0);
   card.setLayoutParams(size);
  }
 }

 private LinearLayout homeSection(LinearLayout root,String label){
  LinearLayout section=new LinearLayout(this);
  section.setOrientation(LinearLayout.VERTICAL);
  section.setPadding(dp(16),dp(14),dp(16),dp(16));
  section.setBackground(FriendlyUi.gradient(this,colors.surface,colors.cardEnd,12,colors.line));
  LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
  size.topMargin=dp(14);
  root.addView(section,size);
  if(!label.isEmpty())section.addView(homeLabel(label,20,colors.ink));
  return section;
 }

 @Override protected void onSaveInstanceState(Bundle state){
  super.onSaveInstanceState(state);
  state.putString("rulesTarget",rulesTarget);
  state.putString("logToSave",logToSave);
  state.putByteArray("kapaToSave",kapaToSave);
  state.putByteArray("paExport",paExport);
  state.putInt("restoreSlot",restoreSlot);
  state.putString("backupToSave",backupToSave);
  state.putBoolean("demoFileToSave",demoFileToSave);
  state.putBoolean("volumeOpen",volumeDialog!=null&&volumeDialog.isShowing());
 }
 private synchronized String journalText(){return journal.toString();}
 private synchronized void startTrace(){
  ExchangeTrace previous=exchangeTrace;
  exchangeTrace=null;
  if(previous!=null)previous.close();
  try{
   exchangeTrace=createTrace();
   line(diagnosticVersion()+" · "+new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",Locale.ROOT).format(new Date()));
  }
  catch(IOException error){line("Полный журнал недоступен: "+error.getMessage());}
 }
 private synchronized void clearJournal(){journal.setLength(0);}
 private synchronized void line(String entry){
  String stamp=new SimpleDateFormat("HH:mm:ss.SSS",Locale.getDefault()).format(new Date());
  String record=stamp+"  "+entry+"\n";
  journal.append(record);
  if(exchangeTrace!=null)exchangeTrace.log(record);
  if(journal.length()>JOURNAL_LIMIT){
   int boundary=journal.indexOf("\n",journal.length()-JOURNAL_LIMIT);
   journal.delete(0,boundary<0?journal.length()-JOURNAL_LIMIT:boundary+1);
  }
 }

 private void showSettings(){
  if(pa!=null){sharedPa(false,null,-1);return;}
  if(settings!=null)showSnapshot(settings,"Настройка звука",viewTarget());
 }

 private void openVolume(){
  refreshWidget();
  if(volumeDialog!=null&&volumeDialog.isShowing())return;
  if(pa!=null){sharedPa(true,null,-1);return;}
  if(settings!=null&&viewTarget()!=null){
   showSnapshot(settings,"Пульт",viewTarget(),true);
   return;
  }
  LinearLayout layout=FriendlyUi.column(this);
  android.app.Dialog screen=fullScreen(layout);
  volumeDialog=screen;
  screen.setOnDismissListener(dialog->clearVolume(screen));
  addToolbar(layout,screen,"Пульт");
  ScrollView scroll=new ScrollView(this);
  LinearLayout body=FriendlyUi.column(this);
  body.setPadding(dp(12),0,dp(12),dp(10));
  body.addView(new PlaybackCard(this,false),new LinearLayout.LayoutParams(-1,-2));
  LinearLayout connection=homeSection(body,"Контур");
  volumeStatus=homeLabel("",14,colors.muted);
  connection.addView(volumeStatus);
  volumeConnect=homeButton("Подключиться",true);
  addHomeAction(connection,volumeConnect);
  volumeConnect.setOnClickListener(v->{if(connectingDevice==null)start();else cancelConnection();});
  Button wifi=homeButton("Открыть настройки Wi‑Fi",false);
  addHomeAction(connection,wifi);
  wifi.setOnClickListener(v->{
   try{startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));}
   catch(ActivityNotFoundException error){toast("Открой Wi-Fi в настройках Android");}
  });
  scroll.addView(body);layout.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  updateOfflineVolume();
  showFullScreen(screen);keepPlayerAwake(screen);
 }

 private void updateOfflineVolume(){
  if(volumeConnect==null)return;
  volumeConnect.setText(connectingDevice==null?"Подключиться":"Отменить подключение");
  volumeConnect.setEnabled(!disconnecting);
  volumeStatus.setText(status.getText());
 }

 private void showConnectedVolume(){
  if(volumeConnect==null||volumeDialog==null||!volumeDialog.isShowing())return;
  android.app.Dialog previous=volumeDialog;
  clearVolume(previous);
  previous.dismiss();openVolume();
 }

 private void clearVolume(android.app.Dialog screen){
  if(volumeDialog==screen){volumeDialog=null;volumeConnect=null;volumeStatus=null;}
 }

 private void updateReconnect(){
  updateOfflineVolume();
  if(reconnectPanel==null||reconnectDialog==null||!reconnectDialog.isShowing())return;
  reconnectPanel.showConnectionLost(()->{if(connectingDevice==null)start();else cancelConnection();},
   status.getText().toString(),connectingDevice!=null);
 }

 private void connectionStage(ConnectionAttempt attempt,String stage){
  if(attempt==null||connectingDevice!=attempt)return;
  String message=stage+attempt.networkLabel+attempt.model;
  runOnUiThread(()->{
   if(closing||connectingDevice!=attempt)return;
   status.setText(message);
   updateReconnect();
  });
 }

 private void showReconnectedChannels(){
  if(reconnectPanel==null||reconnectDialog==null||!reconnectDialog.isShowing())return;
  ChannelPanel.Location place=reconnectSerial!=0&&reconnectSerial==deviceSerial&&reconnectC8==c8Connected
   ?reconnectLocation:null;
  android.app.Dialog previous=reconnectDialog;
  reconnectPanel=null;reconnectDialog=null;reconnectLocation=null;
  previous.dismiss();showSnapshot(settings,"Настройка звука",viewTarget(),false,place);
 }

 private void keepPlayerAwake(android.app.Dialog screen){
  if(playerStayAwake()&&screen.getWindow()!=null)
   screen.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
 }

 private android.app.Dialog fullScreen(LinearLayout layout){
  android.app.Dialog screen=new android.app.Dialog(this,colors.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
  layout.setOrientation(LinearLayout.VERTICAL);
  layout.setBackgroundColor(colors.backdrop());
  layout.setOnApplyWindowInsetsListener((view,insets)->{
   insetDecor(view,insets);
   view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
   return insets;
  });
  FrameLayout frame=new FrameLayout(this);
  addDecor(frame);frame.addView(layout);screen.setContentView(frame);
  return screen;
 }

 private void showFullScreen(android.app.Dialog screen){
  screen.show();
  if(screen.getWindow()!=null){
   screen.getWindow().setLayout(-1,-1);
   applyBars(screen.getWindow());
  }
 }

 private void addToolbar(LinearLayout layout,android.app.Dialog screen,String title){
  LinearLayout toolbar=new LinearLayout(this);
  toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
  toolbar.setPadding(dp(16),dp(6),dp(12),dp(6));
  Button close=homeButton("‹ Назад",false);
  close.setContentDescription("Вернуться на главный экран");
  close.setOnClickListener(v->screen.dismiss());
  toolbar.addView(close,new LinearLayout.LayoutParams(-2,dp(48)));
  TextView heading=homeLabel(title,20,colors.ink);
  heading.setGravity(android.view.Gravity.END|android.view.Gravity.CENTER_VERTICAL);
  heading.setPadding(dp(12),0,dp(4),0);
  toolbar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
  layout.addView(toolbar,new LinearLayout.LayoutParams(-1,-2));
 }

 private android.app.Dialog paScreen;
 private static final int SAVE_PA_ASW=55,OPEN_PA_ASW=56;
 private PaProtocol.State importingPa;
 private void openPaAsw(){
  importingPa=pa.state;
  try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),OPEN_PA_ASW);}
  catch(ActivityNotFoundException e){importingPa=null;toast("Нет приложения для выбора файла");}
 }
 private byte[] paExport;
 private void exportPa(byte[] asw,int slot){
  exportAsw(asw,(asw.length==17121?"PA8":"PA6")+(slot==0?"-preset":"-slot-"+slot));
 }
 private void exportAsw(byte[] asw,String base){
  paExport=asw;
  try{createFile("application/octet-stream",base+".asw",SAVE_PA_ASW);}
  catch(ActivityNotFoundException e){paExport=null;toast("Нет приложения для сохранения файла");}
 }

 private PaChannelPanel pa;
 private InetAddress paAddress;
 private void enterPa(PaProtocol.State state,Protocol.Connect link,Protocol.Connect liveLink,PaDemoDevice local){
  settings=null;settingsTarget=null;c8Connected=false;c8Target=null;demo=null;presetNames=null;
  mixerMemory.clear();
  pa=new PaChannelPanel(this,state,local,this::refreshPa,link,liveLink,deviceWorker,this::exportPa,this::openPaAsw,this::line);
  PaChannelPanel session=pa;
  session.slotChanged=(current,lostAck)->refreshPaSession(session,paScreen,current,lostAck);
  session.exportFolder=this::chooseAswFolder;
  session.exportKapa=this::exportKapa;
  session.importArchive=this::pickArchive;
  session.exportBackups=this::showPresetBackups;
  refreshPa();
 }
 private void refreshPaSession(PaChannelPanel session,android.app.Dialog screen,PaProtocol.State snapshot,boolean lostAck){
  if(closing||session!=pa||session.busy)return;
  boolean visible=screen!=null&&screen.isShowing();
  boolean volume=visible&&screen==volumeDialog;
  boolean levels=visible&&screen!=paScreen;
  session.busy=true;session.uncertain=true;reopenRemotePreset=0;
  if(screen!=null)screen.dismiss();
  if(paScreen!=null&&paScreen!=screen)paScreen.dismiss();
  refreshPa();
  String reason=lostAck?"Нет подтверждения записи. Команду не повторяем.":"Проверяем активный пресет PA.";
  status.setText(reason+" Обновляем настройки…");
  deviceWorker.execute(()->{
   if(closing||session!=pa)return;
   try{
    PaProtocol.State actual=snapshot!=null?snapshot:session.refreshActive();
    runOnUiThread(()->{
     if(closing||session!=pa)return;
     session.state=actual;session.busy=false;session.uncertain=false;
     mixerMemory.clear();
     refreshPa();
     String message=reason+" Прочитан пресет "+(actual.settings[0]&255)+".";
     line(message);toast(message);
     if(visible&&foreground){
      if(levels)showLevels();else sharedPa(volume,null,-1);
     }
    });
   }catch(IOException|RuntimeException failure){
    line("PA: обновление не удалось. "+failure.getMessage());
    runOnUiThread(()->{
     if(closing||session!=pa)return;
     session.close();pa=null;setPresetControls(false);allowSessionChoice();refreshHome();
     status.setText(failure instanceof Protocol.ProtectedPresetHint?failure.getMessage():reason+" Не удалось обновить настройки. Подключитесь снова.");
     if(failure instanceof Protocol.ProtectedPresetHint&&!session.demo()&&paAddress!=null)
      protectedInfo(paAddress,session.state.identity,failure.getMessage());
    });
   }
  });
 }
 private void refreshPa(){
  boolean enabled=!pa.busy;
  for(Button b:new Button[]{read,demoMode,showSettings,showVolume,showLevels,showPresets})b.setEnabled(enabled);
  showPresets.setEnabled(enabled&&pa.state.names!=null);
  save.setEnabled(false);compareFile.setEnabled(false);original.setEnabled(false);
  firmwareLabel.setVisibility(View.GONE);retryPresets.setVisibility(View.GONE);
  status.setText(pa.label()+" · HW / выходной протокол "+pa.state.firmware);
  refreshHome();
  if(reopenRemotePreset!=0&&!pa.busy){int expected=reopenRemotePreset;reopenRemotePreset=0;
   if(pa.writable()&&(pa.state.settings[0]&255)==expected)openVolume();
  }
 }
 private void leavePa(Runnable after){
  if(pa.busy)return;
  Runnable leave=()->{exitDemo();after.run();};
  if(pa.dirty)new android.app.AlertDialog.Builder(this).setMessage("Закрыть без сохранения изменений?")
   .setNegativeButton("Отмена",null).setPositiveButton("Да",(d,n)->leave.run()).show();
  else leave.run();
 }
 private void sharedPa(boolean volume,ChannelPanel.Location place,int offset){
  PaChannelPanel session=pa;
  PaProtocol.State state=session.state;
  LinearLayout layout=new LinearLayout(this);
  android.app.Dialog screen=fullScreen(layout);
  String key=session.volumeScope();
  ChannelPanel panel=new ChannelPanel(this,state.settings,Snapshot.paChannels(state.settings,14+state.outputs),
    session.writable()?session::write:null,screen::dismiss,session.demo(),"Настройка звука",mixerMemory,key,tabletMode(),false,state);
  panel.setVolumeScope(key+"-volume",state.firmware);
  if(volume){volumeDialog=screen;panel.setVolumePresets(()->showQuickPresets(screen));panel.openVolume();}
  else panel.restoreLocation(place);
  if(offset>=0)panel.setReturnToLevels(()->{screen.dismiss();if(pa==session)showLevels(offset);});
  if(!session.demo())panel.setDisconnectAction(()->leavePa(screen::dismiss));
  layout.addView(panel,new LinearLayout.LayoutParams(-1,-1));
  screen.setOnKeyListener((dialog,keyCode,event)->keyCode==android.view.KeyEvent.KEYCODE_BACK
   &&event.getAction()==android.view.KeyEvent.ACTION_UP&&panel.backToChannels());
  screen.setOnDismissListener(dialog->{if(paScreen==screen)paScreen=null;session.release();clearVolume(screen);});
  paScreen=screen;
  showFullScreen(screen);
  if(volume)keepPlayerAwake(screen);
  paMeters(screen,panel::showReading);
 }
 private void paMeters(android.app.Dialog screen,MeterUpdates updates){
  PaChannelPanel session=pa;
  View view=screen.getWindow().getDecorView();
  if(session.live!=null&&screen!=paScreen)screen.setOnDismissListener(dialog->session.release());
  view.post(new Runnable(){
   final MeterUiRetry retry=new MeterUiRetry();
   public void run(){
    if(!screen.isShowing()||session!=pa||closing)return;
    PaProtocol.State s=session.state;
    if(!PaProtocol.supportedMeters(s.identity,s.outputs)||s.meters.length==0&&session.live==null){updates.update(null);return;}
    if(session.live!=null){
     if(!foreground||!view.hasWindowFocus()||session.busy||session.uncertain){view.postDelayed(this,350);return;}
     deviceWorker.execute(()->{
      long start=android.os.SystemClock.elapsedRealtime();
      Protocol.MeterReading sample=null;
      boolean skipped=session.busy||session.uncertain||closing||!foreground||session!=pa||session.state!=s||session.live==null;
      if(!skipped)try{
       byte[] meters=session.live.poll(s);
       if(meters.length==0)throw new IOException("Нет доступных показаний PA");
       sample=new Protocol.MeterReading(14+s.outputs);
       java.nio.ByteBuffer data=java.nio.ByteBuffer.wrap(meters);
       for(int i=0;i<sample.levels.length;i++)
        sample.levels[i]=20*Math.log10((data.getInt()&0xffffffffL)/16777216.0)+24.11;
      }catch(PaProtocol.SlotChanged changed){
       session.uncertain=true;
       line(changed.getMessage());
       runOnUiThread(()->refreshPaSession(session,screen,changed.current,false));
       return;
      }catch(IOException error){line("Индикаторы PA: "+error.getMessage());}
      Protocol.MeterReading result=sample;
      long elapsed=android.os.SystemClock.elapsedRealtime()-start;
      view.post(()->{
       if(!screen.isShowing()||session!=pa||closing)return;
       if(!session.busy&&!skipped&&session.state==s)updates.update(result);
       if(skipped){view.postDelayed(this,retry.skippedDelay());return;}
       if(result==null){
        long delay=retry.failedDelay();
        view.postDelayed(this,delay);return;
       }
       view.postDelayed(this,MeterUiRetry.afterSample(elapsed));
      });
     });
     return;
    }
    Protocol.MeterReading sample=new Protocol.MeterReading(14+s.outputs);
    double t=android.os.SystemClock.elapsedRealtime()/350.0;
    for(int i=0;i<sample.levels.length;i++){
     if(session.demo()){
      double signal=-18+9*Math.sin(t+i);
      if(i>=14){
       signal=Double.NEGATIVE_INFINITY;
       for(int j=0;j<14;j++)if(s.routed(j,i))signal=Math.max(signal,sample.levels[j]);
      }
      sample.levels[i]=s.muted(i)?Double.NEGATIVE_INFINITY:signal+s.gainDb(i);
     }else{
      long raw=java.nio.ByteBuffer.wrap(s.meters).getInt(i*4)&0xffffffffL;
      sample.levels[i]=20*Math.log10(raw/16777216.0)+24.11;
     }
    }
    updates.update(sample);
    if(session.demo())view.postDelayed(this,120);
   }
  });
 }

 private void showSnapshot(byte[] snapshot,String title,DeviceTarget target){
  showSnapshot(snapshot,title,target,false);
 }

 private void showSnapshot(byte[] snapshot,String title,DeviceTarget target,boolean volume){
  showSnapshot(snapshot,title,target,volume,null);
 }

 private void showSnapshot(byte[] snapshot,String title,DeviceTarget target,boolean volume,ChannelPanel.Location place){
  showSnapshot(snapshot,title,target,volume,place,-1);
 }

 private void showSnapshot(byte[] snapshot,String title,DeviceTarget target,boolean volume,ChannelPanel.Location place,int levelsPosition){
  try{
   boolean c8=target!=null&&c8Connected;
   Snapshot.Channel[] channels=Snapshot.channels(snapshot);
   LinearLayout layout=new LinearLayout(this);
   android.app.Dialog screen=fullScreen(layout);
   ChannelPanel.Apply apply=null;
   if(canWrite()&&target!=null)apply=(view,before,operation,fast)->{
    // One connection may survive a preset change. Old panels must never enqueue edits.
    if(!screen.isShowing()||before!=settings||target!=viewTarget()){
     view.showNotSent("Настройки изменились. Команда не отправлена. Открой экран заново.");
     return;
    }
    if(c8)applyC8Changes(view,target,before,fast);
    else writeOutput(view,target,before,operation,fast);
   };
   ChannelPanel panel=new ChannelPanel(this,snapshot,channels,apply,screen::dismiss,demo!=null&&target!=null,
    c8?"Каналы C8":title,mixerMemory,
    demo!=null?(c8?"demo-c8":"demo"):deviceSerial==0?"session-"+System.identityHashCode(target):channelProfile(c8,deviceSerial),tabletMode(),c8);
   panel.setVolumeScope(demo!=null?(c8?"demo-c8-volume":"demo-volume"):
    deviceSerial==0?"session-volume-"+System.identityHashCode(target):(c8?"c8":"a8")+"-volume-"+deviceSerial,
    demo!=null?"demo":deviceSerial==0?null:firmware);
   if(volume){panel.setVolumePresets(()->showQuickPresets(screen));panel.openVolume();}
   else panel.restoreLocation(place);
   if(levelsPosition>=0)panel.setReturnToLevels(()->{
    screen.dismiss();if(viewTarget()==target)showLevels(levelsPosition);
   });
   if(volume)volumeDialog=screen;
   screen.setOnKeyListener((dialog,key,event)->key==android.view.KeyEvent.KEYCODE_BACK
    &&event.getAction()==android.view.KeyEvent.ACTION_UP&&panel.backToChannels());
   layout.addView(panel,new LinearLayout.LayoutParams(-1,0,1));
    if(target!=null&&demo==null)panel.setDisconnectAction(()->disconnectDevice(screen,false));
   showFullScreen(screen);
   if(volume)keepPlayerAwake(screen);
   if(target!=null)attachMeters(screen,target,panel::showReading,panel);
  }catch(IOException error){
   Toast.makeText(this,"Не удалось разобрать снимок: "+error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }

 private DeviceTarget viewTarget(){return c8Connected?c8Target:settingsTarget;}

 private void showLevels(){
  showLevels(0);
 }

 private void showLevels(int position){
  DeviceTarget target=viewTarget();
  int count=pa==null?8:14;
  if(pa==null&&(settings==null||target==null))return;
  try{
   Snapshot.Channel[] channels=pa==null?Snapshot.channels(settings):Snapshot.paChannels(pa.state.settings,14+pa.state.outputs);
   LinearLayout layout=new LinearLayout(this);
   android.app.Dialog screen=fullScreen(layout);
   boolean preview=demo!=null||pa!=null&&pa.demo();
   addToolbar(layout,screen,preview?"Уровни · Демо":"Уровни сигнала");
   ScrollView scroll=new ScrollView(this);
   LinearLayout body=new LinearLayout(this);
   body.setOrientation(LinearLayout.VERTICAL);
   body.setPadding(dp(16),0,dp(16),dp(20));
   TextView state=homeLabel("Получение данных…",14,colors.muted);
   body.addView(state);
   LinearLayout inputs=homeSection(body,"Входы");
   LinearLayout outputs=homeSection(body,"Выходы");
   SignalMeter[] bars=new SignalMeter[channels.length];
   for(int i=0;i<bars.length;i++){
    String label=i<count?"IN "+(i+1):"OUT "+(i-count+1);
    if(!channels[i].name.isEmpty())label+=" · "+channels[i].name;
    SignalMeter bar=new SignalMeter(this,label,pa==null&&i>=8&&i<16);
    final int channel=i;
    bar.setContentDescription("Настроить "+label);
    bar.setOnClickListener(v->{
     if(pa==null&&(settings==null||target!=viewTarget()))return;
     int offset=scroll.getScrollY();
     screen.dismiss();
     if(pa!=null){sharedPa(false,new ChannelPanel.Location(channel,14),offset);return;}
     showSnapshot(settings,"Каналы",target,false,new ChannelPanel.Location(channel),offset);
    });
    (i<count?inputs:outputs).addView(bar);
    bars[i]=bar;
   }
   scroll.addView(body);
   layout.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
   showFullScreen(screen);
   MeterUpdates updates=reading->{
    state.setText(reading==null?"Нет свежих показаний":preview?"Тестовый сигнал · RMS, dBu":pa!=null&&pa.live==null?"Снимок уровня · dBu":"Уровень RMS · dBu");
    for(int i=0;i<bars.length;i++)bars[i].update(reading,i);
   };
   if(pa!=null)paMeters(screen,updates);else attachMeters(screen,target,updates);
   scroll.post(()->scroll.scrollTo(0,position));
  }catch(IOException error){
   Toast.makeText(this,"Не удалось открыть индикаторы: "+error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }

 private void attachMeters(android.app.Dialog screen,DeviceTarget target,MeterUpdates updates){
  attachMeters(screen,target,updates,null);
 }

 private void attachMeters(android.app.Dialog screen,DeviceTarget target,MeterUpdates updates,ChannelPanel panel){
  if(monitor!=null)monitor.stop();
   MeterMonitor active=new MeterMonitor(screen,target,updates,panel);
  monitor=active;
  screen.setOnDismissListener(dialog->{
   clearVolume(screen);
   if(reconnectDialog==screen){reconnectDialog=null;reconnectPanel=null;reconnectLocation=null;}
   if(monitor==active)monitor=null;
   active.stop();
  });
 }

 private final class MeterMonitor {
   private final android.app.Dialog screen;
  private volatile ScheduledFuture<?> ticks;
  private final DeviceTarget target;
  private final MeterUpdates updates;
  private final ChannelPanel panel;
   private final boolean simulated;
  private Protocol.MeterSession session;
  // Only resume the last acknowledged state of this monitor's own live connection.
  private byte[] resumeSnapshot;
  private long resumeSerial;
  private String resumeFirmware;
  private boolean resumeC8;
  private volatile boolean paused,stopped;
  private boolean unavailable;
  private int consecutiveFailures;
   private boolean receivedSample;

   MeterMonitor(android.app.Dialog screen,DeviceTarget target,MeterUpdates updates,ChannelPanel panel){
    this.screen=screen;this.target=target;this.updates=updates;
    this.panel=panel;
    simulated=demo!=null;
   schedulePoll(0);
  }

  private void schedulePoll(long delay){
   if(!stopped&&!closing)ticks=deviceWorker.schedule(this::poll,delay,TimeUnit.MILLISECONDS);
  }

  private void poll(){
   if(stopped)return;
   if(paused){schedulePoll(350);return;}
   long started=android.os.SystemClock.elapsedRealtime();
   try{
    Protocol.MeterReading reading;
    if(live==null&&resumeSnapshot!=null&&!paused&&!stopped){
     live=new Protocol.LiveChannels(target.connect(true),MainActivity.this::line,resumeSnapshot,resumeC8,resumeSerial,resumeFirmware);
     liveTarget=target;
     line("Индикаторы: восстановление соединения "+(android.os.SystemClock.elapsedRealtime()-started)+" мс");
    }
    if(live!=null&&liveTarget==target){
     resumeSnapshot=null;
     try{reading=live.poll();}
     catch(IOException failure){
      if(!simulated&&!paused&&!stopped){
       resumeSnapshot=live.confirmedCopy();
       resumeSerial=live.serial();
       resumeFirmware=live.firmware();
       resumeC8=live.isC8();
      }
      throw failure;
     }
    }else{
     if(session==null)session=new Protocol.MeterSession(target.connect(true));
     reading=session.poll();
    }
    unavailable=false;
    consecutiveFailures=0;
     receivedSample=true;
    publish(reading);
    long elapsed=android.os.SystemClock.elapsedRealtime()-started;
    schedulePoll(simulated?Math.max(0,350-elapsed):MeterUiRetry.afterSample(elapsed));
   }catch(IOException|RuntimeException error){
    if(liveTarget==target)closeLive();
    disconnect();
    if(!simulated)line("Индикаторы: "+error.getClass().getSimpleName()+": "+error.getMessage());
    if(consecutiveFailures<3)consecutiveFailures++;
    schedulePoll(consecutiveFailures>=3?2000:receivedSample?700:1800);
    if(!unavailable){
     unavailable=true;
     publish(null);
    }
   }
  }

  private void publish(Protocol.MeterReading reading){
   runOnUiThread(()->{
    if(!closing&&!stopped&&!paused&&monitor==this)updates.update(reading);
   });
  }

  private void disconnect(){
   if(session!=null){try{session.close();}catch(IOException ignored){}session=null;}
  }

  void pause(){
   paused=true;
   if(!stopped)deviceWorker.execute(()->{disconnect();unavailable=false;});
  }

  void runWrite(Runnable action){
   paused=true;
   deviceWorker.execute(()->{
    resumeSnapshot=null;
    disconnect();
    unavailable=false;
    action.run();
   });
  }

  void resume(){if(!stopped)paused=false;}

  void stop(){
   if(stopped)return;
   stopped=true;
   ScheduledFuture<?> scheduled=ticks;
   if(scheduled!=null)scheduled.cancel(false);
   deviceWorker.execute(this::disconnect);
  }
 }

 private void disconnectDevice(android.app.Dialog screen,boolean lost){
  disconnectDevice(screen,lost,null);
 }

 private void disconnectDevice(android.app.Dialog screen,boolean lost,ChannelPanel panel){
  if(closing||disconnecting||demo!=null||viewTarget()==null)return;
  boolean keepVolume=screen!=null&&screen==volumeDialog;
  boolean keepChannels=lost&&!keepVolume&&screen!=null&&panel!=null;
  disconnecting=true;
  if(keepChannels){
   reconnectDialog=screen;reconnectPanel=panel;reconnectSerial=deviceSerial;reconnectC8=c8Connected;
   reconnectLocation=panel.location();
   panel.showConnectionLost(()->{}, "Связь потеряна · восстанавливаем соединение…",false);
  }else if(screen!=null){clearVolume(screen);screen.dismiss();}
  if(monitor!=null){monitor.stop();monitor=null;}
  setPresetControls(false);
  status.setText(lost?"Связь с процессором потеряна…":"Завершаем соединение…");
  deviceWorker.execute(()->{
   closeLive();
   legacyTarget=null;
   runOnUiThread(()->{
    if(closing)return;
    disconnecting=false;channelWrite=false;
    settings=null;settingsTarget=null;c8Target=null;c8Connected=false;presetNames=null;firmware="";
    setPresetControls(false);allowSessionChoice();
    String message=lost?"Связь с процессором потеряна.":"Соединение с процессором закрыто.";
    status.setText(writeUnconfirmed?message+" Последняя запись не подтверждена.":message);
    if(keepVolume)openVolume();
    if(lost&&(keepVolume||reconnectDialog!=null&&reconnectDialog.isShowing()))start(false);
   });
  });
 }

 private void writeOutput(ChannelPanel panel,DeviceTarget target,byte[] before,ChannelPanel.Operation operation,ChannelPanel.FastEdit fast){
   if(!canWrite()||channelWrite||disconnecting||target!=viewTarget()){panel.showWriteRejected();return;}
  boolean c8=target==c8Target;
  boolean verify=demo==null&&fullWriteVerification();
  boolean preview=demo!=null;
  String remoteKey=externalRemoteKey();
  boolean hasRemote=remoteKey!=null&&getPreferences(MODE_PRIVATE).getBoolean(remoteKey,false);
  long serial=deviceSerial,requestedAt=android.os.SystemClock.elapsedRealtime();
  String expectedFirmware=firmware;
  channelWrite=true;
   writeUnconfirmed=true;
  setPresetControls(false);
  status.setText("Запись параметра…");
  MeterMonitor active=monitor;
  Runnable work=()->{
   boolean markedC8=false,unknownResult=false;
   try{
    if(channelWriteCancelled(target))throw new IOException("Команда не отправлена · сеанс завершён");
    long queued=android.os.SystemClock.elapsedRealtime()-requestedAt;
    line("Запись параметра: ожидание в очереди "+queued+" мс");
    boolean splitCheck=!preview&&!verify&&hasRemote&&legacyTarget==target
      &&(live==null||liveTarget!=target||live.reopened());
    if(splitCheck){
     closeLive();
     byte[] observed=Protocol.readSplitRecovery(target.connect(false),this::line,c8,serial,expectedFirmware);
     if(!Arrays.equals(before,observed)){
      displayRecovered(panel,target,active,before,observed,false);
      return;
     }
     if(channelWriteCancelled(target))throw new IOException("Сеанс завершён до отправки");
    }
    if(!preview&&!verify&&(live==null||liveTarget!=target)){
     closeLive();
     line("Быстрая запись: восстановление соединения");
     long started=android.os.SystemClock.elapsedRealtime();
     live=new Protocol.LiveChannels(target.connect(false),this::line,before,c8,serial,expectedFirmware);
     line("Запись параметра: соединение и идентификация "+(android.os.SystemClock.elapsedRealtime()-started)+" мс");
     liveTarget=target;
     if(splitCheck)live.splitChecked();
    }
    Protocol.LiveChannels session=preferredSession(target,c8);
    if(channelWriteCancelled(target))throw new IOException("Команда не отправлена · сеанс завершён");
    if(session==null){
      if(c8){
       beginDeviceWrite("Запись параметра C8");
       markedC8=true;
       byte[] result=Protocol.applyC8Changes(target.connect(false),before,fast::prepare,backupFolder(false),
        this::line,()->channelWriteCancelled(target),serial,expectedFirmware);
       finishChannelWrite(panel,result,active);
       return;
      }
      if(operation==null)throw new IOException("Для связанных каналов нужно постоянное соединение с процессором. Обнови настройки.");
      Protocol.ChannelChanges edits=new Protocol.ChannelChanges(before);
      fast.prepare(edits);
      if(!preview||edits.isBatch()){
       Protocol.ReadSnapshot observed=Protocol.downloadForDisplay(target.connect(false),this::line);
       if(!preview)requireChannelIdentity(c8,serial,expectedFirmware,observed.c8,observed.serial,observed.firmware);
       if(!Arrays.equals(before,observed.data))throw new IOException("Настройки изменились. Считай их повторно.");
       if(edits.isBatch())Protocol.backupPreset(observed.data,"active",backupFolder(preview),this::line);
      }
      if(channelWriteCancelled(target))throw new IOException("Запись отменена");
      Protocol.Connect connect=target.connect(false);
      beginDeviceWrite("Запись параметра A8");
      Protocol.Connect checked=Protocol.guardOpen(connect,()->channelWriteCancelled(target),"Запись отменена");
      finishChannelWrite(panel,operation.write(preview?checked:Protocol.forDevice(checked,c8,serial,expectedFirmware),this::line),active);
     return;
    }
    if(!preview)requireChannelIdentity(c8,serial,expectedFirmware,session.isC8(),session.serial(),session.firmware());
    if(!verify&&hasRemote){
     byte[] observed=session.checkReopened(true,this::line);
     if(observed!=null){
      displayRecovered(panel,target,active,before,observed,false);
      return;
     }
    }
    byte[] fresh=session.snapshot();
    if(!Arrays.equals(before,fresh))throw new IOException("Настройки изменились перед записью");
    Protocol.ChannelChanges edits=session.edit();
    fast.prepare(edits);
    if(verify)session.verifySnapshot(this::line);
    if(edits.isBatch()||edits.rewritesBlock()){
     long backupStart=System.nanoTime();
     try{Protocol.backupPreset(fresh,"active",backupFolder(demo!=null),this::line);}
     finally{line("Копия ASW до отправки: "+(System.nanoTime()-backupStart)/1000000+" мс");}
    }
    beginDeviceWrite("Запись параметра "+(c8?"C8":"A8"));
    long sentAt=android.os.SystemClock.elapsedRealtime();
    line("Запись параметра: до отправки "+(sentAt-requestedAt)+" мс");
    byte[] result;
    try{result=session.apply(edits,()->channelWriteCancelled(target));}
    catch(IOException failure){unknownResult=session.payloadAttempted();throw failure;}
    finally{line(session.timing());}
    line("Запись параметра: до подтверждения "+(android.os.SystemClock.elapsedRealtime()-sentAt)+" мс");
    if(verify)result=session.verifySnapshot(this::line);
    finishChannelWrite(panel,result,active,verify);
   }catch(IOException|RuntimeException error){
    if(localChannelFailure(error,panel,target,active,markedC8))return;
    closeLive();
    line("Запись параметра: "+error.getMessage());
    if(!preview&&!verify&&unknownResult&&!channelWriteCancelled(target)){
     try{
      byte[] observed;
      if(legacyTarget==target){
       observed=Protocol.readSplitRecovery(target.connect(false),this::line,c8,serial,expectedFirmware);
      }else{
       Protocol.LiveChannels reopened=new Protocol.LiveChannels(
        target.connect(false),this::line,before,c8,serial,expectedFirmware);
       live=reopened;liveTarget=target;
       reopened.checkReopened(true,this::line);
       observed=reopened.snapshot();
      }
      try{completeDeviceWrite();}catch(IOException local){line(local.getMessage());}
      displayRecovered(panel,target,active,before,observed,true);
      return;
     }catch(IOException recovery){closeLive();line("Не удалось прочитать состояние DSP: "+recovery.getMessage());}
    }
    if(verify&&error instanceof Protocol.C8WriteFailure&&recoverC8(panel,target,active,(Protocol.C8WriteFailure)error))return;
    runOnUiThread(()->{
     if(closing)return;
     channelWrite=false;
     if(disconnecting||target!=viewTarget())return;
     channelError(panel,error);
    });
   }
  };
  if(active!=null)active.runWrite(work);
  else deviceWorker.execute(work);
 }

 private void displayRecovered(ChannelPanel panel,DeviceTarget target,MeterMonitor active,
                               byte[] before,byte[] observed,boolean sent){
  boolean switched=Protocol.activeSlot(before)!=Protocol.activeSlot(observed);
  String message=(switched?"Сменился пресет. ":"Настройки обновлены. ")+
   (sent?"Подтверждение потеряно. Команду не повторяли.":"Команда не отправлена.");
  line(message);
  runOnUiThread(()->{
   if(closing)return;
   channelWrite=false;
   if(disconnecting||target!=viewTarget())return;
   writeUnconfirmed=false;
   if(switched)mixerMemory.clear();
   settings=observed;
   try{
    panel.showRecovered(observed,null,message);
    status.setText(message);toast(message);setPresetControls(true);
    if(foreground&&active!=null)active.resume();
   }catch(IOException invalid){channelError(panel,invalid);}
  });
 }

 private boolean localChannelFailure(Exception error,ChannelPanel panel,DeviceTarget target,MeterMonitor active,boolean marked){
  if(!(error instanceof LocalWriteFailure||error instanceof Protocol.BackupFailure))return false;
  if(marked){
   try{completeDeviceWrite();}catch(IOException failure){line(failure.getMessage());}
  }
  line(error.getMessage());
  runOnUiThread(()->{
   if(closing)return;
   channelWrite=false;writeUnconfirmed=false;
   if(disconnecting||target!=viewTarget())return;
   panel.showNotSent(error.getMessage());
   status.setText(error.getMessage());setPresetControls(true);
   if(foreground&&active!=null)active.resume();
  });
  return true;
 }
 private void applyC8Changes(ChannelPanel panel,DeviceTarget target,byte[] before,ChannelPanel.FastEdit fast){
   if(demo!=null||!fullWriteVerification()){
    writeOutput(panel,target,before,null,fast);
    return;
   }
   long serial=deviceSerial;
   String expectedFirmware=firmware;
   runC8Write(panel,target,()->Protocol.applyC8Changes(target.connect(false),before,fast::prepare,
    backupFolder(false),this::line,()->channelWriteCancelled(target),serial,expectedFirmware));
 }

 private interface C8Write {byte[] run()throws IOException;}
 private void runC8Write(ChannelPanel panel,DeviceTarget target,C8Write operation){
   if(!canWrite()||channelWrite||disconnecting||target!=c8Target){panel.showWriteRejected();return;}
  channelWrite=true;
   writeUnconfirmed=true;
   setPresetControls(false);
  MeterMonitor active=monitor;
  Runnable work=()->{
   boolean started=false;
   try{
    if(channelWriteCancelled(target))throw new IOException("Команда не отправлена · сеанс завершён");
    if(liveTarget==target)closeLive();
    beginDeviceWrite("Запись параметра C8");
    started=true;
    byte[] result=operation.run();
    finishChannelWrite(panel,result,active);
   }catch(IOException|RuntimeException error){
    closeLive();
    line("Запись C8: "+error.getMessage());
    if(localChannelFailure(error,panel,target,active,started))return;
    if(!started&&(disconnecting||closing)){
     line("Команда C8 не отправлялась: сеанс уже закрывается");
     return;
    }
    if(error instanceof Protocol.C8WriteFailure&&recoverC8(panel,target,active,(Protocol.C8WriteFailure)error))return;
    runOnUiThread(()->{
     channelWrite=false;
     if(!closing&&!disconnecting&&target==viewTarget())channelError(panel,error);
    });
   }
  };
  if(active!=null)active.runWrite(work);else deviceWorker.execute(work);
 }

 private boolean recoverC8(ChannelPanel panel,DeviceTarget target,MeterMonitor active,Protocol.C8WriteFailure failure){
  if(cancelWrite())return false;
  runOnUiThread(()->{
   if(!closing&&!disconnecting){
    status.setText("Восстанавливаем связь…");
    panel.showReconnecting();
   }
  });
  try{
   Protocol.C8Recovery recovery;
   try{
    recovery=Protocol.recoverC8(target.connect(false),failure,true,this::line,this::cancelWrite);
   }catch(Protocol.C8WriteFailure interruptedAgain){
    line("C8: повтор прервался; перечитываем настройки без отправки команд");
    recovery=Protocol.recoverC8(target.connect(false),interruptedAgain,false,this::line,this::cancelWrite);
   }
   if(recovery.complete){
    finishChannelWrite(panel,recovery.observed,active);
    return true;
   }
   completeDeviceWrite();
   Protocol.C8Recovery result=recovery;
   runOnUiThread(()->{
    if(closing)return;
    writeUnconfirmed=false;
    try{
     if(disconnecting)return;
     settings=result.observed;
     ChannelPanel.FastEdit retry=result.remaining==null?null:edits->((Protocol.ChannelChanges)edits).reuse(result.remaining);
     String message=retry==null?"Считаны текущие настройки. Проверь значения перед новой правкой."
      :"Считаны текущие настройки. Оставшиеся изменения можно отправить повторно.";
     panel.showRecovered(result.observed,retry,message);
     status.setText(message);
     setPresetControls(true);
    }catch(IOException error){
     channelError(panel,error);
    }finally{
     channelWrite=false;
     if(foreground&&active!=null)active.resume();
    }
   });
   return true;
  }catch(IOException|RuntimeException error){
   failure.addSuppressed(error);
   line("C8: восстановить связь не удалось: "+error.getMessage());
   return false;
  }
 }

 private void finishChannelWrite(ChannelPanel panel,byte[] result,MeterMonitor active)throws IOException{
  finishChannelWrite(panel,result,active,true);
 }

 private void finishChannelWrite(ChannelPanel panel,byte[] result,MeterMonitor active,boolean verified)throws IOException{
  line(verified?"Запись подтверждена обратным чтением":"Процессор подтвердил приём команды (ACK)");
  String warning=null;
  try{completeDeviceWrite();}
  catch(IOException storage){
   warning="DSP подтвердил команду. Телефон не сохранил отметку. Не повторяйте команду.";
   line(warning);
  }
  final String localWarning=warning;
  runOnUiThread(()->{
   if(closing)return;
    writeUnconfirmed=false;
   try{
     if(disconnecting)return;
    panel.showResult(result,verified);
    settings=result;
    if(localWarning!=null){status.setText(localWarning);toast(localWarning);}
    else status.setText(verified?"Готово · изменение проверено":"Готово · команда принята");
    setPresetControls(true);
   }catch(IOException error){
    channelError(panel,error);
   }finally{
    channelWrite=false;
    if(foreground&&active!=null)active.resume();
   }
  });
 }

 private void closeLive(){
  if(live!=null){try{live.close();}catch(IOException ignored){}}
  live=null;liveTarget=null;
 }

 private Protocol.LiveChannels preferredSession(DeviceTarget target)throws IOException{return preferredSession(target,demo!=null&&c8Connected);}
 private Protocol.LiveChannels preferredSession(DeviceTarget target,boolean allowC8)throws Protocol.PaDetected,Protocol.ProtectedPresetHint{
  if(live!=null&&liveTarget==target)return live;
  closeLive();
  if(legacyTarget==target)return null;
  try{
   live=new Protocol.LiveChannels(target.connect(false),this::line,allowC8);
   liveTarget=target;
   return live;
  }catch(Protocol.PaDetected|Protocol.ProtectedPresetHint pa){
   throw pa;
  }catch(IOException error){
   closeLive();
   legacyTarget=target;
   line("Совместимый обмен: "+error.getMessage());
   return null;
  }
 }

 private byte[] readChannels(DeviceTarget target)throws IOException{
  Protocol.LiveChannels session=preferredSession(target);
  return session!=null?session.snapshot():Protocol.download(target.connect(false),this::line);
 }

 private String[] readChannelPresetNames(DeviceTarget target)throws IOException{
  if(live!=null&&liveTarget==target){
   try{return live.presets(this::line);}
   catch(IOException error){closeLive();line("Список пресетов по отдельному соединению: "+error.getMessage());}
  }
  return Protocol.presets(target.connect(false),this::line);
 }

 private Protocol.Connect exclusiveConnection(DeviceTarget target)throws IOException{
  if(closing||disconnecting||target!=viewTarget())throw new IOException("Сеанс завершён");
  closeLive();
  Protocol.Connect connect=target.connect(false);
  Protocol.Connect checked=Protocol.guardOpen(connect,()->closing||disconnecting||target!=viewTarget(),"Сеанс завершён");
  return demo==null?Protocol.forDevice(checked,c8Connected,deviceSerial,firmware):checked;
 }

 private void channelError(ChannelPanel panel,Exception error){
  panel.showFailure(error.getMessage());
  stopWrites("Ошибка записи параметра",error);
 }

 private boolean canWrite(){return demo!=null||writableLayout&&!writesBlocked;}
 private boolean cancelWrite(){return closing||disconnecting||!canWrite();}
 private boolean channelWriteCancelled(DeviceTarget target){return cancelWrite()||target!=viewTarget();}

 private static void requireChannelIdentity(boolean c8,long serial,String version,boolean actualC8,long actualSerial,String actualVersion)throws IOException{
  if(c8!=actualC8||serial!=actualSerial||!version.equals(actualVersion))
   throw new IOException("Подключён другой процессор или изменилась прошивка. Подключись снова.");
 }

 // Store this on the device worker before transmission so a killed process
 // cannot make an uncertain write look like a fresh session on restart.
 private static final class LocalWriteFailure extends IOException{
  LocalWriteFailure(String message,Throwable cause){super(message+". Команда не отправлена. Проверьте память телефона.",cause);}
 }
 private void beginDeviceWrite(String operation)throws IOException{
  if(cancelWrite())throw new IOException("Сеанс записи завершён");
  if(demo!=null)return;
  String destination=settingsAddress==null?"": " · "+settingsAddress.getHostAddress();
  long start=System.nanoTime();
  boolean saved=getPreferences(MODE_PRIVATE).edit().putString(PENDING_WRITE,operation+destination).commit();
  line("Сохранение отметки до команды: "+(System.nanoTime()-start)/1000000+" мс");
  if(!saved)throw new LocalWriteFailure("Не удалось сохранить отметку о начале записи",null);
 }

 private void completeDeviceWrite()throws IOException{
  if(demo!=null)return;
  long start=System.nanoTime();
  boolean saved=getPreferences(MODE_PRIVATE).edit().remove(PENDING_WRITE).commit();
  line("Сохранение отметки после ответа: "+(System.nanoTime()-start)/1000000+" мс");
  if(!saved)throw new IOException("Не удалось сохранить подтверждение записи");
 }

 private void stopWrites(String operation,Exception error){
  if(monitor!=null){monitor.stop();monitor=null;}
  deviceWorker.execute(this::closeLive);
  settings=null;
  presetNames=null;
  setPresetControls(false);
  allowSessionChoice();
  if(demo!=null){
   status.setText("Демо: действие прервано. Обнови настройки демо.");
   return;
  }
  writesBlocked=true;
  writeUnconfirmed=true;
  line("Защита записи: "+operation+" · "+error.getMessage());
  String report=diagnosticReport();
  SharedPreferences.Editor state=getPreferences(MODE_PRIVATE).edit()
   .putBoolean(WRITE_BLOCKED,true).putString(FAILURE_LOG,report).remove(PENDING_WRITE);
  boolean recoverable=error instanceof Protocol.WriteNotSent;
  if(recoverable){
   Protocol.WriteNotSent interrupted=(Protocol.WriteNotSent)error;
   state.putString(C8_RECONNECT_CHECK,reconnectKey(interrupted.serial,interrupted.firmware,interrupted.expected));
  }else state.remove(C8_RECONNECT_CHECK);
  state.apply();
  String message=error instanceof Protocol.ProtectedPresetHint?error.getMessage():recoverable?"Последняя команда не отправлена. Подключись снова, чтобы обновить настройки и восстановить управление."
   :"Запись в этом сеансе остановлена. Подключись снова, чтобы считать текущее состояние процессора.";
  status.setText(message);
  new android.app.AlertDialog.Builder(this).setTitle("Операция остановлена")
   .setMessage(operation+". "+message+" Диагностика сохранена в журнале.")
   .setNeutralButton("Поделиться текстом диагностики",(dialog,which)->shareDiagnostics())
   .setPositiveButton("Понятно",null).show();
 }

 private static String reconnectKey(long serial,String firmware,byte[] settings){
  return serial+":"+firmware+":"+android.util.Base64.encodeToString(settings,android.util.Base64.NO_WRAP);
 }

 private void restoreWritesAfterReconnect(Protocol.ReadSnapshot observed)throws IOException{
  if(!writesBlocked)return;
  SharedPreferences preferences=getPreferences(MODE_PRIVATE);
  String expected=preferences.getString(C8_RECONNECT_CHECK,"");
  if(!expected.isEmpty()){
   boolean matches=observed.c8&&expected.equals(reconnectKey(observed.serial,observed.firmware,observed.data));
   line(matches?"Переподключение C8: снимок совпал с состоянием до неотправленной команды"
    :"Переподключение: считано текущее состояние, оно отличается от ожидавшегося до сбоя");
  }
  if(!preferences.edit().remove(C8_RECONNECT_CHECK).remove(WRITE_BLOCKED).remove(PENDING_WRITE).commit())
   throw new IOException("Не удалось сохранить состояние нового сеанса");
  writesBlocked=false;
  line("Запись восстановлена после ручного подключения: текущие настройки считаны, карта адресов подтверждена");
 }

 private void showQuickPresets(android.app.Dialog screen){
  if(!screen.isShowing()||channelWrite||disconnecting)return;
  final PaChannelPanel currentPA=pa;
  final PaProtocol.State paBefore=currentPA==null?null:currentPA.state;
  final byte[] before=settings;
  final DeviceTarget target=viewTarget();
  String[] names=currentPA==null?presetNames:currentPA.state.names;
  if(names==null){toast("Список пресетов ещё не загружен");return;}
  int active=currentPA==null?Protocol.activeSlot(before):paBefore.settings[0]&255;
  String scope=currentPA!=null?(currentPA.demo()?"demo-":"")+paBefore.model+"-"+paBefore.serial:
   demo!=null?(c8Connected?"demo-c8":"demo-a8"):(c8Connected?"C8-":"A8-")+(deviceSerial==0?"session-"+System.identityHashCode(target):Long.toString(deviceSerial));
  SharedPreferences prefs=getSharedPreferences("favorite-presets",MODE_PRIVATE);
  java.util.BitSet favorites=new java.util.BitSet();
  java.util.Set<String> saved=prefs.getStringSet(scope+"-slots",null);
  if(saved==null)favorites=java.util.BitSet.valueOf(new long[]{FavoritePresets.valid(prefs.getInt(scope,0),names.length)});
  else for(int i=0;i<names.length;i++)if(saved.contains(Integer.toString(i+1)))favorites.set(i);
  java.util.List<Integer> choices=new java.util.ArrayList<>();
  for(int i=0;i<names.length;i++)if(favorites.isEmpty()||favorites.get(i))choices.add(i+1);
  final java.util.BitSet selectedSlots=favorites;
  String[] labels=new String[choices.size()+2];
  for(int n=0;n<choices.size();n++){int slot=choices.get(n);labels[n]=slot+" · "+names[slot-1]+(slot==active?" ✓":"");}
  labels[choices.size()]="Настроить избранное…";labels[choices.size()+1]="Все пресеты…";
  new android.app.AlertDialog.Builder(this).setTitle(selectedSlots.isEmpty()?"Быстрые пресеты":"Избранные пресеты").setItems(labels,(d,n)->{
   if(n==choices.size()){
    String[] titles=new String[names.length];boolean[] checked=new boolean[names.length];
    for(int i=0;i<names.length;i++){titles[i]=(i+1)+" · "+names[i];checked[i]=selectedSlots.get(i);}
    new android.app.AlertDialog.Builder(this).setTitle("Избранное на этом телефоне").setMultiChoiceItems(titles,checked,(dialog,i,value)->checked[i]=value)
     .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(dialog,i)->{java.util.Set<String> selected=new java.util.HashSet<>();
      for(int j=0;j<checked.length;j++)if(checked[j])selected.add(Integer.toString(j+1));
      if(checked.length<=10){
       int bits=0;
       for(int j=0;j<checked.length;j++)if(checked[j])bits|=1<<j;
       prefs.edit().putInt(scope,bits).remove(scope+"-slots").apply();
      }else prefs.edit().putStringSet(scope+"-slots",selected).apply();if(screen.isShowing())showQuickPresets(screen);}).show();return;
   }
   if(n==choices.size()+1){screen.dismiss();showPresets();return;}
   int slot=choices.get(n);if(slot==active)return;
   if(currentPA!=null?!currentPA.canSwitchRemotePreset():!canWrite()){toast("Для этого профиля доступен только просмотр пресетов");return;}
   new android.app.AlertDialog.Builder(this).setTitle("Активировать пресет "+slot+"?")
    .setMessage("Несохранённые изменения могут быть потеряны.")
    .setNegativeButton("Отмена",null).setPositiveButton("Активировать",(dialog,i)->{
     if(!screen.isShowing()||channelWrite||disconnecting||pa!=currentPA||(currentPA==null?(settings!=before||target!=viewTarget()||!canWrite()):(currentPA.state!=paBefore||!currentPA.canSwitchRemotePreset()))){toast("Состояние изменилось. Выбери пресет снова.");return;}
     screen.dismiss();reopenRemotePreset=slot;
     if(currentPA!=null)currentPA.switchRemotePreset(slot);else switchPreset(slot);
    }).show();
  }).setNegativeButton("Закрыть",null).show();
 }

 private void showPresets(){
  if(pa!=null){
   if(pa.writable())pa.menu();
   else showPresetNamesOnly(pa.state.names,pa.state.settings[0]&255);
   return;
  }
  if(presetNames==null||settings==null||viewTarget()==null)return;
  if(!canWrite()){showPresetNamesOnly(presetNames,Protocol.activeSlot(settings));return;}
  String[] slots=new String[presetNames.length];
  int active=Protocol.activeSlot(settings);
  for(int i=0;i<slots.length;i++){
   String name=presetNames[i];
   slots[i]=(i+1)+" · "+(name==null||name.isEmpty()?"Без имени":name)+(i+1==active?" · Активен":"");
  }
  DeviceTarget owner=viewTarget();
  byte[] before=settings;
  String[] names=presetNames;
  boolean c8=c8Connected;
  String[] menuRows=new String[slots.length+1];
  menuRows[0]="Экспорт";
  System.arraycopy(slots,0,menuRows,1,slots.length);
  android.app.AlertDialog.Builder list=new android.app.AlertDialog.Builder(this)
   .setTitle(demo!=null?"Пресеты · Демо":c8?"Пресеты C8":"Пресеты процессора")
   .setItems(menuRows,(dialog,row)->{
    if(owner!=viewTarget()||before!=settings||names!=presetNames)return;
    if(row==0){
     new android.app.AlertDialog.Builder(this).setTitle("Экспорт всех ячеек")
      .setItems(new String[]{"Один файл KAPA","Отдельные ASW в папку"},(d,i)->{
       if(owner!=viewTarget()||before!=settings||names!=presetNames)return;
       if(i==0)exportKapa();else chooseAswFolder();
      }).setNegativeButton("Отмена",null).show();
     return;
    }
    int index=row-1;
    int slot=index+1;
    boolean available=slot>=2&&slot!=active;
    PresetDialogs menu=new PresetDialogs(this,slot);
    PresetDialogs.Save save=(title,skip,failed)->storeClassicSlot(owner,before,names,slot,title,false,skip,failed);
    PresetDialogs.Save rename=(title,skip,failed)->storeClassicSlot(owner,before,names,slot,title,true,skip,failed);
    menu.show(slots[index],slot==active?null:()->confirmActivation(slot),()->saveStoredSlot(slot),
     available?()->menu.edit(names[index],false,demo!=null,null,save):null,
     available&&!c8?()->pickPresetFile(slot):null,
     available?()->menu.edit(names[index],true,demo!=null,null,rename):c8?null:()->showPresetRename(slot),
     slot==active?this::saveCurrentAsw:null,slot==active&&!c8?()->pickPresetFile(0):null,this::showPresetBackups);
   });
  list.setPositiveButton("Импорт",(dialog,which)->pickArchive());
  list.setNegativeButton("Закрыть",null).show();
 }

 private void showPresetNamesOnly(String[] names,int active){
  String[] slots=new String[names.length];
  for(int n=0;n<slots.length;n++)slots[n]=(n+1)+" · "+(names[n]==null||names[n].isEmpty()?"Без имени":names[n])+(active==n+1?" · Активен":"");
  new android.app.AlertDialog.Builder(this).setTitle("Пресеты · только просмотр").setItems(slots,null)
   .setPositiveButton("Закрыть",null).show();
 }

 private ArchiveSession selectingArchive;

 private void pickArchive(){
  selectingArchive=new ArchiveSession();
  try{
   startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).setType("*/*"),OPEN_KAPA_BATCH);
  }catch(ActivityNotFoundException failure){selectingArchive=null;toast("Нет приложения для выбора файлов");}
 }

 private final class ArchiveSession {
  final PaChannelPanel panel=pa;
  final DeviceTarget target=viewTarget();
  final byte[] before=settings;
  final boolean c8=c8Connected;
  final boolean preview=panel!=null?panel.demo():demo!=null;
  PaProtocol.State state=panel==null?null:panel.state;
  String[] names=panel==null?presetNames:state.names;

  boolean current(){
   if(closing||disconnecting||panel!=pa||names==null)return false;
   if(panel!=null)return panel.state==state&&panel.writable()&&!panel.busy;
   return target!=null&&target==viewTarget()&&before!=null&&before==settings&&names==presetNames
    &&canWrite()&&!channelWrite&&read.isEnabled();
  }

  void read(Intent result){
   if(!current()){toast("Сеанс изменился. Выбери файлы повторно.");return;}
   android.content.ClipData clip=result.getClipData();
   int count=clip==null?1:clip.getItemCount();
   if(count<1||count>10){toast("Выбери до десяти пресетов");return;}
   String model=panel==null?(c8?"C8":"A8"):(state.outputs==12?"PA8":"PA6");
   int active=panel==null?Protocol.activeSlot(before):state.settings[0]&255;
   fileJob(()->{
    java.util.List<ArchiveImport.Row> rows=new java.util.ArrayList<>();
    for(int i=0;i<count;i++){
     android.net.Uri file=clip==null?result.getData():clip.getItemAt(i).getUri();
     if(file==null)throw new IOException("Файл недоступен");
     try(InputStream in=getContentResolver().openInputStream(file)){
      ArchiveImport.read(in,model,rows,raw->panel==null?Protocol.validateImport(before,c8,raw):PaProtocol.validateImport(state,raw));
     }
     if(rows.size()>10)throw new IOException("Выбери один KAPA или до десяти ASW");
    }
    return rows;
   },rows->{
    if(!current()){toast("Настройки изменились. Выбери файлы повторно.");return;}
    ArchiveImport.choose(MainActivity.this,rows,names,active,preview,this::send);
   },MainActivity.this::fileError);
  }

  void send(int slot,byte[] raw,boolean skip,Runnable next,Runnable noCopy){
   if(!current()){toast("Сеанс изменился. Загрузка остановлена перед ячейкой "+slot);return;}
   if(panel!=null){
    panel.importArchiveSlot(state,slot,raw,skip,()->{
     state=panel.state;names=state.names;next.run();
    },noCopy);
   }else{
    storeClassicSlot(target,before,names,slot,null,false,skip,noCopy,raw,()->{
     names=presetNames;next.run();
    });
   }
  }
 }

 private void confirmActivation(int slot){
  DeviceTarget target=viewTarget();
  byte[] before=settings;
  new android.app.AlertDialog.Builder(this).setTitle("Активировать пресет "+slot+"?")
   .setNegativeButton("Отмена",null).setPositiveButton("Активировать",(dialog,which)->{
    if(target==viewTarget()&&before==settings)switchPreset(slot);
    else toast("Настройки изменились. Выбери пресет снова.");
   }).show();
 }

 private void pickPresetFile(int slot){
  presetFileTarget=viewTarget();presetFileSnapshot=settings;
  restoreSlot=slot;
  startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
   .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),OPEN_PRESET);
 }

 private void choosePresetFromFile(int slot,android.net.Uri uri){
  if(settings==null||settingsTarget==null||presetNames==null){
   Toast.makeText(this,"Считай настройки процессора повторно перед записью",Toast.LENGTH_LONG).show();
   return;
  }
  byte[] before=settings;
  fileJob(()->readPresets(uri),presets->{
   if(settings!=before){fileError(new IOException("Настройки изменились. Выбери файл ещё раз."));return;}
   if(presets.length==1){confirmRestore(slot,presets[0],before);return;}
   String[] names=new String[presets.length];
   for(int i=0;i<names.length;i++)names[i]=(i+1)+" · "+Snapshot.name(presets[i],2,32);
   new android.app.AlertDialog.Builder(this).setTitle("Пресет из файла")
    .setItems(names,(dialog,which)->confirmRestore(slot,presets[which],before)).setNegativeButton("Отмена",null).show();
  },this::fileError);
 }

 private void confirmRestore(int slot,byte[] preset,byte[] before){
  boolean active=slot==0;
  final int channels;
  try{
   Snapshot.requireCompatiblePreset(before,preset);
   Snapshot.requireSafePreset(preset);
   channels=Snapshot.channels(preset).length;
  }catch(IOException error){fileError(error);return;}
  android.app.AlertDialog confirmation=new android.app.AlertDialog.Builder(this).setTitle(active?"Применить файл к активным настройкам?":"Перезаписать слот "+slot+"?")
   .setMessage(Snapshot.name(preset,2,32)+" · каналов: "+channels+(active?"\nНастройки звука изменятся сразу. Прежние настройки будут сохранены в ASW."
    :"\nТекущее содержимое слота будет сохранено в резервную копию ASW."))
   .setNegativeButton("Отмена",null).setPositiveButton("Перезаписать",(dialog,which)->{
    if(settings==before)restorePreset(slot,preset);
    else fileError(new IOException("Настройки изменились. Выбери файл ещё раз."));
   }).setNeutralButton("Посмотреть",null).create();
  confirmation.show();
  confirmation.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->
   showSnapshot(preset,"Предпросмотр файла",null));
 }

 private void restorePreset(int slot,byte[] preset){
  byte[] displayed=settings;
  DeviceTarget target=settingsTarget;
  if(!canWrite()||!read.isEnabled()||displayed==null||target==null||presetNames==null)return;
  if(slot<0||slot>presetNames.length)return;
  File backups=backupFolder(demo!=null);
  String previousName=slot==0?null:presetNames[slot-1];
  setPresetControls(false);
  status.setText(slot==0?"Применение активных настроек…":"Запись пресета "+slot+"…");
  deviceWorker.execute(()->{
   try{
    Protocol.Connect connect=exclusiveConnection(target);
    beginDeviceWrite("Запись пресета "+slot);
    byte[] active=slot==0?Protocol.restoreActivePreset(connect,displayed,preset,backups,this::line,()->channelWriteCancelled(target)):displayed;
    if(slot!=0)Protocol.restorePreset(connect,displayed,slot,previousName,preset,backups,this::line,()->channelWriteCancelled(target));
    String[] updated=Protocol.presets(connect,this::line);
    completeDeviceWrite();
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     presetNames=updated;
     settings=active;
     mixerMemory.clear();
     setPresetControls(true);
     status.setText(slot==0?"Активные настройки проверены чтением":"Слот "+slot+" записан и проверен чтением");
    });
   }catch(IOException|RuntimeException error){
    line("Запись пресета: "+error.getMessage());
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     stopWrites("Запись пресета не подтверждена",error);
    });
   }
  });
 }

 private void showPresetBackups(){
  File[] files=backupFolder(demo!=null).listFiles((dir,name)->(name.startsWith("Kontur-slot-")||name.startsWith("Kontur-active-")
   ||name.startsWith("KonturA8-slot-")||name.startsWith("KonturA8-active-"))&&name.endsWith(".asw"));
  if(files==null||files.length==0){
   Toast.makeText(this,"Резервные копии пока отсутствуют",Toast.LENGTH_SHORT).show();
   return;
  }
  java.util.Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
  String[] labels=new String[files.length];
  for(int i=0;i<files.length;i++)labels[i]=files[i].getName();
  new android.app.AlertDialog.Builder(this).setTitle("Экспорт резервной копии")
   .setItems(labels,(dialog,index)->{
    backupToSave=labels[index];
    demoFileToSave=demo!=null;
    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
     .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,demoFileToSave?"Demo-"+backupToSave:backupToSave),SAVE_PRESET_BACKUP);
   }).setNegativeButton("Закрыть",null).show();
 }

 private void storeClassicSlot(DeviceTarget target,byte[] before,String[] names,int slot,String title,
                               boolean renameOnly,boolean skipBackup,Runnable backupFailed){
  storeClassicSlot(target,before,names,slot,title,renameOnly,skipBackup,backupFailed,null,null);
 }

 private void storeClassicSlot(DeviceTarget target,byte[] before,String[] names,int slot,String title,
                               boolean renameOnly,boolean skipBackup,Runnable backupFailed,byte[] raw,Runnable next){
  if(closing||disconnecting||!canWrite()||channelWrite||!read.isEnabled()||
     target==null||target!=viewTarget()||before!=settings||names!=presetNames){
   toast("Сеанс изменился. Команда не отправлена.");return;
  }
  boolean preview=demo!=null;
  String operation=(renameOnly?"Переименование":"Запись")+" · слот "+slot;
  setPresetControls(false);
  status.setText(operation+"…");
  deviceWorker.execute(()->{
   boolean marked=false;
   try{
    Protocol.Connect connection=exclusiveConnection(target);
    beginDeviceWrite(operation);marked=true;
    String[] updated=raw!=null?Protocol.importSlot(connection,before,names,slot,raw,
     backupFolder(preview),skipBackup,this::line,()->channelWriteCancelled(target)):
     Protocol.storeSlot(connection,before,names,slot,title,renameOnly,
     backupFolder(preview),skipBackup,this::line,()->channelWriteCancelled(target));
    String warning;
    try{completeDeviceWrite();warning="";}
    catch(IOException local){warning=" · "+local.getMessage();line(warning);}
    boolean continueBatch=warning.isEmpty();
    String done=(preview?"Демо":"DSP")+" · слот "+slot+(renameOnly?" переименован":" сохранён")+warning;
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     presetNames=updated;setPresetControls(true);status.setText(done);
     if(next!=null&&continueBatch)next.run();else toast(done);
    });
   }catch(IOException|RuntimeException error){
    boolean unsent=!marked||error instanceof Protocol.BackupFailure||error instanceof Protocol.SlotNotSent;
    if(unsent&&marked)try{completeDeviceWrite();}catch(IOException local){line(local.getMessage());}
    line(operation+" · "+error.getMessage());
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     if(!unsent){stopWrites(operation+" не подтверждена. Команда не повторялась.",error);return;}
     setPresetControls(true);
     status.setText("Команда не отправлена. "+error.getMessage());
     if(error instanceof Protocol.BackupFailure&&!skipBackup)backupFailed.run();
     else toast(status.getText().toString());
    });
   }
  });
 }

 private void showPresetRename(int slot){
  DeviceTarget target=viewTarget();
  byte[] before=settings;
  String[] names=presetNames;
  EditText field=new EditText(this);
  field.setSingleLine(true);
  field.setText(presetNames[slot-1]);
  field.setSelectAllOnFocus(true);
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Название пресета "+slot)
   .setView(field).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
  dialog.setOnShowListener(event->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
   String name=field.getText().toString();
   try{
    Protocol.presetNamePacket(name);
    dialog.dismiss();
    if(target!=viewTarget()||before!=settings||names!=presetNames){
     toast("Настройки изменились. Выбери пресет снова.");
     return;
    }
    changePresetName(slot,name);
   }catch(IllegalArgumentException error){
    field.setError(error.getMessage());
   }
  }));
  dialog.show();
 }

 private void changePresetName(int slot,String name){
  byte[] displayed=settings;
  DeviceTarget target=settingsTarget;
  String[] names=presetNames;
  if(!canWrite()||!read.isEnabled()||displayed==null||target==null||names==null)return;
  if(slot<1||slot>names.length)return;
  setPresetControls(false);
  status.setText("Переименование пресета…");
  deviceWorker.execute(()->{
   try{
    beginDeviceWrite("Переименование пресета "+slot);
    String[] updated=Protocol.renamePreset(exclusiveConnection(target),displayed,names,slot,name,this::line,()->channelWriteCancelled(target));
    completeDeviceWrite();
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     presetNames=updated;
     setPresetControls(true);
     status.setText("Название пресета "+slot+" сохранено");
    });
   }catch(IOException|RuntimeException error){
    line("Пресеты: "+error.getMessage());
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     stopWrites("Переименование пресета не подтверждено",error);
    });
   }
  });
 }

 private static final int ASW_DIRECTORY=57;
 private Object folderOwner;
 private void chooseAswFolder(){
  folderOwner=pa!=null?pa:viewTarget();
  try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),ASW_DIRECTORY);}
  catch(ActivityNotFoundException e){folderOwner=null;toast("Нет приложения для выбора папки");}
 }

 private void exportToFolder(android.net.Uri folder){
  Object owner=folderOwner;folderOwner=null;
  if(folder==null)return;
  if(owner==null||owner!=(pa!=null?pa:viewTarget())){
   toast("Сеанс изменился. Выбери папку повторно.");return;
  }
  collectSlots(folder);
 }

 private void exportKapa(){
  if(pa==null&&!c8Connected){exportPresets();return;}
  collectSlots(null);
 }

 private void saveCollected(android.net.Uri folder,String model,byte[][] files){
  if(folder!=null){writeAswFiles(folder,model,files);return;}
  try{
   kapaToSave=PresetArchive.encodeAsw(model,files);
   createFile("application/octet-stream",model+"-presets.kapa",SAVE_KAPA);
  }catch(IOException|RuntimeException error){
   kapaToSave=null;toast("Не удалось сохранить KAPA. "+error.getMessage());
  }
 }

 private void collectSlots(android.net.Uri folder){
  if(pa!=null){
   PaChannelPanel source=pa;
   String model=pa.state.outputs==12?"PA8":"PA6";
   source.exportAll(files->{if(!closing&&!disconnecting&&pa==source)saveCollected(folder,model,files);});
   return;
  }
  DeviceTarget target=viewTarget();
  byte[] displayed=settings;
  boolean c8=c8Connected;
  if(displayed==null||presetNames==null||!read.isEnabled()){toast("Повтори экспорт после подключения");return;}
  String[] names=presetNames.clone();
  setPresetControls(false);status.setText("Чтение ячеек для экспорта…");
  deviceWorker.execute(()->{
   try{
    Protocol.Connect connect=exclusiveConnection(target);
    byte[][] files=PresetArchive.collect(names.length,slot->
     Protocol.exportSlot(connect,displayed,c8,slot,names[slot-1],this::line));
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     setPresetControls(true);status.setText("Ячейки прочитаны");
     saveCollected(folder,c8?"C8":"A8",files);
    });
   }catch(IOException|RuntimeException error){
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     setPresetControls(true);status.setText("Ошибка чтения ячеек. "+error.getMessage());
    });
   }
  });
 }

 private void writeAswFiles(android.net.Uri tree,String model,byte[][] files){
  fileJob(()->{
   int saved=0;
   try{
    android.net.Uri folder=android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,
     android.provider.DocumentsContract.getTreeDocumentId(tree));
    String prefix=model+"-"+new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date());
    for(byte[] bytes:files){
     String name=String.format(Locale.ROOT,"%s-%02d.asw",prefix,saved+1);
     android.net.Uri file=android.provider.DocumentsContract.createDocument(getContentResolver(),folder,"application/octet-stream",name);
     if(file==null)throw new IOException("Не удалось создать "+name);
     try(OutputStream output=getContentResolver().openOutputStream(file)){
      if(output==null)throw new IOException("Нет доступа к "+name);
      output.write(bytes);
     }
     saved++;
    }
   }catch(IOException|RuntimeException error){
    throw new IOException("Сохранено ASW "+saved+" из "+files.length+". "+error.getMessage(),error);
   }
   return saved;
  },count->toast("Сохранено файлов ASW — "+count),this::fileError);
 }

 private void saveCurrentAsw(){
  if(settings==null||settings.length!=Protocol.SIZE||viewTarget()==null)return;
  exportAsw(java.util.Arrays.copyOfRange(settings,2,settings.length),(c8Connected?"C8":"A8")+"-current");
 }

 private void saveStoredSlot(int slot){
  byte[] displayed=settings;
  DeviceTarget target=viewTarget();
  boolean c8=c8Connected;
  if(!read.isEnabled()||target==null||displayed==null||presetNames==null||slot<1||slot>presetNames.length)return;
  String name=presetNames[slot-1];
  setPresetControls(false);
  status.setText("Чтение ячейки "+slot+"…");
  deviceWorker.execute(()->{
   try{
    byte[] asw=Protocol.exportSlot(exclusiveConnection(target),displayed,c8,slot,name,this::line);
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     setPresetControls(true);status.setText("Ячейка "+slot+" прочитана");
     exportAsw(asw,(c8?"C8":"A8")+"-slot-"+slot);
    });
   }catch(IOException|RuntimeException error){
    line("Экспорт ASW: "+error.getMessage());
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     setPresetControls(true);status.setText("Не удалось прочитать ячейку "+slot+". "+error.getMessage());
    });
   }
  });
 }

 private void exportPresets(){
  byte[] displayed=settings;
  DeviceTarget target=settingsTarget;
  setPresetControls(false);
  status.setText("Чтение 10 пресетов…");
  deviceWorker.execute(()->{
   try{
    byte[] archive=Protocol.exportPresets(exclusiveConnection(target),displayed,this::line);
    runOnUiThread(()->{
     if(closing)return;
     kapaToSave=archive;
     status.setText("Выбери файл для сохранения KAPA");
     startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
      .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,demo==null?"Kontur.kapa":"Kontur_Demo.kapa"),SAVE_KAPA);
    });
   }catch(IOException error){
    line("Экспорт KAPA: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     settings=null;presetNames=null;
     setPresetControls(false);allowSessionChoice();
     status.setText("Экспорт пресетов прерван. Считай настройки заново.");
    });
   }
  });
 }

 private void setPresetControls(boolean enabled){
  if(demo!=null){
   firmwareLabel.setText(c8Connected?"Демо C8 · HW / выходной протокол 20020301_17 (имитация)":"Демо A8 · HW / выходной протокол не заданы");
   firmwareLabel.setVisibility(View.VISIBLE);
  }else{
   firmwareLabel.setText("Контур "+(c8Connected?"C8":"A8")+" · HW / выходной протокол "+firmware);
   firmwareLabel.setVisibility(firmware.isEmpty()?View.GONE:View.VISIBLE);
  }
  read.setEnabled(enabled);demoMode.setEnabled(enabled);showSettings.setEnabled(enabled);showLevels.setEnabled(enabled);showVolume.setEnabled(enabled);
  showPresets.setEnabled(enabled&&presetNames!=null);save.setEnabled(enabled);compareFile.setEnabled(enabled&&!c8Connected);
  retryPresets.setVisibility(settings!=null&&presetNames==null&&viewTarget()!=null&&demo==null?View.VISIBLE:View.GONE);
  retryPresets.setEnabled(enabled);
   if(enabled&&!canWrite()){
    if(writesBlocked)status.setText("Запись остановлена · подключись снова");
    else compatibilityHelp("Только чтение · запись для этой карты адресов не проверена");
   }
  refreshHome();
 }

 private void allowSessionChoice(){read.setEnabled(true);demoMode.setEnabled(true);}

 private File backupFolder(boolean preview){return preview?getDir("konturDemo",MODE_PRIVATE):getFilesDir();}

 private void reloadPresets(){
  DeviceTarget target=viewTarget();
  if(target==null||settings==null||!read.isEnabled()||presetNames!=null)return;
  boolean c8=c8Connected;
  setPresetControls(false);
  status.setText("Загружаем список пресетов…");
  deviceWorker.execute(()->{
   try{
    String[] names=c8?(live!=null&&liveTarget==target?live.presets(this::line)
     :Protocol.readC8PresetNames(target.connect(false),this::line)):readChannelPresetNames(target);
    runOnUiThread(()->{
     if(closing||disconnecting||viewTarget()!=target)return;
     presetNames=names;status.setText("Список пресетов загружен");setPresetControls(true);
    });
   }catch(IOException|RuntimeException error){
    if(liveTarget==target)closeLive();
    line("Список пресетов: "+error.getMessage());
    runOnUiThread(()->{
     if(closing||disconnecting||viewTarget()!=target)return;
     status.setText("Список пресетов не считан. Можно повторить загрузку.");setPresetControls(true);
    });
   }
  });
 }

 private void switchPreset(int slot){
  byte[] displayed=settings;
  DeviceTarget target=viewTarget();
  boolean c8=c8Connected;
  if(!canWrite()||!read.isEnabled()||displayed==null||target==null)return;
  setPresetControls(false);
  status.setText("Переключение пресета…");
  deviceWorker.execute(()->{
   try{
    beginDeviceWrite("Активация пресета "+slot);
    byte[] result=Protocol.switchPreset(exclusiveConnection(target),displayed,slot,c8,this::line,()->channelWriteCancelled(target));
    completeDeviceWrite();
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     settings=result;
     mixerMemory.clear();
     status.setText("Активен пресет "+slot);
     setPresetControls(true);
     if(reopenRemotePreset==slot){reopenRemotePreset=0;openVolume();}
    });
   }catch(IOException|RuntimeException error){
    line("Пресет: "+error.getMessage());
    runOnUiThread(()->{
     if(closing||disconnecting||target!=viewTarget())return;
     reopenRemotePreset=0;stopWrites("Переключение пресета не подтверждено",error);
    });
   }
  });
 }
 private Network selectWifiNetwork(ConnectivityManager cm,InetAddress target,boolean quiet)throws IOException{
  Network best=null,onlyWifi=null;int wifiCount=0,bestPrefix=-1;boolean ambiguous=false,bestDirect=false;
  for(Network n:cm.getAllNetworks()){
   NetworkCapabilities caps=cm.getNetworkCapabilities(n);
   if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))continue;
   wifiCount++;onlyWifi=n;
   LinkProperties lp=cm.getLinkProperties(n);
   if(lp==null){if(!quiet)line("Wi-Fi "+n+": параметры маршрутизации недоступны");continue;}
   if(!quiet)line("Wi-Fi "+n+" · интерфейс "+lp.getInterfaceName()+" · адреса "+lp.getLinkAddresses()+" · маршруты "+lp.getRoutes());
   for(RouteInfo route:lp.getRoutes()){
    int prefix=route.getDestination().getPrefixLength();
    if(prefix<=0||!route.matches(target))continue;
    InetAddress gateway=route.getGateway();
    boolean direct=gateway==null||gateway.isAnyLocalAddress();
    if(prefix>bestPrefix){best=n;bestPrefix=prefix;ambiguous=false;bestDirect=direct;}
    else if(prefix==bestPrefix&&best==n)bestDirect&=direct;
    else if(prefix==bestPrefix&&best!=n)ambiguous=true;
   }
  }
  if(ambiguous)throw new IOException("Несколько Wi-Fi сетей имеют одинаковый маршрут к "+target.getHostAddress()+". Отключи лишнюю Wi-Fi сеть.");
  if(wifiCount>0&&!DspRoute.allowed(target,best!=null&&bestDirect))
   throw new IOException("Внешний IP через шлюз недоступен. Укажи локальный адрес DSP.");
  if(best!=null&&!ambiguous){if(!quiet)line("Выбрана Wi-Fi сеть с наиболее точным маршрутом к DSP: "+best+" (/ "+bestPrefix+")");return best;}
  if(wifiCount==1){if(!quiet)line("Предупреждение: точный маршрут не найден; используется единственная Wi-Fi сеть.");return onlyWifi;}
  if(wifiCount==0)throw new IOException("Wi-Fi не подключён. Подключись к точке доступа Контур.");
  throw new IOException("Не удалось выбрать Wi-Fi сеть для "+target.getHostAddress()+". Подключись к Контур и отключи другие Wi-Fi сети.");
 }
 private Protocol.Connect connection(InetAddress target)throws IOException{return connection(target,false);}
 private Protocol.Connect connection(InetAddress target,boolean meters)throws IOException{
  return connection(target,meters,null);
 }
 private Protocol.Connect connection(InetAddress target,boolean meters,ConnectionAttempt attempt)throws IOException{
    return connection(target,meters,attempt,meters?700:Protocol.TCP_CONNECT_TIMEOUT_MS);
 }
 private Protocol.Connect connection(InetAddress target,boolean meters,ConnectionAttempt attempt,int connectTimeout)throws IOException{
    // A cached connector can outlive the Wi-Fi network used for its first socket.
    return ()->{
     ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
     final Network network;
     try{network=target.isLoopbackAddress()?null:selectWifiNetwork(cm,target,meters);}
     catch(SecurityException denied){throw new IOException(ConnectionNotice.describe(denied),denied);}
     if(!meters)line(network==null?"Локальное подключение":"Для соединений с DSP выбрана сеть "+network);
     if(attempt!=null&&connectingDevice==attempt&&network!=null){
      attempt.networkLabel=" · Wi-Fi №"+network;
      if(attempt.model.isEmpty())connectionStage(attempt,"Определяем процессор…");
     }
     if(!meters)line("TCP: подключение к "+target.getHostAddress()+":7001");
     Socket s=null;
     try{
      s=network==null?new Socket():network.getSocketFactory().createSocket();
      if(attempt!=null)attempt.track(s);
      s.setTcpNoDelay(true);s.connect(new InetSocketAddress(target,7001),connectTimeout);
      if(!meters)line("TCP: соединение с "+target.getHostAddress()+":7001 установлено");
      ExchangeTrace trace=exchangeTrace;return trace==null?s:trace.attach(s);
     }catch(IOException|SecurityException e){
      if(!meters)line("TCP: соединение не установлено: "+e.getClass().getSimpleName()+": "+e.getMessage());
      if(s!=null)try{s.close();}catch(IOException ignored){}
      // VPN guidance is added by connectionFailureText without hiding the socket error.
      if(e instanceof IOException)throw (IOException)e;
      throw new IOException(ConnectionNotice.describe(e),e);
     }
    };
 }

 private void chooseDemo(){
  new android.app.AlertDialog.Builder(this).setTitle("Демо-режим")
   .setItems(new String[]{"A8","C8","PA6","PA8"},(dialog,n)->enterDemo(n))
   .setNegativeButton("Отмена",null).show();
 }
 private void enterDemo(int model){
  try{
   if(model>=2){
    PaDemoDevice local=new PaDemoDevice(getAssets().open(model==2?"demo/pa6.bin":"demo/pa8.bin"));
    deviceWorker.execute(this::closeLive);
    enterPa(local.state(),null,null,local);return;
   }
   if(model==1)try(java.io.InputStream data=getAssets().open("demo/c8-addresses.txt")){demo=new DemoDevice(data);}
   else demo=new DemoDevice();
  }catch(IOException error){Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show();return;}
  firmware="";
  mixerMemory.clear();
  settingsAddress=null;
  DemoDevice local=demo;
  c8Connected=model==1;
  settingsTarget=meters->local::open;
  c8Target=c8Connected?settingsTarget:null;
  settings=null;
  presetNames=null;
  original.setEnabled(false);
  clearJournal();
  line("Демо-режим: сетевые этапы в журнале имитируются локально");
  loadDemo();
 }

 private String demoStatus(){return (c8Connected?"C8":"A8")+" · Демо · без аппаратной прошивки";}

 private void loadDemo(){
  DeviceTarget target=settingsTarget;
  setPresetControls(false);
  status.setText("Загружаем тестовые каналы…");
  deviceWorker.execute(()->{
   try{
    closeLive();
    legacyTarget=null;
    byte[] result=readChannels(target);
    String[] names=readChannelPresetNames(target);
    File folder=backupFolder(true);
    boolean canExportOriginal=false;
    try{
     Backup.preserveRead(folder,result);
     Backup.load(folder);
     canExportOriginal=true;
    }catch(IOException error){line("Исходный снимок демо: "+error.getMessage());}
    boolean originalAvailable=canExportOriginal;
    runOnUiThread(()->{
     if(closing)return;
     settings=result;
     presetNames=names;
     original.setEnabled(originalAvailable);
     status.setText(demoStatus());
     setPresetControls(true);
    });
   }catch(IOException error){
    line("Чтение демо: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     status.setText("Не удалось загрузить тестовые каналы.");
     allowSessionChoice();
    });
   }
  });
 }

 private void exitDemo(){
  if(pa!=null){pa.close();pa=null;}
  c8Connected=false;c8Target=null;firmware="";
  deviceWorker.execute(this::closeLive);
  demo=null;
  mixerMemory.clear();
  settingsAddress=null;
  settingsTarget=null;
  settings=null;
  presetNames=null;
  clearJournal();
  original.setEnabled(false);
  original.setEnabled(false);
  status.setText("Телефон и процессор должны быть в одной Wi‑Fi сети.");
  setPresetControls(false);
  allowSessionChoice();
 }

 private void start(){start(true);}
 private void start(boolean manual){
   if(disconnecting||connectingDevice!=null||channelWrite)return;
   writeUnconfirmed=false;
  String host=ip;
  final InetAddress target;
  try{target=Ipv4Address.parse(host);}catch(IOException invalid){status.setText(invalid.getMessage());updateReconnect();return;}
  ConnectionAttempt attempt=new ConnectionAttempt();
  connectingDevice=attempt;
  if(!target.equals(settingsAddress))mixerMemory.clear();
  final boolean previousC8=c8Connected;
  final byte[] previousSettings=settings;
  final String previousFirmware=firmware;
  Protocol.SessionIdentity identity=new Protocol.SessionIdentity();
  DeviceTarget device=meters->{
   Protocol.Connect link=identity.bind(connection(target,meters,attempt));
   if(connectingDevice!=attempt)return link;
   return new Protocol.Connect(){
    public Socket open()throws IOException{return link.open();}
    public void verifyIdentity(byte[] id)throws IOException{
     link.verifyIdentity(id);
     attempt.model=" · "+Protocol.identificationModel(id);
     connectionStage(attempt,"Считываем настройки…");
    }
   };
  };
  getPreferences(MODE_PRIVATE).edit().putString("address",host).apply();
  settings=null;presetNames=null;settingsTarget=null;c8Target=null;settingsAddress=null;c8Connected=false;writableLayout=false;firmware="";clearJournal();setPresetControls(false);
  connecting.setVisibility(View.VISIBLE);
  connectionStage(attempt,manual?"Подключаемся к "+host+"…":"Восстанавливаем связь с "+host+"…");
  deviceWorker.execute(()->{
   boolean presetsAvailable=false;
   String[] names=null;
   String detectedPa=null, detectedPaFirmware="", detectedPaDetails="";
   try{
    if(connectingDevice!=attempt||closing)return;
    startTrace();
    if(manual){
     long now=System.currentTimeMillis();
     ExchangeTrace owner=exchangeTrace;
     fileWorker.execute(()->{
      int remaining=ExchangeTrace.expire(traceRoot(),now);
      if(remaining>0)synchronized(MainActivity.this){
       if(owner==exchangeTrace&&!closing)line("Диагностика: не удалось очистить старые сеансы ("+remaining+"). Повтор при следующем ручном подключении.");
      }
     });
    }
    line("========== НОВОЕ ЧТЕНИЕ КОНТУР ==========");
    line("Цель: "+host+":7001; тайм-аут TCP "+Protocol.TCP_CONNECT_TIMEOUT_MS+" мс");
    closeLive();
    legacyTarget=null;
    Protocol.LiveChannels session;
    try{session=preferredSession(device,true);}
    catch(Protocol.PaDetected pa){
     if(connectingDevice!=attempt||closing)return;
     identity.accept(pa.identity);
     detectedPa=pa.getMessage();
     attempt.model=" · "+Protocol.identificationModel(pa.identity);
     connectionStage(attempt,"Считываем настройки…");
     detectedPaFirmware=Protocol.firmwareVersion(pa.identity);
     detectedPaDetails=PaProtocol.describe(pa.identity);
     line(detectedPa+" · чтение настроек PA");
     // Every PA transfer identifies the DSP again, including an interrupted initial read.
     Protocol.Connect paLink=identity.bind(()->connection(target,false,attempt).open());
     line(PaProtocol.describe(pa.identity));
     PaProtocol.State state=PaProtocol.download(paLink,()->device.connect(true).open(),pa.identity,this::line);
     line("PA: настройки "+state.settings.length+" байт, уровни "+state.meters.length+
       " байт, карта адресов "+(PaProtocol.canControl(state)?"подтверждена":"не подтверждена"));
     if(state.meters.length==0)line("Показания индикаторов PA пока недоступны");
     runOnUiThread(()->{
      if(!finishConnection(attempt))return;
      if(reconnectDialog!=null)reconnectDialog.dismiss();
      status.setText(state.model+" · "+state.firmware+" · Снимок прочитан");
      allowSessionChoice();updateReconnect();
      paAddress=target;
      enterPa(state,paLink,new Protocol.Connect(){
       public Socket open()throws IOException{return device.connect(true).open();}
       public Socket openForEdit()throws IOException{
        return connection(target,true,attempt,PaProtocol.EDIT_CONNECT_MS).open();
       }
       public void verifyIdentity(byte[] id)throws IOException{identity.accept(id);}
      },null);
     });
     return;
    }
    if(connectingDevice!=attempt){closeLive();return;}
    Protocol.ReadSnapshot observed=session==null?attempt.readFallback(device.connect(false),this::line)
     :new Protocol.ReadSnapshot(session.snapshot(),session.isC8(),session.firmware(),session.serial());
    byte[] result=observed.data;
    try{Snapshot.channels(result);}
    catch(IOException unknownLayout){
     closeLive();
     runOnUiThread(()->{
      if(!finishConnection(attempt))return;
      stopWrites("Структура настроек "+(observed.c8?"C8":"A8")+" не распознана",unknownLayout);
      updateReconnect();
     });
     return;
    }
    boolean knownMap;
    try{Snapshot.requireWritableMap(result,observed.c8);knownMap=true;}
    catch(IOException error){knownMap=false;line("Только чтение: "+error.getMessage());}
    final boolean allowWrites=knownMap;
    if(connectingDevice!=attempt){closeLive();return;}
    if(allowWrites)restoreWritesAfterReconnect(observed);
    connectionStage(attempt,"Загружаем список пресетов…");
    if(observed.c8){
     String[] readNames=null;
     try{readNames=session!=null?session.presets(this::line):Protocol.readC8PresetNames(device.connect(false),this::line);}
     catch(IOException error){closeLive();line("Список пресетов C8: "+error.getMessage());}
     final String[] c8Names=readNames;
     runOnUiThread(()->{
      if(!finishConnection(attempt))return;
      if(!MixerRouting.samePreset(previousC8&&deviceSerial==observed.serial&&observed.serial!=0
        &&java.util.Objects.equals(previousFirmware,observed.firmware),previousSettings,result))mixerMemory.clear();
     c8Connected=true;writableLayout=allowWrites;settings=result;settingsAddress=target;c8Target=device;presetNames=c8Names;firmware=observed.firmware;deviceSerial=observed.serial;
      rememberDevice(true,deviceSerial,target);
      status.setText(c8Names==null?"C8 подключён · список пресетов не считан":"C8 подключён · настройки считаны");
      setPresetControls(true);showConnectedVolume();showReconnectedChannels();externalRemoteChoice(true);
     });
     return;
    }
    line("Основные настройки считаны: "+result.length+" байт");
    File folder=getFilesDir();
    byte[] initial=null;
    try{initial=Backup.preserveRead(Backup.originalFolder(folder,observed.serial),result);line("Исходный снимок доступен; SHA-256 "+Protocol.hash(initial));}
    catch(IOException backupError){line("Исходный снимок недоступен для сравнения: "+backupError.getMessage());}
    if(initial!=null){
     int differences=0;for(int i=0;i<result.length;i++)if(result[i]!=initial[i])differences++;
     line("Сравнение с исходным снимком: отличий "+differences+" байт");
    }else line("Сравнение с исходным снимком пропущено");
    line("========== ЧТЕНИЕ СПИСКА ПРЕСЕТОВ ==========");
    if(connectingDevice!=attempt){closeLive();return;}
    try{
     names=readChannelPresetNames(device);presetsAvailable=true;
     line("СПИСОК ПРЕСЕТОВ ДОСТУПЕН: получено "+names.length+" названий");
     for(int i=0;i<names.length;i++)line("Слот "+(i+1)+": "+names[i]);
    }catch(IOException e){
     line("ИТОГ: ОСНОВНЫЕ НАСТРОЙКИ ДОСТУПНЫ, НО СПИСОК ПРЕСЕТОВ НЕДОСТУПЕН: "+e.getClass().getSimpleName()+": "+e.getMessage());
    }
    try{line(Snapshot.describe(result));if(initial!=null)line(Snapshot.compare(initial,result));}
    catch(IOException unknown){line("Декодирование части настроек недоступно: "+unknown.getMessage());}
    final boolean presetResult=presetsAvailable;
    final boolean backupAvailable=initial!=null;
    final String[] presetResultNames=names;
    runOnUiThread(()->{
     if(!finishConnection(attempt))return;
     if(!MixerRouting.samePreset(!previousC8&&deviceSerial==observed.serial&&observed.serial!=0
       &&java.util.Objects.equals(previousFirmware,observed.firmware),previousSettings,result))mixerMemory.clear();
    writableLayout=allowWrites;settings=result;settingsAddress=target;settingsTarget=device;
     presetNames=presetResultNames;firmware=observed.firmware;deviceSerial=observed.serial;
     rememberDevice(false,deviceSerial,target);
     status.setText(ConnectionNotice.readComplete(presetResult));
     original.setEnabled(backupAvailable);setPresetControls(true);showConnectedVolume();showReconnectedChannels();externalRemoteChoice(true);
    });
    line("========== ИТОГ: ЧТЕНИЕ НАСТРОЕК УСПЕШНО ==========");
   }catch(Exception e){
     closeLive();
    String message=e.getClass().getSimpleName()+": "+(e.getMessage()==null?"без дополнительной информации":e.getMessage());
    line("========== ИТОГ: НАСТРОЙКИ НЕДОСТУПНЫ ==========");
    line(message);
    String compatibilityNotice=PaCompatibilityNotice.forError(detectedPa,detectedPaFirmware,e.getMessage(),detectedPaDetails);
    if(compatibilityNotice!=null)line(compatibilityNotice);
     runOnUiThread(()->{if(finishConnection(attempt)){
      if(e instanceof Protocol.ProtectedPresetHint&&identity.snapshot()!=null){
       allowSessionChoice();status.setText(e.getMessage());updateReconnect();
       protectedInfo(target,identity.snapshot(),e.getMessage());
       return;
      }
      String explanation=connectionFailureText(e,compatibilityNotice);
      if(compatibilityNotice==null)status.setText(explanation);
      else compatibilityHelp(explanation);
      allowSessionChoice();updateReconnect();
     }});
   }
  });
 }

 private void protectedInfo(InetAddress target,byte[] id,String detail){
  if(closing||isFinishing()||!foreground)return;
  String info=Protocol.identificationModel(id)+" · "+Protocol.firmwareVersion(id)+" · SN "+Protocol.le(id,4);
  new android.app.AlertDialog.Builder(this).setTitle("Пресет может быть зашифрован")
   .setMessage(info+"\n\n"+detail+"\n\nМожно выбрать другой, незашифрованный пресет.")
   .setNegativeButton("Закрыть",null)
   .setPositiveButton("Выбрать пресет",(d,w)->protectedRequest(target,id,0,null)).show();
 }

 private void protectedRequest(InetAddress target,byte[] id,int slot,String name){
  if(closing||!foreground||disconnecting||connectingDevice!=null||channelWrite||settings!=null||pa!=null||demo!=null)return;
  ConnectionAttempt attempt=new ConnectionAttempt();
  connectingDevice=attempt;
  read.setEnabled(false);demoMode.setEnabled(false);
  connecting.setVisibility(View.VISIBLE);
  connectionStage(attempt,slot==0?"Чтение списка пресетов…":"Выбор пресета "+slot+"…");
  deviceWorker.execute(()->{
   try{
    Protocol.Connect link=connection(target,false,attempt);
    String[] names=slot==0?Protocol.protectedMenu(link,id,this::line):
      Protocol.protectedAccess(link,id,slot,name,this::line,()->closing||connectingDevice!=attempt);
    runOnUiThread(()->{
     if(!finishConnection(attempt))return;
     allowSessionChoice();
     if(slot!=0){
      status.setText("Выбран пресет "+slot);
      if(foreground&&!isFinishing())start(false);
      return;
     }
     status.setText("Редактирование защищённого пресета недоступно.");updateReconnect();
     if(!foreground||isFinishing())return;
     String[] labels=new String[names.length];
     for(int i=0;i<names.length;i++)labels[i]=(i+1)+" · "+names[i];
     new android.app.AlertDialog.Builder(this).setTitle("Выбрать другой пресет")
      .setItems(labels,(d,i)->new android.app.AlertDialog.Builder(this)
       .setTitle("Включить "+labels[i]+"?")
       .setMessage("Могут измениться громкость, фильтры и Mute. Уменьшите громкость источника перед переключением.")
       .setNegativeButton("Отмена",null)
       .setPositiveButton("Включить",(dialog,w)->protectedRequest(target,id,i+1,names[i])).show())
      .setNegativeButton("Отмена",null).show();
    });
   }catch(IOException|RuntimeException failure){
    line("Пресеты: "+failure.getMessage());
    runOnUiThread(()->{
     if(!finishConnection(attempt))return;
     allowSessionChoice();
     String reason=failure instanceof Protocol.ProtectedPresetHint?failure.getMessage():
       (slot==0?"Список недоступен. ":"Переключение не подтверждено. Проверьте активный пресет. ")+failure.getMessage();
     status.setText(reason);updateReconnect();
     if(slot!=0&&failure instanceof Protocol.ProtectedPresetHint)protectedInfo(target,id,reason);
    });
   }
  });
 }

 /** Read-only network state for error guidance. Never changes the selected network or VPN. */
 private void compatibilityHelp(String explanation){
  android.text.SpannableString message=new android.text.SpannableString(explanation+"\nКак проверить совместимость");
  message.setSpan(new android.text.style.ClickableSpan(){
   @Override public void onClick(View view){
    new android.app.AlertDialog.Builder(MainActivity.this).setTitle("Как проверить совместимость")
     .setMessage("1. В «Ещё» открой «Журнал диагностики». Сверь модель, HW и FW с данными в KADSP.\n\n2. Сохрани «Ещё → Экспорт логов ZIP» и передай разработчику для проверки карты адресов.\n\nСамо отличие номера прошивки не запрещает запись.")
     .setPositiveButton("Понятно",null).show();
   }
  },explanation.length()+1,message.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
  status.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
  status.setText(message);
 }

 private String connectionFailureText(Exception error,String compatibilityNotice){
  if(error instanceof Protocol.ProtectedPresetHint)return error.getMessage();
  boolean mobile=false,vpn=false;
  if(compatibilityNotice==null){
   try{
    ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
    if(cm!=null){
     for(Network network:cm.getAllNetworks()){
      NetworkCapabilities caps=cm.getNetworkCapabilities(network);
      if(caps==null)continue;
      if(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))vpn=true;
      else if(caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))mobile=true;
     }
    }
   }catch(RuntimeException unavailable){/* OS may restrict network visibility; retain original error. */}
  }
  return ConnectionNotice.readFailed(ConnectionNotice.describe(error),error.getClass().getSimpleName(),compatibilityNotice,mobile,vpn);
 }

 private boolean finishConnection(ConnectionAttempt attempt){
  if(closing||connectingDevice!=attempt)return false;
  connectingDevice=null;attempt.finish();connecting.setVisibility(View.GONE);
  stopConnection.setVisibility(View.GONE);
  return true;
 }

 private void cancelConnection(){
  ConnectionAttempt attempt=connectingDevice;
  if(attempt==null)return;
  connectingDevice=null;attempt.cancel();connecting.setVisibility(View.GONE);
  status.setText("Подключение отменено.");setPresetControls(false);allowSessionChoice();updateReconnect();
 }

 private static String channelProfile(boolean c8,long serial){return (c8?"c8:":"a8:")+serial;}

 private void offerLinkMigration(){
  if(settingsAddress==null||deviceSerial==0)return;
  SharedPreferences prefs=getSharedPreferences("channel-links",MODE_PRIVATE);
  String old=settingsAddress.getHostAddress(),profile=channelProfile(c8Connected,deviceSerial);
  String oldRules=prefs.getString(old,"");
  if(oldRules.isEmpty()||prefs.contains(profile)||prefs.getBoolean(profile+"-migration-dismissed",false))return;
  new android.app.AlertDialog.Builder(this).setTitle("Перенести связи на этот Контур?")
   .setMessage("Для адреса "+old+" сохранены правила синхронизации. Перенеси их, если они относятся к этому процессору.")
   .setNegativeButton("Пропустить",(dialog,which)->prefs.edit().putBoolean(profile+"-migration-dismissed",true).apply())
   .setPositiveButton("Перенести",(dialog,which)->prefs.edit().putString(profile,oldRules).remove(old).apply()).show();
 }
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  android.net.Uri uri=result==RESULT_OK&&data!=null?data.getData():null;
  if(request==ASW_DIRECTORY){exportToFolder(uri);return;}
  if(request==OPEN_PA_ASW){
   PaProtocol.State before=importingPa;importingPa=null;
   if(uri==null)return;
   PaChannelPanel owner=pa;
   if(before==null||owner==null||owner.state!=before){toast("Сеанс изменился. Выберите файл повторно.");return;}
   fileJob(()->{
    try(InputStream input=getContentResolver().openInputStream(uri)){
     if(input==null)throw new IOException("Не удалось открыть ASW");
     PaEditor editor=new PaEditor(before);
     return editor.recall(editor.readAsw(input));
    }catch(IllegalArgumentException error){throw new IOException("Некорректные параметры ASW",error);}
   },change->{if(pa==owner)owner.offerRecall(before,change,"ASW · "+before.model);},this::fileError);
   return;
  }
  if(request==SAVE_PA_ASW){
   byte[] asw=paExport;paExport=null;
   if(uri!=null&&asw!=null)saveBytes(uri,asw,()->toast("Пресет ASW сохранён"));
   else if(uri!=null)toast("Повторите экспорт пресета");
   return;
  }
  if(request==OPEN_KAPA_BATCH){
   ArchiveSession session=selectingArchive;selectingArchive=null;
   if(result==RESULT_OK&&data!=null){
    if(session==null)toast("Выбери файлы повторно.");else session.read(data);
   }
   return;
  }
  if(request==OPEN_PRESET){
   boolean valid=presetFileTarget!=null&&presetFileTarget==viewTarget()&&presetFileSnapshot==settings;
   presetFileTarget=null;presetFileSnapshot=null;
   if(uri!=null&&!valid){restoreSlot=-1;toast("Сеанс изменился. Выбери файл повторно.");return;}
  }
  if(request==SAVE_RULES||request==LOAD_RULES){transferRules(uri,request==SAVE_RULES);return;}
  if(request==OPEN_PRESET){
   int slot=restoreSlot;
   restoreSlot=-1;
   if(uri!=null&&slot>=0)choosePresetFromFile(slot,uri);
   return;
  }
  if(request==SAVE_KAPA){
   byte[] archive=kapaToSave;kapaToSave=null;
   if(uri!=null&&archive!=null)saveBytes(uri,archive,()->toast("Экспортировано 10 пресетов"));
   else status.setText("Сохранение KAPA отменено");
   if(pa!=null)refreshPa();else {setPresetControls(settings!=null);allowSessionChoice();}
   return;
  }
  if(request==SAVE_LOG){
   String journal=logToSave;logToSave=null;
   if(uri!=null&&journal!=null)saveBytes(uri,journal.getBytes(java.nio.charset.StandardCharsets.UTF_8),()->toast("Журнал сохранён"));
   return;
  }
  if(request==SAVE_FULL_LOG){
   ExchangeTrace trace=selectedLog;selectedLog=null;
   if(uri!=null&&trace==null){toast("Повторите выбор журнала");return;}
   if(uri!=null){
    String report=trace==exchangeTrace?diagnosticHeader():"Kontur Remote · предыдущий сеанс";
    fileJob(()->{
     try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
      if(out==null)throw new IOException("Не удалось открыть файл");
      return trace.export(out,report);
     }
    },saved->toast(saved?"Полный отчёт сохранён":"Сохранён неполный отчёт. Запись журнала прерывалась."),
     error->toast("Отчёт не сохранён. "+(error.getMessage()==null?"Проверьте доступ к файлу.":error.getMessage())));
   }
   return;
  }
  if(request==SAVE_PRESET_BACKUP){
   String name=backupToSave;backupToSave=null;
   if(uri!=null&&name!=null){
    File source=new File(backupFolder(demoFileToSave),name);
    fileJob(()->{
     try(InputStream input=new FileInputStream(source);OutputStream out=getContentResolver().openOutputStream(uri)){
      if(out==null)throw new IOException("Не удалось открыть файл");
      byte[] buffer=new byte[4096];
      for(int n;(n=input.read(buffer))!=-1;)out.write(buffer,0,n);
     }
     return null;
    },unused->toast("Резервная копия сохранена"),this::fileError);
   }
   return;
  }
  if(uri==null)return;
  switch(request){

   case OPEN_BIN:
    fileJob(()->{
     try(InputStream input=getContentResolver().openInputStream(uri)){
      if(input==null)throw new IOException("Не удалось открыть файл");
      return PresetArchive.read(input);
     }
    },records->{
     if(records.length==1){showSnapshot(records[0],"Настройки из файла",null);return;}
     String[] presets=new String[records.length];
     for(int i=0;i<records.length;i++)presets[i]=(i+1)+" · "+Snapshot.name(records[i],2,32);
     new android.app.AlertDialog.Builder(this).setTitle("Пресеты из KAPA")
      .setItems(presets,(dialog,slot)->showSnapshot(records[slot],"Настройки из файла",null)).show();
    },this::fileError);
    break;
   case ORIGINAL:
    File folder=backupFolder(demoFileToSave);
    long originalSerial=deviceSerial;
    boolean demoOriginal=demoFileToSave;
    fileJob(()->{
     byte[] initial=Backup.load(demoOriginal?folder:Backup.originalFolder(folder,originalSerial));
     try(OutputStream out=getContentResolver().openOutputStream(uri)){
      if(out==null)throw new IOException("Не удалось открыть файл");
      Backup.export(out,initial);
     }
     return null;
    },unused->toast("Исходный ZIP сохранён"),this::fileError);
    break;
   case COMPARE:
    byte[] snapshot=settings;
    if(snapshot==null){toast("Сначала считай настройки процессора");return;}
    fileJob(()->{
     try(InputStream in=getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
      if(in==null)throw new IOException("Не удалось открыть BIN-файл");
      byte[] buffer=new byte[4096];
      for(int n;(n=in.read(buffer))!=-1;){
       if(out.size()+n>Protocol.SIZE)throw new IOException("Файл больше "+Protocol.SIZE+" байт");
       out.write(buffer,0,n);
      }
      return Snapshot.compare(out.toByteArray(),snapshot);
     }
    },difference->{
     line("Сравнение внешнего BIN с текущим");
     line(difference);
     toast("Сравнение добавлено в журнал");
    },this::fileError);
    break;
   case SAVE:
    if(settings!=null)saveBytes(uri,settings,()->toast("BIN сохранён"));
    break;
  }
 }
 private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
 @Override protected void onStart(){
  super.onStart();foreground=true;
  for(SeasonDecor layer:decorations)layer.setRunning(true);
  if(monitor!=null&&!channelWrite)monitor.resume();
 }
 @Override protected void onStop(){
  foreground=false;
  for(SeasonDecor layer:decorations)layer.setRunning(false);
  if(pa!=null)pa.release();
  if(monitor!=null)monitor.pause();
  ExchangeTrace trace=exchangeTrace;if(trace!=null)deviceWorker.execute(trace::flushLog);
  super.onStop();
 }
 @Override protected void onDestroy(){
  closing=true;
  if(pa!=null)pa.close();if(paScreen!=null)paScreen.dismiss();
  ConnectionAttempt attempt=connectingDevice;
  if(attempt!=null){connectingDevice=null;attempt.cancel();}
  if(monitor!=null){monitor.stop();monitor=null;}
  deviceWorker.execute(()->{
   closeLive();
   if(exchangeTrace!=null)exchangeTrace.close();
  });
  deviceWorker.shutdown();
  fileWorker.shutdown();
  super.onDestroy();
 }
}

