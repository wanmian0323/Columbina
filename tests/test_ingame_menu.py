"""Drive the actual Dear ImGui menu without a GPU and validate snapshot bounds."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CXX = os.environ.get("CXX") or shutil.which("g++") or "D:/dev/w64devkit/bin/g++.exe"
with tempfile.TemporaryDirectory(prefix="mihayou-menu-") as directory:
    work = Path(directory)
    cpp = work / "menu.cpp"
    cpp.write_text(r'''
#include "menu_ui.h"
#include "imgui.h"
#include "imgui_internal.h"
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <string>
#include <unordered_map>
std::unordered_map<ImGuiID,ImRect> items;
std::unordered_map<std::string,ImGuiID> labels;
void ImGuiTestEngineHook_ItemAdd(ImGuiContext*,ImGuiID id,const ImRect& rect,const ImGuiLastItemData*) {
  items[id]=rect;
}
void ImGuiTestEngineHook_ItemInfo(ImGuiContext*,ImGuiID id,const char* label,ImGuiItemStatusFlags) {
  if(label)labels[label]=id;
}
void ImGuiTestEngineHook_Log(ImGuiContext*,const char*,...) {}
const char* ImGuiTestEngine_FindItemDebugLabel(ImGuiContext*,ImGuiID) { return nullptr; }
using namespace InGameMenu;
int n=0;
void check(bool value,const char* why) {
  ++n;if(!value){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}
}
void frame(State& state,float width=960,float height=540) {
  items.clear();labels.clear();
  auto& io=ImGui::GetIO();
  io.DisplaySize=ImVec2(width,height);io.DeltaTime=1.f/60.f;
  ImGui::NewFrame();draw(state,width,height,1.f);ImGui::Render();
}
void click(State& state,float x,float y) {
  auto& io=ImGui::GetIO();
  io.AddMousePosEvent(x,y);frame(state);
  io.AddMouseButtonEvent(0,true);frame(state);
  io.AddMouseButtonEvent(0,false);frame(state);frame(state);
}
void clickLabel(State& state,const char* label,float fraction=.5f) {
  check(labels.count(label)&&items.count(labels[label]),"control appears in the actual ImGui layout");
  ImRect rect=items[labels[label]];
  click(state,rect.Min.x+(rect.Max.x-rect.Min.x)*fraction,(rect.Min.y+rect.Max.y)*.5f);
}
int main(int argc,char** argv) {
  check(argc==2,"font argument provided");
  Options options;
  auto values=options.pack(1);
  check(values.size()==13&&values[1]==0&&values[2]==1&&values[4]==75&&values[6]==165&&values[12]==0,
      "fresh install defaults");
  values={2,1,100,1,120,1,165,1,1,1,1,1,1};options.load(values.data(),values.size());
  check(options.input&&options.follow&&options.uid&&options.profileUid&&
        options.fovEnabled&&options.fpsEnabled&&options.fog&&options.eventCamera&&options.instantTransmit,
        "all independent switches survive the wire format");
  check(options.sensitivity==100&&options.fov==120&&options.fps==165,
      "numeric upper limits survive the wire format");
  auto saved=options.pack(3);Options restored;restored.load(saved.data(),saved.size());
  check(restored.pack(3)==saved,"native snapshot round trip");
  restored.load(saved.data(),12);
  check(!restored.instantTransmit&&restored.profileUid,"old snapshot defaults instant option off");
  values[12]=NAN;options.load(values.data(),values.size());
  check(!options.instantTransmit,"nonfinite instant option is disabled");
  values[2]=NAN;values[4]=INFINITY;values[6]=-100;values[1]=NAN;
  options.load(values.data(),values.size());
  check(!options.input&&options.sensitivity==1&&options.fov==75&&options.fps==30,
      "invalid options sanitize before reaching the game runtime");
  auto valid=options.pack(1);options.load(nullptr,0);options.load(values.data(),3);
  check(options.pack(1)==valid,"truncated snapshots leave prior options intact");
  Bounds bounds{10,20,50,60};
  check(bounds.contains(10,20)&&bounds.contains(50,60)&&!bounds.contains(9,30)&&
        !bounds.contains(40,61)&&!bounds.contains(NAN,30),
        "only the actual menu rectangle captures input");
  ImGui::CreateContext();ImGui::GetCurrentContext()->TestEngineHookItems=true;
  initializeStyle(1.f);
  auto& io=ImGui::GetIO();
  io.IniFilename=nullptr;io.LogFilename=nullptr;
  check(io.Fonts->AddFontFromFileTTF(argv[1],18,nullptr,io.Fonts->GetGlyphRangesChineseFull())!=nullptr,
      "bundled Chinese font loads with the upstream ImGui parser");
  unsigned char* pixels=nullptr;int fw=0,fh=0;
  io.Fonts->GetTexDataAsRGBA32(&pixels,&fw,&fh);
  check(pixels&&fw>0&&fh>0&&fw<=4096&&fh<=4096,"menu glyph atlas stays within GLES3 bounds");
  State state;state.status="测试";
  frame(state);frame(state);
  check(!state.open&&state.bounds.contains(40,210),"closed state draws a usable launcher");
  auto launcher=ImGui::FindWindowByName("##helper-launcher");
  check(launcher!=nullptr,"launcher is a real ImGui window");
  ImVec2 origin=launcher->DC.CursorStartPos;
  click(state,origin.x+32,origin.y+18);
  check(state.open,"touching the actual ImGui button opens the panel");
  frame(state);
  check(ImGui::FindWindowByName("Columbina")!=nullptr,
      "in-game controls render in the named panel");
  uint32_t revision=state.revision;
  clickLabel(state,"启用键鼠 / 端游布局");
  check(state.options.input&&state.revision>revision,"actual checkbox changes the runtime options revision");
  clickLabel(state,"##sensitivity",.8f);
  check(state.options.sensitivity>70&&state.options.sensitivity<90,"actual slider updates mouse sensitivity");
  clickLabel(state,"画面");
  clickLabel(state,"固定广角 / FOV");
  clickLabel(state,"##fov",.8f);
  check(state.options.fov>90&&state.options.fov<=120,
      "the actual FOV slider updates the selected camera angle");
  clickLabel(state,"解锁帧率 / FPS");
  clickLabel(state,"禁用场景雾气");
  clickLabel(state,"禁用剧情／事件镜头移动");
  check(state.options.fovEnabled&&state.options.fpsEnabled&&state.options.fog&&state.options.eventCamera,
      "display-page checkboxes bind to their four independent runtime settings");
  clickLabel(state,"其他");
  clickLabel(state,"秒传送（去黑白屏与过渡延迟）");
  check(state.options.instantTransmit,"actual instant checkbox enables the new option");
  clickLabel(state,"派蒙跟随");
  clickLabel(state,"隐藏右下角 UID");
  clickLabel(state,"隐藏资料页 UID");
  check(state.options.follow&&state.options.uid&&state.options.profileUid,
      "other-page checkboxes bind to Paimon and both UID options");
  clickLabel(state,"秒传送（去黑白屏与过渡延迟）");
  check(!state.options.instantTransmit,"actual instant checkbox can disable the new option");
  check(state.bounds.left>=0&&state.bounds.right<=960&&state.bounds.top>=0&&state.bounds.bottom<=540,
      "landscape panel is reachable");
  frame(state,540,960);
  check(state.bounds.left>=0&&state.bounds.right<=540&&state.bounds.top>=0&&state.bounds.bottom<=960,
      "orientation change recenters the panel inside the new viewport");
  frame(state,1280,360);
  check(state.bounds.left>=0&&state.bounds.right<=1280&&state.bounds.top>=0&&state.bounds.bottom<=360,
      "short landscape viewport keeps close button and controls on screen");
  check(ImGui::GetDrawData()->TotalVtxCount>0,"actual ImGui geometry is produced");
  ImGui::DestroyContext();
  std::printf("PASS: %d in-game ImGui menu assertions\n",n);
}
''', encoding="utf-8")
    imgui = ROOT / "third_party/imgui"
    executable = work / "menu.exe"
    subprocess.run([CXX, "-std=c++17", "-O0", "-DIMGUI_ENABLE_TEST_ENGINE", "-I", str(ROOT / "app/src/main/cpp"),
                    "-I", str(imgui), str(cpp), str(ROOT / "app/src/main/cpp/menu_ui.cpp"),
                    *[str(imgui / name) for name in (
                        "imgui.cpp", "imgui_draw.cpp", "imgui_widgets.cpp", "imgui_tables.cpp")],
                    "-o", str(executable)], check=True)
    subprocess.run([str(executable), str(ROOT / "third_party/fonts/menu.otf")], check=True)
