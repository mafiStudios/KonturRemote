package local.kontur.remote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import static local.kontur.remote.FriendlyUi.*;

final class SignalMeter extends LinearLayout {
 private final TextView value, reduction;
 private final Bar bar;
 private long valueKey=MeterPresentation.MISSING;

 SignalMeter(Context context,String name,boolean hasCompression){
  super(context);
  FriendlyUi.Colors colors=FriendlyUi.colors(context);
  setOrientation(VERTICAL);
  setPadding(0,dp(9),0,dp(7));
  LinearLayout title=new LinearLayout(context);
  title.setGravity(Gravity.CENTER_VERTICAL);
  TextView label=text(name,14,colors.ink);
  label.setSingleLine(true);
  label.setEllipsize(android.text.TextUtils.TruncateAt.END);
  title.addView(label,new LayoutParams(0,-2,1));
  value=text("Нет данных",13,colors.accent);
  value.setGravity(Gravity.END);
  title.addView(value,new LayoutParams(dp(93),-2));
  addView(title);
  bar=new Bar(context);
  LayoutParams size=new LayoutParams(-1,dp(11));
  size.topMargin=dp(5);
  addView(bar,size);
  if(hasCompression){
   reduction=text("",11,colors.muted);
   setCompressionText(null,0);
   addView(reduction);
  }else reduction=null;
 }

 void update(Protocol.MeterReading sample,int channel){
  double level=sample==null||channel<0||channel>=sample.levels.length?Double.NaN:sample.levels[channel];
  long nextKey=MeterPresentation.key(level,true);
  if(nextKey!=valueKey){valueKey=nextKey;value.setText(MeterPresentation.label(nextKey,true,Locale.getDefault()));}
  bar.setLevel(level);
  if(reduction!=null)setCompressionText(sample,channel-8);
 }

 private void setCompressionText(Protocol.MeterReading sample,int output){
  double db=sample==null||output<0||output>=sample.compression.length?Double.NaN:sample.compression[output];
  String amount=!Double.isFinite(db)?"Нет данных":db>30?"> 30 дБ":String.format(Locale.getDefault(),"%.1f дБ",db);
  String next="Компрессия · "+amount;
  if(!next.contentEquals(reduction.getText()))reduction.setText(next);
 }

 private TextView text(String content,int size,int color){
  TextView view=new TextView(getContext());
  view.setText(content);view.setTextSize(size);view.setTextColor(color);
  return view;
 }

 private int dp(int size){return Math.round(size*getResources().getDisplayMetrics().density);}

 private static final class Bar extends View {
  private static final int SEGMENTS=32;
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final PeakHold hold=new PeakHold();
  private int filled,peak;
  private final int empty;

  Bar(Context context){super(context);empty=FriendlyUi.colors(context).track;}
  void setLevel(double level){
   int next=MeterPresentation.missing(level)?0:(int)Math.ceil(SEGMENTS*Math.max(0,Math.min(1,(level+45)/63)));
   int marker=hold.update(next,MeterPresentation.missing(level),android.os.SystemClock.elapsedRealtime());
   if(filled!=next||peak!=marker){filled=next;peak=marker;invalidate();}
  }
  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   float step=getWidth()/(float)SEGMENTS;
   float gap=Math.min(step*0.25f,2*getResources().getDisplayMetrics().density);
   for(int i=0;i<SEGMENTS;i++){
    paint.setColor(i>=filled&&i!=peak-1?empty:i>=28?0xffe65059:i>=23?0xffefa14f:SKY);
    canvas.drawRoundRect(i*step,0,(i+1)*step-gap,getHeight(),gap,gap,paint);
   }
  }
 }
}
