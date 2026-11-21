#pragma once
#include <atomic>
#include <chrono>
#include <cstdint>

namespace KeyboardMousePointer {
inline uint64_t now() {
  return uint64_t(std::chrono::duration_cast<std::chrono::milliseconds>(
      std::chrono::steady_clock::now().time_since_epoch()).count());
}
// All three producers publish state and time together. Stale game/render/focus
// observations release the system pointer, including a paused game callback.
class State {
  std::atomic<uint64_t> game_{0}, overlay_{0}, foreground_{0};
  static uint64_t pack(int mode, uint64_t at) { return (at << 2) | uint64_t(mode); }
  static bool fresh(uint64_t value, uint64_t at, uint64_t age) {
    return value && at >= (value >> 2) && at - (value >> 2) < age;
  }
public:
  void game(int mode, uint64_t at = now()) { game_.store(pack(mode, at)); }
  void overlay(bool show, uint64_t at = now()) { overlay_.store(pack(show ? 2 : 1, at)); }
  void foreground(bool focused, uint64_t at = now()) { foreground_.store(pack(focused ? 2 : 1, at)); }
  bool needsCursor(uint64_t at = now()) const {
    auto overlay = overlay_.load(), foreground = foreground_.load();
    return !fresh(overlay, at, 1000) || (overlay & 3) == 2 ||
           !fresh(foreground, at, 500) || (foreground & 3) != 2;
  }
  int mode(uint64_t at = now()) const {
    auto game = game_.load(), foreground = foreground_.load();
    if (!fresh(game, at, 500) || !(game & 3) ||
        !fresh(foreground, at, 500) || (foreground & 3) != 2) return 0;
    return needsCursor(at) ? 1 : int(game & 3);
  }
};
inline State state;
}
