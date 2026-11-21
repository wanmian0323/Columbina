#pragma once
#include <cmath>
#include <cstdint>
#include <deque>
#include <mutex>

namespace MapPointer {
struct Frame {
  bool active = false;
  float x = 0;
  float y = 0;
  bool down = false;
  bool up = false;
};

// The map EventSystem reads MihoyoHybridInput, not Android generic-motion
// events. Java publishes a confined absolute position and physical button
// transitions; MihoyoStandaloneInputModule consumes at most one transition per
// Process call so a quick click between game frames still has a down and an up.
class State {
  mutable std::mutex mutex_;
  bool requested_ = false, closed_ = false, releasing_ = false;
  bool havePosition_ = false;
  float x_ = 0, y_ = 0;
  uint8_t held_ = 0, delivered_ = 0;
  std::deque<uint8_t> edges_;
  Frame frame_{};

  void queueRelease() {
    if (held_ || delivered_) {
      if (edges_.empty() || edges_.back() != 0) edges_.push_back(0);
      held_ = 0;
      releasing_ = true;
    } else if (!releasing_) {
      edges_.clear();
      delivered_ = 0;
      havePosition_ = false;
      frame_ = {};
    }
  }

public:
  void publish(bool requested) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!requested) {
      requested_ = false;
      closed_ = false;
      queueRelease();
    } else if (!closed_) {
      if (!requested_) {
        havePosition_ = false;
        held_ = delivered_ = 0;
        edges_.clear();
        releasing_ = false;
        frame_ = {};
      }
      requested_ = true;
    }
  }

  void gameClosed() {
    std::lock_guard<std::mutex> lock(mutex_);
    requested_ = false;
    closed_ = true;
    queueRelease();
  }

  bool position(float x, float y, int buttons) {
    if (!std::isfinite(x) || !std::isfinite(y) ||
        x < -4096.f || y < -4096.f || x > 32768.f || y > 32768.f)
      return false;
    std::lock_guard<std::mutex> lock(mutex_);
    if (!requested_ || closed_) return false;
    x_ = x;
    y_ = y;
    havePosition_ = true;
    uint8_t next = (buttons & 1) ? 1 : 0;
    if (next != held_) {
      if (edges_.size() >= 16) {
        edges_.clear();
        delivered_ = held_;
      }
      edges_.push_back(next);
      held_ = next;
    }
    return true;
  }

  Frame beginFrame() {
    std::lock_guard<std::mutex> lock(mutex_);
    frame_ = {};
    if ((!requested_ && !releasing_) || !havePosition_) return frame_;
    frame_.active = true;
    frame_.x = x_;
    frame_.y = y_;
    if (!edges_.empty()) {
      uint8_t next = edges_.front();
      edges_.pop_front();
      frame_.down = !delivered_ && next;
      frame_.up = delivered_ && !next;
      delivered_ = next;
    }
    return frame_;
  }

  void endFrame() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (releasing_ && !delivered_ && edges_.empty()) {
      releasing_ = false;
      havePosition_ = false;
      frame_ = {};
    }
  }

  Frame frame() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return frame_;
  }

  bool active() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return requested_ && !closed_;
  }

  bool closeNotification() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return closed_;
  }
};

inline State state;
struct Entry { uintptr_t rva; uint32_t word; };
inline constexpr uintptr_t closeRva = 0xe635ac4;
inline constexpr uintptr_t processRva = 0xe3b57fc;
inline constexpr uintptr_t mousePositionRva = 0x9d1ab20;
inline constexpr uintptr_t mouseButtonDownRva = 0x9d1acc8;
inline constexpr uintptr_t mouseButtonUpRva = 0x9d1a1b0;
inline constexpr Entry entries[] = {
    {0xe635ac4, 0xa9bf4ffe},
    {0xe635ac8, 0x90038a48},
    {0xe635acc, 0xaa0003f3},
    {0xe635ad0, 0x3960c908},
    {0xe3b57fc, 0xf81e0ffe},
    {0xe3b5800, 0xa9014ff4},
    {0xe3b5808, 0xaa0003f3},
    {0x9d1ab20, 0xb005d628},
    {0x9d1ab24, 0xaa0003e1},
    {0x9d1ab34, 0x39408028},
    {0x9d1acc8, 0xf81f0ffe},
    {0x9d1accc, 0xb005d628},
    {0x9d1acd0, 0x2a0103e2},
    {0x9d1a1b0, 0xf81f0ffe},
    {0x9d1a1b4, 0xb005d628},
    {0x9d1a1b8, 0x2a0103e2},
};
}
