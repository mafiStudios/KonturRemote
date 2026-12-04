package local.kontur.remote;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class FriendlyUi {
 static final int WHITE=Color.WHITE, SKY=0xff0875d8, BLUE=0xff0055c4;

 static final class Colors {
  final boolean dark;
  final int paper,surface,cardEnd,ink,muted,accent,line,tint,disabled,red,rose,graph,track;
  Colors(boolean dark){
   this.dark=dark;
   paper=dark?0xff0f1723:0xffedf2f7;
   surface=dark?0xff1d2b3e:0xffffffff;
   cardEnd=dark?0xff172335:0xffedf2f7;
   ink=dark?0xffedf4ff:0xff101f36;
   muted=dark?0xffb5c5d8:0xff4b6076;
   accent=dark?0xff83c4ff:BLUE;
   line=dark?0xff3b506b:0xffcbd6e3;
   tint=dark?0xff233e60:0xffdceeff;
   disabled=dark?0xff283748:0xffe6ebf0;
   red=dark?0xffffa6b0:0xffa4283b;
   rose=dark?0xff502936:0xfffde8ec;
   graph=dark?0xff142133:0xfff8fbff;
   track=dark?0xff344861:0xffd4dee8;
  }
 }

 private static final Colors LIGHT=new Colors(false), DARK=new Colors(true);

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
  Button button=new Button(context);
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
  Colors colors=colors(context);
  StateListDrawable background=new StateListDrawable();
  background.addState(new int[]{-android.R.attr.state_enabled},surface(context,colors.disabled,8,colors.line));
  background.addState(new int[0],gradient(context,top,bottom,8,border));
  RippleDrawable ripple=new RippleDrawable(ColorStateList.valueOf(0x387ebbff),background,null);
  button.setBackgroundTintList(null);
  button.setBackground(ripple);
  int[] state=button.getDrawableState();
  ripple.setState(state);
  background.setState(state);
  button.setTextColor(new ColorStateList(
   new int[][]{new int[]{-android.R.attr.state_enabled},new int[0]},new int[]{colors.muted,ink}));
 }
}
