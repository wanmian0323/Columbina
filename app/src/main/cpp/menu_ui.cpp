#include "menu_ui.h"
#include "imgui.h"
#include <algorithm>
#include <cmath>

namespace InGameMenu {
namespace {
float finite(float value, float fallback, float low, float high) {
  return std::isfinite(value) ? std::clamp(value, low, high) : fallback;
}
bool flag(float value) { return std::isfinite(value) && value > .5f; }
}

void Options::load(const float* v, size_t count) {
  if (!v || count < 12) return;
  input = flag(v[1]);
  sensitivity = finite(v[2], 1.f, 0.f, 100.f);
  fovEnabled = flag(v[3]);
  fov = finite(v[4], 75.f, 30.f, 120.f);
  fpsEnabled = flag(v[5]);
  fps = int(std::round(finite(v[6], 165.f, 30.f, 165.f)));
  follow = flag(v[7]); fog = flag(v[8]); eventCamera = flag(v[9]);
  uid = flag(v[10]); profileUid = flag(v[11]);
  instantTransmit = count > 12 && flag(v[12]);
}

std::array<float, Options::valueCount> Options::pack(uint32_t revision) const {
  return {{float(revision), float(input), sensitivity, float(fovEnabled), fov,
      float(fpsEnabled), float(fps), float(follow), float(fog), float(eventCamera),
      float(uid), float(profileUid), float(instantTransmit)}};
}

bool Bounds::contains(float x, float y) const {
  return right > left && bottom > top && std::isfinite(x) && std::isfinite(y) &&
      x >= left && x <= right && y >= top && y <= bottom;
}

void initializeStyle(float scale) {
  ImGui::StyleColorsDark();
  auto& style = ImGui::GetStyle();
  style.WindowRounding = 10; style.FrameRounding = 5;
  style.WindowPadding = ImVec2(14, 12);
  style.FramePadding = ImVec2(10, 6);
  style.ItemSpacing = ImVec2(10, 8);
  style.ScrollbarSize = 22;
  style.TouchExtraPadding = ImVec2(3, 3);
  style.Colors[ImGuiCol_WindowBg] = ImVec4(.055f, .075f, .11f, .97f);
  style.Colors[ImGuiCol_TitleBgActive] = ImVec4(.09f, .24f, .31f, 1.f);
  style.Colors[ImGuiCol_CheckMark] = ImVec4(.25f, .85f, .76f, 1.f);
  style.Colors[ImGuiCol_SliderGrab] = style.Colors[ImGuiCol_CheckMark];
  style.ScaleAllSizes(scale);
}

void draw(State& state, float width, float height, float scale) {
  const auto before = state.options.pack(0);
  auto& o = state.options;
  if (!state.open) {
    ImGui::SetNextWindowPos(ImVec2(16 * scale, height * .35f), ImGuiCond_Always);
    ImGui::SetNextWindowBgAlpha(.88f);
    ImGui::Begin("##helper-launcher", nullptr,
        ImGuiWindowFlags_NoDecoration | ImGuiWindowFlags_AlwaysAutoResize |
        ImGuiWindowFlags_NoMove | ImGuiWindowFlags_NoSavedSettings);
    if (ImGui::Button("助手", ImVec2(64 * scale, 36 * scale))) state.open = true;
  } else {
    const float margin = 12 * scale;
    float panelWidth = std::min(410 * scale, width - margin * 2);
    float panelHeight = std::min(410 * scale, height - margin * 2);
    bool resized = state.width != width || state.height != height;
    ImGui::SetNextWindowSize(ImVec2(panelWidth, panelHeight), ImGuiCond_Always);
    ImGui::SetNextWindowPos(ImVec2(width * .5f, height * .5f),
        resized ? ImGuiCond_Always : ImGuiCond_FirstUseEver, ImVec2(.5f, .5f));
    ImGui::SetNextWindowBgAlpha(.97f);
    ImGui::Begin("Columbina", &state.open,
        ImGuiWindowFlags_NoCollapse | ImGuiWindowFlags_NoResize |
        ImGuiWindowFlags_NoSavedSettings);
    ImVec2 p = ImGui::GetWindowPos();
    ImGui::SetWindowPos(ImVec2(std::clamp(p.x, margin, width - panelWidth - margin),
        std::clamp(p.y, margin, height - panelHeight - margin)));
    ImGui::TextUnformatted("F9 / Insert 呼出或收起 · 自动保存");
    ImGui::Separator();
    if (ImGui::BeginTabBar("helper-tabs")) {
      if (ImGui::BeginTabItem("输入")) {
        ImGui::Spacing();
        ImGui::Checkbox("启用键鼠 / 端游布局", &o.input);
        ImGui::Spacing();
        ImGui::TextUnformatted("鼠标灵敏度（0–100）");
        ImGui::SetNextItemWidth(-1);
        ImGui::SliderFloat("##sensitivity", &o.sensitivity, 0.f, 100.f, "%.1f",
            ImGuiSliderFlags_NoInput | ImGuiSliderFlags_AlwaysClamp);
        ImGui::TextWrapped("M 打开地图，按住左键拖动。Esc 打开派蒙。");
        ImGui::TextWrapped("Tab 转盘；Alt 释放鼠标；F8 临时切换键鼠。");
        ImGui::EndTabItem();
      }
      if (ImGui::BeginTabItem("画面")) {
        ImGui::Spacing();
        ImGui::Checkbox("固定广角 / FOV", &o.fovEnabled);
        ImGui::SameLine();
        ImGui::SetNextItemWidth(-1);
        ImGui::SliderFloat("##fov", &o.fov, 30.f, 120.f, "%.0f°",
            ImGuiSliderFlags_NoInput | ImGuiSliderFlags_AlwaysClamp);
        ImGui::Spacing();
        ImGui::Checkbox("解锁帧率 / FPS", &o.fpsEnabled);
        ImGui::SameLine();
        ImGui::SetNextItemWidth(-1);
        ImGui::SliderInt("##fps", &o.fps, 30, 165, "%d FPS",
            ImGuiSliderFlags_NoInput | ImGuiSliderFlags_AlwaysClamp);
        ImGui::Checkbox("禁用场景雾气", &o.fog);
        ImGui::Checkbox("禁用剧情／事件镜头移动", &o.eventCamera);
        ImGui::Separator();
        ImGui::TextWrapped("%s", state.status.c_str());
        ImGui::EndTabItem();
      }
      if (ImGui::BeginTabItem("其他")) {
        ImGui::Spacing();
        ImGui::Checkbox("秒传送（去黑白屏与过渡延迟）", &o.instantTransmit);
        ImGui::TextWrapped("隐藏标准场景加载页与进度条，关闭传送音效；后台仍加载并等待服务器。");
        ImGui::Spacing();
        ImGui::Checkbox("派蒙跟随", &o.follow);
        ImGui::Checkbox("隐藏右下角 UID", &o.uid);
        ImGui::Checkbox("隐藏资料页 UID", &o.profileUid);
        ImGui::Spacing();
        ImGui::TextWrapped("各项独立生效。关闭画面与 UID 开关后恢复模块接管的设置。");
        ImGui::EndTabItem();
      }
      if (ImGui::BeginTabItem("状态")) {
        ImGui::Spacing();
        ImGui::TextWrapped("%s", state.status.c_str());
        ImGui::Separator();
        ImGui::TextWrapped("设置保存在本机游戏进程的私有目录，下次进入自动读取。");
        ImGui::TextWrapped("扫码登录入口仍在游戏账号登录页。");
        ImGui::TextWrapped("关闭右上角窗口即可继续游戏；触屏可点左侧助手按钮再次打开。");
        ImGui::EndTabItem();
      }
      ImGui::EndTabBar();
    }
  }
  ImVec2 pos = ImGui::GetWindowPos(), size = ImGui::GetWindowSize();
  state.bounds = {pos.x, pos.y, pos.x + size.x, pos.y + size.y};
  ImGui::End();
  state.width = width; state.height = height;
  if (before != o.pack(0)) ++state.revision;
}
}
