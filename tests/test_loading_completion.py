"""Exercise the production close-wait filter and actual native scheduler hook."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CXX = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"
runtime = (ROOT / "app/src/main/cpp/input_runtime.cpp").read_text(encoding="utf-8")
hook = "void* loadingSchedule(" + runtime.split("void* loadingSchedule(", 1)[1].split(
    "class HiddenObjects", 1)[0]
assert "LoadingCompletion::entries" in runtime and "LoadingCompletion::scheduleRva" in runtime
assert "reinterpret_cast<void**>(&originalLoadingSchedule)" in runtime
assert "originalLoadingSchedule(object, seconds, callback, tracked, method)" in hook
assert "sceneReady" not in hook and "setActive" not in hook

with tempfile.TemporaryDirectory(prefix="mihayou-loading-completion-") as directory:
    source = Path(directory) / "completion.cpp"
    source.write_text(r'''
#include "loading_completion.h"
#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <limits>
#include <map>
#include <string>
#include <type_traits>
int n=0;
void check(bool ok,const char* why){++n;if(!ok){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}}
struct FakeApi {
  std::map<uintptr_t,uintptr_t> pointers;
  std::map<uintptr_t,std::string> classes;
  int reads=0;
  bool classIs(uintptr_t object,const char* name){++reads;return classes[object]==name;}
  bool readPointer(uintptr_t address,uintptr_t& value){
    ++reads;auto it=pointers.find(address);if(it==pointers.end())return false;value=it->second;return true;
  }
};
namespace ConfigSearch { struct Memory {}; }
FakeApi api;
class LoadingCompletionApi {
public:
  explicit LoadingCompletionApi(ConfigSearch::Memory&) {}
  bool classIs(uintptr_t object,const char* name){return api.classIs(object,name);}
  bool readPointer(uintptr_t address,uintptr_t& value){return api.readPointer(address,value);}
};
ConfigSearch::Memory& loadingColorMemory(){static ConfigSearch::Memory memory;return memory;}
uintptr_t base=0x10000000;
std::atomic<int> startup{2};std::atomic<bool> instantTransmit{true};
thread_local bool loadingOnGameThread=true;
struct { bool armed=true;bool enteredWorld() const{return armed;} } loadingUiController;
struct { std::atomic<uint64_t> loadingWaitShortened{0}; } diagnostics;
using LoadingSchedule=void*(*)(void*,float,void*,bool,void*);
LoadingSchedule originalLoadingSchedule=nullptr;
''' + hook + r'''
static_assert(std::is_same<decltype(&loadingSchedule),LoadingSchedule>::value,"native scheduler ABI");
constexpr uintptr_t manager=0x2000,action=0x3000,target=0x4000,info=0x5000,result=0x6000;
int calls=0;float received=0;void* receivedAction=nullptr;bool receivedTracked=false;
void* original(void* object,float seconds,void* cb,bool tracked,void* method){
  ++calls;check(object==(void*)manager&&method==(void*)info,"manager and MethodInfo preserved");
  received=seconds;receivedAction=cb;receivedTracked=tracked;return (void*)result;
}
void valid(const LoadingCompletion::Callback& callback){
  api=FakeApi{};api.classes[manager]="GILLKADNODB";api.classes[action]="Action";
  api.classes[target]=callback.targetClass;api.pointers[action+0x10]=base+callback.rva;
  api.pointers[action+0x20]=target;api.pointers[action+0x68]=0;
  startup.store(2);instantTransmit.store(true);loadingOnGameThread=true;loadingUiController.armed=true;
}
void invoke(float seconds,void* callback=(void*)action,bool tracked=true){
  int before=calls;check(loadingSchedule((void*)manager,seconds,callback,tracked,(void*)info)==(void*)result,
      "original coroutine identity returned");
  check(calls==before+1&&receivedAction==callback&&receivedTracked==tracked,
      "scheduler called exactly once with original callback and tracking");
}
int main(){
  originalLoadingSchedule=original;
  for(const auto& callback:LoadingCompletion::callbacks){
    valid(callback);auto before=diagnostics.loadingWaitShortened.load();invoke(.5f);
    check(received==0&&diagnostics.loadingWaitShortened.load()==before+1,"verified post-completion half-second wait shortened");
    for(float other:{0.f,-.5f,.1f,1.f,10.f,std::numeric_limits<float>::infinity(),
                     std::numeric_limits<float>::quiet_NaN()}){
      valid(callback);invoke(other);check(std::memcmp(&received,&other,4)==0&&api.reads==0,
          "other durations including NaN passed through bit-for-bit without memory reads");
    }
    for(int state:{0,1,-1}){
      valid(callback);startup.store(state);invoke(.5f);check(received==.5f&&api.reads==0,"not ready/failed is transparent");
    }
    valid(callback);instantTransmit.store(false);invoke(.5f);check(received==.5f&&api.reads==0,"disabled is transparent");
    valid(callback);loadingOnGameThread=false;invoke(.5f);check(received==.5f&&api.reads==0,"other thread never reads controller or objects");
    valid(callback);loadingUiController.armed=false;invoke(.5f);check(received==.5f&&api.reads==0,"initial login wait remains intact");
    valid(callback);invoke(.5f,(void*)action,false);check(received==.5f&&api.reads==0,"untracked calls unchanged");
    valid(callback);invoke(.5f,nullptr);check(received==.5f,"null delegate unchanged");
    valid(callback);api.classes[manager]="OtherManager";invoke(.5f);check(received==.5f,"foreign manager unchanged");
    valid(callback);api.classes[action]="Action`1";invoke(.5f);check(received==.5f,"generic/foreign delegate unchanged");
    valid(callback);api.classes[target]="OtherContext";invoke(.5f);check(received==.5f,"target class must match function");
    valid(callback);api.classes[target]=callback.rva==0x9ef7978?"LOBFMJEGLMP":"CILHGKEIOOJ";
    invoke(.5f);check(received==.5f,"swapped callback target class is rejected");
    valid(callback);api.pointers[action+0x68]=0x7000;invoke(.5f);check(received==.5f,"multicast delegates unchanged");
    valid(callback);api.pointers[action+0x10]=base+LoadingCompletion::closeRva;
    invoke(.5f);check(received==.5f,"generic context close callback is NOT enough to match");
    for(auto offset:{0x10,0x20,0x68}){
      valid(callback);api.pointers.erase(action+offset);invoke(.5f);check(received==.5f,"unreadable delegate fails closed");
    }
    valid(callback);auto saved=base;base=0;invoke(.5f);check(received==.5f,"absent game base unchanged");base=saved;
    valid(callback);originalLoadingSchedule=nullptr;int beforeCalls=calls;
    check(!loadingSchedule((void*)manager,.5f,(void*)action,true,(void*)info)&&calls==beforeCalls&&api.reads==0,
        "absent trampoline never invokes delegates manually");originalLoadingSchedule=original;
  }
  // Hundreds of unrelated HUD/event callbacks must retain their half-second wait.
  for(uintptr_t i=1;i<=128;++i){
    valid(LoadingCompletion::callbacks[0]);api.pointers[action+0x10]=base+0x1000+i*4;invoke(.5f);
    check(received==.5f,"unrelated UI timer unchanged");
  }
  std::printf("PASS: %d loading completion assertions\n",n);
}
''', encoding="utf-8")
    executable = Path(directory) / "completion.exe"
    subprocess.run([CXX, "-std=c++17", "-O0", "-I", str(ROOT / "app/src/main/cpp"),
                    str(source), "-o", str(executable)], check=True)
    subprocess.run([str(executable)], check=True)
