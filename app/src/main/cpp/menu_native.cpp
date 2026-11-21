#include "menu_native.h"
#include "menu_ui.h"
#include "menu_font.h"
#include "imgui.h"
#include "imgui_impl_opengl3.h"
#include <GLES3/gl3.h>
#include <algorithm>
#include <cfloat>
#include <memory>
#include <mutex>
#include <unordered_map>

namespace {
struct Menu {
  ImGuiContext* context = nullptr;
  InGameMenu::State state;
  float scale = 1.f;
};
// Every access comes from its GLSurfaceView queue, including disposal.
// Handles, rather than raw pointers, also make stale lifecycle calls harmless.
std::unordered_map<jlong, std::unique_ptr<Menu>> menus;
std::mutex menuMutex;
jlong nextHandle = 1;

jlong create(JNIEnv*, jclass, jfloat density) {
  std::lock_guard<std::mutex> lock(menuMutex);
  auto m = std::make_unique<Menu>();
  m->scale = std::clamp(density, .75f, 4.f);
  IMGUI_CHECKVERSION();
  m->context = ImGui::CreateContext();
  ImGui::SetCurrentContext(m->context);
  auto& io = ImGui::GetIO();
  io.IniFilename = nullptr;
  io.LogFilename = nullptr;
  io.ConfigWindowsMoveFromTitleBarOnly = true;
  io.BackendPlatformName = "mihayou-ingame-surface";
  ImFontConfig font;
  font.FontDataOwnedByAtlas = false;
  io.Fonts->AddFontFromMemoryTTF(const_cast<unsigned char*>(menuFont), sizeof(menuFont),
      18.f * m->scale, &font, menuFontRanges);
  InGameMenu::initializeStyle(m->scale);
  if (!ImGui_ImplOpenGL3_Init("#version 300 es")) {
    ImGui::DestroyContext(m->context);
    return 0;
  }
  if (!ImGui_ImplOpenGL3_CreateDeviceObjects()) {
    ImGui_ImplOpenGL3_Shutdown();
    ImGui::DestroyContext(m->context);
    return 0;
  }
  jlong handle = nextHandle++;
  menus.emplace(handle, std::move(m));
  return handle;
}

Menu* get(jlong handle) {
  auto it = menus.find(handle);
  if (it == menus.end()) return nullptr;
  ImGui::SetCurrentContext(it->second->context);
  return it->second.get();
}

void destroy(JNIEnv*, jclass, jlong handle) {
  std::lock_guard<std::mutex> lock(menuMutex);
  auto m = get(handle);
  if (!m) return;
  ImGui_ImplOpenGL3_Shutdown();
  ImGui::DestroyContext(m->context);
  menus.erase(handle);
}

void configure(JNIEnv* env, jclass, jlong handle, jfloatArray values) {
  std::lock_guard<std::mutex> lock(menuMutex);
  auto m = get(handle);
  if (!m || !values || env->GetArrayLength(values) < 12) return;
  float snapshot[InGameMenu::Options::valueCount]{};
  auto count = std::min(jsize(InGameMenu::Options::valueCount), env->GetArrayLength(values));
  env->GetFloatArrayRegion(values, 0, count, snapshot);
  m->state.options.load(snapshot, count);
  ++m->state.revision;
}

void open(JNIEnv*, jclass, jlong handle, jboolean value) {
  std::lock_guard<std::mutex> lock(menuMutex);
  auto m = get(handle);
  if (m) m->state.open = value != JNI_FALSE;
}

void input(JNIEnv*, jclass, jlong handle, jint action, jfloat x, jfloat y,
           jfloat scroll, jboolean mouse) {
  std::lock_guard<std::mutex> lock(menuMutex);
  auto m = get(handle);
  if (!m) return;
  auto& io = ImGui::GetIO();
  io.AddMouseSourceEvent(mouse ? ImGuiMouseSource_Mouse : ImGuiMouseSource_TouchScreen);
  if (action == 3 || action == 10) {
    if (action == 3) io.AddMouseButtonEvent(0, false);
    io.AddMousePosEvent(-FLT_MAX, -FLT_MAX);
    return;
  }
  io.AddMousePosEvent(x, y);
  if (action == 0) io.AddMouseButtonEvent(0, true);
  else if (action == 1) io.AddMouseButtonEvent(0, false);
  else if (action == 8) io.AddMouseWheelEvent(0, scroll);
}

jfloatArray render(JNIEnv* env, jclass, jlong handle, jint width, jint height,
                   jfloat delta, jstring status) {
  std::lock_guard<std::mutex> lock(menuMutex);
  auto m = get(handle);
  if (!m || width <= 0 || height <= 0) return nullptr;
  auto& io = ImGui::GetIO();
  io.DisplaySize = ImVec2(float(width), float(height));
  io.DisplayFramebufferScale = ImVec2(1, 1);
  io.DeltaTime = std::clamp(delta, 1.f / 240.f, .1f);
  if (status) {
    const char* text = env->GetStringUTFChars(status, nullptr);
    if (text) { m->state.status = text; env->ReleaseStringUTFChars(status, text); }
  }
  ImGui_ImplOpenGL3_NewFrame();
  ImGui::NewFrame();
  InGameMenu::draw(m->state, float(width), float(height), m->scale);
  ImGui::Render();
  glViewport(0, 0, width, height);
  glClearColor(0, 0, 0, 0);
  glClear(GL_COLOR_BUFFER_BIT);
  ImGui_ImplOpenGL3_RenderDrawData(ImGui::GetDrawData());
  auto options = m->state.options.pack(m->state.revision);
  constexpr size_t optionCount = InGameMenu::Options::valueCount;
  constexpr size_t resultCount = optionCount + 5;
  float result[resultCount]{};
  std::copy(options.begin(), options.end(), result);
  result[optionCount] = m->state.open ? 1.f : 0.f;
  result[optionCount + 1] = m->state.bounds.left; result[optionCount + 2] = m->state.bounds.top;
  result[optionCount + 3] = m->state.bounds.right; result[optionCount + 4] = m->state.bounds.bottom;
  auto array = env->NewFloatArray(resultCount);
  if (array) env->SetFloatArrayRegion(array, 0, resultCount, result);
  return array;
}
}

bool registerMenuNatives(JNIEnv* env, jclass bridge) {
  JNINativeMethod methods[] = {
    {const_cast<char*>("menuCreate"), const_cast<char*>("(F)J"), reinterpret_cast<void*>(create)},
    {const_cast<char*>("menuDestroy"), const_cast<char*>("(J)V"), reinterpret_cast<void*>(destroy)},
    {const_cast<char*>("menuConfigure"), const_cast<char*>("(J[F)V"), reinterpret_cast<void*>(configure)},
    {const_cast<char*>("menuOpen"), const_cast<char*>("(JZ)V"), reinterpret_cast<void*>(open)},
    {const_cast<char*>("menuInput"), const_cast<char*>("(JIFFFZ)V"), reinterpret_cast<void*>(input)},
    {const_cast<char*>("menuRender"), const_cast<char*>("(JIIFLjava/lang/String;)[F"), reinterpret_cast<void*>(render)},
  };
  return env->RegisterNatives(bridge, methods, sizeof(methods) / sizeof(methods[0])) == JNI_OK;
}
