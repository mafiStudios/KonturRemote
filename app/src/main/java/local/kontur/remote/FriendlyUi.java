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
  final int season,primary;
  Colors(boolean dark){
   season=-1;this.dark=dark;primary=BLUE;
   paper=dark?0xff0f1723:0xffedf2f7;
   surface=dark?0xff1d2b3e:0xffffffff;
   cardEnd=dark?0xff172335:0xffedf2f7;
   ink=dark?0xffedf4ff:0xff101f36;
   muted=dark?0xffb5c5d8:0xff4b6076;
   accent=dark?0xff83c4ff:BLUE;
   line=dark?0xff3b506b:0xffcbd6e3;
   tint=dark?0xff233e60:0xffdceeff;
   red=dark?0xffffa6b0:0xffa4283b;
   rose=dark?0xff502936:0xfffde8ec;
   graph=dark?0xff142133:0xfff8fbff;
   track=dark?0xff344861:0xffd4dee8;
  }
  Colors(int season,int bg,int start,int end,int border,int text,int muted,int accent,int primary,int track){
   this.season=season;dark=true;paper=bg;surface=start;cardEnd=end;line=border;ink=text;
   this.muted=muted;this.accent=accent;this.primary=primary;this.track=track;
   tint=end;graph=bg;red=0xffffa6b0;rose=0xff502936;
  }
  int backdrop(){return season<0?paper:Color.TRANSPARENT;}
 }
 private static final Colors LIGHT=new Colors(false), DARK=new Colors(true);
 private static final Colors[] SEASONS={
  new Colors(0,0xff101d2a,0xff1b2c3d,0xff203447,0xff3a5368,0xffebf4fb,0xffacc4db,0xffa9d6f1,0xff0055c4,0xff3e586c),
  new Colors(1,0xff122226,0xff1a3033,0xff223b3b,0xff3b5c5a,0xffeaf8f3,0xffabcdc5,0xff94cfc1,0xff28655e,0xff3e5855),
  new Colors(2,0xff142c4b,0xff244366,0xff2c4b6e,0xff456184,0xffebf4fb,0xffbccfe5,0xffa2d1f8,0xff2d61a3,0xff3b5575),
  new Colors(3,0xff1b2028,0xff2a303b,0xff303949,0xff4e5969,0xfff4f1eb,0xffc2c1ba,0xffd8b48a,0xff765839,0xff515763),
  new Colors(4,0xff132820,0xff203b31,0xff25473b,0xff45695a,0xfff3f8ec,0xffb9d2c2,0xffe3c47c,0xff28664f,0xff436155)
 };
 static Colors palette(int mode,int season){return mode==1?LIGHT:mode==2?DARK:SEASONS[season];}
 interface PaletteOwner {Colors activePalette();}

 static class StyledButton extends Button {
  boolean primary;
  StyledButton(Context context){super(context);}

  @Override public void setEnabled(boolean enabled){
   super.setEnabled(enabled);
   setAlpha(enabled?1f:0.55f);
  }
 }

 static Colors colors(Context context){
  Context owner=context;
  while(owner instanceof android.content.ContextWrapper){
   if(owner instanceof PaletteOwner)return ((PaletteOwner)owner).activePalette();
   owner=((android.content.ContextWrapper)owner).getBaseContext();
  }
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
  if(button instanceof StyledButton)((StyledButton)button).primary=primary;
  paintButton(button,primary?(colors.season<0?SKY:colors.primary):colors.surface,primary?colors.primary:colors.cardEnd,
   primary?WHITE:colors.ink,primary?colors.primary:colors.line);
 }

 static void paintButton(Button button,int top,int bottom,int ink,int border){
  Context context=button.getContext();
  GradientDrawable background=gradient(context,top,bottom,8,border);
  button.setBackgroundTintList(null);
  button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x387ebbff),background,null));
  button.setTextColor(ink);
 }
}
