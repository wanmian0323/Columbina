#pragma once
#include <array>
#include <cmath>
#include <cstdint>

namespace LoadingUi {
inline constexpr uintptr_t startRva = 0xd9c7e8c;
// GMHHPKCLNBG.SetupView loads this exact MonoLoadingCanvas class handle.
inline constexpr uintptr_t classHandleRva = 0x158345a8;
inline constexpr uintptr_t handleToTypeRva = 0x8f8749c;
inline constexpr uintptr_t findAllRva = 0x109d9480;
inline constexpr uintptr_t getComponentRva = 0x80e5bc4;
inline constexpr uintptr_t getGameObjectRva = 0x80e5b50;
inline constexpr uintptr_t activeInHierarchyRva = 0x9577a00;
inline constexpr uintptr_t getEnabledRva = 0x9dd52c8;
inline constexpr uintptr_t setEnabledRva = 0x9dd52cc;
inline constexpr uintptr_t getAlphaRva = 0x124f5da0;
inline constexpr uintptr_t setAlphaRva = 0x124f5dbc;
inline constexpr uintptr_t graphicRendererRva = 0xcc5e038;
inline constexpr uintptr_t getChildrenRva = 0x80e5ca4;
// CanvasRenderer.SetColor's managed wrapper passes native object + Color* to
// fb0cec4, whose ADRP/ADD/BR resolves to this backend. Hook the non-inlined
// backend so both managed calls and inlined animation updates are covered.
inline constexpr uintptr_t nativeSetColorRva = 0x5d12040;
inline constexpr size_t maxSurfaces = 256;
struct Color { float r, g, b, a; };
static_assert(sizeof(Color) == 16);

struct Surface {
  uintptr_t owner = 0, ownerNative = 0, target = 0, targetNative = 0;
  bool group = false;
  bool renderer = false;
};
inline bool same(const Surface& a, const Surface& b) {
  return a.owner == b.owner && a.ownerNative == b.ownerNative &&
      a.target == b.target && a.targetNative == b.targetNative &&
      a.group == b.group && a.renderer == b.renderer;
}
inline bool visibleValue(float value) { return std::isfinite(value) && value >= 0 && value <= 1; }

// Main Unity thread only. Hide the loading root's own renderer, never disable
// its GameObject/MonoBehaviour, never climb to a potentially shared HUD canvas.
class Controller {
  struct Slot { Surface surface; float original = 1; bool owned = false; };
  std::array<Slot, maxSurfaces> slots_{};
  bool enteredWorld_ = false;
  uint64_t lastScan_ = 0;

  template<class Api> void hide(Api& api, Slot& slot) {
    if (!api.alive(slot.surface)) { slot = {}; return; }
    float current = 0;
    if (!api.visibility(slot.surface, current) || !visibleValue(current)) return;
    if (current == 0) return; // Do not claim visibility already disabled by game.
    if (!slot.owned) { slot.original = current; slot.owned = true; }
    // Retain ownership even when a setter mutates successfully but readback
    // fails, so disabling can still restore the attempted change safely.
    api.writeVisibility(slot.surface, current, 0);
  }
public:
  bool enteredWorld() const { return enteredWorld_; }
  bool hasWork(bool enabled) const {
    if (enabled) return true;
    for (const auto& slot : slots_) if (slot.owned) return true;
    return false;
  }
  template<class Api> void observe(Api& api, uintptr_t owner, bool enabled) {
    if (!enabled || !enteredWorld_) return;
    api.surfaces(owner, [&](const Surface& surface) { observeSurface(api, surface); });
  }
  template<class Api> void observeSurface(Api& api, const Surface& surface) {
    if (!surface.owner || !surface.target) return;
    for (auto& slot : slots_) if (same(slot.surface, surface)) { hide(api, slot); return; }
    for (auto& slot : slots_) if (!slot.surface.owner || !api.alive(slot.surface)) {
      slot = {surface, 1, false}; hide(api, slot); return;
    }
  }
  bool ownsRenderer(uintptr_t native) const {
    for (const auto& slot : slots_)
      if (slot.owned && slot.surface.renderer && slot.surface.targetNative == native) return true;
    return false;
  }
  template<class Api> float filterAlpha(Api& api, uintptr_t native, float requested) {
    if (!visibleValue(requested)) return requested;
    for (auto& slot : slots_) {
      if (!slot.owned || !slot.surface.renderer || slot.surface.targetNative != native) continue;
      if (!api.alive(slot.surface)) { slot = {}; return requested; }
      // Track the game's most recent desired alpha; module writes bypass this
      // hook, so writing our zero cannot overwrite the restore value.
      slot.original = requested;
      return 0;
    }
    return requested;
  }
  template<class Api> void update(Api& api, bool enabled, bool scene, uint64_t now) {
    if (enabled && scene) enteredWorld_ = true;
    if (!enabled) {
      enteredWorld_ = false;
      lastScan_ = 0;
      for (auto& slot : slots_) {
        if (!slot.owned || !api.alive(slot.surface)) { slot = {}; continue; }
        float current = 0;
        if (!api.visibility(slot.surface, current)) continue;
        // Preserve an external change and never write into a replacement object.
        if (current != 0 || api.writeVisibility(slot.surface, current, slot.original)) slot = {};
      }
      return;
    }
    if (!enteredWorld_) return; // Initial login loading page stays intact.
    for (auto& slot : slots_) if (slot.surface.owner) hide(api, slot);
    if (lastScan_ && now - lastScan_ < 100) return;
    lastScan_ = now;
    api.scan([&](uintptr_t owner) { observe(api, owner, true); });
  }
};

struct Entry { uintptr_t rva; uint32_t word; };
inline constexpr Entry entries[] = {
    {0xd9c7e8c, 0xf81f0ffe}, {0xd9c7e90, 0xf003f048},
    {0xd9c7e94, 0xaa0003e1}, {0xd9c7e98, 0x395a7508},
    {0x8f8749c, 0x16deec89}, {0x109d9480, 0x17c4a7f7},
    {0x80e5bc4, 0x1726811b}, {0x80e5b50, 0x172680e9},
    {0x9577a00, 0x16d44009},
    {0x9dd52c8, 0x16b27874}, {0x9dd52cc, 0x16b2b977},
    {0x124f5da0, 0xb40000a0}, {0x124f5da4, 0xf9400808},
    {0x124f5da8, 0xb4000068}, {0x124f5dac, 0xbd404d00},
    {0x124f5dbc, 0x17582428},
    {0xc2707c4, 0x9004ae28}, {0xc2707c8, 0xf942d501},
    {0xc2707cc, 0x974c1ba3},
    {0xcc5e038, 0xa9bf4ffe}, {0xcc5e03c, 0xaa0003e8},
    {0xcc5e040, 0xf9402000}, {0xcc5e044, 0xb5000140},
    {0x80e5ca4, 0xf81e0ffe}, {0x80e5ca8, 0xa9014ff4},
    {0x80e5cac, 0x2a0203f4}, {0x80e5cb0, 0xaa0103f3},
    {0x124f5e34, 0xb40000c0}, {0x124f5e38, 0xf9400808},
    {0x124f5e40, 0x2d490500}, {0x124f5e44, 0x2d4a0d02},
    {0x124f5dfc, 0x910003e1}, {0x124f5e00, 0xaa0803e0},
    {0x124f5e04, 0x97585c30},
    {0xfb0cec4, 0xd0fb1030}, {0xfb0cec8, 0x91010210}, {0xfb0cecc, 0xd61f0200},
    {0x5d12040, 0xbd404801}, {0x5d12044, 0xbd400020},
    {0x5d12048, 0xaa0003e2}, {0x5d1204c, 0x1e202020},
    {0x5d12074, 0xbd405442}, {0x5d12078, 0xbd400c23},
    {0x5d1208c, 0x2d090440}, {0x5d12094, 0xfd002840},
};
}
