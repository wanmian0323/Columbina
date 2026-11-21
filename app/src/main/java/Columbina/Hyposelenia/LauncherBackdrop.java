package Columbina.Hyposelenia;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** Original vector fallback: never a blank screen when the official wallpaper is unavailable. */
final class LauncherBackdrop extends View {
    private final Paint p=new Paint(3);
    private final Path path=new Path();
    LauncherBackdrop(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight();if(w==0||h==0)return;
        p.setShader(new LinearGradient(0,0,w,h,new int[]{0xff182638,0xff304453,0xff10151e},null,Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p);
        p.setShader(new RadialGradient(w*.8f,h*.23f,w*.7f,new int[]{0x676f9ab1,0x002c4158},null,Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p);p.setShader(null);
        p.setColor(0xffd5dfdd);c.drawCircle(w*.79f,h*.23f,Math.min(w,h)*.075f,p);
        p.setColor(0xff354b60);c.drawCircle(w*.815f,h*.213f,Math.min(w,h)*.071f,p);
        p.setColor(0x75dce9f2);
        for(int i=0;i<38;i++){
            float x=((i*97+33)%997)/997f*w,y=((i*79+71)%587)/1000f*h;
            c.drawCircle(x,y,i%5==0?1.7f:1,p);
        }
        mountain(c,w,h,.64f,0xff344d5d,0);mountain(c,w,h,.76f,0xff263d50,1);
        mountain(c,w,h,.89f,0xff182a3b,2);
        p.setShader(new LinearGradient(0,h*.35f,0,h,new int[]{0x0010151e,0xff10151e},null,Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p);p.setShader(null);
    }
    private void mountain(Canvas c,float w,float h,float level,int color,int seed){
        path.reset();path.moveTo(0,h);
        for(int i=0;i<=10;i++)path.lineTo(w*i/10f,h*(level-((i*7+seed*3)%6)*.025f));
        path.lineTo(w,h);path.close();p.setColor(color);c.drawPath(path,p);
    }
}
