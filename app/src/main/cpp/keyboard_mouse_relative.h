#pragma once
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <deque>
#include <mutex>
#include "keyboard_mouse_pointer.h"

namespace KeyboardMouseRelative {
struct Sample {
  bool captured = false;
  float axes[4]{};
  uint8_t buttons = 0;
};
// Android UI produces events; the game's mouse Update consumes each delta once.
// Buttons are edges, so a quick down/up between two frames remains a click.
class State {
  std::mutex mutex_;
  bool captured_ = false;
  uint64_t heartbeat_ = 0, pendingAt_ = 0, lastPoll_ = 0;
  float axes_[4]{};
  uint8_t held_ = 0, delivered_ = 0;
  std::deque<uint8_t> edges_;
  void discard() {
    std::fill(std::begin(axes_), std::end(axes_), 0.f);
    edges_.clear(); held_ = delivered_ = 0; pendingAt_ = lastPoll_ = 0;
  }
  bool fresh(uint64_t at) const {
    return captured_ && at >= heartbeat_ && at - heartbeat_ < 500;
  }
public:
  void capture(bool captured, uint64_t at = KeyboardMousePointer::now()) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!captured || !fresh(at)) discard();
    captured_ = captured; heartbeat_ = at;
  }
  void event(float dx, float dy, float vertical, float horizontal, int buttons,
             uint64_t at = KeyboardMousePointer::now()) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!fresh(at)) { discard(); captured_ = false; return; }
    float values[]{dx, -dy, vertical, horizontal}; // Android Y points down.
    for (float value : values) if (!std::isfinite(value) || std::abs(value) > 4096) return;
    if (pendingAt_ && at - pendingAt_ >= 250) discard();
    if (!pendingAt_) pendingAt_ = at;
    for (int i = 0; i < 4; ++i)
      axes_[i] = std::clamp(axes_[i] + values[i], -4096.f, 4096.f);
    uint8_t next = uint8_t(buttons & 127);
    if (next != held_) {
      if (edges_.size() >= 32) { discard(); pendingAt_ = at; }
      edges_.push_back(next); held_ = next;
    }
  }
  Sample poll(bool permitted, float sensitivity = .1f,
              uint64_t at = KeyboardMousePointer::now()) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!permitted || !fresh(at)) {
      discard(); captured_ = false;
      return {};
    }
    if ((pendingAt_ && at - pendingAt_ >= 250) ||
        (lastPoll_ && at - lastPoll_ >= 250)) discard();
    lastPoll_ = at;
    Sample sample; sample.captured = true;
    if (!std::isfinite(sensitivity)) sensitivity = .1f;
    sensitivity = std::clamp(sensitivity, 0.f, 10.f);
    sample.axes[0] = axes_[0] * sensitivity;
    sample.axes[1] = axes_[1] * sensitivity;
    sample.axes[2] = axes_[2] * .1f; // Unity Mouse ScrollWheel axis.
    sample.axes[3] = axes_[3];       // Unity mouseScrollDelta.x.
    std::fill(std::begin(axes_), std::end(axes_), 0.f);
    if (!edges_.empty()) { delivered_ = edges_.front(); edges_.pop_front(); }
    sample.buttons = delivered_;
    if (edges_.empty()) pendingAt_ = 0;
    return sample;
  }
};

// A single neutral update after releasing capture sends button-up to Rewired.
// Subsequent updates retain the original game's arrays, including menu input.
class Feed {
  uintptr_t owner_ = 0;
public:
  bool apply(uintptr_t owner, const Sample& sample, float* axes, uint8_t* buttons) {
    if (!sample.captured && owner_ != owner) { owner_ = 0; return false; }
    if (!sample.captured && !owner_) return false;
    for (int i = 0; i < 4; ++i) axes[i] = sample.captured ? sample.axes[i] : 0.f;
    for (int i = 0; i < 7; ++i) buttons[i] = sample.captured && (sample.buttons & (1 << i)) ? 1 : 0;
    owner_ = sample.captured ? owner : 0;
    return true;
  }
};
inline State state;
inline std::atomic<bool> ready{false};
inline std::atomic<int> status{0}; // 0 released, 1 requested, 2 captured, 3 unavailable
inline std::atomic<float> sensitivity{.1f};
struct Entry { uintptr_t rva; uint32_t word; };
inline constexpr uintptr_t updateRva = 0xd38abd8;
// Kept separate from keyboard readiness: Dobby changes the entry instructions.
inline constexpr Entry entries[] = {
  {0xd38abd8, 0xd100c3ff}, {0xd38abdc, 0xa90157fe},
  {0xd38abe0, 0xa9024ff4}, {0xd38abe4, 0xb9402008},
  {0xd38ae08, 0xbd0022a0}, {0xd38ae44, 0xbd0026a0},
  {0xd38ae7c, 0xbd002a60}, {0xd38ae9c, 0xbd002e60},
  {0xd12ba1c, 0x94097dae}, {0xd12ba30, 0x94097d81},
  {0xd3d01a4, 0x1e212800},
  {0xd3cfea4, 0xf9706d00}, {0xd38ac50, 0x390082a8},
  {0xd38ae88, 0x975185e6}, {0xd38aea8, 0x2d048660},
};
}
