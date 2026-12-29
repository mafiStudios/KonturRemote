package local.kontur.remote;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class PlaybackCard extends LinearLayout {
 private static final String[] DEMO_TRACKS={"Night Drive","Blue Hour","Afterglow"};
 private static final ExecutorService ARTWORK=Executors.newSingleThreadExecutor();
 private final SharedPreferences preferences;
 private final MediaSessionManager manager;
 private final ComponentName access;
 private final boolean demo;
 private final TextView title,source,note;
 private final LinearLayout strip,info,buttons;
 private final ImageView cover;
 private final Button previous,toggle,next,grant;
 private final Handler ui=new Handler(Looper.getMainLooper());
 private List<MediaController> sessions=Collections.emptyList();
 private MediaController current;
 private MediaMetadata shownMetadata;
 private boolean listening,demoPlaying=true;
 private int artworkGeneration,demoTrack;
 private final MediaSessionManager.OnActiveSessionsChangedListener changed=this::selectSession;
 private final MediaController.Callback updates=new MediaController.Callback(){
  @Override public void onMetadataChanged(MediaMetadata value){displaySession();}
  @Override public void onPlaybackStateChanged(PlaybackState value){displaySession();}
  @Override public void onSessionDestroyed(){refresh();}
 };

 PlaybackCard(Context context,boolean demo){
  super(context);
  this.demo=demo;
  preferences=context.getSharedPreferences("playback",Context.MODE_PRIVATE);
  manager=(MediaSessionManager)context.getSystemService(Context.MEDIA_SESSION_SERVICE);
  access=new ComponentName(context,MediaAccessService.class);
  FriendlyUi.Colors colors=FriendlyUi.colors(context);
  setOrientation(VERTICAL);
  setBackground(FriendlyUi.gradient(context,colors.surface,colors.cardEnd,14,colors.line));
  setPadding(dp(6),dp(5),dp(6),dp(5));
  strip=new LinearLayout(context);
  strip.setGravity(Gravity.CENTER_VERTICAL);
  addView(strip,new LayoutParams(-1,-2));
  info=new LinearLayout(context);
  info.setGravity(Gravity.CENTER_VERTICAL);
  android.widget.FrameLayout art=new android.widget.FrameLayout(context);
  art.setBackground(FriendlyUi.surface(context,colors.surface,9,colors.line));
  note=FriendlyUi.text(context,"♫",24,colors.accent);
  note.setGravity(Gravity.CENTER);
  art.addView(note,new android.widget.FrameLayout.LayoutParams(-1,-1));
  cover=new ImageView(context);
  cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
  cover.setClipToOutline(true);
  cover.setBackground(FriendlyUi.surface(context,colors.surface,9,colors.line));
  cover.setVisibility(GONE);
  art.addView(cover,new android.widget.FrameLayout.LayoutParams(-1,-1));
  info.addView(art,new LayoutParams(dp(42),dp(42)));
  LinearLayout names=new LinearLayout(context);
  names.setOrientation(VERTICAL);names.setPadding(dp(9),0,0,0);
  title=FriendlyUi.text(context,"Музыка",16,colors.ink);
  title.setLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
  names.addView(title);
  source=FriendlyUi.text(context,"",12,colors.muted);
  source.setLines(1);source.setEllipsize(TextUtils.TruncateAt.END);
  names.addView(source);
  info.addView(names,new LayoutParams(0,-2,1));
  strip.addView(info,new LayoutParams(0,-2,1));
  buttons=new LinearLayout(context);
  strip.addView(buttons,new LayoutParams(dp(142),-2));
  previous=action(buttons,"‹","Предыдущий трек",false,1);
  toggle=action(buttons,"Ⅱ","Пауза",true,1);
  next=action(buttons,"›","Следующий трек",false,1);
  previous.setOnClickListener(v->transport(-1));
  next.setOnClickListener(v->transport(1));
  toggle.setOnClickListener(v->transport(0));
  grant=FriendlyUi.button(context,"Включить управление музыкой",false);
  LayoutParams permission=new LayoutParams(-1,dp(40));permission.topMargin=dp(6);
  addView(grant,permission);
  grant.setOnClickListener(v->new AlertDialog.Builder(context).setTitle("Управление музыкой")
   .setMessage("Разреши Kontur Remote доступ к уведомлениям в Android. Он нужен для названия трека, обложки и кнопок плеера.")
   .setNegativeButton("Отмена",null).setPositiveButton("Открыть настройки",(dialog,which)->{
    try{context.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}
    catch(android.content.ActivityNotFoundException error){
     android.widget.Toast.makeText(context,"Открой доступ к уведомлениям в настройках Android",android.widget.Toast.LENGTH_LONG).show();
    }
   }).show());
  source.setOnClickListener(v->choosePlayer());
  setCompact(false);
  if(demo)displayDemo();else empty("Открой плеер",false);
 }

 private Button action(LinearLayout row,String text,String description,boolean primary,float weight){
  Button button=FriendlyUi.button(getContext(),text,primary);
  button.setContentDescription(description);
  button.setPadding(0,0,0,0);
  button.setTextSize(20);
  button.setSingleLine(true);
  LayoutParams size=new LayoutParams(0,dp(44),weight);
  if(row.getChildCount()>0)size.setMarginStart(dp(5));
  row.addView(button,size);
  return button;
 }

 void setCompact(boolean compact){
  title.setLines(1);
  title.setTextSize(compact?14:15);
 }

 @Override protected void onMeasure(int widthSpec,int heightSpec){
  int room=MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
  // Keep the text column and controls at a stable width while titles and play state change.
  boolean stacked=room<dp(286)||getResources().getConfiguration().fontScale>=1.3f;
  int orientation=stacked?VERTICAL:HORIZONTAL;
  if(strip.getOrientation()!=orientation){
   strip.setOrientation(orientation);
   info.setLayoutParams(stacked?new LayoutParams(-1,-2):new LayoutParams(0,-2,1));
   LayoutParams row=new LayoutParams(stacked?-1:dp(142),-2);
   row.topMargin=stacked?dp(4):0;
   buttons.setLayoutParams(row);
  }
  super.onMeasure(widthSpec,heightSpec);
 }

 @Override protected void onAttachedToWindow(){super.onAttachedToWindow();refresh();}

 @Override public void onWindowFocusChanged(boolean focused){
  super.onWindowFocusChanged(focused);
  if(focused)refresh();
 }

 @Override protected void onWindowVisibilityChanged(int visibility){
  super.onWindowVisibilityChanged(visibility);
  if(manager==null||demo||!isAttachedToWindow())return;
  if(visibility==VISIBLE)refresh();
  else{stopListening();bind(null);}
 }

 @Override protected void onDetachedFromWindow(){
  stopListening();bind(null);showArtwork(null);artworkGeneration++;super.onDetachedFromWindow();
 }

 private void stopListening(){
  if(listening)manager.removeOnActiveSessionsChangedListener(changed);
  listening=false;
 }

 private void refresh(){
  if(demo){displayDemo();return;}
  if(manager==null){empty("Плеер недоступен",false);return;}
  try{
   List<MediaController> available=manager.getActiveSessions(access);
   if(!listening){
    manager.addOnActiveSessionsChangedListener(changed,access,ui);
    listening=true;
   }
   selectSession(available);
  }catch(SecurityException error){
   stopListening();sessions=Collections.emptyList();bind(null);empty("Подключи плеер Android",true);
  }
 }

 private void selectSession(List<MediaController> available){
  if(!isAttachedToWindow())return;
  sessions=available==null?Collections.emptyList():new ArrayList<>(available);
  String preferred=preferences.getString("source","");
  MediaController selected=null;
  for(MediaController session:sessions){
   if(preferred.isEmpty()||preferred.equals(session.getPackageName())){selected=session;break;}
  }
  bind(selected);
  if(current==null){
   empty(preferred.isEmpty()?"Открой плеер":"Выбранный плеер недоступен",false);
  }else displaySession();
 }

 private void bind(MediaController controller){
  if(current==controller||current!=null&&controller!=null&&current.getSessionToken().equals(controller.getSessionToken()))return;
  if(current!=null)current.unregisterCallback(updates);
  current=controller;
  showArtwork(null);
  if(current!=null)current.registerCallback(updates,ui);
 }

 private void choosePlayer(){
  if(demo||sessions.isEmpty())return;
  List<String> packages=new ArrayList<>();
  for(MediaController session:sessions){
   String name=session.getPackageName();
   if(!packages.contains(name))packages.add(name);
  }
  CharSequence[] choices=new CharSequence[packages.size()+1];
  choices[0]="Активный плеер Android";
  for(int i=0;i<packages.size();i++)choices[i+1]=appName(packages.get(i));
  new AlertDialog.Builder(getContext()).setTitle("Источник музыки")
   .setSingleChoiceItems(choices,packages.indexOf(preferences.getString("source",""))+1,(dialog,which)->{
    preferences.edit().putString("source",which==0?"":packages.get(which-1)).apply();
    dialog.dismiss();refresh();
   }).setNegativeButton("Отмена",null).show();
 }

 private String appName(String packageName){
  PackageManager apps=getContext().getPackageManager();
  try{return apps.getApplicationLabel(apps.getApplicationInfo(packageName,0)).toString();}
  catch(PackageManager.NameNotFoundException error){return packageName;}
 }

 private void displayDemo(){
  title.setText(DEMO_TRACKS[demoTrack]);source.setText("Midnight Coast · Демо-плеер");
  grant.setVisibility(GONE);
  controls(true,true,true,demoPlaying);
 }

 private void empty(String message,boolean permission){
  title.setText(message);
  source.setText(sessions.isEmpty()?"": "Выбрать другой источник ▾");
  source.setVisibility(sessions.isEmpty()?INVISIBLE:VISIBLE);
  grant.setVisibility(permission?VISIBLE:GONE);
  controls(false,false,false,false);showArtwork(null);
 }

 private void displaySession(){
  if(current==null)return;
  MediaMetadata metadata=current.getMetadata();
  MediaDescription description=metadata==null?null:metadata.getDescription();
  CharSequence track=description==null?null:description.getTitle();
  String player=appName(current.getPackageName());
  CharSequence artist=description==null?null:description.getSubtitle();
  title.setText(TextUtils.isEmpty(track)?"Название трека недоступно":track);
  source.setVisibility(VISIBLE);
  source.setText((TextUtils.isEmpty(artist)?player:artist+" · "+player)+" ▾");
  grant.setVisibility(GONE);
  showArtwork(metadata);
  PlaybackState state=current.getPlaybackState();
  long actions=state==null?0:state.getActions();
  boolean playing=isPlaying(state);
  controls((actions&PlaybackState.ACTION_SKIP_TO_PREVIOUS)!=0,
   (actions&PlaybackState.ACTION_SKIP_TO_NEXT)!=0,
   (actions&(PlaybackState.ACTION_PLAY_PAUSE|(playing?PlaybackState.ACTION_PAUSE:PlaybackState.ACTION_PLAY)))!=0,
   playing);
 }

 private static boolean isPlaying(PlaybackState state){
  return state!=null&&(state.getState()==PlaybackState.STATE_PLAYING||state.getState()==PlaybackState.STATE_BUFFERING);
 }

 private void controls(boolean canPrevious,boolean canNext,boolean canToggle,boolean playing){
  previous.setEnabled(canPrevious);next.setEnabled(canNext);toggle.setEnabled(canToggle);
  toggle.setText(playing?"Ⅱ":"▶");
  toggle.setContentDescription(playing?"Пауза":"Играть");
 }

 private void transport(int direction){
  if(demo){
   if(direction==0)demoPlaying=!demoPlaying;
   else demoTrack=(demoTrack+direction+DEMO_TRACKS.length)%DEMO_TRACKS.length;
   displayDemo();return;
  }
  MediaController session=current;
  if(session==null)return;
  try{
   MediaController.TransportControls controls=session.getTransportControls();
   if(direction<0)controls.skipToPrevious();
   else if(direction>0)controls.skipToNext();
   else{
    PlaybackState state=session.getPlaybackState();
    boolean playing=isPlaying(state);
    long action=playing?PlaybackState.ACTION_PAUSE:PlaybackState.ACTION_PLAY;
    if(state!=null&&(state.getActions()&action)!=0){
     if(playing)controls.pause();else controls.play();
    }else{
     session.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
     session.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
    }
   }
  }catch(RuntimeException error){refresh();}
 }

 private void showArtwork(MediaMetadata metadata){
  if(shownMetadata==metadata)return;
  shownMetadata=metadata;
  int generation=++artworkGeneration;
  cover.setImageDrawable(null);cover.setVisibility(GONE);note.setVisibility(VISIBLE);
  if(metadata==null)return;
  MediaDescription description=metadata.getDescription();
  Bitmap bitmap=description.getIconBitmap();
  if(bitmap!=null){
   int edge=Math.max(bitmap.getWidth(),bitmap.getHeight());
   setArtwork(edge<=256?bitmap:Bitmap.createScaledBitmap(bitmap,
    Math.max(1,bitmap.getWidth()*256/edge),Math.max(1,bitmap.getHeight()*256/edge),true));
   return;
  }
  Uri uri=description.getIconUri();
  if(uri==null||!("content".equals(uri.getScheme())||"android.resource".equals(uri.getScheme())))return;
  ARTWORK.execute(()->{
   Bitmap image=loadArtwork(uri);
   if(image!=null)ui.post(()->{if(generation==artworkGeneration&&isAttachedToWindow())setArtwork(image);});
  });
 }

 private Bitmap loadArtwork(Uri uri){
  BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
  try(InputStream input=getContext().getContentResolver().openInputStream(uri)){
   if(input==null)return null;
   BitmapFactory.decodeStream(input,null,options);
  }catch(IOException|RuntimeException error){return null;}
  options.inJustDecodeBounds=false;options.inSampleSize=1;
  while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>512)options.inSampleSize*=2;
  try(InputStream input=getContext().getContentResolver().openInputStream(uri)){
   return input==null?null:BitmapFactory.decodeStream(input,null,options);
  }catch(IOException|RuntimeException error){return null;}
 }

 private void setArtwork(Bitmap bitmap){cover.setImageBitmap(bitmap);cover.setVisibility(VISIBLE);note.setVisibility(GONE);}
 private int dp(int value){return FriendlyUi.dp(getContext(),value);}
}
