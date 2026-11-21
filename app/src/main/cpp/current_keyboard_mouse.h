#pragma once
#include "keyboard_mouse_session.h"
#include "current_components.h"
#include "config_search.h"
#include "hook_compatibility.h"

namespace KeyboardMouse {
// CN build 6d85e3141bcd6b508f3e853bab508cc407278eac only.
// ABI evidence and limitations: deployment/rollback21/keyboard-mouse-215.md.
// ELF .text through .plt. Android cursor virtual methods include shared stubs
// below 0x4750000; excluding those makes an initialized game appear unready.
inline constexpr uintptr_t codeBeginRva = 0x43b0140;
inline constexpr uintptr_t codeEndRva = 0x13e63d10;
struct Entry { uintptr_t rva; uint32_t word; };
inline constexpr Entry entries[] = {
  {0x122d38b4, 0xd001a9a8},
  {0x122d38c0, 0xf8696900},
  {0xe1d3a08, 0xd10183ff},
  {0xe1d3d34, 0xd10143ff},
  {0xe1d3db0, 0x7100091f},
  {0xe267314, 0xf81d0ffe},
  {0xe25e560, 0xf81e0ffe},
  {0xe25e5dc, 0x71000a9f},
  {0x11f7c84c, 0xb941a400},
  {0xd396038, 0x3966f100},
  {0xd1091e4, 0xf9402d00},
  {0xd113424, 0xf9401900},
  {0xd3cba50, 0x39419108},
  {0xd3cb6ec, 0x39419908},
  {0xd104ac8, 0x39433408},
  {0xd3cbaa4, 0xf81d0ffe},
  {0xd3cb740, 0xf81d0ffe},
  {0xd104b18, 0xf9400008},
  {0xd3b1274, 0xa9bd5ffe},
  {0xd3944a4, 0xa9bd5ffe},
  {0xe1cb1fc, 0xd102c3ff},
  {0xe1cb3f0, 0x94002186},
  {0xe1cb488, 0x94002b21},
  {0xe1fa508, 0xd10683ff},
  {0xe1e2d04, 0xd10183ff},
  {0xe1e2d3c, 0xb9037282},
  {0xe1f5148, 0xa9bf4ffe},
  {0xe1ef934, 0xb9437000},
  {0xe1f4a2c, 0xf81f0ffe},
  {0xe1f4a44, 0xb9434028},
  {0xe1d610c, 0xf81f0ffe},
  {0xf3646a8, 0xd10103ff},
  {0xf3646cc, 0xf9401268},
  {0xf363380, 0xd100c3ff},
  {0x8dc5ed0, 0x16f30384},
  {0x8dc5ed4, 0x16f3038c},
  {0x8dc5ed8, 0x16f30393},
  {0x8dc5edc, 0x16f30397},
  {0x4a86ce0, 0xf81f0ffe},
  {0x4a86d04, 0xb00899c8},
  {0x4a86d24, 0xb00899c8},
  {0x4a86d38, 0xb00899c8},
  {0x56ec0bc, 0x9007eee9},
  {0x56ec0c0, 0x91126129},
  {0x56ec0d8, 0xf9000009},
  {0x56ec11c, 0xf9075533},
  {0x4403b40, 0x2a1f03e0},
  {0x442535c, 0xd65f03c0},
  {0x4437e64, 0x52800020},
};

struct Cursor {
  Value profile{};
  uintptr_t engine = 0;
  int lock = 0, visible = 1;
  bool valid = false, gameHidden = false;
};
inline bool sameCursorOwner(const Cursor& a, const Cursor& b) {
  return a.valid && b.valid && a.engine == b.engine && sameOwner(a.profile, b.profile);
}

class NativeApi {
  uintptr_t base_;
  ConfigSearch::Memory& memory_;
  bool sceneReady_;
  template<class T> T get(uintptr_t address) { return memory_.value<T>(address); }
  bool is(uintptr_t object, const char* name) {
    return CurrentComponents::classIs(memory_, object, name);
  }
  bool function(uintptr_t address) {
    return !(address & 3) && address >= base_ &&
           address - base_ >= codeBeginRva && address - base_ < codeEndRva;
  }
  uintptr_t cursorEngine() {
    auto engine = get<uintptr_t>(base_ + 0x15dbfea8), table = get<uintptr_t>(engine);
    if (!engine || !table) return 0;
    for (auto offset : {0x58, 0x60, 0x70, 0x78})
      if (!function(get<uintptr_t>(table + offset))) return 0;
    return engine;
  }
  bool byte(uintptr_t address, int& result) {
    uint8_t value = 0;
    if (!memory_.read(address, &value, sizeof value) || value > 1) return false;
    result = value;
    return true;
  }
  Value flag(uintptr_t object, uintptr_t owner, int generation, uintptr_t offset) {
    Value value{object, owner, generation};
    value.valid = object && byte(object + offset, value.value);
    return value;
  }
public:
  NativeApi(uintptr_t base, ConfigSearch::Memory& memory, bool sceneReady)
      : base_(base), memory_(memory), sceneReady_(sceneReady) {}
  Frame inspect() {
    Frame frame;
    auto blocked = [&frame](Readiness reason) { frame.reason = reason; return frame; };
    if (!base_) return blocked(Readiness::Library);
    for (const auto& entry : entries)
      if (!HookCompatibility::matches(memory_,base_,entry.rva,entry.word)) return blocked(Readiness::Abi);
    frame.supported = true;
    // ReInput.isReady, not a platform flag. Never force it to true.
    if (get<uint8_t>(base_ + 0x158099bc) != 1) return blocked(Readiness::Input);
    int generation = 0;
    if (!memory_.read(base_ + 0x158099a4, &generation, sizeof generation))
      return blocked(Readiness::Input);
    auto globals = get<uintptr_t>(base_ + 0x158095a0);
    auto inputRoot = get<uintptr_t>(globals + 0x1030);
    if (!globals || !inputRoot) return blocked(Readiness::Input);
    const uintptr_t devices[] = {get<uintptr_t>(inputRoot + 0x58), get<uintptr_t>(inputRoot + 0x30)};
    const char* names[] = {"Keyboard", "Mouse"};
    const uintptr_t enabledMethods[] = {0xd3b1274, 0xd3944a4};
    for (int i = 0; i < 2; ++i) {
      auto object = devices[i], klass = get<uintptr_t>(object);
      if (is(object, names[i]) && get<int>(object + 0xc0) == generation &&
          get<uintptr_t>(klass + 0x1d0) == base_ + enabledMethods[i])
        frame.values[i] = flag(object, inputRoot, generation, 0xcd);
    }
    auto manager = get<uintptr_t>(globals + 0x8e20);
    if (!is(manager, "MHCNPJOGAGH")) return blocked(Readiness::Manager);
    auto backend = get<uintptr_t>(manager + 0x20);
    if (!is(backend, "JGAPEPKBJJP")) return blocked(Readiness::Backend);
    auto player = get<uintptr_t>(backend + 0xa0);
    if (!is(player, "Player")) return blocked(Readiness::Player);
    auto helper = get<uintptr_t>(player + 0x10);
    auto maps = get<uintptr_t>(helper + 0x10);
    if (is(helper, "ControllerHelper") && get<uintptr_t>(helper + 0x20) == player &&
        get<int>(helper + 0x60) == generation && is(maps, "MapHelper") &&
        get<uintptr_t>(maps + 0x30) && get<uintptr_t>(helper + 0x50) &&
        get<uintptr_t>(helper + 0x18)) {
      frame.values[KeyboardAssigned] = flag(helper, player, generation, 0x64);
      frame.values[MouseAssigned] = flag(helper, player, generation, 0x66);
    }
    auto rewired = get<uintptr_t>(backend + 0x30);
    auto ui = get<uintptr_t>(globals + 0x8bc0);
    // The complete UI swap enumerates these collections, uses the object pool,
    // updates the loaded local-data item and broadcasts input/UI events.
    auto pool = get<uintptr_t>(globals + 0x3610), poolClass = get<uintptr_t>(pool);
    auto local = get<uintptr_t>(globals + 0x8df0);
    if (!is(rewired, "InputManager") || !get<uintptr_t>(rewired + 0x10))
      return blocked(Readiness::Backend);
    if (!is(ui, "BOMCNPDGJOP")) return blocked(Readiness::Ui);
    if (!get<uintptr_t>(ui + 0x168) || !get<uintptr_t>(ui + 0x140) ||
        !get<uintptr_t>(ui + 0x200)) return blocked(Readiness::UiCollections);
    if (!get<uintptr_t>(globals + 0x8c30)) return blocked(Readiness::Events);
    if (!pool || !function(get<uintptr_t>(poolClass + 0x110)) ||
        !function(get<uintptr_t>(poolClass + 0x120))) return blocked(Readiness::Pool);
    if (!is(local, "KMPPBLALJLJ")) return blocked(Readiness::LocalManager);
    if (!is(get<uintptr_t>(local + 0x20), "UserLocalDataItem"))
      return blocked(Readiness::LocalData);
    if (!cursorEngine()) return blocked(Readiness::Cursor);
    int mode = 0, layout = 0;
    Value value{manager, backend, generation};
    value.context = ui;
    value.valid = memory_.read(manager + 0x1a4, &mode, sizeof mode) && mode >= 0 && mode <= 3 &&
                  memory_.read(ui + 0x370, &layout, sizeof layout) && layout >= 0 && layout <= 2;
    value.value = value.valid ? profile(layout, mode) : 0;
    frame.values[Profile] = value;
    if (!value.valid) return blocked(Readiness::Profile);
    // Keep all readable values available for restoration even if a device is
    // temporarily unavailable. Only enabling requires a completely ready frame.
    for (int i = 0; i < Profile; ++i)
      if (!frame.values[i].valid) return blocked(fieldReadiness(Field(i)));
    if (!sceneReady_) return blocked(Readiness::Scene);
    frame.reason = Readiness::Ready;
    frame.ready = true;
    return frame;
  }
  bool write(Field field, const Value& expected, int value) {
    auto current = inspect().values[field];
    if (!sameOwner(current, expected) || current.value != expected.value) return false;
    if (field == Profile) {
      if (value < 0 || value > profile(2, 3)) return false;
      // IGKCDAAKAOI checks UI readiness before mutation, rebuilds live layout,
      // reuses initialized input maps and applies the game's cursor policy.
      if (!reinterpret_cast<bool(*)(void*, int, int, void*)>(base_ + 0xe1cb1fc)(
          reinterpret_cast<void*>(current.object), value >> 2, value & 3, nullptr))
        return false;
    } else {
      if (value < 0 || value > 1) return false;
      uintptr_t rva = field == KeyboardAssigned ? 0xd3cbaa4 :
                      field == MouseAssigned ? 0xd3cb740 : 0xd104b18;
      reinterpret_cast<void(*)(void*, bool, void*)>(base_ + rva)(
          reinterpret_cast<void*>(current.object), value != 0, nullptr);
    }
    auto after = inspect().values[field];
    return sameOwner(after, current) && after.value == value;
  }
  Cursor cursor() {
    Cursor result;
    result.profile = inspect().values[Profile];
    if (!result.profile.valid || !(result.engine = cursorEngine())) return result;
    int policy = 0;
    if (!memory_.read(result.profile.context + 0x340, &policy, sizeof policy)) return result;
    result.gameHidden = policy == -1;
    result.lock = reinterpret_cast<int(*)(void*)>(base_ + 0x8dc5ed8)(nullptr);
    result.visible = reinterpret_cast<bool(*)(void*)>(base_ + 0x8dc5ed0)(nullptr) ? 1 : 0;
    result.valid = result.lock >= 0 && result.lock <= 2;
    return result;
  }
  bool cursorWrite(const Cursor& expected, int lock, int visible) {
    auto current = cursor();
    if (!sameCursorOwner(current, expected) || current.profile.value != expected.profile.value ||
        current.lock != expected.lock || current.visible != expected.visible ||
        lock < 0 || lock > 2 || visible < 0 || visible > 1) return false;
    if (current.lock != lock)
      reinterpret_cast<void(*)(int, void*)>(base_ + 0x8dc5edc)(lock, nullptr);
    if (current.visible != visible)
      reinterpret_cast<void(*)(bool, void*)>(base_ + 0x8dc5ed4)(visible != 0, nullptr);
    return true;
  }
};
}
