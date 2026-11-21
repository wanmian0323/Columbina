package Columbina.Hyposelenia;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

/** Small, dependency-free native design system. All dimensions are density independent. */
final class LauncherTheme {
    static final int BG=0xff10151e, PANEL=0xf21b2431, RAISED=0xff263142,
            TEXT=0xfff6f3eb, MUTED=0xffa9b5c7, GOLD=0xffe9c484,
            INK=0xff292317, LINE=0x24d8e4f8, GREEN=0xff96d5bb, RED=0xffffb5b1;
    static int dp(Context c,float value){return Math.round(value*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable shape(Context c,int color,int radius,int border){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(c,radius));
        if(border!=0)d.setStroke(dp(c,1),border);return d;
    }
    static Drawable ripple(Context c,int color,int radius,int border){
        return new RippleDrawable(ColorStateList.valueOf(0x26ffffff),shape(c,color,radius,border),shape(c,0xffffffff,radius,0));
    }
    static TextView text(Context c,String value,int size,int color,boolean strong){
        TextView t=new TextView(c);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setIncludeFontPadding(false);t.setLineSpacing(dp(c,3),1);
        t.setTypeface(Typeface.create(strong?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        return t;
    }
    static void styleButton(Button b,boolean primary){
        Context c=b.getContext();b.setAllCaps(false);b.setTextSize(14);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
                new int[]{primary?0x88292317:0x77f6f3eb,primary?INK:TEXT}));
        b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));b.setMinimumWidth(0);b.setMinWidth(0);
        b.setPadding(dp(c,16),dp(c,12),dp(c,16),dp(c,12));
        b.setBackground(ripple(c,primary?GOLD:RAISED,16,primary?0:LINE));
        press(b,true);
    }
    static void press(View v,boolean motion){
        if(!motion){v.setStateListAnimator(null);v.setScaleX(1);v.setScaleY(1);return;}
        StateListAnimator state=new StateListAnimator();
        AnimatorSet down=new AnimatorSet();down.playTogether(ObjectAnimator.ofFloat(v,"scaleX",.975f),
                ObjectAnimator.ofFloat(v,"scaleY",.975f));down.setDuration(100);
        AnimatorSet up=new AnimatorSet();up.playTogether(ObjectAnimator.ofFloat(v,"scaleX",1),
                ObjectAnimator.ofFloat(v,"scaleY",1));up.setDuration(190);
        state.addState(new int[]{android.R.attr.state_pressed,android.R.attr.state_enabled},down);
        state.addState(new int[]{},up);v.setStateListAnimator(state);
    }
    static Drawable icon(String kind,int color){return new Icon(kind,color);}
    private static final class Icon extends Drawable {
        final String kind;final Paint p=new Paint(3);final Path path=new Path();
        Icon(String kind,int color){this.kind=kind;p.setColor(color);p.setStrokeWidth(1.6f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
        void line(Canvas c,float...v){path.reset();path.moveTo(v[0],v[1]);for(int i=2;i<v.length;i+=2)path.lineTo(v[i],v[i+1]);c.drawPath(path,p);}
        void box(Canvas c,float x,float y,float w,float h,float r){c.drawRoundRect(new RectF(x,y,x+w,y+h),r,r,p);}
        @Override public void draw(Canvas c){
            c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);
            p.setStyle(Paint.Style.STROKE);
            switch(kind){
                case "home":line(c,3,10,12,3,21,10,21,21,15,21,15,14,9,14,9,21,3,21,3,10);break;
                case "user":c.drawCircle(12,8,3.5f,p);path.reset();path.moveTo(4,21);path.cubicTo(4,11,20,11,20,21);c.drawPath(path,p);break;
                case "news":box(c,4,3,16,18,2);line(c,8,7,16,7);line(c,8,11,16,11);line(c,8,15,12,15);line(c,8,18,16,18);break;
                case "calendar":box(c,3,5,18,16,3);line(c,8,3,8,7);line(c,16,3,16,7);line(c,3,11,21,11);line(c,8,16,11,19,17,14);break;
                case "play":line(c,9,5,19,12,9,19,9,5);break;
                case "arrow":line(c,5,12,19,12,14,7);line(c,19,12,14,17);break;
                case "back":line(c,15,5,8,12,15,19);break;
                case "chevron":line(c,9,6,15,12,9,18);break;
                case "close":line(c,6,6,18,18);line(c,6,18,18,6);break;
                case "plus":line(c,12,5,12,19);line(c,5,12,19,12);break;
                case "refresh":c.drawArc(new RectF(4,4,20,20),35,290,false,p);line(c,20,3,20,8,15,8);break;
                case "cloud":path.reset();path.moveTo(6,19);path.cubicTo(-1,18,1,9,7,10);path.cubicTo(6,1,20,2,19,11);path.cubicTo(25,12,22,20,17,19);path.close();c.drawPath(path,p);break;
                case "check":line(c,5,12,10,17,20,6);break;
                case "shield":line(c,12,3,20,6,19,16,12,22,5,16,4,6,12,3);line(c,8,12,11,15,16,9);break;
                case "search":c.drawCircle(10,10,6,p);line(c,15,15,21,21);break;
                case "settings":for(int i=0;i<3;i++){int y=5+i*7;line(c,3,y,21,y);c.drawCircle(i==1?8:16,y,2.3f,p);}break;
                case "book":line(c,12,6,8,4,3,4,3,19,8,19,12,21,16,19,21,19,21,4,16,4,12,6,12,21);break;
                case "moon":path.reset();path.moveTo(17,3);path.cubicTo(2,-1,0,20,13,21);path.cubicTo(19,22,23,16,22,12);path.cubicTo(15,17,9,8,17,3);c.drawPath(path,p);break;
                case "game":box(c,3,6,18,14,5);line(c,8,10,8,16);line(c,5,13,11,13);c.drawCircle(16,11,1,p);c.drawCircle(19,15,1,p);break;
                default:line(c,12,2,15,9,22,12,15,15,12,22,9,15,2,12,9,9,12,2);break;
            }
            c.restore();
        }
        @Override public void setAlpha(int a){p.setAlpha(a);invalidateSelf();}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);invalidateSelf();}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
