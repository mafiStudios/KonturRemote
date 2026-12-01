package local.kontur.remote;

import android.content.Context;
import android.content.res.ColorStateList;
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
 static final int PAPER=0xfff5f7f4, WHITE=Color.WHITE, INK=0xff152e28, MUTED=0xff526860;
 static final int TEAL=0xff13624d, TEAL_SOFT=0xffe6f4eb, LINE=0xffdce7df;
 static final int DISABLED=0xffedf1ed, DISABLED_INK=0xff607265;
 static final int ROSE=0xfffae7e5, RED=0xff8a3030;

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
  colorButton(button,primary?TEAL:TEAL_SOFT,primary?WHITE:TEAL,14);
  return button;
 }

 static void colorButton(Button button,int paint,int ink,int radius){
  Context context=button.getContext();
  StateListDrawable background=new StateListDrawable();
  background.addState(new int[]{-android.R.attr.state_enabled},surface(context,DISABLED,radius,Color.TRANSPARENT));
  background.addState(new int[0],surface(context,paint,radius,Color.TRANSPARENT));
  button.setBackgroundTintList(null);
  button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2613624d),background,null));
  button.setTextColor(new ColorStateList(
   new int[][]{new int[]{-android.R.attr.state_enabled},new int[0]},new int[]{DISABLED_INK,ink}));
 }
}
