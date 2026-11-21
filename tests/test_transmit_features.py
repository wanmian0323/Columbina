"""Run the production request writer and all three actual hook wrappers on host."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CXX = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"
runtime = (ROOT / "app/src/main/cpp/input_runtime.cpp").read_text(encoding="utf-8")
wrappers = runtime.split("void rewriteTransmitRequest(void* request) {", 1)[1].split(
    "void fail(int code)", 1)[0]
wrappers = "void rewriteTransmitRequest(void* request) {" + wrappers
for name, original in (("queue", "Queue"), ("client", "Client"), ("server", "Server")):
    assert f"TransmitFeatures::{name}RequestRva" in runtime
    assert f"reinterpret_cast<void**>(&original{original}Transmit)" in runtime
assert '(ZFZFZIZZZZZZ)V' in runtime

with tempfile.TemporaryDirectory(prefix="mihayou-transmit-") as directory:
    source = Path(directory) / "transmit.cpp"
    source.write_text(r'''
#include "transmit_features.h"
#include <array>
#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <limits>
std::atomic<int> startup{2};
std::atomic<bool> instantTransmit{true};
struct { std::atomic<uint64_t> transmitCalls{0}, transmitRewritten{0}; } diagnostics;
using Handler=bool(*)(void*,void*,void*);
using Queue=void(*)(void*,void*,void*);
Handler originalClientTransmit=nullptr,originalServerTransmit=nullptr;
Queue originalQueueTransmit=nullptr;
''' + wrappers + r'''
using namespace TransmitFeatures;
int n=0,calls=0;
void check(bool value,const char* why) {
  ++n;if(!value){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}
}
using Request=std::array<unsigned char,requestSize+32>;
Request makeRequest() {
  Request result;result.fill(0xa5);
  result[showBlackScreenOffset]=1;result[useWhiteScreenOffset]=1;
  result[disableTPAudioOffset]=0;
  float delay=3.5f;std::memcpy(result.data()+loadCtxCloseDelayOffset,&delay,4);
  return result;
}
float delay(const Request& request) {
  float value;std::memcpy(&value,request.data()+loadCtxCloseDelayOffset,4);return value;
}
void* expectedObject=reinterpret_cast<void*>(0x1234);
void* expectedMethod=reinterpret_cast<void*>(0x5678);
void* expectedRequest=nullptr;
bool expectedRewritten=true,returnValue=true;
Request queued;
void record(void* object,void* request,void* method) {
  ++calls;
  check(object==expectedObject&&method==expectedMethod&&request==expectedRequest,
      "original function receives the identical object/ref request/MethodInfo");
  if(request) {
    std::memcpy(queued.data(),request,queued.size());
    check(queued[showBlackScreenOffset]==(expectedRewritten?0:1),
        "original sees the correct screen flag before copying to its queue");
    // Simulate ref writeback by the game's handler: must not be lost.
    static_cast<unsigned char*>(request)[0xb8]=0x43;
  }
}
bool original(void* o,void* r,void* m) { record(o,r,m);return returnValue; }
int main() {
  check(requestSize==192&&showBlackScreenOffset==0x8c&&useWhiteScreenOffset==0x8d&&
      disableTPAudioOffset==0x8e&&loadCtxCloseDelayOffset==0xa0,"exact unboxed layout");
  auto data=makeRequest(),before=data;
  check(!rewriteRequest(data.data(),false)&&data==before,"disabled writer is byte-exact passthrough");
  check(!rewriteRequest(nullptr,true)&&!rewriteRequest(nullptr,false),"null is never dereferenced");
  check(rewriteRequest(data.data(),true),"enabled request is recognized");
  check(data[0x8c]==0&&data[0x8d]==0&&data[0x8e]==1&&delay(data)==0,
      "black/white screens and close delay disabled, TP audio muted");
  for(size_t i=0;i<data.size();++i) {
    bool target=(i>=0x8c&&i<=0x8e)||(i>=0xa0&&i<0xa4);
    check(target||data[i]==before[i],"all unrelated bytes, boxed-offset traps and canaries intact");
  }
  auto once=data;rewriteRequest(data.data(),true);
  check(data==once,"request rewriting is idempotent across queue/client/server paths");
  float nan=std::numeric_limits<float>::quiet_NaN();
  std::memcpy(data.data()+0xa0,&nan,4);rewriteRequest(data.data(),true);
  check(delay(data)==0,"nonfinite old delay cannot leak through");
  originalQueueTransmit=record;originalClientTransmit=original;originalServerTransmit=original;
  for(auto handler:{clientTransmitRequest,serverTransmitRequest}) {
    for(bool enabled:{false,true})for(bool result:{false,true}) {
      data=makeRequest();expectedRequest=data.data();expectedRewritten=enabled;
      instantTransmit.store(enabled);returnValue=result;int oldCalls=calls;
      check(handler(expectedObject,data.data(),expectedMethod)==result,"real game result is preserved");
      check(calls==oldCalls+1&&data[0xb8]==0x43,"original called exactly once, ref writeback retained");
      check(delay(data)==(enabled?0:3.5f),"toggle affects subsequent requests independently");
    }
  }
  instantTransmit.store(true);expectedRewritten=true;
  data=makeRequest();expectedRequest=data.data();int oldCalls=calls;
  queueTransmitRequest(expectedObject,data.data(),expectedMethod);
  check(calls==oldCalls+1&&delay(queued)==0&&queued[0x8d]==0,
      "queued copy contains no transition delay or white-screen flag");
  for(int state:{0,1,-1}) {
    startup.store(state);data=makeRequest();expectedRequest=data.data();expectedRewritten=false;
    auto count=diagnostics.transmitRewritten.load();
    clientTransmitRequest(expectedObject,data.data(),expectedMethod);
    check(delay(data)==3.5f&&diagnostics.transmitRewritten.load()==count,
        "uninitialized/unsupported/partially-installed hooks never rewrite requests");
  }
  startup.store(2);expectedRequest=nullptr;
  clientTransmitRequest(expectedObject,nullptr,expectedMethod);
  check(diagnostics.transmitCalls.load()==13&&diagnostics.transmitRewritten.load()==5,
      "diagnostics count actual hook calls and rewrites, not UI selections");
  std::printf("PASS: %d instant transmit assertions\n",n);
}
''', encoding="utf-8")
    executable = Path(directory) / "transmit.exe"
    subprocess.run([CXX, "-std=c++17", "-O0", "-I", str(ROOT / "app/src/main/cpp"),
                    str(source), "-o", str(executable)], check=True)
    subprocess.run([str(executable)], check=True)
