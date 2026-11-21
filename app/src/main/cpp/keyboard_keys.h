#pragma once
#include <algorithm>
#include <cstdint>
#include <deque>
#include <mutex>
#include "keyboard_mouse_pointer.h"

namespace KeyboardKeys {
struct Sample {
  bool valid = false;
  uint8_t mask = 0;
};

// Physical Escape/Return/Tab only. No text, account fields or general key logging.
class State {
  mutable std::mutex mutex_;
  bool allowed_ = false, wheel_ = false;
  uint64_t heartbeat_ = 0, pendingAt_ = 0, lastPoll_ = 0;
  uint8_t held_ = 0, delivered_ = 0;
  std::deque<uint8_t> edges_;
  std::deque<uint64_t> escapeEdges_;
  void discardFeed() {
    held_ = delivered_ = 0;
    pendingAt_ = lastPoll_ = 0;
    edges_.clear();
    wheel_ = false;
  }
  void discard() {
    discardFeed();
    escapeEdges_.clear();
  }
  void expireEscape(uint64_t at) {
    while (!escapeEdges_.empty() &&
        (at < escapeEdges_.front() || at - escapeEdges_.front() >= 250))
      escapeEdges_.pop_front();
  }
  bool fresh(uint64_t at) const {
    return allowed_ && at >= heartbeat_ && at - heartbeat_ < 500;
  }
public:
  void foreground(bool allowed, uint64_t at = KeyboardMousePointer::now()) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!allowed || !fresh(at)) discard();
    allowed_ = allowed;
    heartbeat_ = at;
  }
  bool event(int mask, uint64_t at = KeyboardMousePointer::now(), bool captureWheel = true) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!fresh(at)) { discard(); allowed_ = false; return false; }
    if (mask < 0 || mask > 7) return false;
    if (mask == held_) return true;
    expireEscape(at);
    uint8_t previous = held_;
    if (edges_.size() >= 32 || (pendingAt_ && at - pendingAt_ >= 250)) {
      discardFeed();
      previous = 0;
    }
    if ((mask & 1) && !(previous & 1)) {
      if (escapeEdges_.size() >= 8) escapeEdges_.pop_front();
      escapeEdges_.push_back(at);
    }
    if (!pendingAt_) pendingAt_ = at;
    if ((mask & 4) && !(held_ & 4)) wheel_ = captureWheel;
    held_ = uint8_t(mask);
    edges_.push_back(held_);
    return true;
  }
  Sample poll(bool permitted, uint64_t at = KeyboardMousePointer::now()) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!permitted || !fresh(at)) {
      discard(); allowed_ = false; return {};
    }
    expireEscape(at);
    if ((pendingAt_ && at - pendingAt_ >= 250) ||
        (lastPoll_ && at - lastPoll_ >= 250)) discardFeed();
    lastPoll_ = at;
    if (!edges_.empty()) { delivered_ = edges_.front(); edges_.pop_front(); }
    if (edges_.empty()) pendingAt_ = 0;
    if (!((held_ | delivered_) & 4)) wheel_ = false;
    return {true, delivered_};
  }
  bool takeEscape(bool permitted, uint64_t at = KeyboardMousePointer::now()) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!permitted || !fresh(at)) {
      discard(); allowed_ = false; return false;
    }
    expireEscape(at);
    if (escapeEdges_.empty()) return false;
    escapeEdges_.pop_front();
    return true;
  }
  bool hasEscape(bool permitted, uint64_t at = KeyboardMousePointer::now()) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!permitted || !fresh(at)) {
      discard(); allowed_ = false; return false;
    }
    expireEscape(at);
    return !escapeEdges_.empty();
  }
  bool wheel(uint64_t at = KeyboardMousePointer::now()) const {
    std::lock_guard<std::mutex> lock(mutex_);
    return wheel_ && fresh(at) && ((held_ | delivered_) & 4) != 0;
  }
};

inline State state;

// The game's keyCode-to-slot table is inspected each time; slot numbers are not guessed.
class Feed {
  uintptr_t owner_ = 0;
  uint8_t last_ = 0;
public:
  bool apply(uintptr_t owner, const int* mapping, size_t mappingCount,
             uint8_t* values, size_t count, Sample sample) {
    constexpr int codes[] = {27, 13, 9};
    constexpr uint8_t masks[] = {1, 2, 4};
    if (!owner || !mapping || !values || mappingCount < 28 ||
        mappingCount > 1024 || count != 132) { owner_ = 0; last_ = 0; return false; }
    int slots[3]{};
    for (int i = 0; i < 3; ++i) {
      slots[i] = mapping[codes[i]];
      if (slots[i] < 0 || size_t(slots[i]) >= count) { owner_ = 0; last_ = 0; return false; }
      for (int j = 0; j < i; ++j)
        if (slots[j] == slots[i]) { owner_ = 0; last_ = 0; return false; }
    }
    // Escape is injected only through the game's OpenPaimon action query.
    // Rewired receives Return and Tab, never a generic MenuBack fallback.
    uint8_t next = sample.valid ? uint8_t(sample.mask & 6) : 0;
    uint8_t owned = next | (owner_ == owner ? last_ : 0);
    for (int i = 0; i < 3; ++i)
      if (owned & masks[i]) values[slots[i]] = (next & masks[i]) ? 1 : 0;
    owner_ = owner;
    last_ = next;
    return owned != 0;
  }
};
struct Entry { uintptr_t rva; uint32_t word; };
inline constexpr uintptr_t updateRva = 0xd39bc18;
inline constexpr Entry entries[] = {
    {0xd39bc18, 0xf81d0ffe}, {0xd39bc1c, 0xa90157f6},
    {0xd39bc20, 0xa9024ff4}, {0xd39bc24, 0xb9402008},
    {0xd39bc68, 0xf948c513}, {0xd39bc8c, 0xf9400d16},
    {0xd39bcb0, 0xf102129f}, {0xd39bcb4, 0x39008109},
    {0xd39bee8, 0xf9400808}, {0xd39bf04, 0x8b21c908},
    {0xd39bf0c, 0xb9802108}, {0xd39bf1c, 0x39408108},
    {0xd3cfee8, 0xf9706900},
};
inline constexpr uintptr_t paimonActionQueryRva = 0xe1d4974;
inline constexpr int openPaimonAction = 16;
inline constexpr Entry escapeEntries[] = {
    {0xe1d4974, 0xb003ae68}, {0xe1d4978, 0x2a0103e2},
    {0xe1d497c, 0xaa0003e1}, {0xe1d4980, 0x3968e908},
};
}
