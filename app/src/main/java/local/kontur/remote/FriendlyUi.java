package local.kontur.remote;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class FriendlyUi {
 static final int WHITE=Color.WHITE, SKY=0xff0875d8, BLUE=0xff0055c4;

 static final class Colors {
  final boolean dark;
  final int paper,surface,cardEnd,ink,muted,accent,line,tint,red,rose,graph,track;
  Colors(boolean dark){this(dark,false);}
  Colors(boolean dark,boolean tablet){
   this.dark=dark;
   paper=tablet?0xff0f2136:dark?0xff0f1723:0xffedf2f7;
   surface=tablet?0xff1d3854:dark?0xff1d2b3e:0xffffffff;
   cardEnd=tablet?0xff152c45:dark?0xff172335:0xffedf2f7;
   ink=dark?0xffedf4ff:0xff101f36;
   muted=dark?0xffb5c5d8:0xff4b6076;
   accent=dark?0xff83c4ff:BLUE;
   line=tablet?0xff3d6080:dark?0xff3b506b:0xffcbd6e3;
   tint=tablet?0xff284f75:dark?0xff233e60:0xffdceeff;
   red=dark?0xffffa6b0:0xffa4283b;
   rose=dark?0xff502936:0xfffde8ec;
   graph=tablet?0xff152b45:dark?0xff142133:0xfff8fbff;
   track=tablet?0xff35536f:dark?0xff344861:0xffd4dee8;
  }
 }

 private static final Colors LIGHT=new Colors(false), DARK=new Colors(true);
 static final Colors TABLET_DARK=new Colors(true,true);

 static class StyledButton extends Button {
  StyledButton(Context context){super(context);}

  @Override public void setEnabled(boolean enabled){
   super.setEnabled(enabled);
   setAlpha(enabled?1f:0.55f);
  }
 }

 static Colors colors(Context context){
  return (context.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES?DARK:LIGHT;
 }

 private FriendlyUi(){}

 static int dp(Context context,int size){
  return Math.round(size*context.getResources().getDisplayMetrics().density);
 }

 static LinearLayout column(Context context){
  LinearLayout layout=new LinearLayout(context);
  layout.setOrientation(LinearLayout.VERTICAL);
  return layout;
 }

 static TextView text(Context context,CharSequence value,int size,int color){
  TextView text=new TextView(context);
  text.setText(value);
  text.setTextSize(size);
  text.setTextColor(color);
  if(size>=18)text.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
  text.setLineSpacing(dp(context,2),1);
  return text;
 }

 static GradientDrawable surface(Context context,int fill,int radius,int border){
  GradientDrawable shape=new GradientDrawable();
  shape.setColor(fill);
  shape.setCornerRadius(dp(context,radius));
  if(border!=Color.TRANSPARENT)shape.setStroke(dp(context,1),border);
  return shape;
 }

 static Button button(Context context,CharSequence title,boolean primary){
  Button button=new StyledButton(context);
  button.setText(title);
  button.setAllCaps(false);
  button.setTextSize(15);
  button.setLetterSpacing(0);
  button.setMinHeight(dp(context,48));
  button.setMinimumHeight(dp(context,48));
  button.setMinWidth(0);
  button.setMinimumWidth(0);
  button.setGravity(Gravity.CENTER);
  button.setPadding(dp(context,12),dp(context,6),dp(context,12),dp(context,6));
  button.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
  button.setStateListAnimator(null);
  styleButton(button,primary);
  return button;
 }

 static GradientDrawable gradient(Context context,int top,int bottom,int radius,int border){
  GradientDrawable shape=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{top,bottom});
  shape.setCornerRadius(dp(context,radius));
  if(border!=Color.TRANSPARENT)shape.setStroke(dp(context,1),border);
  return shape;
 }

 static void styleButton(Button button,boolean primary){
  Colors colors=colors(button.getContext());
  paintButton(button,primary?SKY:colors.surface,primary?BLUE:colors.cardEnd,
   primary?WHITE:colors.ink,primary?BLUE:colors.line);
 }

 static void paintButton(Button button,int top,int bottom,int ink,int border){
  Context context=button.getContext();
  GradientDrawable background=gradient(context,top,bottom,8,border);
  button.setBackgroundTintList(null);
  button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x387ebbff),background,null));
  button.setTextColor(ink);
 }
}
