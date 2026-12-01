package local.kontur.remote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

final class SignalMeter extends LinearLayout {
 private static final int LIGHT=0xffe6f0fa, MUTED=0xffa4bacd;
 private final TextView value, reduction;
 private final Bar bar;

 SignalMeter(Context context,String name,boolean hasCompression){
  super(context);
  setOrientation(VERTICAL);
  setPadding(0,dp(9),0,dp(7));
  LinearLayout title=new LinearLayout(context);
  title.setGravity(Gravity.CENTER_VERTICAL);
  TextView label=text(name,14,LIGHT);
  label.setSingleLine(true);
  label.setEllipsize(android.text.TextUtils.TruncateAt.END);
  title.addView(label,new LayoutParams(0,-2,1));
  value=text("—",13,LIGHT);
  value.setGravity(Gravity.END);
  title.addView(value,new LayoutParams(dp(93),-2));
  addView(title);
  bar=new Bar(context);
  LayoutParams size=new LayoutParams(-1,dp(11));
  size.topMargin=dp(5);
  addView(bar,size);
  if(hasCompression){
   reduction=text("",11,MUTED);
   setCompressionText(null,0);
   addView(reduction);
  }else reduction=null;
 }

 void update(Protocol.MeterReading sample,int channel){
  double level=sample==null?Double.NaN:sample.levels[channel];
  value.setText(Double.isNaN(level)?"—":level<-60?"< −60 dBu":String.format(Locale.getDefault(),"%+.1f dBu",level));
  bar.setLevel(level);
  if(reduction!=null)setCompressionText(sample,channel-8);
 }

 private void setCompressionText(Protocol.MeterReading sample,int output){
  String amount=sample==null?"—":sample.compression[output]>30?"> 30 дБ":
   String.format(Locale.getDefault(),"%.1f дБ",sample.compression[output]);
  reduction.setText("Компрессия · "+amount);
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
  private int filled;

  Bar(Context context){super(context);}
  void setLevel(double level){
   int next=Double.isNaN(level)?0:(int)Math.ceil(SEGMENTS*Math.max(0,Math.min(1,(level+45)/63)));
   if(filled!=next){filled=next;invalidate();}
  }
  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   float step=getWidth()/(float)SEGMENTS;
   float gap=Math.min(step*0.25f,2*getResources().getDisplayMetrics().density);
   for(int i=0;i<SEGMENTS;i++){
    paint.setColor(i>=filled?0xff26394b:i>=28?0xffff8290:i>=23?0xffffc078:0xff72e2cb);
    canvas.drawRoundRect(i*step,0,(i+1)*step-gap,getHeight(),gap,gap,paint);
   }
  }
 }
}
