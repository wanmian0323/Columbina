"""Captured delta consumption and button lifecycle, using production C++ code."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
cxx = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"
with tempfile.TemporaryDirectory(prefix="mouse-relative-") as directory:
    work = Path(directory)
    (work / "test.cpp").write_text(r"""
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <thread>
#include "keyboard_mouse_relative.h"
using namespace KeyboardMouseRelative;
static int checks=0;
void check(bool value,const char* why){
  ++checks;if(!value){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}
}
bool zero(const Sample& s){for(float v:s.axes)if(v!=0)return false;return s.buttons==0;}
int main(){
  State s;
  s.event(100,100,1,1,1,100);
  check(!s.poll(true,.1f,100).captured,"events cannot acquire capture");
  s.capture(true,100);
  s.event(12,8,1,2,1,101);s.event(8,-2,0,0,1,102);
  auto a=s.poll(true,.1f,103);
  check(a.captured&&a.axes[0]==2&&a.axes[1]==-.6f,"batch relative deltas and invert Android Y");
  check(a.axes[2]==.1f&&a.axes[3]==2,"independent vertical and horizontal wheel scaling");
  check(a.buttons==1,"primary held");
  auto b=s.poll(true,.1f,104);
  check(b.axes[0]==0&&b.axes[1]==0&&b.axes[2]==0&&b.axes[3]==0,"no stale per-frame movement or scroll");
  check(b.buttons==1,"held click survives empty frames");
  s.event(0,0,0,0,0,105);check(s.poll(true,.1f,106).buttons==0,"release sent");
  s.event(0,0,0,0,2,107);s.event(0,0,0,0,0,108);
  s.event(0,0,0,0,2,109);s.event(0,0,0,0,0,110);
  for(int button:{2,0,2,0})check(s.poll(true,.1f,111).buttons==button,"two sub-frame clicks retain edges");
  s.event(0,0,0,0,31,112);
  check(s.poll(true,.1f,113).buttons==31,"left right middle and side buttons independent");
  s.capture(false,114);
  check(!s.poll(true,.1f,115).captured,"focus/menu/capture loss disables feed");
  s.capture(true,116);check(zero(s.poll(true,.1f,117)),"reacquire has no old motion or held buttons");
  s.event(20,4,0,0,1,118);
  check(!s.poll(false,.1f,119).captured,"VIP/feature guard rejects buffered input");
  s.capture(true,120);check(zero(s.poll(true,.1f,121)),"VIP loss clears backlog");
  s.event(20,4,0,0,1,122);
  check(!s.poll(true,.1f,620).captured,"missing capture heartbeat releases held input");
  s.capture(true,700);s.event(10,10,0,0,1,701);s.capture(true,999);
  check(zero(s.poll(true,.1f,999)),"game pause discards old events despite UI heartbeat");
  s.event(10,10,0,0,1,1000);s.poll(true,.1f,1001);
  s.capture(true,1300);
  check(zero(s.poll(true,.1f,1300)),"pause clears a held click too");
  s.capture(true,1301);
  s.event(std::numeric_limits<float>::quiet_NaN(),0,0,0,1,1302);
  s.event(50000,0,0,0,1,1302);
  check(zero(s.poll(true,.1f,1303)),"invalid input rejected before state mutation");
  s.event(4,0,0,0,0,1304);s.capture(true,1305);
  check(s.poll(true,.5f,1306).axes[0]==2,"heartbeat retains buffered delta and sensitivity applies once");
  s.event(10,0,0,0,0,1307);
  check(s.poll(true,std::numeric_limits<float>::infinity(),1308).axes[0]==1,"invalid sensitivity is safe");
  s.event(10,0,0,0,0,1309);
  check(s.poll(true,0,1310).axes[0]==0,"zero sensitivity suppresses pointer movement");
  s.event(2,0,0,0,0,1311);
  check(s.poll(true,20,1312).axes[0]==20,"sensitivity is capped at the 100 setting");
  Feed feed;float axes[]{9,8,7,6};uint8_t buttons[]{1,1,1,1,1,1,1};
  check(!feed.apply(100,{},axes,buttons)&&axes[0]==9&&buttons[0]==1,"unowned mouse input is untouched");
  Sample sample;sample.captured=true;sample.axes[0]=2;sample.buttons=5;
  check(feed.apply(100,sample,axes,buttons)&&axes[0]==2&&buttons[0]&&buttons[2]&&!buttons[1],
      "feed maps four axes and seven buttons");
  check(feed.apply(100,{},axes,buttons)&&axes[0]==0&&buttons[0]==0,"capture loss emits one neutral frame");
  axes[0]=9;buttons[0]=1;
  check(!feed.apply(100,{},axes,buttons)&&axes[0]==9&&buttons[0]==1,"normal menu input resumes");
  feed.apply(100,sample,axes,buttons);
  check(!feed.apply(200,{},axes,buttons)&&axes[0]==2,"replacement mouse never receives old release");
  check(!feed.apply(100,{},axes,buttons),"replacement discards old identity");
  State concurrent;concurrent.capture(true,1000);
  std::thread producer([&]{for(int i=0;i<1000;++i)concurrent.event(1,0,0,0,0,1001);});
  float total=0;
  for(int i=0;i<1000;++i)total+=concurrent.poll(true,1,1002).axes[0];
  producer.join();total+=concurrent.poll(true,1,1002).axes[0];
  check(total==1000,"concurrent JNI and game callback neither duplicate nor lose deltas");
  std::printf("PASS: %d relative mouse assertions\n",checks);
}
""", encoding="utf-8")
    exe = work / "test.exe"
    subprocess.run([cxx, "-std=c++17", "-O0", "-pthread", "-I",
                    str(root / "app/src/main/cpp"), str(work / "test.cpp"),
                    "-o", str(exe)], check=True)
    subprocess.run([str(exe)], check=True)
