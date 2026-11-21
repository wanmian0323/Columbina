"""Exercise FOV/FPS ownership, replacement and restoration using production C++ state."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CXX = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"

with tempfile.TemporaryDirectory(prefix="mihayou-graphics-") as directory:
    work = Path(directory)
    source = work / "graphics.cpp"
    source.write_text(r"""
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <string>
#include <vector>
#include "graphics_settings.h"
using namespace GraphicsSettings;

int checks=0;
void check(bool value,const char* why){
  ++checks;if(!value){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}
}

struct CameraState {
  Camera camera{};
  float value=60;
  bool alive=true, readable=true, writable=true;
};

struct Event {
  char kind;
  int object;
  float value;
};

struct FakeApi {
  std::vector<CameraState> cameras;
  std::vector<Event> events;
  Camera current{};
  int targetFps=60;
  bool fpsReadable=true, fpsWritable=true, restoreWritable=true;

  Camera add(int object,float value) {
    Camera camera{uintptr_t(object),uintptr_t(object+1000),true};
    cameras.push_back({camera,value,true,true,true});
    return camera;
  }
  CameraState* find(const Camera& camera) {
    for(auto& state:cameras)if(sameCamera(state.camera,camera))return &state;
    return nullptr;
  }
  Camera mainCamera() {
    auto* state=find(current);
    return state&&state->alive?state->camera:Camera{};
  }
  bool alive(const Camera& camera) {
    auto* state=find(camera);
    return state&&state->alive&&sameCamera(state->camera,camera);
  }
  bool fov(const Camera& camera,float& value) {
    auto* state=find(camera);
    if(!state||!state->alive||!state->readable||!reasonableFov(state->value))return false;
    value=state->value;return true;
  }
  bool setFov(const Camera& camera,float expected,float value) {
    auto* state=find(camera);
    if(!state||!state->alive||!state->readable||!state->writable||
       !closeFov(state->value,expected)||!reasonableFov(value))return false;
    state->value=value;events.push_back({'f',int(camera.object),value});return true;
  }
  bool fps(int& value) {
    if(!fpsReadable||!reasonableFps(targetFps))return false;
    value=targetFps;return true;
  }
  bool setFps(int expected,int value) {
    if(!fpsWritable||targetFps!=expected||value<30||value>165)return false;
    targetFps=value;events.push_back({'g',0,float(value)});return true;
  }
  bool restoreFps(int expected,int value) {
    if(!restoreWritable||targetFps!=expected||!reasonableFps(value))return false;
    targetFps=value<=0?30:value;
    events.push_back({'g',0,float(value)});
    if(value<=0){targetFps=value;events.push_back({'u',0,float(value)});}
    return targetFps==value;
  }
};

int main(){
  {
    Settings a=sanitize({true,std::numeric_limits<float>::quiet_NaN(),true,999,7});
    check(a.fov==75&&a.fps==165&&a.revision==7,"invalid and high settings clamp");
    Settings b=sanitize({true,1,true,-1,8});
    check(b.fov==30&&b.fps==30,"low settings clamp");
    Configuration configuration;
    auto initial=configuration.snapshot();
    check(!initial.fovEnabled&&!initial.fpsEnabled&&initial.revision==0,"atomic defaults");
    configuration.set(true,130,true,200);
    auto changed=configuration.snapshot();
    check(changed.fovEnabled&&changed.fov==120&&changed.fpsEnabled&&changed.fps==165&&
          changed.revision>initial.revision,"atomic snapshot is complete and versioned");
  }
  {
    FakeApi api;auto first=api.add(100,75);auto second=api.add(200,60);api.current=first;
    Controller controller;
    Settings settings{true,90,false,165,2};
    check(controller.hasWork(settings),"enabled FOV requests a tick");
    controller.update(api,settings);
    check(controller.fovOwned()&&api.find(first)->value==90,"first camera captured and changed");
    check(api.events.size()==1&&api.events[0].kind=='f'&&api.events[0].object==100,
          "FOV setter called once");
    controller.update(api,settings);
    check(api.events.size()==1,"stable FOV has no redundant write");
    Settings stale=settings;stale.fov=100;
    controller.update(api,stale);
    check(api.find(first)->value==90,"same revision cannot tear a setting snapshot");
    stale.revision=4;controller.update(api,stale);
    check(api.find(first)->value==100&&api.events.size()==2,"new revision updates target only");
    api.current=second;controller.update(api,stale);
    check(api.find(first)->value==75&&api.find(second)->value==100,
          "camera replacement restores old and captures new");
    check(api.events.size()==4&&api.events[2].object==100&&api.events[2].value==75&&
          api.events[3].object==200&&api.events[3].value==100,
          "replacement restoration precedes new-camera write");
    Settings off=stale;off.fovEnabled=false;off.revision=6;controller.update(api,off);
    check(!controller.fovOwned()&&api.find(second)->value==60,"disable restores new camera original");
    check(!controller.hasWork(off),"fully restored graphics becomes idle");
  }
  {
    FakeApi api;auto camera=api.add(300,70);api.current=camera;Controller controller;
    Settings on{true,95,false,165,2};controller.update(api,on);
    api.find(camera)->value=80;
    Settings off=on;off.fovEnabled=false;off.revision=4;size_t writes=api.events.size();
    controller.update(api,off);
    check(!controller.fovOwned()&&api.find(camera)->value==80&&api.events.size()==writes,
          "later game FOV is never overwritten by old snapshot");
  }
  {
    FakeApi api;auto camera=api.add(400,65);api.current=camera;Controller controller;
    Settings on{true,100,false,165,2};controller.update(api,on);
    api.find(camera)->writable=false;
    Settings off=on;off.fovEnabled=false;off.revision=4;controller.update(api,off);
    check(controller.fovOwned()&&api.find(camera)->value==100,"failed FOV restore remains pending");
    api.find(camera)->writable=true;controller.update(api,off);
    check(!controller.fovOwned()&&api.find(camera)->value==65,"pending FOV restore retries");
  }
  {
    FakeApi api;auto invalid=api.add(500,std::numeric_limits<float>::quiet_NaN());
    api.current=invalid;Controller controller;Settings on{true,90,false,165,2};
    controller.update(api,on);
    check(!controller.fovOwned()&&api.events.empty(),"invalid FOV is never captured or written");
    api.find(invalid)->value=70;api.find(invalid)->alive=false;controller.update(api,on);
    check(!controller.fovOwned()&&api.events.empty(),"destroyed camera is ignored");
  }
  {
    FakeApi api;auto camera=api.add(550,70);api.current=camera;Controller controller;
    Settings on{true,90,false,165,2};
    controller.update(api,on,false);
    check(!controller.fovOwned()&&api.find(camera)->value==70,
          "FOV stays inactive outside the world");
    controller.update(api,on,true);
    check(controller.fovOwned()&&api.find(camera)->value==90,
          "entering the world activates the same settings revision");
    controller.update(api,on,false);
    check(!controller.fovOwned()&&api.find(camera)->value==70,
          "leaving the world restores without a settings revision change");
  }
  {
    FakeApi api;auto camera=api.add(600,75);api.current=camera;Controller controller;
    Settings on{true,90,false,165,2};controller.update(api,on);
    float output=controller.interceptFov(camera,65,on);
    check(output==90,"game setter is replaced in the same call");
    api.find(camera)->value=output;
    Settings off=on;off.fovEnabled=false;off.revision=4;controller.update(api,off);
    check(!controller.fovOwned()&&api.find(camera)->value==65,
          "disable restores the latest value requested by the game");
  }
  {
    FakeApi api;auto first=api.add(700,70);auto second=api.add(800,80);
    api.current=first;Controller controller;Settings on{true,95,false,165,2};
    controller.update(api,on);
    check(controller.interceptFov(second,85,on)==85,
          "setter for a different camera passes through");
    Settings changed=on;changed.fov=105;changed.revision=4;
    check(controller.interceptFov(first,95,changed)==105,
          "new fixed FOV is used immediately by the setter hook");
    api.find(first)->value=105;
    Settings off=changed;off.fovEnabled=false;off.revision=6;controller.update(api,off);
    check(api.find(first)->value==95,
          "a game request equal to the old fixed value is still retained for restore");
  }
  {
    FakeApi api;auto camera=api.add(900,70);api.current=camera;Controller controller;
    Settings on{true,100,false,165,2};
    check(controller.interceptFov(camera,70,on)==100&&controller.fovOwned(),
          "setter hook can establish ownership before the periodic tick");
    api.find(camera)->value=100;
    check(controller.interceptFov({},80,on)==80,
          "invalid camera is never intercepted");
    float invalid=controller.interceptFov(
        camera,std::numeric_limits<float>::quiet_NaN(),on);
    check(std::isnan(invalid),"nonfinite setter value passes through");
    Settings off=on;off.fovEnabled=false;off.revision=4;
    check(controller.interceptFov(camera,80,off)==80,
          "disabled fixed FOV leaves the real setter untouched");
    controller.update(api,off);
    check(!controller.fovOwned()&&api.find(camera)->value==70,
          "pre-tick ownership restores its captured game value");
  }
  {
    FakeApi api;Controller controller;Settings on{false,75,true,165,2};
    controller.update(api,on);
    check(controller.fpsOwned()&&api.targetFps==165&&api.events.size()==1&&
          api.events[0].kind=='g',"FPS enable captures and uses game setter");
    controller.update(api,on);
    check(api.events.size()==1,"stable FPS has no redundant write");
    api.targetFps=30;controller.update(api,on);
    check(api.targetFps==165&&api.events.size()==2,"game FPS override is reapplied");
    Settings stale=on;stale.fps=120;controller.update(api,stale);
    check(api.targetFps==165&&api.events.size()==2,"same revision cannot change FPS target");
    stale.revision=4;controller.update(api,stale);
    check(api.targetFps==120&&api.events.size()==3,"new revision changes FPS target");
    Settings off=stale;off.fpsEnabled=false;off.revision=6;controller.update(api,off);
    check(!controller.fpsOwned()&&api.targetFps==60&&api.events.back().kind=='g'&&
          api.events.back().value==60,"positive original FPS restores through game setter");
  }
  for(int original:{-1,0}){
    FakeApi api;api.targetFps=original;Controller controller;
    Settings on{false,75,true,144,2};controller.update(api,on);
    Settings off=on;off.fpsEnabled=false;off.revision=4;controller.update(api,off);
    check(!controller.fpsOwned()&&api.targetFps==original,"nonpositive FPS restored exactly");
    check(api.events.size()==3&&api.events[0].kind=='g'&&api.events[0].value==144&&
          api.events[1].kind=='g'&&api.events[1].value==original&&
          api.events[2].kind=='u'&&api.events[2].value==original,
          "nonpositive restore orders game setter before Unity setter");
  }
  {
    FakeApi api;Controller controller;Settings on{false,75,true,120,2};
    controller.update(api,on);api.targetFps=90;
    Settings off=on;off.fpsEnabled=false;off.revision=4;size_t writes=api.events.size();
    controller.update(api,off);
    check(!controller.fpsOwned()&&api.targetFps==90&&api.events.size()==writes,
          "later game FPS setting is preserved on disable");
  }
  {
    FakeApi api;Controller controller;Settings on{false,75,true,120,2};
    controller.update(api,on);api.restoreWritable=false;
    Settings off=on;off.fpsEnabled=false;off.revision=4;controller.update(api,off);
    check(controller.fpsOwned()&&api.targetFps==120,"failed FPS restore remains pending");
    api.restoreWritable=true;controller.update(api,off);
    check(!controller.fpsOwned()&&api.targetFps==60,"pending FPS restore retries");
  }
  {
    FakeApi api;api.fpsReadable=false;Controller controller;
    controller.update(api,{false,75,true,165,2});
    check(!controller.fpsOwned()&&api.events.empty(),"unreadable FPS is never written");
  }
  std::printf("PASS: %d graphics ownership/restoration assertions\n",checks);
}
""", encoding="utf-8")
    executable = work / "graphics.exe"
    subprocess.run([
        CXX, "-std=c++17", "-O0", "-pthread",
        "-I", str(ROOT / "app/src/main/cpp"), str(source), "-o", str(executable),
    ], check=True)
    subprocess.run([str(executable)], check=True)
