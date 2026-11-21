"""Exercise physical key ownership, persisted options, wheel bounds and native key edges."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JDK = Path(os.environ.get("JAVA_HOME", "C:/Program Files/Java/jdk-17")) / "bin"
CXX = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"
total = 0
with tempfile.TemporaryDirectory(prefix="mihayou-keys-") as directory:
    work = Path(directory)
    sources = {
        "android/view/KeyEvent.java": """
package android.view;
public class KeyEvent {
  public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MULTIPLE=2,FLAG_SOFT_KEYBOARD=2;
  public static final int KEYCODE_BACK=4,KEYCODE_M=41,KEYCODE_ESCAPE=111,KEYCODE_ENTER=66,
    KEYCODE_NUMPAD_ENTER=160,KEYCODE_TAB=61;
  public int action,code,device=1,flags,repeat;
  public KeyEvent(int action,int code){this.action=action;this.code=code;}
  public int getAction(){return action;} public int getKeyCode(){return code;}
  public int getDeviceId(){return device;} public int getFlags(){return flags;}
  public int getRepeatCount(){return repeat;}
}
""",
        "android/content/Context.java": """
package android.content;
public abstract class Context {
  public static final int MODE_WORLD_READABLE=1;
  public abstract SharedPreferences getSharedPreferences(String name,int mode);
}
""",
        "android/content/SharedPreferences.java": """
package android.content;
public interface SharedPreferences {
  boolean getBoolean(String k,boolean d); float getFloat(String k,float d);
  int getInt(String k,int d); long getLong(String k,long d); Editor edit();
  interface Editor {Editor putBoolean(String k,boolean v);Editor putFloat(String k,float v);
    Editor putInt(String k,int v);Editor putLong(String k,long v);boolean commit();}
}
""",
        "Columbina/Hyposelenia/InputKeysTest.java": r"""
package Columbina.Hyposelenia;
import android.view.KeyEvent;
import android.content.SharedPreferences;
import java.util.HashMap;
public class InputKeysTest {
  static int n;
  static void check(boolean value,String why){n++;if(!value)throw new AssertionError(why);}
  static KeyEvent event(int a,int k){return new KeyEvent(a,k);}
  static class Sink implements GameKeys.Sink {
    boolean accept=true;int mask,calls;
    public boolean keys(int value){mask=value;calls++;return accept;}
  }
  static class Prefs implements SharedPreferences, SharedPreferences.Editor {
    HashMap<String,Object> data=new HashMap<>();boolean success=true;
    public boolean getBoolean(String k,boolean d){return (Boolean)data.getOrDefault(k,d);}
    public float getFloat(String k,float d){return (Float)data.getOrDefault(k,d);}
    public int getInt(String k,int d){return (Integer)data.getOrDefault(k,d);}
    public long getLong(String k,long d){return (Long)data.getOrDefault(k,d);}
    public SharedPreferences.Editor edit(){return this;}
    public SharedPreferences.Editor putBoolean(String k,boolean v){data.put(k,v);return this;}
    public SharedPreferences.Editor putFloat(String k,float v){data.put(k,v);return this;}
    public SharedPreferences.Editor putInt(String k,int v){data.put(k,v);return this;}
    public SharedPreferences.Editor putLong(String k,long v){data.put(k,v);return this;}
    public boolean commit(){return success;}
  }
  public static void main(String[] args) {
    Sink sink=new Sink();GameKeys keys=new GameKeys(sink);
    check(!keys.event(event(0,111),false)&&keys.mask()==0,"inactive input untouched");
    check(!keys.event(event(0,29),true),"ordinary letters untouched");
    KeyEvent virtualBack=event(0,4);virtualBack.device=0;
    check(!keys.event(virtualBack,true)&&keys.mask()==0,"virtual Android Back remains system-owned");
    KeyEvent physicalBack=event(0,4);physicalBack.device=7;
    check(keys.event(physicalBack,true)&&sink.mask==1,"physical Back firmware maps to Escape");
    physicalBack.action=1;
    check(keys.event(physicalBack,true)&&sink.mask==0,"physical Back release is owned");
    check(keys.event(event(0,111),true)&&sink.mask==1,"escape press");
    check(keys.event(event(1,111),false)&&sink.mask==0,"owned release after readiness loss");
    check(!keys.event(event(1,111),true),"unowned release untouched");
    KeyEvent soft=event(0,66);soft.flags=2;
    check(!keys.event(soft,true),"soft keyboard enter belongs to editor");
    check(keys.event(event(0,66),true)&&sink.mask==2,"main enter maps to return");
    check(keys.event(event(0,160),true)&&sink.mask==2,"keypad enter shares return");
    check(keys.event(event(1,66),true)&&sink.mask==2,"one enter release cannot release another");
    check(keys.event(event(1,160),true)&&sink.mask==0,"last enter releases return");
    KeyEvent tab=event(0,61);
    check(keys.event(tab,true)&&sink.mask==4,"tab press");
    int calls=sink.calls;tab.repeat=1;
    check(keys.event(tab,true)&&sink.calls==calls,"held repeats are not duplicate presses");
    keys.clear();check(sink.mask==0&&keys.mask()==0,"focus loss releases all owned keys");
    check(!keys.event(tab,true),"repeat after loss cannot resume old hold");
    tab.repeat=0;tab.device=2;keys.event(tab,true);
    KeyEvent tab2=event(0,61);tab2.device=3;keys.event(tab2,true);
    tab.action=1;keys.event(tab,true);
    check(sink.mask==4,"separate keyboards retain ownership");
    tab2.action=1;keys.event(tab2,true);check(sink.mask==0,"both keyboards released");
    sink.accept=false;
    check(!keys.event(event(0,111),true)&&keys.mask()==0,"unavailable native bridge passes input through");
    check(!keys.event(event(2,66),true),"multiple characters not intercepted");
    WheelPointer wheel=new WheelPointer();
    check(!wheel.start(0,720)&&!wheel.active,"invalid surface not usable");
    check(wheel.start(1280,720)&&wheel.x==640&&wheel.y==360,"wheel starts at center");
    check(wheel.move(10,-20,0)&&wheel.x==640&&wheel.y==360,"zero sensitivity freezes movement");
    check(wheel.move(10,-20,2)&&wheel.x==660&&wheel.y==320,"direction and sensitivity");
    wheel.start(1280,720);check(wheel.x==660,"same hold retains position");
    wheel.move(4000,-4000,10);check(wheel.x==1279&&wheel.y==0,"wheel stays inside view");
    check(!wheel.move(Float.NaN,0,1)&&wheel.x==1279,"nonfinite motion rejected");
    check(!wheel.move(5000,0,1),"implausible motion rejected");
    wheel.clear();check(!wheel.move(1,1,1),"released wheel receives no motion");
    wheel.start(1280,720);check(wheel.x==640&&wheel.y==360,"new tab hold resets origin");
    wheel.start(720,1280);check(wheel.x==360&&wheel.y==640,"resize resets origin");
    check(wheel.move(20,0,100)&&wheel.x==719,"100 sensitivity reaches the configured maximum");
    Prefs prefs=new Prefs();InputSettings config=new InputSettings(prefs);
    check(!config.enabled&&config.sensitivity==1&&!config.fovEnabled&&config.fov==75&&
          !config.fpsEnabled&&config.fps==165&&!config.paimonFollow&&
          !config.disableFog&&!config.disableEventCamera&&!config.hideUid&&
          !config.hideProfileUid&&!config.instantTransmit&&config.revision==0,"fresh install defaults");
    check(InputSettings.save(prefs,true,2.5f,true,110,true,144,
          true,true,true,true,true,true),"persist keyboard, graphics and visual settings");
    config=new InputSettings(prefs);
    check(config.enabled&&config.sensitivity==2.5f&&config.fovEnabled&&config.fov==110&&
          config.fpsEnabled&&config.fps==144&&config.paimonFollow&&config.disableFog&&
          config.disableEventCamera&&config.hideUid&&config.hideProfileUid&&
          config.instantTransmit&&config.revision==1,"game reads saved settings");
    InputSettings menuConfig=new InputSettings(config.menuValues());
    check(menuConfig.enabled&&menuConfig.sensitivity==config.sensitivity&&
          menuConfig.fov==config.fov&&menuConfig.fps==config.fps&&
          menuConfig.disableEventCamera&&menuConfig.hideProfileUid&&menuConfig.instantTransmit,
          "ImGui wire options preserve all saved settings");
    float[] invalid=menuConfig.menuValues();
    check(invalid.length==InputSettings.MENU_VALUE_COUNT,"Java/native option count agrees");
    float[] legacy=java.util.Arrays.copyOf(invalid,12);
    check(!new InputSettings(legacy).instantTransmit,"old snapshots default new option off");
    invalid[12]=Float.NaN;
    check(!new InputSettings(invalid).instantTransmit,"nonfinite instant option is off");
    invalid[2]=Float.NaN;invalid[4]=500;invalid[6]=-1;
    menuConfig=new InputSettings(invalid);
    check(menuConfig.sensitivity==1&&menuConfig.fov==120&&menuConfig.fps==30,
          "native menu snapshots are clamped again at the Java boundary");
    InputSettings.save(prefs,false,.2f,false,20,false,999,
          false,false,false,false,false,false);config=new InputSettings(prefs);
    check(!config.enabled&&!config.fovEnabled&&!config.fpsEnabled&&config.fov==30&&
          config.fps==165&&!config.paimonFollow&&!config.disableFog&&
          !config.disableEventCamera&&!config.hideUid&&!config.hideProfileUid&&
          !config.instantTransmit&&config.revision==2,"disable creates clamped restore request");
    prefs.putFloat(InputSettings.SENSITIVITY,Float.NaN);
    check(new InputSettings(prefs).sensitivity==1,"invalid speed safe default");
    prefs.putFloat(InputSettings.SENSITIVITY,100);
    check(new InputSettings(prefs).sensitivity==100,"100 sensitivity is retained");
    prefs.putFloat(InputSettings.SENSITIVITY,500);
    check(new InputSettings(prefs).sensitivity==100,"speed above 100 is clamped");
    prefs.putFloat(InputSettings.SENSITIVITY,-100);
    check(new InputSettings(prefs).sensitivity==0,"negative speed is clamped to zero");
    prefs.putFloat(InputSettings.FOV,Float.NaN);
    check(new InputSettings(prefs).fov==75,"invalid FOV safe default");
    prefs.putFloat(InputSettings.FOV,500);
    check(new InputSettings(prefs).fov==120,"large FOV clamped");
    prefs.putFloat(InputSettings.FOV,-1);
    check(new InputSettings(prefs).fov==30,"small FOV clamped");
    prefs.putInt(InputSettings.FPS,500);
    check(new InputSettings(prefs).fps==165,"large FPS clamped");
    prefs.putInt(InputSettings.FPS,-1);
    check(new InputSettings(prefs).fps==30,"small FPS clamped");
    prefs.data.put(InputSettings.ENABLED,"corrupt");
    prefs.data.put(InputSettings.FOV_ENABLED,"corrupt");
    prefs.data.put(InputSettings.FPS,"corrupt");
    prefs.data.put(InputSettings.PAIMON_FOLLOW,"corrupt");
    prefs.data.put(InputSettings.HIDE_UID,"corrupt");
    prefs.data.put(InputSettings.INSTANT_TRANSMIT,"corrupt");
    config=new InputSettings(prefs);
    check(!config.enabled&&!config.fovEnabled&&config.fps==165&&
          !config.paimonFollow&&!config.hideUid&&!config.instantTransmit,
          "malformed values fail independently to defaults");
    prefs.data.clear();prefs.success=false;
    check(!InputSettings.save(prefs,true,1,true,90,true,120,
          true,true,true,true,true,true),
          "disk failure is not reported as saved");
    config=new InputSettings((SharedPreferences)null);
    check(!config.enabled&&config.sensitivity==1&&config.fov==75,
          "unavailable game-private settings fall back to disabled defaults");
    System.out.println("PASS: "+n+" settings/key/wheel assertions");
  }
}
""",
    }
    for name, value in sources.items():
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(value, encoding="utf-8")
    for name in ("GameKeys.java", "WheelPointer.java", "InputSettings.java"):
        shutil.copy2(ROOT / "app/src/main/java/Columbina/Hyposelenia" / name,
                     work / "Columbina/Hyposelenia" / name)
    subprocess.run([str(JDK / "javac.exe"), "-encoding", "UTF-8", "-d", str(work),
                    *map(str, work.rglob("*.java"))], check=True)
    result = subprocess.check_output([str(JDK / "java.exe"), "-cp", str(work),
                                      "Columbina.Hyposelenia.InputKeysTest"], text=True)
    print(result.strip())
    total += int(re.search(r"PASS: (\d+)", result)[1])
    native = work / "keys.cpp"
    native.write_text(r"""
#include <cstdio>
#include <cstdlib>
#include <thread>
#include "keyboard_keys.h"
#include "map_pointer.h"
using namespace KeyboardKeys;
int n=0;void check(bool b,const char* s){++n;if(!b){std::fprintf(stderr,"%s\n",s);std::exit(1);}}
int main(){
  State state;
  check(!state.event(1,100),"no heartbeat rejects keys");
  state.foreground(true,100);check(state.event(1,101),"live key accepted");
  state.event(0,102);
  check(state.poll(true,103).mask==1,"quick down kept for one game poll");
  check(state.poll(true,104).mask==0,"quick up delivered on next poll");
  check(state.takeEscape(true,104),"OpenPaimon query consumes queued escape once");
  check(!state.takeEscape(true,104),"consumed escape is not repeated");
  state.event(1,105);state.event(0,106);
  check(state.hasEscape(true,107),"non-Paimon actions leave the edge queued");
  check(state.takeEscape(true,107),"edge remains for OpenPaimon");
  state.event(1,110);state.event(0,111);
  check(!state.takeEscape(true,360),"expired escape is discarded");
  state.foreground(true,400);state.event(1,401);
  state.foreground(false,402);
  check(!state.takeEscape(true,403),"focus loss cancels pending escape");
  state.foreground(true,410);state.event(1,411);
  check(state.takeEscape(true,412),"one OpenPaimon query drains the edge");
  check(!state.takeEscape(true,413),"drained edge cannot duplicate");
  state.foreground(false,414);
  state.foreground(true,500);
  state.event(3,505);check(state.poll(true,506).mask==3,"simultaneous escape and return");
  state.foreground(false,507);check(!state.poll(true,508).valid,"focus loss cancels held keys");
  check(!state.event(4,509)&&!state.wheel(509),"background cannot capture wheel");
  state.foreground(true,510);state.event(4,511);
  check(state.wheel(512),"tab press captures before next poll");
  state.poll(true,512);state.event(0,513);
  check(state.wheel(514),"capture retained until game receives tab up");
  state.poll(true,514);check(!state.wheel(514),"game tab up releases wheel");
  state.event(4,515,false);
  check(!state.wheel(516)&&state.poll(true,516).mask==4,"tab in ordinary menus never captures");
  state.event(0,517);state.poll(true,518);
  state.event(4,520);check(!state.wheel(1100),"stale focus releases wheel");
  check(!state.poll(true,1100).valid,"stale keys discarded");
  state.foreground(true,1200);state.event(1,1201);
  state.foreground(true,1490);check(state.poll(true,1491).mask==0,"stale queued press discarded");
  check(!state.event(8,1492),"unknown key bits rejected");
  state.foreground(false,1500);state.foreground(true,1600);
  state.event(1,1610);state.event(0,1611);
  auto early=state.poll(true,1689);
  check(early.valid&&state.hasEscape(true,1689),
      "Rewired polling never steals the OpenPaimon edge");
  check(state.takeEscape(true,1690),"OpenPaimon still receives the queued edge");
  check(!state.takeEscape(true,1691),"OpenPaimon edge is single-use");
  state.foreground(false,1692);state.foreground(true,1700);
  state.event(1,1710);state.event(0,1711);
  check(state.takeEscape(true,1720),"direct OpenPaimon query consumes before expiry");
  check(state.poll(true,1790).valid,"later Rewired poll remains valid");
  Feed feed;int map[322]{};uint8_t keys[132]{};
  map[27]=7;map[13]=11;map[9]=20;keys[90]=1;
  keys[7]=1;
  check(!feed.apply(1,map,322,keys,132,{true,1})&&keys[7]==1&&keys[90]==1,
      "Rewired feed leaves Escape on the original game path");
  check(feed.apply(1,map,322,keys,132,{true,6})&&keys[7]==1&&keys[11]==1&&keys[20]==1,
      "Return and Tab slots change without touching Escape");
  check(feed.apply(1,map,322,keys,132,{})&&keys[11]==0&&keys[20]==0,
      "capture loss sends a single key up");
  keys[7]=1;check(!feed.apply(1,map,322,keys,132,{})&&keys[7]==1,
      "later original back input not overwritten");
  keys[7]=0;
  check(!feed.apply(1,map,322,keys,132,{true,1})&&keys[7]==0,
      "Rewired feed never injects generic Escape");
  feed.apply(1,map,322,keys,132,{true,2});
  check(!feed.apply(2,map,322,keys,132,{})&&keys[11]==1,
      "do not release into replacement keyboard");
  map[9]=11;check(!feed.apply(2,map,322,keys,132,{true,4}),"ambiguous mapping rejected");
  map[9]=200;check(!feed.apply(2,map,322,keys,132,{true,4}),"invalid slot rejected");
  map[9]=20;check(!feed.apply(2,map,20,keys,132,{true,4}),"short mapping rejected");
  check(!feed.apply(2,map,322,keys,131,{true,4}),"unexpected native values array rejected");
  MapPointer::State mapState;
  check(!mapState.active()&&!mapState.closeNotification(),"map pointer starts idle");
  check(!mapState.position(10,20,0),"inactive map rejects absolute position");
  mapState.publish(true);
  check(mapState.active()&&!mapState.closeNotification(),"physical M activates map pointer");
  check(!mapState.position(-5000,20,0)&&!mapState.position(10,INFINITY,0),
      "invalid map coordinates are rejected");
  check(mapState.position(320,240,0),"active map accepts absolute position");
  auto mapFrame=mapState.beginFrame();
  check(mapFrame.active&&mapFrame.x==320&&mapFrame.y==240&&!mapFrame.down&&!mapFrame.up,
      "map frame exposes absolute Unity position");
  mapState.endFrame();
  mapState.position(330,250,1);
  mapFrame=mapState.beginFrame();
  check(mapFrame.active&&mapFrame.down&&!mapFrame.up,"map press is delivered once");
  mapState.endFrame();
  mapFrame=mapState.beginFrame();
  check(mapFrame.active&&!mapFrame.down&&!mapFrame.up,"held map press has no duplicate edge");
  mapState.endFrame();
  mapState.position(340,260,0);
  mapFrame=mapState.beginFrame();
  check(mapFrame.active&&!mapFrame.down&&mapFrame.up,"map release is delivered once");
  mapState.endFrame();
  MapPointer::State quickMap;
  quickMap.publish(true);
  quickMap.position(100,200,1);quickMap.position(110,210,0);
  auto quickFrame=quickMap.beginFrame();
  check(quickFrame.active&&quickFrame.down&&!quickFrame.up,
      "quick map click retains down for a Process frame");
  quickMap.endFrame();
  quickFrame=quickMap.beginFrame();
  check(quickFrame.active&&!quickFrame.down&&quickFrame.up,
      "quick map click retains up for the next Process frame");
  quickMap.endFrame();
  MapPointer::State closeMap;
  closeMap.publish(true);closeMap.position(50,60,1);
  auto closeFrame=closeMap.beginFrame();
  check(closeFrame.down,"close test starts with delivered down");
  closeMap.endFrame();
  closeMap.gameClosed();
  closeFrame=closeMap.beginFrame();
  check(closeFrame.active&&closeFrame.up,"game close synthesizes one final map up");
  closeMap.endFrame();
  closeFrame=closeMap.beginFrame();
  check(!closeFrame.active,"map release frame is cleared after close");
  closeMap.endFrame();
  mapState.gameClosed();
  check(!mapState.active()&&mapState.closeNotification(),"game ClosePage ends map pointer");
  mapState.publish(true);
  check(!mapState.active()&&mapState.closeNotification(),
      "stale Java true cannot reopen a page closed by the game");
  mapState.publish(false);
  check(!mapState.active()&&!mapState.closeNotification(),"Java acknowledgement clears close notice");
  mapState.publish(true);
  check(mapState.active(),"a later physical M may start a new map session");
  state.foreground(true,2000);
  std::thread producer([&]{for(int i=0;i<1000;i++){state.event(i&7,2001);}});
  for(int i=0;i<1000;i++)state.poll(true,2002);
  producer.join();state.foreground(false,2003);
  check(!state.poll(true,2004).valid,"concurrent events terminate cleanly");
  std::printf("PASS: %d native key assertions\n",n);
}
""", encoding="utf-8")
    executable = work / "keys.exe"
    subprocess.run([CXX, "-std=c++17", "-O0", "-pthread", "-I", str(ROOT / "app/src/main/cpp"),
                    str(native), "-o", str(executable)], check=True)
    result = subprocess.check_output([str(executable)], text=True)
    print(result.strip())
    total += int(re.search(r"PASS: (\d+)", result)[1])
print(f"PASS: {total} input settings/key/wheel assertions")
