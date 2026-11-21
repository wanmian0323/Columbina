"""Regression for the actual ARM64 value-type FOV argument layout."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CXX = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"
with tempfile.TemporaryDirectory(prefix="mihayou-fov-argument-") as directory:
    source = Path(directory) / "camera.cpp"
    source.write_text(r'''
#include "camera_state_override.h"
#include <cstdio>
#include <cstdlib>
using namespace GraphicsSettings;
int n=0;
void check(bool value,const char* why) {
  ++n;if(!value){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}
}
double read(void* source,size_t offset) {
  double value=0;std::memcpy(&value,static_cast<unsigned char*>(source)+offset,8);return value;
}
void write(void* source,size_t offset,double value) {
  std::memcpy(static_cast<unsigned char*>(source)+offset,&value,8);
}
int main() {
  alignas(16) std::array<unsigned char,cameraStateSize> state;
  state.fill(0x5a);
  write(state.data(),0,60);
  write(state.data(),8,.3);
  write(state.data(),16,0);
  auto original=state;
  Settings enabled{true,105,false,165,2};
  CameraStateOverride patched(state.data(),enabled);
  check(patched.active(),"ordinary zero Dutch still enables the FOV override");
  check(patched.argument()!=state.data(),"the original function receives a separate value-type copy");
  check(patched.requested()==60,"original FOV is read from argument offset zero");
  check(read(patched.argument(),0)==105,"the final native FOV read sees the requested wide angle");
  check(read(patched.argument(),8)==.3,"near clip is not replaced");
  check(read(patched.argument(),16)==0,"Dutch tilt is not replaced");
  check(std::memcmp(static_cast<unsigned char*>(patched.argument())+8,
      original.data()+8,cameraStateSize-8)==0,"all remaining 352 argument bytes are preserved");
  check(state==original,"caller-owned camera state is never written");
  write(patched.argument(),16,35);
  check(read(state.data(),16)==0,"writes by the callee cannot corrupt the caller's state");
  write(state.data(),16,45);
  auto tilted=state;
  CameraStateOverride nonzeroTilt(state.data(),enabled);
  check(nonzeroTilt.active()&&read(nonzeroTilt.argument(),0)==105&&
        read(nonzeroTilt.argument(),16)==45,"nonzero tilt remains independent from FOV");
  check(state==tilted,"tilted source stays intact");
  Settings disabled=enabled;disabled.fovEnabled=false;
  CameraStateOverride off(state.data(),disabled);
  check(!off.active()&&off.argument()==state.data(),"disabled override passes the original pointer through");
  check(read(off.argument(),0)==60,"disabling returns the next game's original FOV");
  CameraStateOverride empty(nullptr,enabled);
  check(!empty.active()&&empty.argument()==nullptr,"null input passes through");
  write(state.data(),0,0);
  CameraStateOverride sentinel(state.data(),enabled);
  check(!sentinel.active()&&sentinel.argument()==state.data(),"sentinel projection state is not changed");
  write(state.data(),0,NAN);
  CameraStateOverride nan(state.data(),enabled);
  check(!nan.active(),"nonfinite FOV is not replaced");
  write(state.data(),0,180);
  CameraStateOverride invalid(state.data(),enabled);
  check(!invalid.active(),"invalid source projection is not replaced");
  write(state.data(),0,75);
  enabled.fov=500;CameraStateOverride high(state.data(),enabled);
  check(read(high.argument(),0)==120,"high target clamps to configured FOV maximum");
  enabled.fov=-20;CameraStateOverride low(state.data(),enabled);
  check(read(low.argument(),0)==30,"low target clamps to configured FOV minimum");
  enabled.fov=NAN;CameraStateOverride fallback(state.data(),enabled);
  check(read(fallback.argument(),0)==75,"nonfinite target uses the safe FOV default");
  std::printf("PASS: %d unboxed FOV pipeline assertions\n",n);
}
''', encoding="utf-8")
    executable = Path(directory) / "camera.exe"
    subprocess.run([CXX, "-std=c++17", "-O0", "-I", str(ROOT / "app/src/main/cpp"),
                    str(source), "-o", str(executable)], check=True)
    subprocess.run([str(executable)], check=True)
