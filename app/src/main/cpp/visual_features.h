#pragma once
#include <atomic>
#include <cstdint>

namespace VisualFeatures {
enum Flag : uint32_t {
  PaimonFollow = 1u << 0,
  DisableFog = 1u << 1,
  DisableEventCamera = 1u << 2,
  HideUid = 1u << 3,
  HideProfileUid = 1u << 4,
};

struct Settings {
  bool paimonFollow = false;
  bool disableFog = false;
  bool disableEventCamera = false;
  bool hideUid = false;
  bool hideProfileUid = false;
  uint64_t revision = 0;

  bool any() const {
    return paimonFollow || disableFog || disableEventCamera || hideUid ||
        hideProfileUid;
  }
};

// All feature switches are published as one atomic snapshot. The low byte is
// the bit set and the remaining bits are a monotonically increasing revision.
class Configuration {
  std::atomic<uint64_t> value_{0};
public:
  void set(bool paimonFollow, bool disableFog, bool disableEventCamera,
           bool hideUid, bool hideProfileUid) {
    uint64_t bits = (paimonFollow ? PaimonFollow : 0) |
        (disableFog ? DisableFog : 0) |
        (disableEventCamera ? DisableEventCamera : 0) |
        (hideUid ? HideUid : 0) |
        (hideProfileUid ? HideProfileUid : 0);
    auto previous = value_.load();
    while (!value_.compare_exchange_weak(previous,
        (((previous >> 8) + 1) << 8) | bits)) {}
  }

  Settings snapshot() const {
    auto value = value_.load();
    auto bits = uint32_t(value & 0xff);
    return {
      (bits & PaimonFollow) != 0,
      (bits & DisableFog) != 0,
      (bits & DisableEventCamera) != 0,
      (bits & HideUid) != 0,
      (bits & HideProfileUid) != 0,
      value >> 8,
    };
  }
};

inline constexpr uintptr_t stringCreateRva = 0x8ed74ac;
inline constexpr uintptr_t gameObjectFindRva = 0x9577bc8;
inline constexpr uintptr_t gameObjectSetActiveRva = 0x95779f8;
inline constexpr uintptr_t gameObjectGetActiveSelfRva = 0x95779fc;
inline constexpr uintptr_t paimonAppearRva = 0xabce594;
inline constexpr uintptr_t renderFogGetRva = 0xc53842c;
inline constexpr uintptr_t renderFogSetRva = 0xc538430;
inline constexpr uintptr_t cameraByAliasRva = 0xabcc9c0;
inline constexpr uintptr_t cameraByPositionRva = 0xabcce70;
inline constexpr uintptr_t cameraByParamRva = 0xabcd5bc;
// BGMCJLBBGJF.MLAMOOHDKPL(FDHKGLIGGDE): the lower-level event-camera
// dispatcher used by the matching game build.
inline constexpr uintptr_t eventCameraHandlerRva = 0xa090d1c;

inline constexpr const char* uidPath =
    "/BetaWatermarkCanvas(Clone)/Panel/TxtUID";
inline constexpr const char* profileUidPath =
    "/Canvas/Pages/PlayerProfilePage/GrpProfile/Right/GrpPlayerCard/UID";
inline constexpr const char* paimonPaths[] = {
    "/EntityRoot/OtherGadgetRoot/NPC_Guide_Paimon(Clone)",
    "/EntityRoot/OtherGadgetRoot/NPC_Guide_Paimon_Dive(Clone)",
    "/EntityRoot/OtherGadgetRoot/Beyd_NPC_Kanban_Paimon(Clone)",
};

struct Entry { uintptr_t rva; uint32_t word; };
inline constexpr Entry entries[] = {
    {0x8ed74ac, 0xf81e0ffe}, {0x8ed74b0, 0xa9014ff4},
    {0x8ed74b4, 0x90066173}, {0x8ed74b8, 0x39505a68},
    {0x9577bc8, 0x16d442a1},
    {0x95779f8, 0x16d44015}, {0x95779fc, 0x16d4401d},
    {0xabce594, 0xa9bd5ffe}, {0xabce598, 0xa90157f6},
    {0xabce59c, 0xa9024ff4}, {0xabce5a0, 0xd0057ab6},
    {0xc53842c, 0x1615c6c9}, {0xc538430, 0x1615c6d7},
    {0xabcc9c0, 0x6dbb23e9}, {0xabcc9c4, 0xf9000bfe},
    {0xabcc9c8, 0xa9025ff8}, {0xabcc9cc, 0xa90357f6},
    {0xabcce70, 0xfc1a0fec}, {0xabcce74, 0x6d012beb},
    {0xabcce78, 0x6d0223e9}, {0xabcce7c, 0xa9035ffe},
    {0xabcd5bc, 0xd10703ff}, {0xabcd5c0, 0xa9187bfd},
    {0xabcd5c4, 0xa9195ff8}, {0xabcd5c8, 0xa91a57f6},
    {0xa090d1c, 0xf81c0ffe}, {0xa090d20, 0xa9015ff8},
    {0xa090d24, 0xa90257f6}, {0xa090d28, 0xa9034ff4},
};
}
