#include <jni.h>
#include <android/log.h>
#include <link.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <thread>
#include <string>
#include <memory>
#include "dobby.h"
#include "config_search.h"
#include "hook_compatibility.h"
#include "graphics_settings.h"
#include "camera_state_override.h"
#include "input_control.h"
#include "keyboard_mouse_pointer.h"
#include "keyboard_mouse_relative.h"
#include "keyboard_keys.h"
#include "map_pointer.h"
#include "visual_features.h"
#include "transmit_features.h"
#include "loading_ui.h"
#include "loading_completion.h"
#include "menu_native.h"

namespace {
using namespace MihayouInput;
constexpr uintptr_t tickRva = 0x7e8cb08;
constexpr uintptr_t avatarRva = 0xabac65c;
// Exact known CN build. Never try offsets on an unknown version.
constexpr unsigned char buildId[] = {
    0x6d,0x85,0xe3,0x14,0x1b,0xcd,0x6b,0x50,0x8f,0x3e,
    0x85,0x3b,0xab,0x50,0x8c,0xc4,0x07,0x27,0x8e,0xac};
Controller controller;
GraphicsSettings::Configuration graphicsConfiguration;
GraphicsSettings::Controller graphicsController;
VisualFeatures::Configuration visualConfiguration;
std::atomic<bool> instantTransmit{false};
uintptr_t base = 0;
std::atomic<int> startup{0}; // 0 idle, 1 waiting, 2 ready, -1 failed
std::atomic<int> errorCode{0}; // 1 timeout, 2 unsupported, 3 unknown code patch, 4 install error
std::atomic<bool> existingHookChain{false};
std::atomic<bool> active{false}, restoring{false}, sceneActive{false}, graphicsOwned{false};
std::atomic<KeyboardMouse::Status> status{KeyboardMouse::Status::Off};
std::atomic<KeyboardMouse::Readiness> reason{KeyboardMouse::Readiness::Unknown};
void (*originalTick)(void*, void*) = nullptr;
void (*originalMouse)(void*) = nullptr;
void (*originalKeyboard)(void*) = nullptr;
void (*originalMapClose)(void*, void*) = nullptr;
void (*originalMapProcess)(void*, void*) = nullptr;
using PaimonActionQuery = bool(*)(void*, int, void*);
PaimonActionQuery originalPaimonActionQuery = nullptr;
using CameraSetFov = void(*)(void*, float, void*);
CameraSetFov originalCameraSetFov = nullptr;
using CameraFlushState = void(*)(void*, void*, void*);
CameraFlushState originalCameraFlushState = nullptr;
struct Vector2 {
  float x;
  float y;
};
struct Vector3 {
  float x;
  float y;
  float z;
};
using HybridMousePosition = Vector2(*)(void*, void*);
using HybridMouseButton = bool(*)(void*, int, void*);
HybridMousePosition originalHybridMousePosition = nullptr;
HybridMouseButton originalHybridMouseButtonDown = nullptr;
HybridMouseButton originalHybridMouseButtonUp = nullptr;
using RenderFogSet = void(*)(bool, void*);
RenderFogSet originalRenderFogSet = nullptr;
using CameraByAlias = void(*)(void*, void*, float, float, bool, bool, void*);
using CameraByPosition = void(*)(void*, Vector3, float, float, bool, bool, void*);
using CameraByParam = void(*)(void*, void*, void*);
using EventCameraHandler = bool(*)(void*, void*, void*);
CameraByAlias originalCameraByAlias = nullptr;
CameraByPosition originalCameraByPosition = nullptr;
CameraByParam originalCameraByParam = nullptr;
EventCameraHandler originalEventCameraHandler = nullptr;
using TransmitRequestHandler = bool(*)(void*, void*, void*);
using QueueTransmitRequest = void(*)(void*, void*, void*);
TransmitRequestHandler originalClientTransmit = nullptr, originalServerTransmit = nullptr;
QueueTransmitRequest originalQueueTransmit = nullptr;
void (*originalLoadingStart)(void*, void*) = nullptr;
LoadingUi::Controller loadingUiController;
using NativeRendererColor = void(*)(uintptr_t, const LoadingUi::Color*);
NativeRendererColor originalNativeRendererColor = nullptr;
using LoadingSchedule = void*(*)(void*, float, void*, bool, void*);
LoadingSchedule originalLoadingSchedule = nullptr;
thread_local bool loadingOnGameThread = false;
KeyboardMouseRelative::Feed feed;
KeyboardKeys::Feed keyFeed;
uint64_t lastTick = 0;
std::atomic<int> lastKeyboardMask{0};
std::atomic<bool> lastMapRequest{false}, pipelineFovActive{false};
std::atomic<int> fogRequested{-1};
std::atomic<float> lastPipelineOriginalFov{0}, lastObservedFov{0};
std::atomic<uint64_t> lastFovSampleAt{0};

struct RuntimeDiagnostics {
  std::atomic<uint64_t> fovSetter{0}, fovSetterMatched{0};
  std::atomic<uint64_t> fovFlush{0}, fovApplied{0}, fovRejected{0};
  std::atomic<uint64_t> mapOpen{0}, mapAbsolute{0}, mapProcess{0}, mapFrame{0};
  std::atomic<uint64_t> mapPosition{0}, mapDown{0}, mapUp{0}, mapClose{0};
  std::atomic<uint64_t> escapeEdge{0}, paimonQuery{0}, paimonInjected{0};
  std::atomic<uint64_t> paimonChecks{0}, paimonSummoned{0};
  std::atomic<uint64_t> fogWrites{0}, fogBlocked{0}, fogRestore{0};
  std::atomic<uint64_t> cameraExactCalls{0}, cameraExactBlocked{0};
  std::atomic<uint64_t> cameraLegacyCalls{0}, cameraLegacyBlocked{0};
  std::atomic<uint64_t> uidHidden{0}, uidRestored{0};
  std::atomic<uint64_t> profileUidHidden{0}, profileUidRestored{0};
  std::atomic<uint64_t> transmitCalls{0}, transmitRewritten{0};
  std::atomic<uint64_t> loadingScan{0}, loadingRecognized{0}, loadingHidden{0}, loadingRestored{0};
  std::atomic<uint64_t> loadingMissingSurface{0}, loadingMissingType{0};
  std::atomic<uint64_t> loadingRendererFound{0}, loadingColorBlocked{0}, loadingWriteFailed{0};
  std::atomic<uint64_t> loadingWaitShortened{0};
};
RuntimeDiagnostics diagnostics;

void log(const char* event, int code = 0) {
  __android_log_print(ANDROID_LOG_INFO, "MihayouInput", "%s code=%d", event, code);
}

int locate(dl_phdr_info* info, size_t, void* output) {
  const char* name = info->dlpi_name;
  if (!name) return 0;
  const char* file = std::strrchr(name, '/');
  if (std::strcmp(file ? file + 1 : name, "libyuanshen.so")) return 0;
  *static_cast<uintptr_t*>(output) = info->dlpi_addr;
  return 1;
}

bool supported(ConfigSearch::Memory& memory) {
  Elf64_Ehdr header{};
  if (!memory.read(base, &header, sizeof header) ||
      std::memcmp(header.e_ident, ELFMAG, SELFMAG) ||
      header.e_ident[EI_CLASS] != ELFCLASS64 || header.e_machine != EM_AARCH64 ||
      header.e_phentsize != sizeof(Elf64_Phdr) || header.e_phnum > 128 ||
      header.e_phoff > 65536) return false;
  for (unsigned i = 0; i < header.e_phnum; ++i) {
    Elf64_Phdr segment{};
    if (!memory.read(base + header.e_phoff + i * sizeof segment, &segment, sizeof segment))
      return false;
    if (segment.p_type != PT_NOTE || segment.p_memsz > 65536) continue;
    for (uint64_t offset = 0; offset + 12 <= segment.p_memsz;) {
      uint32_t note[3]{};
      auto address = base + segment.p_vaddr + offset;
      if (!memory.read(address, note, sizeof note)) break;
      uint64_t namesize = (uint64_t(note[0]) + 3) & ~uint64_t(3);
      uint64_t descsize = (uint64_t(note[1]) + 3) & ~uint64_t(3);
      if (namesize + descsize + 12 > segment.p_memsz - offset) break;
      char name[4]{};
      unsigned char actual[sizeof buildId]{};
      if (note[2] == NT_GNU_BUILD_ID && note[0] == 4 && note[1] == sizeof buildId &&
          memory.read(address + 12, name, sizeof name) && !std::memcmp(name, "GNU", 4) &&
          memory.read(address + 12 + namesize, actual, sizeof actual))
        return !std::memcmp(actual, buildId, sizeof actual);
      offset += 12 + namesize + descsize;
    }
  }
  return false;
}

bool sceneReady(ConfigSearch::Memory& memory) {
  auto globals = memory.value<uintptr_t>(base + 0x158095a0);
  auto world = memory.value<uintptr_t>(globals + 0x9070);
  if (!globals || !CurrentComponents::classIs(memory, world, "LFEMMJADHPE") ||
      !HookCompatibility::matches(memory,base,avatarRva,0xa9bf4ffe)) return false;
  auto avatar = reinterpret_cast<uintptr_t(*)(void*)>(base + avatarRva)(nullptr);
  return CurrentComponents::classIs(memory, avatar, "PECHLEKMHDF");
}

class GraphicsNativeApi {
  uintptr_t base_;
  ConfigSearch::Memory& memory_;
  CameraSetFov setFov_;

  GraphicsSettings::Camera camera(uintptr_t object) {
    GraphicsSettings::Camera result;
    if (!CurrentComponents::classIs(memory_, object, "Camera")) return result;
    auto native = memory_.value<uintptr_t>(object + 0x10);
    uint8_t readable = 0;
    if (!native || !memory_.read(native, &readable, sizeof readable)) return result;
    result.object = object;
    result.native = native;
    result.valid = true;
    return result;
  }

public:
  GraphicsNativeApi(uintptr_t base, ConfigSearch::Memory& memory, CameraSetFov setFov)
      : base_(base), memory_(memory), setFov_(setFov) {}

  GraphicsSettings::Camera mainCamera() {
    auto object = reinterpret_cast<uintptr_t(*)(void*)>(
        base_ + GraphicsSettings::cameraMainRva)(nullptr);
    return camera(object);
  }

  GraphicsSettings::Camera cameraObject(uintptr_t object) { return camera(object); }

  bool alive(const GraphicsSettings::Camera& expected) {
    return expected.valid && GraphicsSettings::sameCamera(camera(expected.object), expected);
  }

  bool fov(const GraphicsSettings::Camera& expected, float& value) {
    if (!alive(expected)) return false;
    value = reinterpret_cast<float(*)(void*, void*)>(
        base_ + GraphicsSettings::cameraGetFovRva)(
        reinterpret_cast<void*>(expected.object), nullptr);
    return GraphicsSettings::reasonableFov(value);
  }

  bool setFov(const GraphicsSettings::Camera& expected, float current, float value) {
    if (!GraphicsSettings::reasonableFov(value)) return false;
    float before = 0;
    if (!fov(expected, before) || !GraphicsSettings::closeFov(before, current)) return false;
    if (!setFov_) return false;
    setFov_(reinterpret_cast<void*>(expected.object), value, nullptr);
    float after = 0;
    return fov(expected, after) && GraphicsSettings::closeFov(after, value);
  }

  bool fps(int& value) {
    value = reinterpret_cast<int(*)(void*)>(
        base_ + GraphicsSettings::applicationGetFpsRva)(nullptr);
    return GraphicsSettings::reasonableFps(value);
  }

  bool setFps(int expected, int value) {
    int before = 0;
    if (value < 30 || value > 165 || !fps(before) || before != expected) return false;
    reinterpret_cast<void(*)(int, void*)>(
        base_ + GraphicsSettings::gameSetFpsRva)(value, nullptr);
    int after = 0;
    return fps(after) && after == value;
  }

  bool restoreFps(int expected, int value) {
    int before = 0;
    if (!GraphicsSettings::reasonableFps(value) || !fps(before) || before != expected)
      return false;
    // The game setter synchronizes its own cached value, but clamps <= 0 to 30.
    reinterpret_cast<void(*)(int, void*)>(
        base_ + GraphicsSettings::gameSetFpsRva)(value, nullptr);
    if (value <= 0)
      reinterpret_cast<void(*)(int, void*)>(
          base_ + GraphicsSettings::applicationSetFpsRva)(value, nullptr);
    int after = 0;
    return fps(after) && after == value;
  }
};

struct GameObjectRef {
  uintptr_t object = 0;
  uintptr_t native = 0;
  bool owned = false;

  void clear() { object = native = 0; owned = false; }
};

class VisualNativeApi {
  uintptr_t base_;
  ConfigSearch::Memory& memory_;

public:
  VisualNativeApi(uintptr_t base, ConfigSearch::Memory& memory)
      : base_(base), memory_(memory) {}

  GameObjectRef object(uintptr_t value) {
    GameObjectRef result;
    if (!CurrentComponents::classIs(memory_, value, "GameObject")) return result;
    auto native = memory_.value<uintptr_t>(value + 0x10);
    uint8_t readable = 0;
    if (!native || !memory_.read(native, &readable, sizeof readable)) return result;
    result.object = value;
    result.native = native;
    return result;
  }

  bool alive(const GameObjectRef& expected) {
    if (!expected.object || !expected.native) return false;
    auto current = object(expected.object);
    return current.object == expected.object && current.native == expected.native;
  }

  uintptr_t find(const char* path) {
    using CreateString = void*(*)(void*, const char*, void*);
    using Find = void*(*)(void*, void*);
    auto text = reinterpret_cast<CreateString>(
        base_ + VisualFeatures::stringCreateRva)(nullptr, path, nullptr);
    if (!text) return 0;
    auto found = reinterpret_cast<Find>(
        base_ + VisualFeatures::gameObjectFindRva)(text, nullptr);
    return reinterpret_cast<uintptr_t>(found);
  }

  bool active(const GameObjectRef& object, bool& value) {
    if (!alive(object)) return false;
    value = reinterpret_cast<bool(*)(void*, void*)>(
        base_ + VisualFeatures::gameObjectGetActiveSelfRva)(
        reinterpret_cast<void*>(object.object), nullptr);
    return true;
  }

  bool setActive(const GameObjectRef& object, bool value) {
    if (!alive(object)) return false;
    reinterpret_cast<void(*)(void*, bool, void*)>(
        base_ + VisualFeatures::gameObjectSetActiveRva)(
        reinterpret_cast<void*>(object.object), value, nullptr);
    bool after = !value;
    return active(object, after) && after == value;
  }

  bool fog(bool& value) {
    value = reinterpret_cast<bool(*)(void*)>(
        base_ + VisualFeatures::renderFogGetRva)(nullptr);
    return true;
  }

  void setFog(bool value) {
    if (originalRenderFogSet) originalRenderFogSet(value, nullptr);
  }

  bool summonPaimon() {
    auto actor = reinterpret_cast<uintptr_t(*)(void*)>(base_ + avatarRva)(nullptr);
    if (!CurrentComponents::classIs(memory_, actor, "PECHLEKMHDF")) return false;
    reinterpret_cast<void(*)(void*, void*, bool, void*)>(
        base_ + VisualFeatures::paimonAppearRva)(
        reinterpret_cast<void*>(actor), nullptr, true, nullptr);
    return true;
  }
};

class LoadingNativeApi {
  ConfigSearch::Memory& memory_;
  uintptr_t native(uintptr_t object, const char* klass) {
    if (!CurrentComponents::classIs(memory_, object, klass)) return 0;
    auto value = memory_.value<uintptr_t>(object + 0x10);
    uint8_t readable = 0;
    return value && memory_.read(value, &readable, 1) ? value : 0;
  }
  uintptr_t component(uintptr_t owner, const char* name) {
    auto text = reinterpret_cast<void*(*)(void*, const char*, void*)>(
        base + VisualFeatures::stringCreateRva)(nullptr, name, nullptr);
    return text ? reinterpret_cast<uintptr_t(*)(uintptr_t, void*, void*)>(
        base + LoadingUi::getComponentRva)(owner, text, nullptr) : 0;
  }
public:
  explicit LoadingNativeApi(ConfigSearch::Memory& memory) : memory_(memory) {}
  template<class Callback> void surfaces(uintptr_t owner, Callback callback) {
    auto ownerNative = native(owner, "MonoLoadingCanvas");
    if (!ownerNative) return;
    auto go = reinterpret_cast<uintptr_t(*)(uintptr_t, void*)>(
        base + LoadingUi::getGameObjectRva)(owner, nullptr);
    if (!native(go, "GameObject") || !reinterpret_cast<bool(*)(uintptr_t, void*)>(
        base + LoadingUi::activeInHierarchyRva)(go, nullptr)) return;
    // Resolve CanvasRenderer's Type from an actual serialized Image/Text
    // reference. No guessed class-layout offsets or extra components needed.
    uintptr_t handle = 0;
    for (auto offset : {0x28, 0x18, 0x38, 0x40, 0x50}) {
      auto graphic = memory_.value<uintptr_t>(owner + offset);
      if (!native(graphic, "Image") && !native(graphic, "Text")) continue;
      auto renderer = reinterpret_cast<uintptr_t(*)(uintptr_t, void*)>(
          base + LoadingUi::graphicRendererRva)(graphic, nullptr);
      if (native(renderer, "CanvasRenderer")) { handle = memory_.value<uintptr_t>(renderer); break; }
    }
    size_t found = 0;
    if (handle) {
      auto type = reinterpret_cast<uintptr_t(*)(uintptr_t, void*)>(
          base + LoadingUi::handleToTypeRva)(handle, nullptr);
      auto array = type ? reinterpret_cast<uintptr_t(*)(uintptr_t, uintptr_t, bool, void*)>(
          base + LoadingUi::getChildrenRva)(owner, type, false, nullptr) : 0;
      auto count = array ? memory_.value<uintptr_t>(array + 0x18) : 0;
      if (count <= LoadingUi::maxSurfaces) for (size_t i = 0; i < count; ++i) {
        auto renderer = memory_.value<uintptr_t>(array + 0x20 + i * sizeof(uintptr_t));
        auto rendererNative = native(renderer, "CanvasRenderer");
        if (!rendererNative) continue;
        ++found;
        diagnostics.loadingRendererFound.fetch_add(1, std::memory_order_relaxed);
        callback(LoadingUi::Surface{owner, ownerNative, renderer, rendererNative, false, true});
      }
    }
    if (found) {
      diagnostics.loadingRecognized.fetch_add(1, std::memory_order_relaxed);
      return;
    }
    auto fallback = surface(owner);
    if (fallback.target) callback(fallback);
  }
  LoadingUi::Surface surface(uintptr_t owner) {
    LoadingUi::Surface result;
    auto ownerNative = native(owner, "MonoLoadingCanvas");
    if (!ownerNative) return result;
    auto go = reinterpret_cast<uintptr_t(*)(uintptr_t, void*)>(
        base + LoadingUi::getGameObjectRva)(owner, nullptr);
    if (!native(go, "GameObject") || !reinterpret_cast<bool(*)(uintptr_t, void*)>(
        base + LoadingUi::activeInHierarchyRva)(go, nullptr)) return result;
    diagnostics.loadingRecognized.fetch_add(1, std::memory_order_relaxed);
    auto target = component(owner, "Canvas");
    auto targetNative = native(target, "Canvas");
    // CanvasGroup.alpha participates in the loading context's fade-completion
    // condition. Never pin it to zero: that can prolong the input lock.
    if (!targetNative) {
      diagnostics.loadingMissingSurface.fetch_add(1, std::memory_order_relaxed);
      return result;
    }
    return {owner, ownerNative, target, targetNative, false};
  }
  bool alive(const LoadingUi::Surface& value) {
    return value.owner && value.target && native(value.owner, "MonoLoadingCanvas") == value.ownerNative &&
        native(value.target, value.renderer ? "CanvasRenderer" : value.group ? "CanvasGroup" : "Canvas") == value.targetNative;
  }
  bool visibility(const LoadingUi::Surface& value, float& output) {
    if (!alive(value)) return false;
    if (value.renderer) return memory_.read(value.targetNative + 0x54, &output, sizeof output) &&
        LoadingUi::visibleValue(output);
    output = value.group ? reinterpret_cast<float(*)(uintptr_t, void*)>(
        base + LoadingUi::getAlphaRva)(value.target, nullptr) :
        (reinterpret_cast<bool(*)(uintptr_t, void*)>(base + LoadingUi::getEnabledRva)(
        value.target, nullptr) ? 1.f : 0.f);
    return LoadingUi::visibleValue(output);
  }
  bool writeVisibility(const LoadingUi::Surface& value, float expected, float output) {
    float before = 0;
    if (!LoadingUi::visibleValue(output) || !visibility(value, before) || before != expected) {
      diagnostics.loadingWriteFailed.fetch_add(1, std::memory_order_relaxed); return false;
    }
    if (value.renderer) {
      LoadingUi::Color color{};
      if (!originalNativeRendererColor || !memory_.read(value.targetNative + 0x48, &color, sizeof color)) {
        diagnostics.loadingWriteFailed.fetch_add(1, std::memory_order_relaxed); return false;
      }
      color.a = output;
      originalNativeRendererColor(value.targetNative, &color);
    } else if (value.group) reinterpret_cast<void(*)(uintptr_t, float, void*)>(
        base + LoadingUi::setAlphaRva)(value.target, output, nullptr);
    else reinterpret_cast<void(*)(uintptr_t, bool, void*)>(
        base + LoadingUi::setEnabledRva)(value.target, output != 0, nullptr);
    float after = -1;
    if (!visibility(value, after) || after != output) {
      diagnostics.loadingWriteFailed.fetch_add(1, std::memory_order_relaxed); return false;
    }
    (output == 0 ? diagnostics.loadingHidden : diagnostics.loadingRestored).fetch_add(
        1, std::memory_order_relaxed);
    return true;
  }
  template<class Callback> void scan(Callback callback) {
    diagnostics.loadingScan.fetch_add(1, std::memory_order_relaxed);
    if (!CurrentComponents::classIs(memory_, base + LoadingUi::classHandleRva, "MonoLoadingCanvas")) {
      diagnostics.loadingMissingType.fetch_add(1, std::memory_order_relaxed); return;
    }
    auto handle = memory_.value<uintptr_t>(base + LoadingUi::classHandleRva);
    auto type = reinterpret_cast<uintptr_t(*)(uintptr_t, void*)>(
        base + LoadingUi::handleToTypeRva)(handle, nullptr);
    if (!type) return;
    auto array = reinterpret_cast<uintptr_t(*)(uintptr_t, void*)>(
        base + LoadingUi::findAllRva)(type, nullptr);
    if (!array) return;
    auto count = memory_.value<uintptr_t>(array + 0x18);
    if (count > 128) return;
    std::array<uintptr_t, 128> items{};
    if (!memory_.read(array + 0x20, items.data(), count * sizeof(uintptr_t))) return;
    for (size_t i = 0; i < count; ++i) callback(items[i]);
  }
};

ConfigSearch::Memory& loadingColorMemory() {
  // Several animated loading graphics may recolor in the same frame. Bound
  // /proc/self/maps refreshes instead of reopening it for every color write.
  static thread_local std::unique_ptr<ConfigSearch::Memory> memory;
  static thread_local uint64_t sampled = 0;
  auto now = KeyboardMousePointer::now();
  if (!memory || now - sampled >= 16) {
    memory = std::make_unique<ConfigSearch::Memory>(); sampled = now;
  }
  return *memory;
}

void loadingRendererColor(uintptr_t object, const LoadingUi::Color* color) {
  if (!originalNativeRendererColor) return;
  if (color && loadingOnGameThread && startup.load() == 2 && instantTransmit.load() &&
      loadingUiController.ownsRenderer(object)) {
    auto& memory = loadingColorMemory();
    LoadingNativeApi api(memory);
    auto output = *color;
    output.a = loadingUiController.filterAlpha(api, object, color->a);
    if (output.a == 0 && color->a != 0)
      diagnostics.loadingColorBlocked.fetch_add(1, std::memory_order_relaxed);
    originalNativeRendererColor(object, &output);
  } else originalNativeRendererColor(object, color);
}

void loadingStart(void* object, void* method) {
  if (originalLoadingStart) originalLoadingStart(object, method);
  if (startup.load() != 2 || !instantTransmit.load()) return;
  ConfigSearch::Memory memory;
  LoadingNativeApi api(memory);
  loadingUiController.observe(api, reinterpret_cast<uintptr_t>(object), true);
}

class LoadingCompletionApi {
  ConfigSearch::Memory& memory_;
public:
  explicit LoadingCompletionApi(ConfigSearch::Memory& memory) : memory_(memory) {}
  bool classIs(uintptr_t object, const char* name) {
    return CurrentComponents::classIs(memory_, object, name);
  }
  bool readPointer(uintptr_t address, uintptr_t& value) {
    return memory_.read(address, &value, sizeof value);
  }
};

void* loadingSchedule(void* object, float seconds, void* callback, bool tracked, void* method) {
  if (!originalLoadingSchedule) return nullptr;
  if (startup.load() == 2 && instantTransmit.load() && loadingOnGameThread &&
      loadingUiController.enteredWorld() && tracked && seconds == 0.5f) {
    auto& memory = loadingColorMemory();
    LoadingCompletionApi api(memory);
    if (api.classIs(reinterpret_cast<uintptr_t>(object), "GILLKADNODB")) {
      float filtered = LoadingCompletion::duration(api, base, reinterpret_cast<uintptr_t>(callback),
          seconds, true, tracked);
      if (filtered != seconds) {
        diagnostics.loadingWaitShortened.fetch_add(1, std::memory_order_relaxed);
        seconds = filtered;
      }
    }
  }
  return originalLoadingSchedule(object, seconds, callback, tracked, method);
}

class HiddenObjects {
  std::array<GameObjectRef, 4> objects_{};
  uint64_t nextScan_ = 0;

  GameObjectRef* tracked(VisualNativeApi& api, uintptr_t object) {
    auto candidate = api.object(object);
    if (!candidate.object) return nullptr;
    GameObjectRef* empty = nullptr;
    for (auto& entry : objects_) {
      if (entry.object == candidate.object && entry.native == candidate.native)
        return &entry;
      if (!entry.object && !empty) empty = &entry;
    }
    if (!empty) return nullptr;
    *empty = candidate;
    return empty;
  }

public:
  bool hasWork() const {
    for (const auto& entry : objects_)
      if (entry.owned) return true;
    return false;
  }

  void update(VisualNativeApi& api, const char* path, bool hide, uint64_t now,
              std::atomic<uint64_t>& hidden,
              std::atomic<uint64_t>& restored) {
    if (!hide) {
      for (auto& entry : objects_) {
        if (entry.owned && api.alive(entry)) {
          bool active = true;
          if (api.active(entry, active) && (!active ? api.setActive(entry, true) : true))
            restored.fetch_add(1, std::memory_order_relaxed);
        }
        entry.clear();
      }
      nextScan_ = 0;
      return;
    }

    if (now >= nextScan_) {
      nextScan_ = now + 750;
      auto found = api.find(path);
      if (found) tracked(api, found);
    }

    for (auto& entry : objects_) {
      if (!entry.object) continue;
      if (!api.alive(entry)) {
        entry.clear();
        continue;
      }
      bool active = false;
      if (!api.active(entry, active)) {
        entry.clear();
        continue;
      }
      if (active && api.setActive(entry, false)) {
        entry.owned = true;
        hidden.fetch_add(1, std::memory_order_relaxed);
      }
    }
  }
};

class PaimonFollowController {
  std::array<GameObjectRef, 3> objects_{};
  uint64_t nextScan_ = 0;
  uint64_t lastSummon_ = 0;

public:
  void update(VisualNativeApi& api, bool enabled, bool scene, uint64_t now) {
    if (!enabled) {
      for (auto& object : objects_) object.clear();
      nextScan_ = lastSummon_ = 0;
      return;
    }
    if (!scene) return;
    if (now >= nextScan_) {
      nextScan_ = now + 1000;
      diagnostics.paimonChecks.fetch_add(1, std::memory_order_relaxed);
      for (size_t i = 0; i < objects_.size(); ++i) {
        if (objects_[i].object && !api.alive(objects_[i])) objects_[i].clear();
        if (!objects_[i].object)
          objects_[i] = api.object(api.find(VisualFeatures::paimonPaths[i]));
      }
    }
    for (const auto& object : objects_)
      if (!object.object || !api.alive(object)) return;
    bool anyActive = false;
    for (auto& object : objects_) {
      bool current = false;
      if (!api.active(object, current)) {
        object.clear();
        return;
      }
      anyActive = anyActive || current;
    }
    if (anyActive || (lastSummon_ && now - lastSummon_ < 3000)) return;
    lastSummon_ = now;
    if (api.summonPaimon())
      diagnostics.paimonSummoned.fetch_add(1, std::memory_order_relaxed);
  }
};

class VisualController {
  PaimonFollowController paimon_;
  HiddenObjects uid_, profileUid_;
  bool fogOwned_ = false, fogOriginal_ = false, haveFogOriginal_ = false;
  uint64_t nextFogWrite_ = 0;

public:
  bool hasWork(const VisualFeatures::Settings& settings) const {
    return settings.paimonFollow || settings.disableFog || settings.hideUid ||
        settings.hideProfileUid || fogOwned_ || uid_.hasWork() ||
        profileUid_.hasWork();
  }

  void update(VisualNativeApi& api, const VisualFeatures::Settings& settings,
              bool scene, uint64_t now) {
    if (settings.disableFog) {
      if (!fogOwned_) {
        haveFogOriginal_ = api.fog(fogOriginal_);
        fogOwned_ = true;
        nextFogWrite_ = 0;
      }
      if (now >= nextFogWrite_) {
        nextFogWrite_ = now + 500;
        api.setFog(false);
      }
    } else if (fogOwned_) {
      bool current = false;
      int requested = fogRequested.exchange(-1);
      bool target = requested >= 0 ? requested != 0 : fogOriginal_;
      if (api.fog(current) && !current &&
          (requested >= 0 || haveFogOriginal_)) {
        api.setFog(target);
        diagnostics.fogRestore.fetch_add(1, std::memory_order_relaxed);
      }
      fogOwned_ = haveFogOriginal_ = false;
      nextFogWrite_ = 0;
    }

    uid_.update(api, VisualFeatures::uidPath, settings.hideUid, now,
        diagnostics.uidHidden, diagnostics.uidRestored);
    profileUid_.update(api, VisualFeatures::profileUidPath,
        settings.hideProfileUid, now, diagnostics.profileUidHidden,
        diagnostics.profileUidRestored);
    paimon_.update(api, settings.paimonFollow, scene, now);
  }
};

VisualController visualController;

void tick(void* object, void* method) {
  originalTick(object, method);
  if (startup.load() != 2) return;
  loadingOnGameThread = true;
  static thread_local bool updating = false;
  if (updating) return;
  auto now = KeyboardMousePointer::now();
  if (now - lastTick < 50) return;
  lastTick = now;
  auto graphics = graphicsConfiguration.snapshot();
  auto visual = visualConfiguration.snapshot();
  bool inputWork = controller.pendingRequest() || controller.requests.enabled() ||
      controller.session.hasWork() || controller.cursor.pending();
  bool graphicsWork = graphicsController.hasWork(graphics);
  bool visualWork = visualController.hasWork(visual);
  bool loadingWork = loadingUiController.hasWork(instantTransmit.load());
  // Once every requested feature is disabled and restored, the hook is a fast pass-through.
  if (!inputWork && !graphicsWork && !visualWork && !loadingWork) {
    KeyboardMousePointer::state.game(0);
    sceneActive.store(false);
    graphicsOwned.store(false);
    return;
  }
  updating = true;
  ConfigSearch::Memory memory;
  bool scene = false;
  if (inputWork || graphics.fovEnabled || graphicsController.fovOwned() ||
      visual.paimonFollow || loadingWork)
    scene = sceneReady(memory);
  sceneActive.store(scene);
  if (loadingWork) {
    LoadingNativeApi loadingApi(memory);
    loadingUiController.update(loadingApi, instantTransmit.load(), scene, now);
  }
  if (graphicsWork) {
    GraphicsNativeApi graphicsApi(base, memory, originalCameraSetFov);
    graphicsController.update(graphicsApi, graphics, scene);
  }
  graphicsOwned.store(graphicsController.fovOwned() || graphicsController.fpsOwned() ||
      pipelineFovActive.load());
  if (visualWork) {
    VisualNativeApi visualApi(base, memory);
    visualController.update(visualApi, visual, scene, now);
  }
  if (inputWork) {
    KeyboardMouse::NativeApi api(base, memory, scene);
    auto& pointer = KeyboardMousePointer::state;
    int mode = controller.update(api, pointer.needsCursor() || !scene);
    pointer.game(mode);
    active.store(controller.session.active());
    restoring.store(controller.session.pending() ||
        (!controller.session.active() && controller.cursor.pending()));
    reason.store(controller.session.reason());
    auto next = controller.session.status();
    if (status.exchange(next) != next) log("state", static_cast<int>(next));
  } else {
    active.store(false);
    restoring.store(false);
    KeyboardMousePointer::state.game(0);
  }
  updating = false;
}

int captureMode() {
  auto& pointer = KeyboardMousePointer::state;
  int mode = pointer.mode();
  // A physical M request owns its virtual pointer even though the map asks the
  // game cursor to be visible. Requiring !needsCursor() here prevented Android
  // pointer capture, so Java never received relative motion for map dragging.
  if (mode && MapPointer::state.active()) return 3;
  if (mode && !pointer.needsCursor() && KeyboardKeys::state.wheel()) return 3;
  return mode;
}

void cameraSetFov(void* object, float value, void* method) {
  diagnostics.fovSetter.fetch_add(1, std::memory_order_relaxed);
  float output = value;
  if (originalCameraSetFov && startup.load() == 2 && sceneActive.load()) {
    auto graphics = graphicsConfiguration.snapshot();
    if (graphics.fovEnabled && GraphicsSettings::reasonableFov(value)) {
      ConfigSearch::Memory memory;
      GraphicsNativeApi api(base, memory, originalCameraSetFov);
      auto current = api.mainCamera();
      auto requested = api.cameraObject(reinterpret_cast<uintptr_t>(object));
      if (GraphicsSettings::sameCamera(current, requested)) {
        diagnostics.fovSetterMatched.fetch_add(1, std::memory_order_relaxed);
        output = graphicsController.interceptFov(requested, value, graphics);
      }
    }
  }
  if (originalCameraSetFov) originalCameraSetFov(object, output, method);
}

void cameraFlushState(void* object, void* data, void* method) {
  diagnostics.fovFlush.fetch_add(1, std::memory_order_relaxed);
  auto graphics = graphicsConfiguration.snapshot();
  graphics.fovEnabled = graphics.fovEnabled && startup.load() == 2;
  // The final FOV write loads [x19], while [x19 + 0x10] is Dutch tilt.
  // Give the original function a full value-type copy with only Fov changed.
  GraphicsSettings::CameraStateOverride override(data, graphics);
  pipelineFovActive.store(override.active());
  if (override.active()) {
    lastPipelineOriginalFov.store(float(override.requested()));
    diagnostics.fovApplied.fetch_add(1, std::memory_order_relaxed);
  } else if (graphics.fovEnabled && data) {
    diagnostics.fovRejected.fetch_add(1, std::memory_order_relaxed);
  }
  if (originalCameraFlushState) originalCameraFlushState(object, override.argument(), method);
  if (override.active() && object) {
    uint64_t now = KeyboardMousePointer::now();
    if (now - lastFovSampleAt.load() >= 250) {
      ConfigSearch::Memory memory;
      GraphicsNativeApi api(base, memory, originalCameraSetFov);
      auto bound = api.cameraObject(memory.value<uintptr_t>(
          reinterpret_cast<uintptr_t>(object) + 0x50));
      float observed = 0;
      if (api.fov(bound, observed)) {
        lastObservedFov.store(observed);
        lastFovSampleAt.store(now);
      }
    }
  }
}

void mapClose(void* object, void* method) {
  if (startup.load() == 2) {
    diagnostics.mapClose.fetch_add(1, std::memory_order_relaxed);
    MapPointer::state.gameClosed();
  }
  if (originalMapClose) originalMapClose(object, method);
}

void mapProcess(void* object, void* method) {
  if (startup.load() != 2) {
    if (originalMapProcess) originalMapProcess(object, method);
    return;
  }
  diagnostics.mapProcess.fetch_add(1, std::memory_order_relaxed);
  auto frame = MapPointer::state.beginFrame();
  if (frame.active) diagnostics.mapFrame.fetch_add(1, std::memory_order_relaxed);
  if (originalMapProcess) originalMapProcess(object, method);
  MapPointer::state.endFrame();
}

Vector2 hybridMousePosition(void* object, void* method) {
  if (startup.load() == 2) {
    auto frame = MapPointer::state.frame();
    if (frame.active) {
      diagnostics.mapPosition.fetch_add(1, std::memory_order_relaxed);
      return {frame.x, frame.y};
    }
  }
  return originalHybridMousePosition ? originalHybridMousePosition(object, method) : Vector2{};
}

bool hybridMouseButtonDown(void* object, int button, void* method) {
  bool original = originalHybridMouseButtonDown ?
      originalHybridMouseButtonDown(object, button, method) : false;
  if (startup.load() == 2 && button == 0) {
    auto frame = MapPointer::state.frame();
    if (frame.active && frame.down) {
      diagnostics.mapDown.fetch_add(1, std::memory_order_relaxed);
      return true;
    }
  }
  return original;
}

bool hybridMouseButtonUp(void* object, int button, void* method) {
  bool original = originalHybridMouseButtonUp ?
      originalHybridMouseButtonUp(object, button, method) : false;
  if (startup.load() == 2 && button == 0) {
    auto frame = MapPointer::state.frame();
    if (frame.active && frame.up) {
      diagnostics.mapUp.fetch_add(1, std::memory_order_relaxed);
      return true;
    }
  }
  return original;
}

bool paimonActionQuery(void* object, int action, void* method) {
  bool original = originalPaimonActionQuery ?
      originalPaimonActionQuery(object, action, method) : false;
  if (action != KeyboardKeys::openPaimonAction) return original;
  diagnostics.paimonQuery.fetch_add(1, std::memory_order_relaxed);
  bool permitted = startup.load() == 2 && active.load() &&
      controller.requests.enabled();
  if (KeyboardKeys::state.takeEscape(permitted)) {
    diagnostics.paimonInjected.fetch_add(1, std::memory_order_relaxed);
    return true;
  }
  return original;
}

void renderFogSet(bool enabled, void* method) {
  diagnostics.fogWrites.fetch_add(1, std::memory_order_relaxed);
  bool output = enabled;
  if (startup.load() == 2 && visualConfiguration.snapshot().disableFog) {
    fogRequested.store(enabled ? 1 : 0);
    output = false;
    if (enabled)
      diagnostics.fogBlocked.fetch_add(1, std::memory_order_relaxed);
  }
  if (originalRenderFogSet) originalRenderFogSet(output, method);
}

void cameraByAlias(void* object, void* alias, float offsetY, float duration,
                   bool forceLook, bool recoverKeepCurrent, void* method) {
  diagnostics.cameraLegacyCalls.fetch_add(1, std::memory_order_relaxed);
  if (startup.load() == 2 &&
      visualConfiguration.snapshot().disableEventCamera) {
    diagnostics.cameraLegacyBlocked.fetch_add(1, std::memory_order_relaxed);
    return;
  }
  if (originalCameraByAlias)
    originalCameraByAlias(object, alias, offsetY, duration, forceLook,
        recoverKeepCurrent, method);
}

void cameraByPosition(void* object, Vector3 target, float offsetY,
                      float duration, bool forceLook, bool recoverKeepCurrent,
                      void* method) {
  diagnostics.cameraLegacyCalls.fetch_add(1, std::memory_order_relaxed);
  if (startup.load() == 2 &&
      visualConfiguration.snapshot().disableEventCamera) {
    diagnostics.cameraLegacyBlocked.fetch_add(1, std::memory_order_relaxed);
    return;
  }
  if (originalCameraByPosition)
    originalCameraByPosition(object, target, offsetY, duration, forceLook,
        recoverKeepCurrent, method);
}

void cameraByParam(void* object, void* parameter, void* method) {
  diagnostics.cameraLegacyCalls.fetch_add(1, std::memory_order_relaxed);
  if (startup.load() == 2 &&
      visualConfiguration.snapshot().disableEventCamera) {
    diagnostics.cameraLegacyBlocked.fetch_add(1, std::memory_order_relaxed);
    return;
  }
  if (originalCameraByParam) originalCameraByParam(object, parameter, method);
}

bool eventCameraHandler(void* object, void* event, void* method) {
  diagnostics.cameraExactCalls.fetch_add(1, std::memory_order_relaxed);
  if (startup.load() == 2 &&
      visualConfiguration.snapshot().disableEventCamera) {
    diagnostics.cameraExactBlocked.fetch_add(1, std::memory_order_relaxed);
    // This handler returns whether the event was consumed. Matching Fufu's
    // lower-level behavior avoids starting the scripted camera movement.
    return true;
  }
  return originalEventCameraHandler ?
      originalEventCameraHandler(object, event, method) : true;
}

void keyboardUpdate(void* object) {
  originalKeyboard(object);
  if (startup.load() != 2) return;
  auto read = [](uintptr_t address) {
    uintptr_t value = 0;
    std::memcpy(&value, reinterpret_cast<const void*>(address), sizeof value);
    return value;
  };
  auto globals = read(base + 0x158095a0);
  auto self = reinterpret_cast<uintptr_t>(object);
  if (!globals || !self || read(globals + 0x60d0) != self) return;
  auto mapping = read(self + 0x10), values = read(self + 0x18);
  if (!mapping || !values) { KeyboardKeys::state.foreground(false); return; }
  auto mappingCount = read(mapping + 0x18), count = read(values + 0x18);
  if (mappingCount < 28 || mappingCount > 1024 || count != 132) {
    KeyboardKeys::state.foreground(false); return;
  }
  auto sample = KeyboardKeys::state.poll(active.load() && controller.requests.enabled() &&
      KeyboardMousePointer::state.mode() != 0);
  keyFeed.apply(self, reinterpret_cast<const int*>(mapping + 0x20), mappingCount,
      reinterpret_cast<uint8_t*>(values + 0x20), count, sample);
}

void mouseUpdate(void* object) {
  originalMouse(object);
  if (startup.load() != 2) return;
  // Preserve the tested singleton/array ownership check. The original poll
  // has just validated and updated these live fields on the game thread.
  auto read = [](uintptr_t address) {
    uintptr_t value = 0;
    std::memcpy(&value, reinterpret_cast<const void*>(address), sizeof value);
    return value;
  };
  auto globals = read(base + 0x158095a0);
  auto self = reinterpret_cast<uintptr_t>(object);
  if (!globals || !self || read(globals + 0x60d8) != self) return;
  auto buttons = read(self + 0x10), axes = read(self + 0x18);
  if (!buttons || !axes || read(buttons + 0x18) != 7 || read(axes + 0x18) != 4) {
    KeyboardMouseRelative::state.capture(false);
    return;
  }
  int mode = captureMode();
  bool allowed = active.load() && controller.requests.enabled() && (mode == 2 || mode == 3);
  auto sample = KeyboardMouseRelative::state.poll(allowed,
      KeyboardMouseRelative::sensitivity.load());
  feed.apply(self, sample, reinterpret_cast<float*>(axes + 0x20),
      reinterpret_cast<uint8_t*>(buttons + 0x20));
}

void rewriteTransmitRequest(void* request) {
  diagnostics.transmitCalls.fetch_add(1, std::memory_order_relaxed);
  if (TransmitFeatures::rewriteRequest(request, startup.load() == 2 && instantTransmit.load()))
    diagnostics.transmitRewritten.fetch_add(1, std::memory_order_relaxed);
}

void queueTransmitRequest(void* object, void* request, void* method) {
  rewriteTransmitRequest(request);
  if (originalQueueTransmit) originalQueueTransmit(object, request, method);
}

bool clientTransmitRequest(void* object, void* request, void* method) {
  rewriteTransmitRequest(request);
  return originalClientTransmit ? originalClientTransmit(object, request, method) : false;
}

bool serverTransmitRequest(void* object, void* request, void* method) {
  rewriteTransmitRequest(request);
  return originalServerTransmit ? originalServerTransmit(object, request, method) : false;
}

void fail(int code) {
  controller.requests.set(false);
  graphicsConfiguration.set(false, GraphicsSettings::defaultFov,
      false, GraphicsSettings::defaultFps);
  visualConfiguration.set(false, false, false, false, false);
  instantTransmit.store(false);
  KeyboardMouseRelative::state.capture(false);
  KeyboardKeys::state.foreground(false);
  MapPointer::state.publish(false);
  KeyboardMousePointer::state.game(0);
  sceneActive.store(false);
  active.store(false);
  restoring.store(false);
  graphicsOwned.store(false);
  pipelineFovActive.store(false);
  lastKeyboardMask.store(0);
  lastMapRequest.store(false);
  fogRequested.store(-1);
  errorCode.store(code);
  startup.store(-1);
  log("startup-failed", code);
}

void start() {
  for (int i = 0; i < 120 && !base; ++i) {
    dl_iterate_phdr(locate, &base);
    if (!base) std::this_thread::sleep_for(std::chrono::milliseconds(500));
  }
  if (!base) { fail(1); return; }
  ConfigSearch::Memory memory;
  if (!supported(memory)) { fail(2); return; }
  bool chained=false;
  auto guard=[&](uintptr_t rva,uint32_t word) {
    return HookCompatibility::matches(memory,base,rva,word,&chained);
  };
  for (const auto& entry : KeyboardMouse::entries)
    if (!guard(entry.rva,entry.word)) { fail(2); return; }
  for (const auto& entry : KeyboardMouseRelative::entries)
    if (!guard(entry.rva,entry.word)) { fail(3); return; }
  for (const auto& entry : KeyboardKeys::entries)
    if (!guard(entry.rva,entry.word)) { fail(3); return; }
  for (const auto& entry : KeyboardKeys::escapeEntries)
    if (!guard(entry.rva,entry.word)) { fail(3); return; }
  for (const auto& entry : GraphicsSettings::entries)
    if (!guard(entry.rva,entry.word)) { fail(3); return; }
  for (const auto& entry : MapPointer::entries)
    if (!guard(entry.rva,entry.word)) { fail(3); return; }
  for (const auto& entry : VisualFeatures::entries)
    if (!guard(entry.rva,entry.word)) { fail(3); return; }
  for (const auto& entry : TransmitFeatures::entries)
    if (!guard(entry.rva,entry.word)) { fail(3); return; }
  for (const auto& entry : LoadingUi::entries)
    if (!guard(entry.rva,entry.word)) { fail(3); return; }
  for (const auto& entry : LoadingCompletion::entries)
    if (!guard(entry.rva,entry.word)) { fail(3); return; }
  if (!guard(tickRva,0xd101c3ff)||!guard(avatarRva,0xa9bf4ffe)) { fail(3); return; }
  existingHookChain.store(chained);
  if (DobbyHook(reinterpret_cast<void*>(base + GraphicsSettings::cameraSetFovRva),
      reinterpret_cast<void*>(cameraSetFov), reinterpret_cast<void**>(&originalCameraSetFov))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + GraphicsSettings::cameraFlushStateRva),
      reinterpret_cast<void*>(cameraFlushState),
      reinterpret_cast<void**>(&originalCameraFlushState))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + MapPointer::closeRva),
      reinterpret_cast<void*>(mapClose), reinterpret_cast<void**>(&originalMapClose))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + MapPointer::processRva),
      reinterpret_cast<void*>(mapProcess), reinterpret_cast<void**>(&originalMapProcess))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + MapPointer::mousePositionRva),
      reinterpret_cast<void*>(hybridMousePosition),
      reinterpret_cast<void**>(&originalHybridMousePosition))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + MapPointer::mouseButtonDownRva),
      reinterpret_cast<void*>(hybridMouseButtonDown),
      reinterpret_cast<void**>(&originalHybridMouseButtonDown))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + MapPointer::mouseButtonUpRva),
      reinterpret_cast<void*>(hybridMouseButtonUp),
      reinterpret_cast<void**>(&originalHybridMouseButtonUp))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + KeyboardKeys::paimonActionQueryRva),
      reinterpret_cast<void*>(paimonActionQuery),
      reinterpret_cast<void**>(&originalPaimonActionQuery))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + VisualFeatures::renderFogSetRva),
      reinterpret_cast<void*>(renderFogSet),
      reinterpret_cast<void**>(&originalRenderFogSet))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + VisualFeatures::eventCameraHandlerRva),
      reinterpret_cast<void*>(eventCameraHandler),
      reinterpret_cast<void**>(&originalEventCameraHandler))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + VisualFeatures::cameraByAliasRva),
      reinterpret_cast<void*>(cameraByAlias),
      reinterpret_cast<void**>(&originalCameraByAlias))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + VisualFeatures::cameraByPositionRva),
      reinterpret_cast<void*>(cameraByPosition),
      reinterpret_cast<void**>(&originalCameraByPosition))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + VisualFeatures::cameraByParamRva),
      reinterpret_cast<void*>(cameraByParam),
      reinterpret_cast<void**>(&originalCameraByParam))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + KeyboardKeys::updateRva),
      reinterpret_cast<void*>(keyboardUpdate), reinterpret_cast<void**>(&originalKeyboard))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + KeyboardMouseRelative::updateRva),
      reinterpret_cast<void*>(mouseUpdate), reinterpret_cast<void**>(&originalMouse))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + TransmitFeatures::queueRequestRva),
      reinterpret_cast<void*>(queueTransmitRequest),
      reinterpret_cast<void**>(&originalQueueTransmit)) ||
      DobbyHook(reinterpret_cast<void*>(base + TransmitFeatures::clientRequestRva),
      reinterpret_cast<void*>(clientTransmitRequest),
      reinterpret_cast<void**>(&originalClientTransmit)) ||
      DobbyHook(reinterpret_cast<void*>(base + TransmitFeatures::serverRequestRva),
      reinterpret_cast<void*>(serverTransmitRequest),
      reinterpret_cast<void**>(&originalServerTransmit))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + LoadingUi::nativeSetColorRva),
      reinterpret_cast<void*>(loadingRendererColor),
      reinterpret_cast<void**>(&originalNativeRendererColor))) { fail(4); return; }
  if (DobbyHook(reinterpret_cast<void*>(base + LoadingUi::startRva),
      reinterpret_cast<void*>(loadingStart), reinterpret_cast<void**>(&originalLoadingStart))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + LoadingCompletion::scheduleRva),
      reinterpret_cast<void*>(loadingSchedule), reinterpret_cast<void**>(&originalLoadingSchedule))) {
    fail(4); return;
  }
  if (DobbyHook(reinterpret_cast<void*>(base + tickRva),
      reinterpret_cast<void*>(tick), reinterpret_cast<void**>(&originalTick))) {
    // Any already-installed hook remains a pass-through with startup != 2.
    fail(4); return;
  }
  KeyboardMouseRelative::ready.store(true);
  errorCode.store(0);
  startup.store(2);
  log("ready");
}

void configure(JNIEnv*, jclass, jboolean inputEnabled, jfloat multiplier,
    jboolean fovEnabled, jfloat fov, jboolean fpsEnabled, jint fps,
    jboolean paimonFollow, jboolean disableFog, jboolean disableEventCamera,
    jboolean hideUid, jboolean hideProfileUid, jboolean fastTransmit) {
  bool input = inputEnabled != JNI_FALSE;
  bool wide = fovEnabled != JNI_FALSE;
  bool unlocked = fpsEnabled != JNI_FALSE;
  bool follow = paimonFollow != JNI_FALSE;
  bool noFog = disableFog != JNI_FALSE;
  bool noCamera = disableEventCamera != JNI_FALSE;
  bool noUid = hideUid != JNI_FALSE;
  bool noProfileUid = hideProfileUid != JNI_FALSE;
  bool fast = fastTransmit != JNI_FALSE;
  float speed = std::isfinite(multiplier) ?
      std::clamp(float(multiplier), 0.f, 100.f) : 1.f;
  KeyboardMouseRelative::sensitivity.store(speed * .1f);
  graphicsConfiguration.set(wide, fov, unlocked, fps);
  visualConfiguration.set(follow, noFog, noCamera, noUid, noProfileUid);
  instantTransmit.store(fast);
  if (!wide) pipelineFovActive.store(false);
  if (controller.requests.enabled() != input) controller.requests.set(input);
  if (!input) {
    KeyboardMousePointer::state.game(0);
    KeyboardMouseRelative::state.capture(false);
    KeyboardKeys::state.foreground(false);
    MapPointer::state.publish(false);
    lastKeyboardMask.store(0);
    lastMapRequest.store(false);
  }
  if (!input && !wide && !unlocked && !follow && !noFog && !noCamera &&
      !noUid && !noProfileUid && !fast) return;
  int expected = 0;
  // Failed hooks require a game restart. Do not install over a partial hook.
  if (startup.compare_exchange_strong(expected, 1)) {
    try {
      std::thread([] { try { start(); } catch (...) { fail(4); } }).detach();
    } catch (...) { fail(4); }
  } else if (expected == -1) {
    controller.requests.set(false);
  }
}

jint flags(JNIEnv*, jclass) {
  auto graphics = graphicsConfiguration.snapshot();
  auto visual = visualConfiguration.snapshot();
  return (controller.requests.enabled() ? 1 : 0) | (active.load() ? 2 : 0) |
      (restoring.load() ? 4 : 0) | (startup.load() == 2 ? 8 : 0) |
      (errorCode.load() || status.load() == KeyboardMouse::Status::Failed ||
       status.load() == KeyboardMouse::Status::Unsupported ? 16 : 0) |
      (graphics.fovEnabled ? 32 : 0) | (graphics.fpsEnabled ? 64 : 0) |
      (graphicsOwned.load() ? 128 : 0) |
      (MapPointer::state.closeNotification() ? 256 : 0) |
      (visual.paimonFollow ? 512 : 0) |
      (visual.disableFog ? 1024 : 0) |
      (visual.disableEventCamera ? 2048 : 0) |
      (visual.hideUid ? 4096 : 0) |
      (visual.hideProfileUid ? 8192 : 0) | (instantTransmit.load() ? 16384 : 0);
}

jstring stateText(JNIEnv* env, jclass) {
  const char* text;
  auto graphics = graphicsConfiguration.snapshot();
  bool otherWanted = graphics.fovEnabled || graphics.fpsEnabled ||
      visualConfiguration.snapshot().any() || instantTransmit.load();
  switch (errorCode.load()) {
    case 1: text = "游戏模块加载超时，请完全退出游戏后重试"; break;
    case 2: text = "此游戏版本尚未适配优化功能"; break;
    case 3: text = "游戏接口存在未知改写，无法安全接管；其他模块可继续使用"; break;
    case 4: text = "优化组件初始化未完成，请完全退出游戏后重试"; break;
    default:
      if (startup.load() == 1) text = (controller.requests.enabled() || otherWanted) ?
          "等待游戏模块加载…" : "已取消开启";
      else if (controller.requests.enabled() && !active.load())
        text = "正在切换键鼠，请稍候…";
      else if (!controller.requests.enabled() && active.load())
        text = "正在恢复触屏布局…";
      else if (restoring.load())
        text = "等待游戏输入就绪，正在恢复原设置";
      else if (startup.load() == 2 && !controller.requests.enabled() && otherWanted)
        text = "键鼠已关闭，其他功能按开关生效";
      else text = KeyboardMouse::statusText(status.load(), reason.load());
  }
  std::string output = text;
  if (startup.load() == 2 && graphics.fovEnabled) {
    char combined[768];
    uint64_t sampled = lastFovSampleAt.load();
    if (sampled && KeyboardMousePointer::now() - sampled < 2000)
      std::snprintf(combined, sizeof combined,
          "%s\n广角目标 %.1f° / 相机读回 %.1f°", text,
          double(graphics.fov), double(lastObservedFov.load()));
    else
      std::snprintf(combined, sizeof combined,
          "%s\n广角目标 %.1f° / 等待相机写入", text, double(graphics.fov));
    output = combined;
  }
  if (startup.load() == 2 && instantTransmit.load()) {
    auto count = diagnostics.transmitRewritten.load();
    if (count) {
      char line[192];
      std::snprintf(line, sizeof line, "\n秒传送：请求处理命中 %llu 次（不含加载耗时）",
          static_cast<unsigned long long>(count));
      output += line;
    } else output += "\n秒传送：等待新传送请求";
    char loading[384];
    std::snprintf(loading, sizeof loading, "\n加载页识别 %llu / 渲染目标 %llu / 隐藏写入 %llu\n动画拦截 %llu / 写入失败 %llu / 无绘制目标 %llu",
        static_cast<unsigned long long>(diagnostics.loadingRecognized.load()),
        static_cast<unsigned long long>(diagnostics.loadingRendererFound.load()),
        static_cast<unsigned long long>(diagnostics.loadingHidden.load()),
        static_cast<unsigned long long>(diagnostics.loadingColorBlocked.load()),
        static_cast<unsigned long long>(diagnostics.loadingWriteFailed.load()),
        static_cast<unsigned long long>(diagnostics.loadingMissingSurface.load()));
    output += loading;
    char completion[128];
    std::snprintf(completion, sizeof completion, "\n加载收尾延迟缩短 %llu 次（0.5 秒 → 0）",
        static_cast<unsigned long long>(diagnostics.loadingWaitShortened.load()));
    output += completion;
  }
  if(startup.load()==2&&existingHookChain.load())
    output+="\n已保留其他模块调用链；同类功能同时开启可能互相覆盖";
  return env->NewStringUTF(output.c_str());
}

jint pointerMode(JNIEnv*, jclass, jboolean focused, jboolean panel, jboolean map) {
  auto& pointer = KeyboardMousePointer::state;
  pointer.foreground(focused != JNI_FALSE);
  pointer.overlay(panel != JNI_FALSE);
  bool mapRequested = map != JNI_FALSE && focused != JNI_FALSE &&
      panel == JNI_FALSE && controller.requests.enabled() &&
      startup.load() == 2 && KeyboardMouseRelative::ready.load();
  if (mapRequested && !lastMapRequest.exchange(true))
    diagnostics.mapOpen.fetch_add(1, std::memory_order_relaxed);
  if (!mapRequested) lastMapRequest.store(false);
  MapPointer::state.publish(mapRequested);
  bool keysAllowed = focused != JNI_FALSE && panel == JNI_FALSE &&
      controller.requests.enabled() && active.load();
  KeyboardKeys::state.foreground(keysAllowed);
  if (!keysAllowed) lastKeyboardMask.store(0);
  // Mobile map pages can temporarily make the gameplay input session inactive.
  // Keep Android capture alive for the real touch stream while the map request
  // itself remains valid.
  if (mapRequested) return 3;
  if (!controller.requests.enabled() || !active.load() ||
      !KeyboardMouseRelative::ready.load()) return 0;
  return captureMode();
}

void pointerCapture(JNIEnv*, jclass, jboolean value, jint valueStatus) {
  int mode = captureMode();
  bool mapCapture = MapPointer::state.active();
  bool allowed = value != JNI_FALSE && controller.requests.enabled() &&
      KeyboardMouseRelative::ready.load() &&
      (mapCapture || (active.load() && (mode == 2 || mode == 3)));
  KeyboardMouseRelative::state.capture(allowed);
  KeyboardMouseRelative::status.store(allowed ? 2 : valueStatus == 2 ? 0 : valueStatus);
}

void pointerMotion(JNIEnv*, jclass, jfloat x, jfloat y, jfloat vertical,
    jfloat horizontal, jint buttons) {
  int mode = captureMode();
  if (controller.requests.enabled() && KeyboardMouseRelative::ready.load() &&
      MapPointer::state.active())
    KeyboardMouseRelative::state.event(0, 0, vertical, horizontal, 0);
  else if (active.load() && controller.requests.enabled() && (mode == 2 || mode == 3))
    KeyboardMouseRelative::state.event(x, y, vertical, horizontal, buttons);
  else KeyboardMouseRelative::state.capture(false);
}

void mapPointerState(JNIEnv*, jclass, jfloat x, jfloat y, jint buttons) {
  if (startup.load() == 2 && controller.requests.enabled() &&
      MapPointer::state.position(x, y, buttons))
    diagnostics.mapAbsolute.fetch_add(1, std::memory_order_relaxed);
}

jboolean keyboardState(JNIEnv*, jclass, jint mask) {
  if (!active.load() || !controller.requests.enabled() || startup.load() != 2) {
    KeyboardKeys::state.foreground(false);
    lastKeyboardMask.store(0);
    return JNI_FALSE;
  }
  bool accepted = KeyboardKeys::state.event(mask, KeyboardMousePointer::now(),
      KeyboardMousePointer::state.mode() == 2 &&
      !KeyboardMousePointer::state.needsCursor());
  if (accepted) {
    int previous = lastKeyboardMask.exchange(mask);
    if ((mask & 1) && !(previous & 1))
      diagnostics.escapeEdge.fetch_add(1, std::memory_order_relaxed);
  }
  return accepted ? JNI_TRUE : JNI_FALSE;
}

jstring diagnosticText(JNIEnv* env, jclass) {
  char text[1536];
  auto visual = visualConfiguration.snapshot();
  std::snprintf(text, sizeof text,
      "fov flush=%llu applied=%llu rejected=%llu setter=%llu matched=%llu pipeline=%d "
      "original=%.1f observed=%.1f; "
      "map open=%llu abs=%llu process=%llu frame=%llu pos=%llu down=%llu up=%llu close=%llu; "
      "esc edge=%llu paimonQuery=%llu injected=%llu; "
      "visual paimonCheck=%llu summon=%llu fogWrite=%llu block=%llu restore=%llu "
      "camera exact=%llu/%llu legacy=%llu/%llu uid=%llu/%llu profile=%llu/%llu; "
      "transmit calls=%llu rewritten=%llu enabled=%d; "
      "loading scans=%llu found=%llu hidden=%llu restored=%llu missingSurface=%llu missingType=%llu; "
      "renderer found=%llu blocked=%llu writeFailed=%llu; "
      "state startup=%d scene=%d active=%d enabled=%d map=%d visual=%d%d%d%d%d",
      static_cast<unsigned long long>(diagnostics.fovFlush.load()),
      static_cast<unsigned long long>(diagnostics.fovApplied.load()),
      static_cast<unsigned long long>(diagnostics.fovRejected.load()),
      static_cast<unsigned long long>(diagnostics.fovSetter.load()),
      static_cast<unsigned long long>(diagnostics.fovSetterMatched.load()),
      pipelineFovActive.load() ? 1 : 0,
      double(lastPipelineOriginalFov.load()), double(lastObservedFov.load()),
      static_cast<unsigned long long>(diagnostics.mapOpen.load()),
      static_cast<unsigned long long>(diagnostics.mapAbsolute.load()),
      static_cast<unsigned long long>(diagnostics.mapProcess.load()),
      static_cast<unsigned long long>(diagnostics.mapFrame.load()),
      static_cast<unsigned long long>(diagnostics.mapPosition.load()),
      static_cast<unsigned long long>(diagnostics.mapDown.load()),
      static_cast<unsigned long long>(diagnostics.mapUp.load()),
      static_cast<unsigned long long>(diagnostics.mapClose.load()),
      static_cast<unsigned long long>(diagnostics.escapeEdge.load()),
      static_cast<unsigned long long>(diagnostics.paimonQuery.load()),
      static_cast<unsigned long long>(diagnostics.paimonInjected.load()),
      static_cast<unsigned long long>(diagnostics.paimonChecks.load()),
      static_cast<unsigned long long>(diagnostics.paimonSummoned.load()),
      static_cast<unsigned long long>(diagnostics.fogWrites.load()),
      static_cast<unsigned long long>(diagnostics.fogBlocked.load()),
      static_cast<unsigned long long>(diagnostics.fogRestore.load()),
      static_cast<unsigned long long>(diagnostics.cameraExactCalls.load()),
      static_cast<unsigned long long>(diagnostics.cameraExactBlocked.load()),
      static_cast<unsigned long long>(diagnostics.cameraLegacyCalls.load()),
      static_cast<unsigned long long>(diagnostics.cameraLegacyBlocked.load()),
      static_cast<unsigned long long>(diagnostics.uidHidden.load()),
      static_cast<unsigned long long>(diagnostics.uidRestored.load()),
      static_cast<unsigned long long>(diagnostics.profileUidHidden.load()),
      static_cast<unsigned long long>(diagnostics.profileUidRestored.load()),
      static_cast<unsigned long long>(diagnostics.transmitCalls.load()),
      static_cast<unsigned long long>(diagnostics.transmitRewritten.load()),
      instantTransmit.load() ? 1 : 0,
      static_cast<unsigned long long>(diagnostics.loadingScan.load()),
      static_cast<unsigned long long>(diagnostics.loadingRecognized.load()),
      static_cast<unsigned long long>(diagnostics.loadingHidden.load()),
      static_cast<unsigned long long>(diagnostics.loadingRestored.load()),
      static_cast<unsigned long long>(diagnostics.loadingMissingSurface.load()),
      static_cast<unsigned long long>(diagnostics.loadingMissingType.load()),
      static_cast<unsigned long long>(diagnostics.loadingRendererFound.load()),
      static_cast<unsigned long long>(diagnostics.loadingColorBlocked.load()),
      static_cast<unsigned long long>(diagnostics.loadingWriteFailed.load()),
      startup.load(), sceneActive.load() ? 1 : 0, active.load() ? 1 : 0,
      controller.requests.enabled() ? 1 : 0, MapPointer::state.active() ? 1 : 0,
      visual.paimonFollow ? 1 : 0, visual.disableFog ? 1 : 0,
      visual.disableEventCamera ? 1 : 0, visual.hideUid ? 1 : 0,
      visual.hideProfileUid ? 1 : 0);
  return env->NewStringUTF(text);
}
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
  JNIEnv* env = nullptr;
  if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
  auto bridge = env->FindClass("Columbina/Hyposelenia/InputNative");
  if (!bridge) return JNI_ERR;
  JNINativeMethod methods[] = {
    {const_cast<char*>("configure"), const_cast<char*>("(ZFZFZIZZZZZZ)V"), reinterpret_cast<void*>(configure)},
    {const_cast<char*>("flags"), const_cast<char*>("()I"), reinterpret_cast<void*>(flags)},
    {const_cast<char*>("stateText"), const_cast<char*>("()Ljava/lang/String;"), reinterpret_cast<void*>(stateText)},
    {const_cast<char*>("pointerMode"), const_cast<char*>("(ZZZ)I"), reinterpret_cast<void*>(pointerMode)},
    {const_cast<char*>("pointerCapture"), const_cast<char*>("(ZI)V"), reinterpret_cast<void*>(pointerCapture)},
    {const_cast<char*>("pointerMotion"), const_cast<char*>("(FFFFI)V"), reinterpret_cast<void*>(pointerMotion)},
    {const_cast<char*>("mapPointerState"), const_cast<char*>("(FFI)V"), reinterpret_cast<void*>(mapPointerState)},
    {const_cast<char*>("keyboardState"), const_cast<char*>("(I)Z"), reinterpret_cast<void*>(keyboardState)},
    {const_cast<char*>("diagnosticText"), const_cast<char*>("()Ljava/lang/String;"), reinterpret_cast<void*>(diagnosticText)},
  };
  if (env->RegisterNatives(bridge, methods, sizeof methods / sizeof methods[0]) != JNI_OK)
    return JNI_ERR;
  if (!registerMenuNatives(env, bridge)) return JNI_ERR;
  return JNI_VERSION_1_6;
}
