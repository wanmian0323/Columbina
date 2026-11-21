#pragma once
#include <cstddef>
#include <cstdint>
#include <cstring>

namespace TransmitFeatures {
// MoleMole.TransmitRequest, matching CN ARM64 build only. Ref arguments point
// directly at the value-type payload: do not add the boxed object's 0x10 header.
inline constexpr size_t requestSize = 0xc0;
inline constexpr size_t showBlackScreenOffset = 0x8c;
inline constexpr size_t useWhiteScreenOffset = 0x8d;
inline constexpr size_t disableTPAudioOffset = 0x8e;
inline constexpr size_t loadCtxCloseDelayOffset = 0xa0;
inline constexpr uintptr_t queueRequestRva = 0x82cdc50;
inline constexpr uintptr_t clientRequestRva = 0xabbf444;
inline constexpr uintptr_t serverRequestRva = 0xabbf924;

// These three consumers receive ref TransmitRequest. Keep their original
// pointer and write back only the four requested fields, preserving ref/out
// semantics and any copies queued by the original function. No pointer is kept.
inline bool rewriteRequest(void* request, bool enabled) {
  if (!enabled || !request) return false;
  auto* bytes = static_cast<unsigned char*>(request);
  bytes[showBlackScreenOffset] = 0;
  bytes[useWhiteScreenOffset] = 0;
  bytes[disableTPAudioOffset] = 1;
  const float zero = 0.f;
  std::memcpy(bytes + loadCtxCloseDelayOffset, &zero, sizeof zero);
  return true;
}

struct Entry { uintptr_t rva; uint32_t word; };
inline constexpr Entry entries[] = {
    {0x82cdc50, 0xd10383ff}, {0x82cdc54, 0xf90063fe},
    {0x82cdc58, 0xa90d4ff4}, {0x82cdc5c, 0xf006a7e8},
    {0x82cdc60, 0xaa0103f3}, {0x82cdc94, 0x52801802},
    {0xabbf444, 0xfc190fe8}, {0xabbf448, 0xa9017bfd},
    {0xabbf44c, 0xa9026ffc}, {0xabbf450, 0xa90367fa},
    {0xabbf468, 0xaa0103f6}, {0xabbf4e0, 0x394232d9},
    {0xabbf518, 0x39423ac9}, {0xabbf588, 0x52801802},
    {0xabbf924, 0x6db733ed}, {0xabbf928, 0x6d012beb},
    {0xabbf92c, 0x6d0223e9}, {0xabbf930, 0xa9037bfd},
    {0xabbf950, 0xaa0103f3}, {0xabbfa14, 0x39423676},
    {0xabbfa94, 0xbd40a260}, {0xabbfadc, 0x39423a68},
    {0xabbfb1c, 0x52801802},
};
}
