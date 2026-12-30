package local.kontur.remote;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;

/** Background only. All distances, including the speeds below, are in dp. */
final class SeasonDecor extends View {
    private static final int WINTER=0, SPRING=1, SUMMER=2, AUTUMN=3, HOLIDAY=4;
    private static final int[] FLOWERS={0xffec98be,0xffbe9bef,0xffffb49d,0xffffdc84};
    private static final int[] LEAVES={0xffeda743,0xffd9743d,0xffffcc66,0xffb4643e};
    private static final int[] LIGHTS={0xffff6867,0xff62dc89,0xffcb8de9,0xffffd05e,0xff6eafff};
    private static final long HALF_PERIOD=13500, TRANSITION=2500;
    private final int season;
    private final float density;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG), horizon=new Paint();
    private final Path cloud=new Path(), bird=new Path(), ovalLeaf=new Path(), maple=new Path();
    private final Path wires=new Path();
    private final float[] lampX=new float[64], lampY=new float[64];
    private final Runnable tick=this::invalidate;
    private int lampCount;
    private float width,height;
    private boolean requested,active;
    private long accumulated,started;

    SeasonDecor(Context context,int season){
        super(context);
        this.season=season;
        density=getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
        setClickable(false);
        setSaveEnabled(false);
        if(season==SUMMER){
            cloud.moveTo(-19,7);
            cloud.cubicTo(-28,5,-26,-4,-18,-5);
            cloud.cubicTo(-17,-10,-12,-12,-8,-11);
            cloud.cubicTo(-2,-20,11,-16,13,-8);
            cloud.cubicTo(18,-8,21,-5,21,-2);
            cloud.cubicTo(30,0,25,10,17,7);
            cloud.quadTo(12,11,6,7);
            cloud.quadTo(0,11,-6,7);
            cloud.quadTo(-13,11,-19,7);
            cloud.close();
            bird.moveTo(-5,-2.5f);
            bird.quadTo(-2,-2,0,0);
            bird.quadTo(2,-2,5,-2.5f);
        }else if(season==AUTUMN){
            ovalLeaf.moveTo(-7,0);
            ovalLeaf.quadTo(-1,-8,7,0);
            ovalLeaf.quadTo(-1,8,-7,0);
            ovalLeaf.close();
            maple.moveTo(-6,0);
            maple.lineTo(-5,-4);maple.lineTo(-2,-3);maple.lineTo(0,-6);
            maple.lineTo(1,-3);maple.lineTo(7,0);maple.lineTo(1,3);
            maple.lineTo(0,6);maple.lineTo(-2,3);maple.lineTo(-5,4);
            maple.close();
        }
    }

    void setRunning(boolean running){
        requested=running;
        updateClock();
    }

    private boolean animationsEnabled(){
        if(Build.VERSION.SDK_INT>=26&&!ValueAnimator.areAnimatorsEnabled())return false;
        try{
            return Settings.Global.getFloat(getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,1f)>=1f;
        }catch(SecurityException unavailable){return false;}
    }

    private void updateClock(){
        boolean next=requested&&isAttachedToWindow()&&isShown()&&getWindowVisibility()==VISIBLE
                &&hasWindowFocus()&&animationsEnabled();
        if(next==active)return;
        active=next;
        if(active){
            started=SystemClock.uptimeMillis();
            invalidate();
        }else stopClock();
    }

    private void stopClock(){
        accumulated+=SystemClock.uptimeMillis()-started;
        removeCallbacks(tick);
    }

    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();updateClock();}
    @Override protected void onDetachedFromWindow(){
        if(active){active=false;stopClock();}
        super.onDetachedFromWindow();
    }
    @Override protected void onWindowVisibilityChanged(int visibility){
        super.onWindowVisibilityChanged(visibility);updateClock();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);updateClock();
    }
    @Override protected void onVisibilityChanged(View view,int visibility){
        super.onVisibilityChanged(view,visibility);updateClock();
    }

    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        width=w/density;height=h/density;
        if(season==SUMMER&&h>0)
            horizon.setShader(new LinearGradient(0,0,0,height,0xff19395d,0xff324f71,Shader.TileMode.CLAMP));
        if(season==HOLIDAY){
            wires.rewind();
            lampCount=Math.min(32,Math.max(8,Math.round(width/29)));
            for(int row=0;row<2;row++){
                float from=row==0?.025f:.94f,to=row==0?.405f:.575f;
                float middle=(from+to)*.5f+.17f;
                wires.moveTo(0,from*height);
                wires.quadTo(width/2,middle*height,width,to*height);
                for(int i=0;i<lampCount;i++){
                    int j=row*lampCount+i;
                    float x=(i+.5f)/lampCount,y=1-x;
                    lampX[j]=width*x;
                    lampY[j]=(y*y*from+2*x*y*middle+x*x*to)*height;
                }
            }
        }
    }

    @Override protected void onDraw(Canvas canvas){
        long elapsed=accumulated+(active?SystemClock.uptimeMillis()-started:0);
        double seconds=elapsed*.001;
        // Slow motion uses elapsed time, not frame count. Align wakeups with display frames.
        long delay=season==SPRING?200:season==SUMMER?166:125;
        canvas.save();
        canvas.scale(density,density);
        switch(season){
            case WINTER:case AUTUMN:fall(canvas,seconds);break;
            case SPRING:blossoms(canvas,seconds);break;
            case SUMMER:sky(canvas,seconds);break;
            case HOLIDAY:
                lights(canvas,elapsed);
                // No frames are needed while the two circuits hold a steady brightness.
                delay=Math.max(delay,HALF_PERIOD-TRANSITION-elapsed%HALF_PERIOD);
                break;
        }
        canvas.restore();
        if(active){removeCallbacks(tick);postOnAnimationDelayed(tick,delay);}
    }

    // Stable positions throughout each cycle and across relayouts, without a timer per object.
    private static float unit(int key){
        key=(key^(key>>>16))*0x7feb352d;
        key=(key^(key>>>15))*0x846ca68b;
        return ((key^(key>>>16))>>>8)/16777216f;
    }
    private static float smooth(float value){
        float t=Math.min(1,Math.max(0,value));
        return t*t*(3-2*t);
    }

    private void fall(Canvas c,double seconds){
        boolean snow=season==WINTER;
        int count=snow?24:16;
        for(int i=0;i<count;i++){
            int seed=97*i+17;
            float portion=unit(seed);
            float speed=snow?.9f+portion*2.1f:.8f+portion*1.6f;
            double position=(i+unit(seed+2))/count+seconds*speed/(height+32);
            double drift=Math.sin(seconds*.12+seed);
            float x=unit(seed+13+(int)position*37)*width+(float)drift*6;
            float y=(float)(position%1)*(height+32)-16;
            if(snow){
                float radius=1+portion*1.65f;
                ink.setColor(0xffc5eaff);
                ink.setAlpha(92+(int)(145*portion));
                if(i%5==0){
                    ink.setStrokeWidth(1);
                    c.drawLine(x-radius,y,x+radius,y,ink);
                    c.drawLine(x-radius*.5f,y-radius,x+radius*.5f,y+radius,ink);
                    c.drawLine(x-radius*.5f,y+radius,x+radius*.5f,y-radius,ink);
                }else c.drawCircle(x,y,radius,ink);
            }else{
                c.save();c.translate(x,y);c.rotate(180*unit(seed+4)+(float)drift*10);
                float scale=.62f+.52f*portion;c.scale(scale,scale);
                ink.setColor(LEAVES[i%4]);ink.setAlpha(125+(int)(108*portion));
                c.drawPath(i%3==0?maple:ovalLeaf,ink);
                ink.setColor(0x9a754524);ink.setStrokeWidth(.65f);
                c.drawLine(-9,0,5,0,ink);
                c.restore();
            }
        }
    }

    private void blossoms(Canvas c,double seconds){
        for(int i=0;i<12;i++){
            double cycle=25+15*unit(i+90);
            double phase=seconds/cycle+(i+.5)/12;
            int seed=89*i+(int)phase*71+501;
            float t=(float)((phase%1)*cycle);
            float fade=smooth(t/5)*smooth((float)(cycle-3-t)/5);
            if(fade<=0)continue;
            float x=unit(seed+3)*width;
            if(i%3==0)x=(i%2==0?8:width-8);
            float y=unit(seed+9)*height;
            float r=3.3f+1.9f*unit(seed);
            ink.setColor(FLOWERS[i%4]);ink.setAlpha((int)(228*fade));
            c.drawCircle(x,y-r,r*.85f,ink);
            c.drawCircle(x-r,y-r*.25f,r*.85f,ink);
            c.drawCircle(x+r,y-r*.25f,r*.85f,ink);
            c.drawCircle(x-r*.6f,y+r*.9f,r*.85f,ink);
            c.drawCircle(x+r*.6f,y+r*.9f,r*.85f,ink);
            ink.setColor(0xffffda86);ink.setAlpha((int)(250*fade));
            c.drawCircle(x,y,r*.7f,ink);
        }
    }

    private void sky(Canvas c,double seconds){
        c.drawRect(0,0,width,height,horizon);
        ink.setStyle(Paint.Style.FILL);
        for(int i=0;i<3;i++){
            float speed=i==0?.55f:i==1?.73f:.9f;
            float start=i==0?.63f:i==1?.84f:.14f;
            float x=(float)((start*width+35+seconds*speed)%(width+70))-35;
            float y=i==0?38:i==1?19:height-14;
            float scale=i==0?1:i==1?.78f:1.1f;
            c.save();c.translate(x,y);c.scale(scale,scale);
            ink.setColor(0x58afdaff);c.drawPath(cloud,ink);c.restore();
        }
        float x=(float)((.73*width+60+seconds*1.4)%(width+120))-60;
        ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(.8f);ink.setColor(0xb7d6efff);
        for(int i=0;i<3;i++){
            c.save();c.translate(x+18*i,21+10*i);
            c.scale(1,(float)(.91+.41*Math.sin(seconds*(2*Math.PI/7)+i)));
            c.drawPath(bird,ink);c.restore();
        }
    }

    private void lights(Canvas c,long elapsed){
        float first=1-smooth((elapsed%HALF_PERIOD-(HALF_PERIOD-TRANSITION))/(float)TRANSITION);
        if((elapsed/HALF_PERIOD)%2==1)first=1-first;
        ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(.85f);
        ink.setColor(0x946f947e);c.drawPath(wires,ink);
        ink.setStyle(Paint.Style.FILL);
        for(int i=0;i<lampCount*2;i++){
            float x=lampX[i],y=lampY[i]+6;
            float brightness=(i%2==0?first:1-first);
            ink.setColor(0xff355246);c.drawLine(x,y-6,x,y,ink);
            ink.setColor(0xff223b30);c.drawCircle(x,y,4,ink);
            if(brightness<=0)continue;
            ink.setColor(LIGHTS[i%LIGHTS.length]);
            ink.setAlpha((int)(18*brightness));c.drawCircle(x,y,12,ink);
            ink.setAlpha((int)(39*brightness));c.drawCircle(x,y,7,ink);
            ink.setAlpha((int)(245*brightness));c.drawCircle(x,y,4,ink);
            ink.setColor(0xffffffff);ink.setAlpha((int)(180*brightness));
            c.drawCircle(x-1,y-1,1.1f,ink);
        }
    }

    static Drawable hat(Context context){
        final float dp=context.getResources().getDisplayMetrics().density;
        Drawable hat=new Drawable(){
            private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path cap=new Path();
            private int opacity=255;
            {
                cap.moveTo(2,16);cap.lineTo(7,5);cap.lineTo(19,1);
                cap.lineTo(30,8);cap.lineTo(22,7);cap.lineTo(18,16);cap.close();
            }
            @Override public void draw(Canvas c){
                c.save();c.translate(getBounds().left,getBounds().top);
                c.scale(getBounds().width()/34f,getBounds().height()/20f);
                paint.setColor(0xffe85662);paint.setAlpha(opacity);c.drawPath(cap,paint);
                paint.setColor(0xfff6f8fa);paint.setAlpha(opacity);
                c.drawRoundRect(0,13,22,19,3,3,paint);
                c.drawCircle(30,9,3.7f,paint);c.restore();
            }
            @Override public void setAlpha(int a){opacity=a;invalidateSelf();}
            @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);invalidateSelf();}
            @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
            @Override public int getIntrinsicWidth(){return Math.round(34*dp);}
            @Override public int getIntrinsicHeight(){return Math.round(20*dp);}
        };
        hat.setBounds(0,0,hat.getIntrinsicWidth(),hat.getIntrinsicHeight());
        return hat;
    }
}
