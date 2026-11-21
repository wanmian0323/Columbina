"""Exercise the atomic visual-feature snapshot and fixed object paths."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CXX = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"

with tempfile.TemporaryDirectory(prefix="mihayou-visual-") as directory:
    source = Path(directory) / "visual.cpp"
    source.write_text(r"""
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <iterator>
#include <thread>
#include "visual_features.h"
using namespace VisualFeatures;
int checks=0;
void check(bool value,const char* why){
  ++checks;if(!value){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}
}
int main(){
  Configuration configuration;
  auto fresh=configuration.snapshot();
  check(!fresh.any()&&fresh.revision==0,"visual features default off");
  configuration.set(true,true,true,true,true);
  auto all=configuration.snapshot();
  check(all.paimonFollow&&all.disableFog&&all.disableEventCamera&&all.hideUid&&
        all.hideProfileUid&&all.revision==1,"one complete enabled snapshot");
  configuration.set(false,true,false,true,false);
  auto mixed=configuration.snapshot();
  check(!mixed.paimonFollow&&mixed.disableFog&&!mixed.disableEventCamera&&mixed.hideUid&&
        !mixed.hideProfileUid&&mixed.revision==2,"one complete mixed snapshot");
  configuration.set(false,false,false,false,false);
  auto off=configuration.snapshot();
  check(!off.any()&&off.revision==3,"complete disable snapshot");
  check(std::strcmp(uidPath,"/BetaWatermarkCanvas(Clone)/Panel/TxtUID")==0,
        "right-bottom UID path");
  check(std::strcmp(profileUidPath,
        "/Canvas/Pages/PlayerProfilePage/GrpProfile/Right/GrpPlayerCard/UID")==0,
        "profile UID path");
  check(std::size(paimonPaths)==3&&std::strstr(paimonPaths[0],"Paimon(Clone)")&&
        std::strstr(paimonPaths[1],"Paimon_Dive(Clone)")&&
        std::strstr(paimonPaths[2],"Kanban_Paimon(Clone)"),
        "three Paimon object paths");
  check(eventCameraHandlerRva==0xa090d1c,
        "exact lower-level event-camera handler");
  check(std::size(entries)==29,"all visual ABI guards are declared");
  for(size_t i=0;i<std::size(entries);++i)
    for(size_t j=i+1;j<std::size(entries);++j)
      check(entries[i].rva!=entries[j].rva,"visual ABI guard RVAs are unique");
  std::thread writer([&]{
    for(int i=0;i<10000;++i)
      configuration.set(i&1,i&2,i&4,i&8,i&16);
  });
  uint64_t last=configuration.snapshot().revision;
  for(int i=0;i<10000;++i){
    auto value=configuration.snapshot();
    check(value.revision>=last,"atomic revision never goes backward");
    last=value.revision;
  }
  writer.join();
  check(configuration.snapshot().revision>=10003,"concurrent complete snapshots publish");
  std::printf("PASS: %d visual feature assertions\n",checks);
}
""", encoding="utf-8")
    executable = Path(directory) / "visual.exe"
    subprocess.run([
        CXX, "-std=c++17", "-O0", "-pthread",
        "-I", str(ROOT / "app/src/main/cpp"), str(source), "-o", str(executable),
    ], check=True)
    subprocess.run([str(executable)], check=True)
