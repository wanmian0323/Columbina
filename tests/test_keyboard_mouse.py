"""Exercise the production input lifecycle and native object validation."""
import os
import json
import pathlib
import shutil
import subprocess
import tempfile

root = pathlib.Path(__file__).resolve().parents[1]
fixture = json.loads((pathlib.Path(__file__).with_name(
    "keyboard_mouse_native_fixture.json")).read_text(encoding="utf-8"))
cursor_slots = ",".join("{" + item["offset"] + "," + item["function_rva"] + "}"
                        for item in fixture["cursor_slots"])
cxx = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"
with tempfile.TemporaryDirectory(prefix="keyboard-mouse-") as directory:
    work = pathlib.Path(directory)
    # Exercise byte-identical production headers with an injected memory reader.
    for header in (root / "app/src/main/cpp").glob("*.h"):
        if header.name != "config_search.h":
            shutil.copy2(header, work / header.name)
    (work / "config_search.h").write_text(r"""
#pragma once
#include <cstdint>
#include <cstring>
#include <map>
namespace ConfigSearch {
struct Memory {
  std::map<uintptr_t, unsigned char> bytes;
  bool executable(uintptr_t p,size_t n) {for(size_t i=0;i<n;++i)if(!bytes.count(p+i))return false;return true;}
  bool read(uintptr_t p, void* out, size_t n) {
    for(size_t i=0;i<n;++i) if(!bytes.count(p+i)) return false;
    for(size_t i=0;i<n;++i) static_cast<unsigned char*>(out)[i]=bytes[p+i];
    return true;
  }
  template<class T> T value(uintptr_t p) { T v{}; read(p,&v,sizeof v); return v; }
  template<class T> void put(uintptr_t p,T v) {
    for(size_t i=0;i<sizeof v;++i) bytes[p+i]=reinterpret_cast<unsigned char*>(&v)[i];
  }
  void klass(uintptr_t object,const char* name) {
    auto k=object+0x100000, text=object+0x200000;
    put(object,k);put(k+0x50,text);
    for(size_t i=0;i<64;++i) bytes[text+i]=0;
    for(size_t i=0;i<strlen(name);++i) bytes[text+i]=name[i];
  }
};
}
""", encoding="utf-8")
    (work / "test.cpp").write_text(r"""
#include <cstdlib>
#include <cstdio>
#include <vector>
#include <utility>
#include "current_keyboard_mouse.h"
#include "keyboard_mouse_cursor.h"
#include "keyboard_mouse_pointer.h"
#include "input_control.h"
using namespace KeyboardMouse;
static int assertions=0;
static void check(bool result,const char* name) {
  ++assertions;
  if(!result){std::fprintf(stderr,"FAIL: %s\n",name);std::exit(1);}
}
struct FakeApi {
  Frame frame;
  std::vector<std::pair<int,int>> writes;
  int failField=-1, restoreFailField=-1;
  bool mutateThenFail=false, switchOwner=false, partialProfile=false, partialRestore=false;
  FakeApi() {
    frame.supported=frame.ready=true;
    for(int i=0;i<Count;++i) frame.values[i]={uintptr_t(100+i),200,3,0,true};
  }
  Frame inspect(){return frame;}
  bool write(Field field,const Value& expected,int value){
    auto& current=frame.values[field];
    check(sameOwner(current,expected)&&current.value==expected.value,"no stale write");
    writes.emplace_back(field,value);
    if(value!=target(field)&&field==restoreFailField) {
      if(partialRestore&&field==Profile)current.value=profile(0,2);
      return false;
    }
    if(field==failField&&value==target(field)){
      if(mutateThenFail)current.value=(partialProfile&&field==Profile)?profile(1,0):value;
      return false;
    }
    current.value=value;
    if(switchOwner&&field==Profile){frame.values[Profile].object=901;switchOwner=false;return false;}
    return true;
  }
};
struct ControlApi : FakeApi {
  int lock=0, visible=1;
  bool hidden=true;
  MihayouInput::Requests* interrupt=nullptr;
  Cursor cursor(){
    Cursor c;c.profile=frame.values[Profile];c.engine=42;
    c.valid=c.profile.valid;c.gameHidden=hidden;c.lock=lock;c.visible=visible;return c;
  }
  bool cursorWrite(const Cursor& expected,int l,int v){
    auto c=cursor();if(!sameCursorOwner(c,expected))return false;
    lock=l;visible=v;return true;
  }
  bool write(Field f,const Value& expected,int value){
    bool result=FakeApi::write(f,expected,value);
    if(interrupt&&f==Profile){interrupt->set(false);interrupt=nullptr;}
    return result;
  }
};
static void controls(){
  using MihayouInput::Controller;
  using MihayouInput::Requests;
  { Requests r;check(!r.enabled(),"default off");
    r.set(true);auto first=r.snapshot();r.set(false);
    check(!r.complete(first,true)&&!r.enabled(),"old enable completion cannot erase disable");
    auto off=r.snapshot();r.set(true);
    check(!r.complete(off,false)&&r.enabled(),"old restore completion cannot erase enable"); }
  { ControlApi a;Controller c;
    check(!c.pendingRequest()&&c.update(a,false)==0&&a.writes.empty(),"idle does not change game");
    c.requests.set(true);check(c.pendingRequest(),"UI toggle reaches game callback");
    check(c.update(a,false)==2&&c.session.active()&&c.requests.enabled(),"enable captures with desktop layout");
    check(a.frame.values[Profile].value==desktopProfile,"controller switches both layout and mode");
    check(c.update(a,true)==1&&c.session.active(),"panel releases pointer but keeps layout");
    a.hidden=false;check(c.update(a,false)==1,"game menu cursor policy is preserved");
    a.hidden=true;check(c.update(a,false)==2,"return to gameplay captures");
    c.requests.set(false);
    check(c.update(a,false)==0&&!c.session.hasWork()&&!c.cursor.pending(),"off restores input and cursor");
    check(a.frame.values[Profile].value==0&&a.visible==1&&a.lock==0,"original touch profile and pointer");
    for(int i=0;i<12;++i){
      c.requests.set(true);c.update(a,false);c.requests.set(false);c.update(a,false);
      check(!c.session.hasWork()&&!c.pendingRequest()&&a.frame.values[Profile].value==0,
          "repeated toggle restores its own snapshot");
    }
  }
  { ControlApi a;Controller c;c.requests.set(true);c.requests.set(false);
    c.update(a,false);check(a.writes.empty()&&!c.requests.enabled(),"off cancels queued enable"); }
  { ControlApi a;Controller c;a.frame.ready=false;a.frame.reason=Readiness::Scene;
    c.requests.set(true);c.update(a,false);
    check(c.requests.enabled()&&!c.session.active()&&a.writes.empty(),"saved preference waits without forcing readiness");
    check(c.session.reason()==Readiness::Scene,"unready reason retained");
    a.frame.ready=true;c.update(a,false);
    check(c.session.active()&&c.requests.enabled(),"pending module preference activates when scene becomes ready"); }
  { ControlApi a;Controller c;a.frame.ready=false;a.frame.reason=Readiness::Scene;
    c.requests.set(true);c.update(a,false);c.requests.set(false);c.update(a,false);
    a.frame.ready=true;c.update(a,false);
    check(!c.session.active()&&!c.requests.enabled()&&a.writes.empty(),
        "unchecking module before world loading cancels automatic activation"); }
  { ControlApi a;Controller c;a.frame.supported=false;c.requests.set(true);c.update(a,false);
    check(!c.requests.enabled()&&a.writes.empty(),"unsupported builds never wait for forced activation"); }
  { ControlApi a;Controller c;c.requests.set(true);c.update(a,false);
    a.frame.values[Profile].valid=false;c.requests.set(false);c.update(a,false);
    check(c.session.pending()&&!c.requests.enabled(),"off stays off while restoration waits");
    a.frame.values[Profile].valid=true;c.update(a,false);
    check(!c.session.hasWork()&&!c.cursor.pending(),"restoration completes on a later game tick"); }
  { ControlApi a;Controller c;c.requests.set(true);c.update(a,false);
    a.frame.values[Profile].value=profile(2,3);c.update(a,false);
    check(!c.requests.enabled()&&!c.session.active()&&a.frame.values[Profile].value==profile(2,3),
        "game state change turns switch off without overwriting later selection"); }
  { ControlApi a;Controller c;c.requests.set(true);a.interrupt=&c.requests;c.update(a,false);
    check(!c.requests.enabled()&&c.pendingRequest(),"disable during native enable is retained");
    c.update(a,false);
    check(!c.session.hasWork()&&!c.cursor.pending()&&a.frame.values[Profile].value==0,
        "pending cancellation restores on next game tick"); }
}
static void lifecycle(){
  { FakeApi a;Session s;s.enable(a,false);
    check(a.writes.empty()&&!s.active(),"unlicensed enable has no writes"); }
  { FakeApi a;Session s;a.frame.supported=false;s.enable(a,true);
    check(a.writes.empty()&&s.status()==Status::Unsupported,"unsupported build"); }
  { FakeApi a;Session s;a.frame.values[MouseEnabled].valid=false;s.enable(a,true);
    check(a.writes.empty()&&s.status()==Status::NotReady,"partial startup");
    check(s.reason()==Readiness::Mouse,"missing device reason retained"); }
  { FakeApi a;Session s;a.frame.ready=false;a.frame.reason=Readiness::Cursor;s.enable(a,true);
    check(a.writes.empty()&&s.status()==Status::NotReady&&s.reason()==Readiness::Cursor,
        "native readiness reason reaches session without writes");
    check(std::strcmp(statusText(s.status(),s.reason()),readinessText(Readiness::Scene))!=0,
        "cursor failure is not reported as unloaded scene");
    a.frame.reason=Readiness::LocalData;s.enable(a,true);
    check(s.reason()==Readiness::LocalData,"repeated attempt updates diagnostic reason"); }
  { FakeApi a;Session s;a.frame.values[Profile].value=profile(2,3);
    s.enable(a,true);check(s.active()&&a.writes.size()==5,"enable all input layers");
    s.enable(a,true);check(a.writes.size()==5,"idempotent enable");
    s.disable(a);check(!s.hasWork()&&a.frame.values[Profile].value==profile(2,3),"restore original gamepad layout and mode");
    check(a.writes[5]==std::make_pair(int(Profile),profile(2,3)),"restore profile before devices");
    for(int i=0;i<Profile;++i)check(a.frame.values[i].value==0,"restore original assignments");
  }
  { FakeApi a;Session s;
    for(int i=0;i<Count;++i)a.frame.values[i].value=target(Field(i));
    s.enable(a,true);s.disable(a);check(a.writes.empty(),"do not undo preexisting keyboard mode"); }
  for(int failure=0;failure<Count;++failure)for(bool partial:{false,true}){
    FakeApi a;Session s;a.failField=failure;a.mutateThenFail=partial;s.enable(a,true);
    check(!s.active()&&!s.pending()&&s.status()==Status::Failed,"partial failure restored");
    for(auto& v:a.frame.values)check(v.value==0,"all earlier mutations restored");
  }
  { FakeApi a;Session s;s.enable(a,true);s.tick(a,false);
    check(!s.hasWork()&&s.status()==Status::Unauthorized,"VIP loss restores without license");
    for(auto& v:a.frame.values)check(v.value==0,"VIP loss original values"); }
  { FakeApi a;Session s;s.enable(a,true);
    a.frame.values[Profile].valid=false;s.disable(a);
    check(s.pending()&&a.frame.values[KeyboardEnabled].value==1,"loading retains exit inputs");
    a.frame.values[Profile].valid=true;s.tick(a,false);
    check(!s.hasWork()&&a.frame.values[Profile].value==0,"pending restore runs while suspended"); }
  { FakeApi a;Session s;s.enable(a,true);
    a.restoreFailField=Profile;s.disable(a);auto count=a.writes.size();
    check(s.pending(),"failed restoration remains pending");
    s.enable(a,true);check(!s.active()&&a.writes.size()==count+1,"no enable over pending restoration");
    a.restoreFailField=-1;s.tick(a,false);check(!s.hasWork(),"retry restoration"); }
  { FakeApi a;Session s;s.enable(a,true);
    a.frame.values[Profile].value=3;s.tick(a,true);
    check(!s.hasWork()&&a.frame.values[Profile].value==3,"preserve later game input selection"); }
  { FakeApi a;Session s;s.enable(a,true);
    a.frame.values[KeyboardAssigned].object=999;
    a.frame.values[MouseAssigned].generation=99;
    s.tick(a,true);check(!s.hasWork(),"object replacement ends session");
    check(a.frame.values[KeyboardAssigned].value==1&&a.frame.values[MouseAssigned].value==1,
          "never restore an old snapshot into replacement objects");
    check(a.frame.values[KeyboardEnabled].value==0,"still restore unchanged global device"); }
  { FakeApi a;Session s;a.switchOwner=true;s.enable(a,true);
    check(!s.hasWork()&&a.frame.values[Profile].object==901,"replacement during call is safe"); }
  { FakeApi a;Session s;a.frame.values[Profile].value=profile(0,2);
    s.enable(a,true);check(s.active()&&a.frame.values[Profile].value==desktopProfile,
        "input already keyboard still switches mobile layout");
    s.disable(a);check(a.frame.values[Profile].value==profile(0,2),"restore mixed original profile"); }
  { FakeApi a;Session s;a.failField=Profile;a.mutateThenFail=a.partialProfile=true;
    s.enable(a,true);check(!s.hasWork()&&a.frame.values[Profile].value==0,
        "rollback layout changed before mode on failed UI swap"); }
  { FakeApi a;Session s;s.enable(a,true);a.restoreFailField=Profile;a.partialRestore=true;
    s.disable(a);check(s.pending()&&a.frame.values[Profile].value==profile(0,2),
        "partial restore preserves pending pair");
    check(a.frame.values[KeyboardEnabled].value==1,"partial restore retains exit devices");
    a.restoreFailField=-1;s.tick(a,false);
    check(!s.hasWork()&&a.frame.values[Profile].value==0,"retry partial profile restoration"); }
  { FakeApi a;Session s;s.enable(a,true);a.frame.values[Profile].context=12345;
    s.tick(a,true);check(!s.hasWork()&&a.frame.values[Profile].value==desktopProfile,
        "never rebuild replacement UI with saved profile"); }
}
static void nativeInspection(){
  ConfigSearch::Memory m;
  constexpr uintptr_t base=0x1000000,globals=0x40000000,root=0x50001000,
    keyboard=0x50002000,mouse=0x50003000,manager=0x50004000,backend=0x50005000,
    player=0x50006000,helper=0x50007000,maps=0x50008000,rewired=0x50009000,ui=0x5000a000,
    pool=0x5000b000,local=0x5000c000,data=0x5000d000,engine=0x5000e000;
  for(auto entry:entries)m.put(base+entry.rva,entry.word);
  m.put(base+0x158099bc,uint8_t(1));m.put(base+0x158099a4,7);
  m.put(base+0x158095a0,globals);m.put(globals+0x1030,root);
  m.put(root+0x58,keyboard);m.put(root+0x30,mouse);
  m.klass(keyboard,"Keyboard");m.klass(mouse,"Mouse");
  m.put(keyboard+0xc0,7);m.put(mouse+0xc0,7);
  m.put(keyboard+0xcd,uint8_t(0));m.put(mouse+0xcd,uint8_t(1));
  m.put(keyboard+0x100000+0x1d0,base+0xd3b1274);
  m.put(mouse+0x100000+0x1d0,base+0xd3944a4);
  m.put(globals+0x8e20,manager);m.klass(manager,"MHCNPJOGAGH");
  m.put(manager+0x20,backend);m.klass(backend,"JGAPEPKBJJP");
  m.put(backend+0xa0,player);m.klass(player,"Player");
  m.put(player+0x10,helper);m.klass(helper,"ControllerHelper");
  m.put(helper+0x20,player);m.put(helper+0x60,7);
  m.put(helper+0x10,maps);m.klass(maps,"MapHelper");
  for(auto p:{maps+0x30,helper+0x50,helper+0x18})m.put(p,uintptr_t(0x50100000));
  m.put(helper+0x64,uint8_t(1));m.put(helper+0x66,uint8_t(0));
  m.put(backend+0x30,rewired);m.klass(rewired,"InputManager");
  m.put(rewired+0x10,uintptr_t(0x50100000));
  m.put(globals+0x8bc0,ui);m.klass(ui,"BOMCNPDGJOP");
  for(auto p:{ui+0x168,ui+0x140,ui+0x200,globals+0x8c30})m.put(p,uintptr_t(0x50100000));
  m.put(globals+0x3610,pool);m.klass(pool,"Pool");
  for(auto off:{0x110,0x120})m.put(pool+0x100000+off,base+0x8000000);
  m.put(globals+0x8df0,local);m.klass(local,"KMPPBLALJLJ");
  m.put(local+0x20,data);m.klass(data,"UserLocalDataItem");
  m.put(base+0x15dbfea8,engine);m.klass(engine,"Engine");
  const std::pair<uintptr_t,uintptr_t> cursorSlots[] = {@CURSOR_SLOTS@};
  for(auto slot:cursorSlots)m.put(engine+0x100000+slot.first,base+slot.second);
  m.put(manager+0x1a4,0);m.put(ui+0x370,0);
  NativeApi api(base,m,true);
  auto f=api.inspect();check(f.supported&&f.ready,"verified native object tree");
  check(f.reason==Readiness::Ready,"ready frame clears failure reason");
  for(auto slot:cursorSlots)check(slot.second<0x4750000,
      "real ELF cursor functions reproduce 2.1.4 rejected address range");
  for(int i=0;i<Count;++i){
    if(!f.values[i].valid)std::fprintf(stderr,"Invalid native field: %d\n",i);
    check(f.values[i].valid,"all native values readable");
  }
  check(f.values[KeyboardAssigned].value==1&&f.values[MouseAssigned].value==0,"correct member offsets");
  check(!NativeApi(base,m,false).inspect().ready,"enable requires loaded scene");
  check(NativeApi(base,m,false).inspect().reason==Readiness::Scene,"scene diagnostic");
  check(NativeApi(base,m,false).inspect().values[Profile].valid,"loading retains profile for restoration");
  m.put(keyboard+0xc0,6);check(!api.inspect().values[KeyboardEnabled].valid,"stale Rewired generation");
  check(!api.inspect().ready&&api.inspect().reason==Readiness::Keyboard,"stale device readiness diagnostic");
  check(api.inspect().values[Profile].valid,"missing device does not prevent profile restoration");
  m.put(keyboard+0xc0,7);
  m.put(mouse+0x100000+0x1d0,uintptr_t(0));check(!api.inspect().values[MouseEnabled].valid,"virtual setter ABI");
  m.put(mouse+0x100000+0x1d0,base+0xd3944a4);
  m.klass(manager,"Unrelated");check(!api.inspect().values[Profile].valid,"reject wrong manager class");
  m.klass(manager,"MHCNPJOGAGH");
  m.put(base+0x158099bc,uint8_t(0));check(!api.inspect().ready,"never force ReInput readiness");
  m.put(base+0x158099bc,uint8_t(1));
  m.put(manager+0x1a4,2);m.put(ui+0x370,1);
  check(api.inspect().values[Profile].value==desktopProfile,"layout and input read together");
  check(api.inspect().values[Profile].context==ui,"UI identity included in profile owner");
  m.put(ui+0x370,9);check(!api.inspect().ready,"reject invalid layout");
  m.put(ui+0x370,-1);check(!api.inspect().ready,"reject uninitialized layout without shifting a negative value");
  m.put(ui+0x370,0);
  m.put(local+0x20,uintptr_t(0));check(!api.inspect().ready,"local data must already be loaded");
  check(api.inspect().reason==Readiness::LocalData,"local data diagnostic");
  m.put(local+0x20,data);
  m.put(ui+0x200,uintptr_t(0));check(!api.inspect().ready,"complete UI requires manager collection");
  check(api.inspect().reason==Readiness::UiCollections,"UI collection diagnostic");
  m.put(ui+0x200,uintptr_t(0x50100000));
  m.put(engine+0x100000+0x60,uintptr_t(0));check(!api.inspect().ready,"cursor engine dependency checked");
  check(api.inspect().reason==Readiness::Cursor,"cursor diagnostic");
  for(auto slot:cursorSlots)m.put(engine+0x100000+slot.first,base+slot.second);
  for(auto slot:cursorSlots) {
    for(auto bad:{uintptr_t(0),base+codeBeginRva-4,base+codeEndRva,
                 base+0x14000000,base+slot.second+1}) {
      m.put(engine+0x100000+slot.first,bad);
      check(!api.inspect().ready&&api.inspect().reason==Readiness::Cursor,
          "reject null, header, data, out-of-range and unaligned cursor targets");
    }
    m.put(engine+0x100000+slot.first,base+slot.second);
    check(api.inspect().ready,"each real cursor slot independently passes");
  }
  check(api.inspect().ready,"real cursor targets restore readiness");
  m.put(pool+0x100000+0x110,base+codeEndRva);
  check(!api.inspect().ready&&api.inspect().reason==Readiness::Pool,"pool code range still guarded");
  m.put(pool+0x100000+0x110,base+0x8000000);
  check(api.inspect().ready,"pool restoration clears diagnostic");
  m.put(base+entries[0].rva,uint32_t(0));check(!api.inspect().supported,"instruction mismatch");
}
struct CursorApi {
  Cursor state;int writes=0;bool fail=false;
  CursorApi(){state.profile={100,200,7,0,true,300};state.engine=400;state.valid=true;}
  Cursor cursor(){return state;}
  bool cursorWrite(const Cursor& expected,int lock,int visible){
    check(sameCursorOwner(expected,state),"cursor owner valid");
    check(expected.lock==state.lock&&expected.visible==state.visible,"cursor snapshot current");
    ++writes;if(fail)return false;state.lock=lock;state.visible=visible;return true;
  }
};
static void cursors(){
  { CursorApi a;CursorSession s;s.capture(a);a.state.profile.value=desktopProfile;
    a.state.gameHidden=true;check(s.tick(a,true,false,false)==2&&a.state.lock==1&&a.state.visible==0,
        "gameplay locks and hides cursor");
    check(s.tick(a,true,false,true)==1&&a.state.lock==0&&a.state.visible==1,
        "overlay unlocks and shows cursor");
    a.state.gameHidden=false;check(s.tick(a,true,false,false)==1&&a.state.visible==1,
        "game menu or Alt request shows cursor");
    a.state.gameHidden=true;s.tick(a,true,false,false);
    a.state.profile.value=0;check(s.tick(a,false,false,false)==0&&!s.pending()&&a.state.lock==0&&a.state.visible==1,
        "disable restores original cursor with original profile"); }
  { CursorApi a;CursorSession s;s.capture(a);a.state.profile.value=desktopProfile;
    a.state.gameHidden=true;s.tick(a,true,false,false);a.state.valid=false;
    check(s.tick(a,false,true,false)==0&&s.pending(),"loading releases system arrow and retains cursor snapshot");
    a.state.valid=true;
    check(s.tick(a,false,true,false)==0&&a.state.visible==1&&a.state.lock==0,
        "pending profile restore leaves an exit cursor");
    a.state.profile.value=0;s.tick(a,false,false,false);check(!s.pending(),"cursor cleanup completes after loading"); }
  { CursorApi a;CursorSession s;s.capture(a);a.state.profile.context=999;
    check(s.tick(a,true,false,false)==0&&!s.pending()&&a.writes==0,"never change replacement UI cursor"); }
  { CursorApi a;CursorSession s;s.capture(a);a.state.engine=999;
    check(s.tick(a,true,false,false)==0&&!s.pending()&&a.writes==0,"never change replacement engine cursor"); }
  { CursorApi a;CursorSession s;s.capture(a);a.state.profile.value=profile(2,3);
    s.tick(a,false,false,false);check(!s.pending()&&a.writes==0,"preserve a later game-selected profile cursor"); }
  { CursorApi a;CursorSession s;s.capture(a);a.state.lock=1;a.state.visible=0;
    a.fail=true;s.tick(a,false,false,false);check(s.pending(),"failed cursor cleanup remains pending");
    a.fail=false;s.tick(a,false,false,false);
    check(!s.pending()&&a.state.lock==0&&a.state.visible==1,"retry cursor cleanup"); }
  { CursorApi a;CursorSession s;a.state.profile.value=desktopProfile;a.state.lock=1;a.state.visible=0;
    s.capture(a);a.state.gameHidden=true;s.tick(a,true,false,false);
    a.state.lock=0;a.state.visible=1;s.tick(a,false,false,false);
    check(a.state.lock==0&&a.state.visible==1,"preserve later cursor change in preexisting PC mode"); }
  KeyboardMousePointer::State p;
  check(p.mode(100)==0&&p.needsCursor(100),"no UI heartbeat cannot hide");
  p.game(2,100);p.foreground(true,100);p.overlay(false,100);
  check(p.mode(100)==2&&!p.needsCursor(100),"fresh gameplay hides Android arrow");
  p.overlay(true,101);check(p.mode(102)==1&&p.needsCursor(102),"open overlay shows arrow immediately");
  p.overlay(false,103);p.foreground(false,104);check(p.mode(104)==0,"focus loss restores icon immediately");
  p.foreground(true,105);check(p.mode(105)==2,"focus regain with live game");
  check(p.mode(600)==0,"stale game heartbeat restores arrow");
  p.game(2,700);check(p.mode(700)==0,"stale Android heartbeat restores arrow");
  p.foreground(true,1200);p.game(2,1200);check(p.mode(1200)==1,"stale render heartbeat shows arrow");
  p.game(0,1201);check(p.mode(1201)==0,"feature off releases pointer ownership");
}
int main(){lifecycle();nativeInspection();cursors();controls();std::printf("PASS: %d keyboard lifecycle/ABI/cursor/toggle assertions\n",assertions);}
""".replace("@CURSOR_SLOTS@", cursor_slots), encoding="utf-8")
    executable = work / ("test.exe" if os.name == "nt" else "test")
    subprocess.run([cxx, "-std=c++17", "-O0", "-I", str(work), "-I",
                    str(root / "app/src/main/cpp"), str(work / "test.cpp"),
                    "-o", str(executable)], check=True)
    subprocess.run([str(executable)], check=True)
