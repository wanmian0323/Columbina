"""Compile the production ARM64 coexistence policy against synthetic instruction maps."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CXX = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"
source = r'''
#include "hook_compatibility.h"
#include <map>
#include <set>
#include <cstdio>
#include <cstdlib>
#include <cstring>
using namespace HookCompatibility;
int checks=0;
void check(bool b,const char* why){++checks;if(!b){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}}
struct Memory{
  std::map<uintptr_t,unsigned char> bytes;std::set<uintptr_t> executableWords;
  bool read(uintptr_t p,void* out,size_t n){
    for(size_t i=0;i<n;i++)if(!bytes.count(p+i))return false;
    for(size_t i=0;i<n;i++)((unsigned char*)out)[i]=bytes[p+i];return true;
  }
  bool executable(uintptr_t p,size_t n){return n==4&&executableWords.count(p);}
  template<class T> void put(uintptr_t p,T value){for(size_t i=0;i<sizeof value;i++)bytes[p+i]=((unsigned char*)&value)[i];}
  void code(uintptr_t p,uint32_t word=0xd10143ff){put(p,word);executableWords.insert(p);}
};
void literal(Memory& m,uintptr_t site,uintptr_t destination,int reg=17){
  m.code(site,0x58000040|reg);m.put(site+4,0xd61f0000u|(reg<<5));m.put(site+8,destination);
}
void direct(Memory& m,uintptr_t site,uintptr_t destination){
  m.code(site,0x14000000u|(uint32_t((int64_t(destination)-int64_t(site))/4)&0x03ffffff));
}
void page(Memory& m,uintptr_t site,uintptr_t destination,int reg=17){
  int64_t pages=(int64_t(destination&~uintptr_t(4095))-int64_t(site&~uintptr_t(4095)))/4096;
  uint64_t imm=uint64_t(pages)&0x1fffff;
  m.code(site,0x90000000u|uint32_t((imm&3)<<29)|uint32_t((imm>>2)<<5)|reg);
  m.put(site+4,0x91000000u|uint32_t((destination&4095)<<10)|(reg<<5)|reg);
  m.put(site+8,0xd61f0000u|(reg<<5));
}
int main(){
  uintptr_t base=0x100000000,site=base+sites[0],target=0x200001000;
  Memory m;m.code(site,0xd101c3ff);bool chained=false;
  check(matches(m,base,sites[0],0xd101c3ff,&chained)&&!chained,"unmodified words accepted");
  check(!matches(m,base,sites[0],0xa9bf4ffe),"unknown instruction mismatch refused");
  for(int reg:{16,17}){
    m={};m.code(target);literal(m,site,target,reg);
    check(compatibleBranch(m,site)==16,"literal x16/x17 hook recognized");
    for(unsigned offset=0;offset<16;offset+=4)
      check(matches(m,base,sites[0]+offset,0x12345678,&chained),"only overwritten literal window accepted");
    check(chained,"coexistence status recorded");
    m.put(site+16,uint32_t(9));
    check(!matches(m,base,sites[0]+16,0x12345678),"tail remains exact");
    m.executableWords.erase(target);
    check(!compatibleBranch(m,site),"non-executable target rejected");
  }
  for(int reg:{16,17})for(int delta:{-0x4000,0x4000,0x100000}){
    uintptr_t to=uintptr_t(int64_t(site)+delta+0x100);m={};m.code(to);page(m,site,to,reg);
    check(compatibleBranch(m,site)==12,"signed ADRP+ADD+BR decoded");
    check(branch(m,site).target==to,"ADRP address exact");
    m.put(site+12,uint32_t(0));
    check(!matches(m,base,sites[0]+12,0x12345678),"ADRP only permits 12 overwritten bytes");
  }
  for(int delta:{-0x1000,0x1000}){
    uintptr_t to=uintptr_t(int64_t(site)+delta);m={};m.code(to);direct(m,site,to);
    check(compatibleBranch(m,site)==4,"forward/backward B decoded");
    m.put(site+4,uint32_t(0));
    check(!matches(m,base,sites[0]+4,0x12345678),"B only permits 4-byte window");
  }
  m={};m.code(target);literal(m,site,target);m.put(site+4,uint32_t(0xd61f0200));
  check(!compatibleBranch(m,site),"LDR and BR must use the same register");
  m={};m.code(target);literal(m,site,target);m.put(site+4,uint32_t(0xd63f0220));
  check(!compatibleBranch(m,site),"BLR does not qualify as a hook trampoline");
  m={};literal(m,site,site);check(!compatibleBranch(m,site),"self-cycle rejected");
  m={};m.code(target);literal(m,site,target);literal(m,target,site);
  check(!compatibleBranch(m,site),"two-module cyclic chain rejected");
  m={};m.code(target);literal(m,site,target+1);check(!compatibleBranch(m,site),"unaligned target rejected");
  m={};m.code(target);literal(m,site,target);m.bytes.erase(site+15);
  check(!compatibleBranch(m,site),"truncated pointer rejected");
  m={};m.code(target);literal(m,base+0x1122330,target);
  check(!matches(m,base,0x1122330,0x12345678),"unknown entry not whitelisted just because it branches");
  m={};m.code(site+0x2000);direct(m,site,site+0x1000);direct(m,site+0x1000,site+0x2000);
  check(compatibleBranch(m,site)==4,"two previous hooks preserve a chain to code");
  m={};for(int i=0;i<9;i++)direct(m,site+i*0x1000,site+(i+1)*0x1000);m.code(site+9*0x1000);
  check(!compatibleBranch(m,site),"chain depth bounded");
  m={};literal(m,site,target);m.code(target,0x14000000);
  check(!compatibleBranch(m,site),"invalid downstream branch refused");
  m={};m.code(target,0);literal(m,site,target);
  check(!compatibleBranch(m,site),"zero destination word refused");
  m={};m.code(target);literal(m,site,target);page(m,target,target+0x1000);
  check(!compatibleBranch(m,site),"invalid downstream ADRP target refused");
  for(uintptr_t root:sites){
    m={};m.code(target);literal(m,base+root,target);
    check(matches(m,base,root,0x12345678),"declared hook entry eligible for coexistence");
  }
  check(signedBits(0x3ffffff,26)==-1,"signed B immediate");
  std::printf("PASS: %d coexistence policy assertions\n",checks);
}
'''
with tempfile.TemporaryDirectory(prefix="mihayou-coexistence-") as directory:
    folder = Path(directory)
    file = folder / "test.cpp"
    file.write_text(source, encoding="utf-8")
    exe = folder / "test.exe"
    subprocess.run([CXX, "-std=c++17", "-O2", "-I", str(ROOT / "app/src/main/cpp"), str(file), "-o", str(exe)], check=True)
    subprocess.run([str(exe)], check=True)

runtime = (ROOT / "app/src/main/cpp/input_runtime.cpp").read_text(encoding="utf-8")
assert runtime.index("if (!supported(memory))") < runtime.index("bool chained=false;")
assert "DobbyDestroy" not in runtime and "existingHookChain.store(chained)" in runtime
assert "请停用冲突模块" not in runtime
