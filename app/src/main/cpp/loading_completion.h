#pragma once
#include <cstdint>

namespace LoadingCompletion {
inline constexpr uintptr_t scheduleRva = 0xc23af30;
inline constexpr uintptr_t closeRva = 0xad6a618;
struct Callback { uintptr_t rva; const char* targetClass; };
inline constexpr Callback callbacks[] = {
    {0x9ef7978, "CILHGKEIOOJ"}, {0x8a43b84, "LOBFMJEGLMP"},
};

// Both progress handlers compare progress >= 1 before creating these exact
// single-cast close delegates and scheduling 0.5 seconds. The float accepted
// by IMOMDNKLNAD is progress, NOT a duration: never rewrite that argument.
template<class Api> bool matches(Api& api, uintptr_t base, uintptr_t action) {
  if (!base || !action || !api.classIs(action, "Action")) return false;
  uintptr_t method = 0, target = 0, delegates = 0;
  if (!api.readPointer(action + 0x10, method) ||
      !api.readPointer(action + 0x20, target) ||
      !api.readPointer(action + 0x68, delegates) || delegates) return false;
  for (const auto& callback : callbacks)
    if (method == base + callback.rva && api.classIs(target, callback.targetClass)) return true;
  return false;
}

// Preserve the original scheduler, Coroutine, callback and lifecycle ordering.
// Zero still yields through the game's WaitForSeconds; it is not a synchronous
// close and does not release movement while resources are still loading.
template<class Api> float duration(Api& api, uintptr_t base, uintptr_t action,
                                 float requested, bool enabled, bool tracked) {
  if (!enabled || !tracked || requested != 0.5f) return requested;
  return matches(api, base, action) ? 0.f : requested;
}

struct Entry { uintptr_t rva; uint32_t word; };
inline constexpr Entry entries[] = {
    {0xc23af30, 0xfc1c0fe8}, {0xc23af34, 0xa9015ffe},
    {0xc23af38, 0xa90257f6}, {0xc23af3c, 0xa9034ff4},
    {0xc23af40, 0x1e204008}, {0xc23af48, 0x2a0203f6},
    {0xc23af50, 0xaa0103f5}, {0xc23afd4, 0xbd002c08},
    {0x9ef7854, 0x1e2e1000}, {0x9ef7858, 0x1e202100},
    {0x9ef785c, 0x5400014a}, {0x9ef78ac, 0xa9022413},
    {0x9ef78b0, 0xf9000808}, {0x9ef78d0, 0x1e2c1000},
    {0x9ef78d8, 0x52800022}, {0x9ef78dc, 0x948d0d95},
    {0x9ef7978, 0x1439cb28},
    {0x8a43a78, 0x1e2e1000}, {0x8a43a7c, 0x1e202100},
    {0x8a43a80, 0x5400026a}, {0x8a43af4, 0xa9022413},
    {0x8a43af8, 0xf9000808}, {0x8a43b18, 0x1e2c1000},
    {0x8a43b20, 0x52800022}, {0x8a43b24, 0x94dfdd03},
    {0x8a43b84, 0x148c9aa5},
    {0xb4b8b4c, 0xbd402e68}, {0xb4b8b60, 0xbd001008},
    {0xb4b8b64, 0xf9001260}, {0xb4b8b68, 0xb9002a68},
    {0xb4b8b8c, 0xf9400a68}, {0xb4b8ba8, 0xd63f0120},
};
}
