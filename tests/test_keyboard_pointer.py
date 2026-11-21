"""Exercise production capture transport/events/ownership with instrumented Views."""
import os
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
jdk = Path(os.environ.get("JAVA_HOME", "C:/Program Files/Java/jdk-17")) / "bin"
with tempfile.TemporaryDirectory(prefix="keyboard-pointer-") as directory:
    work = Path(directory)
    sources = {
        "android/content/Context.java": """
package android.content;
public class Context {}
""",
        "android/os/SystemClock.java": """
package android.os;
public class SystemClock { public static long now=1000; public static long uptimeMillis(){return now;} }
""",
        "android/view/InputDevice.java": """
package android.view;
public class InputDevice { public static final int SOURCE_MOUSE_RELATIVE=0x20004; }
""",
        "android/view/MotionEvent.java": """
package android.view;
public class MotionEvent {
  public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,
    ACTION_HOVER_MOVE=7,ACTION_SCROLL=8,ACTION_BUTTON_PRESS=11,ACTION_BUTTON_RELEASE=12;
  public static final int AXIS_VSCROLL=9,AXIS_HSCROLL=10,AXIS_RELATIVE_X=27,AXIS_RELATIVE_Y=28;
  public static final int BUTTON_PRIMARY=1,BUTTON_SECONDARY=2,BUTTON_TERTIARY=4,BUTTON_BACK=8,BUTTON_FORWARD=16;
  public int action=ACTION_MOVE,source=InputDevice.SOURCE_MOUSE_RELATIVE,buttons=0,actionButton=0;
  public float x,y,v,h,rx,ry;
  public float[][] history=new float[0][];
  public long time=android.os.SystemClock.now;
  public int getActionMasked(){return action;}
  public boolean isFromSource(int s){return (source&s)==s;}
  public int getButtonState(){return buttons;}
  public int getActionButton(){return actionButton;}
  public long getEventTime(){return time;}
  public int getHistorySize(){return history.length;}
  public float getX(){return x;} public float getY(){return y;}
  public float getHistoricalX(int p){return history[p][0];}
  public float getHistoricalY(int p){return history[p][1];}
  public float getAxisValue(int a){return a==9?v:a==10?h:a==27?rx:a==28?ry:0;}
  public float getHistoricalAxisValue(int a,int p){return history[p][a==27?0:1];}
}
""",
        "android/view/PointerIcon.java": """
package android.view;
public class PointerIcon {
  public static final int TYPE_NULL=0,TYPE_ARROW=1000;
  public final int type;
  public PointerIcon(int type){this.type=type;}
  public static PointerIcon getSystemIcon(android.content.Context c,int type){return new PointerIcon(type);}
  @Override public boolean equals(Object other){return other instanceof PointerIcon&&((PointerIcon)other).type==type;}
  @Override public int hashCode(){return type;}
}
""",
        "android/view/View.java": """
package android.view;
public class View {
  public interface OnCapturedPointerListener { boolean onCapturedPointer(View v,MotionEvent e); }
  public java.util.HashMap<Integer,Object> tags=new java.util.HashMap<>();
  public PointerIcon icon;
  public boolean attached=true,focused=true,windowFocus=true,capture=false,autoCapture=true,autoRelease=true;
  public int writes,requests,releases,focusWrites,originalEvents;
  public View root=this,focus=this;
  public OnCapturedPointerListener originalListener;
  public PointerIcon getPointerIcon(){return icon;}
  public void setPointerIcon(PointerIcon icon){writes++;this.icon=icon;}
  public boolean isAttachedToWindow(){return attached;}
  public View getRootView(){return root;}
  public View findFocus(){return focus;}
  public boolean hasWindowFocus(){return windowFocus;}
  public boolean hasPointerCapture(){return capture;}
  public Object getTag(int key){return tags.get(key);}
  public void setTag(int key,Object value){tags.put(key,value);}
  public void requestPointerCapture(){requests++;if(autoCapture)grant(true);}
  public void releasePointerCapture(){releases++;if(autoRelease)grant(false);}
  public void grant(boolean value){capture=value;if(this instanceof ViewGroup)((ViewGroup)this).dispatchPointerCaptureChanged(value);}
  public void requestFocus(){focusWrites++;focus=this;}
}
""",
        "android/view/ViewGroup.java": """
package android.view;
import de.robv.android.xposed.XC_MethodHook.MethodHookParam;
import de.robv.android.xposed.XposedHelpers;
public class ViewGroup extends View {
  public boolean dispatchCapturedPointerEvent(MotionEvent event){
    MethodHookParam p=XposedHelpers.before("dispatchCapturedPointerEvent",this,event);
    if(p.returnEarly)return (Boolean)p.result;
    originalEvents++;if(originalListener!=null)return originalListener.onCapturedPointer(this,event);
    return false;
  }
  public void dispatchPointerCaptureChanged(boolean value){XposedHelpers.after("dispatchPointerCaptureChanged",this,value);}
}
""",
        "android/app/Activity.java": """
package android.app;
public class Activity {
  public final android.view.ViewGroup decor=new android.view.ViewGroup();
  public class Window { public android.view.View getDecorView(){return decor;} }
  public Window getWindow(){return new Window();}
}
""",
        "de/robv/android/xposed/XC_MethodHook.java": """
package de.robv.android.xposed;
public class XC_MethodHook {
  public static class MethodHookParam {
    public Object thisObject,result;public Object[] args;public boolean returnEarly;
    public void setResult(Object value){result=value;returnEarly=true;}
  }
  protected void beforeHookedMethod(MethodHookParam p){}
  protected void afterHookedMethod(MethodHookParam p){}
}
""",
        "de/robv/android/xposed/XposedHelpers.java": """
package de.robv.android.xposed;
import java.util.HashMap;
public class XposedHelpers {
  static HashMap<String,XC_MethodHook> hooks=new HashMap<>();
  public static void findAndHookMethod(Class<?> c,String n,Object... args){hooks.put(n,(XC_MethodHook)args[args.length-1]);}
  public static XC_MethodHook.MethodHookParam before(String n,Object self,Object... args){
    XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.thisObject=self;p.args=args;
    if(hooks.containsKey(n))hooks.get(n).beforeHookedMethod(p);return p;
  }
  public static void after(String n,Object self,Object... args){
    XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.thisObject=self;p.args=args;
    if(hooks.containsKey(n))hooks.get(n).afterHookedMethod(p);
  }
}
""",
        "de/robv/android/xposed/XposedBridge.java": """
package de.robv.android.xposed;
public class XposedBridge { public static void log(String s){throw new AssertionError(s);} }
""",
        "Columbina/Hyposelenia/PointerTransportTest.java": """
package Columbina.Hyposelenia;
public class PointerTransportTest {
  public static android.app.Activity prepare(){
    GamePointerCapture.install();android.app.Activity a=new android.app.Activity();GamePointerCapture.prepare(a);return a;
  }
}
""",
        "Columbina/Hyposelenia/PointerTest.java": """
package Columbina.Hyposelenia;
import android.view.View;
import android.view.PointerIcon;
import android.view.MotionEvent;
import android.view.ViewGroup;
public class PointerTest {
  static int assertions;
  static void check(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
  static int type(View v){return v.icon==null?-1:v.icon.type;}
  static class Sink implements KeyboardMousePointer.Sink {
    int wanted=2,status,calls,cancels;boolean captured;
    float x,y,v,h;int buttons;
    public int mode(){return wanted;}
    public void capture(boolean active,int s){captured=active;status=s;}
    public void motion(float x,float y,float v,float h,int buttons){this.x=x;this.y=y;this.v=v;this.h=h;this.buttons=buttons;calls++;}
    public void cancel(){buttons=0;cancels++;}
  }
  public static void main(String[] args){
    ViewGroup root=Columbina.Hyposelenia.PointerTransportTest.prepare().decor;
    Sink sink=new Sink();
    KeyboardMousePointer p=new KeyboardMousePointer(new android.content.Context(),sink);
    View game=new View(),overlay=new View();
    game.root=overlay.root=root;
    root.focus=game;
    overlay.icon=new PointerIcon(1002);
    p.update(game,overlay,0);
    check(game.writes==0&&overlay.writes==0,"disabled pointer leaves views untouched");
    p.update(game,overlay,2);
    check(type(game)==0&&type(overlay)==0,"gameplay hides both surfaces");
    check(root.capture&&sink.captured&&root.requests==1,"actual window capture granted");
    check(root.focus==game&&root.focusWrites==0,"existing keyboard focus retained");
    p.update(game,overlay,2);
    check(game.writes==1&&overlay.writes==1,"unchanged hide has no redundant writes");
    p.update(game,overlay,1);
    check(type(game)==1000&&type(overlay)==1000,"menu shows an arrow on both surfaces");
    check(!root.capture&&!sink.captured&&root.getTag(KeyboardMousePointer.RECEIVER)==null,"menu releases capture and receiver");
    p.update(game,overlay,0);
    check(game.icon==null&&type(overlay)==1002,"restore null and custom original icons");
    p.update(game,overlay,2);game.icon=new PointerIcon(1004);
    p.update(game,overlay,0);
    check(type(game)==1004,"preserve Unity update before release");
    p.update(game,overlay,2);game.icon=new PointerIcon(1008);
    p.update(game,overlay,2);p.clear();
    check(type(game)==1008,"reapplied hide restores latest Unity icon");
    p.update(game,overlay,2);View replacement=new View();replacement.root=root;
    p.update(replacement,overlay,2);
    check(type(game)==1008&&type(replacement)==0,"replacement releases old surface first");
    p.clear();
    check(replacement.icon==null&&type(overlay)==1002,"replacement icon restored");
    p.update(game,overlay,2);game.attached=false;
    p.update(game,overlay,2);
    check(type(game)==1008&&type(overlay)==1002,"detach releases all owned icons");
    game.attached=true;p.update(game,overlay,2);
    p.update(null,overlay,2);
    check(type(game)==1008&&type(overlay)==1002,"missing game releases overlay too");
    View.OnCapturedPointerListener unity=(v,e)->false;
    root.originalListener=unity;
    p.update(game,overlay,2);
    MotionEvent e=new MotionEvent();e.x=5;e.y=-3;e.history=new float[][]{{2,1},{4,2}};
    int original=root.originalEvents;
    check(root.dispatchCapturedPointerEvent(e),"captured event consumed at window root");
    check(sink.x==11&&sink.y==0,"current and historical relative motion summed once");
    check(root.originalEvents==original&&root.originalListener==unity,"relative coordinates never reach Unity absolute path; listener unchanged");
    e=new MotionEvent();e.action=MotionEvent.ACTION_BUTTON_PRESS;e.x=999;e.y=777;e.buttons=31;
    root.dispatchCapturedPointerEvent(e);
    check(sink.x==0&&sink.y==0&&sink.buttons==31,"button event never repeats stale motion; all mouse buttons map");
    e=new MotionEvent();e.action=MotionEvent.ACTION_BUTTON_PRESS;
    e.actionButton=MotionEvent.BUTTON_PRIMARY;e.buttons=0;
    root.dispatchCapturedPointerEvent(e);
    check(sink.buttons==1,"press action button repairs an empty button-state snapshot");
    e=new MotionEvent();e.action=MotionEvent.ACTION_MOVE;e.buttons=0;
    root.dispatchCapturedPointerEvent(e);
    check(sink.buttons==1,"empty move snapshot does not drop an edge-tracked hold");
    e=new MotionEvent();e.action=MotionEvent.ACTION_BUTTON_RELEASE;
    e.actionButton=MotionEvent.BUTTON_PRIMARY;e.buttons=MotionEvent.BUTTON_PRIMARY;
    root.dispatchCapturedPointerEvent(e);
    check(sink.buttons==0,"release action button removes a stale held-state snapshot");
    e=new MotionEvent();e.action=MotionEvent.ACTION_SCROLL;e.v=2;e.h=-1;e.x=500;
    root.dispatchCapturedPointerEvent(e);
    check(sink.v==2&&sink.h==-1&&sink.x==0,"scroll independently forwarded");
    e=new MotionEvent();e.source=0x100008;e.x=800;e.y=600;
    root.dispatchCapturedPointerEvent(e);
    check(sink.x==0&&sink.y==0,"absolute touchpad coordinates are not camera motion");
    e.rx=3;e.ry=2;root.dispatchCapturedPointerEvent(e);
    check(sink.x==3&&sink.y==2,"explicit relative touchpad axes accepted");
    int calls=sink.calls;e.time-=300;root.dispatchCapturedPointerEvent(e);
    check(sink.calls==calls,"stale Android event is not replayed");
    root.grant(false);
    check(!sink.captured,"OS capture loss clears native state immediately");
    p.update(game,overlay,2);
    check(type(game)==1000,"pending capture must not merely hide the cursor");
    android.os.SystemClock.now+=501;p.update(game,overlay,2);
    check(root.capture&&sink.captured,"lost capture reacquires without focus stealing");
    sink.wanted=1;calls=sink.calls;root.dispatchCapturedPointerEvent(new MotionEvent());
    check(!root.capture&&!sink.captured&&sink.calls==calls,"live game menu policy releases before forwarding any more motion");
    sink.wanted=2;p.update(game,overlay,2);root.windowFocus=false;
    root.dispatchCapturedPointerEvent(new MotionEvent());
    check(!root.capture&&!sink.captured,"focus loss flushes and releases");
    root.windowFocus=true;p.update(game,overlay,2);
    e=new MotionEvent();e.action=MotionEvent.ACTION_BUTTON_PRESS;
    e.actionButton=MotionEvent.BUTTON_PRIMARY;root.dispatchCapturedPointerEvent(e);
    int cancels=sink.cancels;
    e=new MotionEvent();e.action=MotionEvent.ACTION_CANCEL;root.dispatchCapturedPointerEvent(e);
    check(!root.capture&&!sink.captured&&sink.cancels==cancels+1,
        "cancel releases held buttons and pending motion");
    p.clear();root.autoCapture=false;p.update(game,overlay,2);
    check(!root.capture&&!sink.captured&&type(game)==1000,"denied or asynchronous capture keeps visible arrow");
    int requests=root.requests;p.update(game,overlay,2);
    check(root.requests==requests,"capture retries are throttled");
    p.clear();check(root.releases>0&&root.getTag(KeyboardMousePointer.RECEIVER)==null,"disable cancels pending request");
    root.autoCapture=true;root.capture=true;int releases=root.releases;
    p.update(game,overlay,2);p.clear();
    check(root.capture&&root.releases==releases,"preexisting capture is never taken over or released");
    root.capture=false;root.setTag(KeyboardMousePointer.READY,null);
    p.update(game,overlay,2);check(!root.capture&&sink.status==3,"missing APK transport never traps a pointer");
    p.clear();root.setTag(KeyboardMousePointer.READY,Boolean.TRUE);
    root.focus=null;p.update(game,overlay,2);
    check(!root.capture&&root.focusWrites==0,"missing focus does not steal keyboard focus");
    p.clear();root.focus=game;p.update(game,overlay,2);
    root.autoRelease=false;calls=sink.calls;original=root.originalEvents;p.clear();
    root.dispatchCapturedPointerEvent(new MotionEvent());
    check(sink.calls==calls&&root.originalEvents==original,"in-flight relative event during asynchronous release is discarded");
    check(root.getTag(KeyboardMousePointer.RECEIVER)!=null,"receiver remains until OS acknowledges release");
    root.grant(false);
    check(root.getTag(KeyboardMousePointer.RECEIVER)==null,"OS release acknowledgement removes draining receiver");
    root.autoRelease=true;p.update(game,overlay,2);
    root.setTag(KeyboardMousePointer.RECEIVER,unity);p.clear();
    check(root.getTag(KeyboardMousePointer.RECEIVER)==unity,"later receiver is preserved");
    check(root.capture,"capture handed to another receiver is not cancelled");
    root.capture=false;
    root.setTag(KeyboardMousePointer.RECEIVER,null);
    original=root.originalEvents;root.dispatchCapturedPointerEvent(new MotionEvent());
    check(root.originalEvents==original+1,"unowned capture dispatch remains original");
    sink.wanted=3;p.update(game,null,3);
    check(root.capture&&sink.captured&&type(game)==0,"wheel captures with no visible overlay");
    e=new MotionEvent();e.x=12;e.y=-8;calls=sink.calls;
    root.dispatchCapturedPointerEvent(e);
    check(sink.calls==calls+1&&sink.x==12&&sink.y==-8,"wheel deltas reach the input sink");
    releases=root.releases;sink.wanted=2;p.update(game,null,2);
    check(root.capture&&root.releases==releases,"Tab release returns to camera without losing capture");
    sink.wanted=1;p.update(game,null,1);
    check(!root.capture&&type(game)==1000,"ordinary menu still releases the mouse");
    p.clear();check(type(game)==1008,"no-overlay mode restores original surface icon");
    System.out.println("PASS: "+assertions+" Android capture/transport/ownership assertions");
  }
}
""",
    }
    for name, text in sources.items():
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
    subprocess.run([
        str(jdk / "javac.exe"), "-encoding", "UTF-8", "-d", str(work),
        str(root / "app/src/main/java/Columbina/Hyposelenia/KeyboardMousePointer.java"),
        str(root / "app/src/main/java/Columbina/Hyposelenia/GamePointerCapture.java"),
        *[str(work / name) for name in sources],
    ], check=True)
    subprocess.run([str(jdk / "java.exe"), "-cp", str(work), "Columbina.Hyposelenia.PointerTest"], check=True)
