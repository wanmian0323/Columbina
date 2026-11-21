"""Test the production loading-render controller and lifecycle hook, not request flags."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CXX = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"
runtime = (ROOT / "app/src/main/cpp/input_runtime.cpp").read_text(encoding="utf-8")
start_hook = "void loadingStart(void* object, void* method) {" + runtime.split(
    "void loadingStart(void* object, void* method) {", 1)[1].split("class LoadingCompletionApi", 1)[0]
color_hook = "void loadingRendererColor(uintptr_t object, const LoadingUi::Color* color) {" + runtime.split(
    "void loadingRendererColor(uintptr_t object, const LoadingUi::Color* color) {", 1)[1].split(
        "void loadingStart", 1)[0]
api_source = runtime.split("class LoadingNativeApi {", 1)[1].split("void loadingStart", 1)[0]
assert '"MonoLoadingCanvas"' in api_source and '"Canvas"' in api_source and '"CanvasGroup"' in api_source
assert 'component(owner, "CanvasGroup")' not in api_source, "Fade-state alpha must not be a hiding fallback"
assert "setActive" not in api_source and "gameObjectSetActiveRva" not in api_source
assert "loadingUiController.update(loadingApi" in runtime
assert "LoadingUi::entries" in runtime and "LoadingUi::startRva" in runtime
assert "LoadingUi::nativeSetColorRva" in runtime and "LoadingUi::getChildrenRva" in api_source

with tempfile.TemporaryDirectory(prefix="mihayou-loading-ui-") as directory:
    source = Path(directory) / "loading.cpp"
    source.write_text(r'''
#include "loading_ui.h"
#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <map>
#include <vector>
using namespace LoadingUi;
int n=0;
void check(bool value,const char* why) {
  ++n;if(!value){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}
}
struct Item { Surface surface; float value=1; bool active=true,valid=true; };
struct FakeApi {
  std::map<uintptr_t,Item> items;
  int scans=0,writes=0;bool failRead=false,failWrite=false,failAfterWrite=false;
  Surface surface(uintptr_t owner) {
    auto it=items.find(owner);
    return it!=items.end()&&it->second.active&&it->second.valid?it->second.surface:Surface{};
  }
  template<class Callback> void surfaces(uintptr_t owner, Callback callback) {
    for(const auto& pair:items)if(pair.second.surface.owner==owner&&pair.second.active&&pair.second.valid)
      callback(pair.second.surface);
  }
  Item* find(const Surface& s) {
    for(auto& pair:items)if(same(pair.second.surface,s)&&pair.second.valid)return &pair.second;
    return nullptr;
  }
  bool alive(const Surface& s) {
    return find(s)!=nullptr;
  }
  bool visibility(const Surface& s,float& value) {
    if(failRead||!alive(s))return false;value=find(s)->value;return visibleValue(value);
  }
  bool writeVisibility(const Surface& s,float expected,float value) {
    check(alive(s)&&find(s)->value==expected,"only matching live identities may be written");
    if(failWrite)return false;++writes;find(s)->value=value;return !failAfterWrite;
  }
  void add(uintptr_t id,float value=1,bool group=false,bool active=true) {
    items[id]={{id,id+0x1000,id+0x2000,id+0x3000,group},value,active,true};
  }
  void addRenderer(uintptr_t owner,uintptr_t id,float alpha=1) {
    items[id]={{owner,owner+0x1000,id+0x2000,id+0x3000,false,true},alpha,true,true};
  }
  template<class Callback> void scan(Callback callback) {
    ++scans;for(const auto& item:items)callback(item.second.surface.owner);
  }
};
namespace ConfigSearch { struct Memory {}; }
FakeApi hookApi;
class LoadingNativeApi : public FakeApi {
public:
  explicit LoadingNativeApi(ConfigSearch::Memory&) { static_cast<FakeApi&>(*this)=hookApi; }
  ~LoadingNativeApi() { hookApi=static_cast<FakeApi&>(*this); }
};
std::atomic<int> startup{2};
std::atomic<bool> instantTransmit{true};
Controller loadingUiController;
void (*originalLoadingStart)(void*,void*)=nullptr;
using NativeRendererColor=void(*)(uintptr_t,const Color*);
NativeRendererColor originalNativeRendererColor=nullptr;
thread_local bool loadingOnGameThread=true;
ConfigSearch::Memory& loadingColorMemory() { static ConfigSearch::Memory value;return value; }
struct { std::atomic<uint64_t> loadingColorBlocked{0}; } diagnostics;
''' + color_hook + start_hook + r'''
int startCalls=0;
void* method=reinterpret_cast<void*>(0xeeee);
void original(void* owner,void* info) {
  ++startCalls;check(owner==reinterpret_cast<void*>(7)&&info==method,"original Start arguments preserved");
}
int colorCalls=0;uintptr_t colorTarget=0;Color delivered{};const Color* colorAddress=nullptr;
void originalColor(uintptr_t target,const Color* value) {
  ++colorCalls;colorTarget=target;colorAddress=value;
  if(value)delivered=*value;
  for(auto& pair:hookApi.items)if(pair.second.surface.targetNative==target&&value)pair.second.value=value->a;
}
int main() {
  FakeApi api;api.add(1);api.add(2,.4f,true);api.add(3,0);api.add(4,1,false,false);
  Controller c;
  check(!c.hasWork(false)&&c.hasWork(true),"standalone toggle schedules work even without input/FOV");
  c.update(api,true,false,100);
  check(api.scans==0&&api.writes==0,"initial login loading page is not hidden");
  c.observe(api,1,true);
  check(api.writes==0,"Start before entering the world is unchanged");
  c.update(api,true,true,200);
  check(api.items[1].value==0&&api.items[2].value==0,"Canvas and existing CanvasGroup become invisible");
  check(api.items[3].value==0&&api.items[4].value==1,"already-hidden and inactive prefabs stay untouched");
  check(api.writes==2&&api.scans==1,"only visible loading surfaces are owned");
  c.update(api,true,false,250);
  check(api.scans==1&&api.writes==2,"world unload does not prematurely restore or rescan");
  c.update(api,true,false,300);
  check(api.scans==2,"cached/reused loading roots are rediscovered during scene transitions");
  api.add(5);c.observe(api,5,true);
  check(api.items[5].value==0,"new Start observations hide immediately without waiting for next scan");
  api.items[1].value=1;c.update(api,true,false,350);
  check(api.items[1].value==0,"game re-enables are suppressed while opted in");
  c.update(api,false,false,400);
  check(api.items[1].value==1&&api.items[2].value==.4f&&api.items[5].value==1,
      "turning off restores exact original enabled/alpha values");
  check(api.items[3].value==0&&!c.hasWork(false),"unowned hidden state is never made visible");
  c.update(api,true,false,500);
  check(api.items[1].value==1,"re-enable requires a current world scene before arming");
  c.update(api,true,true,600);
  api.items[2].value=.25f;c.update(api,false,false,700);
  check(api.items[2].value==.25f,"external visibility change is preserved on restore");
  FakeApi replaced;replaced.add(1);Controller r;r.update(replaced,true,true,1);
  ++replaced.items[1].surface.targetNative;replaced.items[1].value=.7f;
  r.update(replaced,false,false,2);
  check(replaced.items[1].value==.7f&&!r.hasWork(false),"reused managed addresses never restore a new native object");
  FakeApi destroyed;destroyed.add(1);Controller d;d.update(destroyed,true,true,1);
  destroyed.items.clear();d.update(destroyed,false,false,2);
  check(!d.hasWork(false),"destroyed loading roots are discarded safely");
  FakeApi failure;failure.add(1);Controller f;failure.failWrite=true;f.update(failure,true,true,1);
  failure.failWrite=false;f.update(failure,false,false,2);
  check(failure.items[1].value==1&&!f.hasWork(false),"failed non-mutating writes do not overwrite game state");
  failure.failAfterWrite=true;f.update(failure,true,true,100);
  check(failure.items[1].value==0&&f.hasWork(false),"failed readback still retains restore ownership");
  failure.failAfterWrite=false;failure.failRead=true;f.update(failure,false,false,101);
  check(f.hasWork(false),"temporarily unreadable owned state remains pending for safe retry");
  failure.failRead=false;f.update(failure,false,false,102);
  check(failure.items[1].value==1&&!f.hasWork(false),"retry restores successful mutation after readback failure");
  FakeApi bounded;for(uintptr_t i=1;i<=300;++i)bounded.add(i);
  Controller b;b.update(bounded,true,true,1);
  check(bounded.writes==maxSurfaces,"tracking is bounded without evicting live owned surfaces");
  b.update(bounded,false,false,2);
  for(const auto& item:bounded.items)check(item.second.value==1,"bounded ownership fully restores");
  check(!visibleValue(NAN)&&!visibleValue(-1)&&!visibleValue(2),"invalid alpha is rejected");
  FakeApi children;children.addRenderer(90,91);children.addRenderer(90,92,.6f);
  Controller renderers;renderers.update(children,true,true,1);
  check(children.items[91].value==0&&children.items[92].value==0,
      "a loading root with no Canvas/CanvasGroup still masks all child renderers");
  check(renderers.ownsRenderer(91+0x3000)&&!renderers.ownsRenderer(55),"only registered renderer natives are targeted");
  check(renderers.filterAlpha(children,92+0x3000,.3f)==0,
      "animation recoloring cannot redraw a registered child");
  check(renderers.filterAlpha(children,777,.7f)==.7f,"unrelated HUD renderer is unchanged");
  check(std::isnan(renderers.filterAlpha(children,92+0x3000,NAN)),"invalid game color passes through");
  renderers.update(children,false,false,2);
  check(children.items[91].value==1&&children.items[92].value==.3f,
      "restore uses the game's latest requested alpha, not a stale animation value");
  hookApi.add(7);originalLoadingStart=original;
  ConfigSearch::Memory memory;
  { LoadingNativeApi native(memory);loadingUiController.update(native,true,true,1); }
  hookApi.items[7].value=1;
  loadingStart(reinterpret_cast<void*>(7),method);
  check(startCalls==1&&hookApi.items[7].value==0,"actual Start hook calls original and hides its surface");
  for(int state:{0,1,-1}) {
    startup.store(state);hookApi.items[7].value=1;
    loadingStart(reinterpret_cast<void*>(7),method);
    check(hookApi.items[7].value==1,"initializing/failed hook remains pass-through");
  }
  startup.store(2);instantTransmit.store(false);hookApi.items[7].value=1;
  loadingStart(reinterpret_cast<void*>(7),method);
  check(startCalls==5&&hookApi.items[7].value==1,"disabled hook still runs every original lifecycle callback");
  hookApi.items.clear();loadingUiController=Controller{};
  hookApi.addRenderer(90,91);instantTransmit.store(true);
  { LoadingNativeApi native(memory);loadingUiController.update(native,true,true,1); }
  originalNativeRendererColor=originalColor;
  Color desired{.1f,.2f,.3f,.8f};
  loadingRendererColor(91+0x3000,&desired);
  check(colorCalls==1&&colorTarget==91+0x3000&&delivered.a==0&&hookApi.items[91].value==0,
      "actual backend hook suppresses the tracked renderer and calls original once");
  check(delivered.r==desired.r&&delivered.g==desired.g&&delivered.b==desired.b&&desired.a==.8f,
      "backend masking preserves RGB and never mutates caller-owned Color");
  loadingRendererColor(777,&desired);
  check(colorCalls==2&&colorAddress==&desired&&delivered.a==.8f,"foreign native renderer passes original pointer unchanged");
  loadingRendererColor(777,nullptr);
  check(colorCalls==3&&colorAddress==nullptr,"null color is a pass-through");
  for(int state:{0,1,-1}) {
    startup.store(state);loadingRendererColor(91+0x3000,&desired);
    check(delivered.a==.8f&&colorAddress==&desired,"backend hook is transparent before readiness/after failure");
  }
  startup.store(2);instantTransmit.store(false);loadingRendererColor(91+0x3000,&desired);
  check(colorCalls==7&&delivered.a==.8f,"turning off immediately removes the color override");
  instantTransmit.store(true);loadingOnGameThread=false;loadingRendererColor(91+0x3000,&desired);
  check(colorCalls==8&&colorAddress==&desired,"non-game threads never access the controller or mask colors");
  loadingOnGameThread=true;instantTransmit.store(false);
  { LoadingNativeApi native(memory);loadingUiController.update(native,false,false,2); }
  check(hookApi.items[91].value==.8f,"deferred restore never overwrites a game update after toggle-off");
  std::printf("PASS: %d loading UI lifecycle assertions\n",n);
}
''', encoding="utf-8")
    executable = Path(directory) / "loading.exe"
    subprocess.run([CXX, "-std=c++17", "-O0", "-I", str(ROOT / "app/src/main/cpp"),
                    str(source), "-o", str(executable)], check=True)
    subprocess.run([str(executable)], check=True)
