#pragma once
#include <atomic>
#include <cstdint>
#include "keyboard_mouse_cursor.h"

namespace MihayouInput {
// UI requests are versioned so finishing an old toggle cannot erase a newer one.
class Requests {
  std::atomic<uint64_t> value_{0};
public:
  uint64_t snapshot() const { return value_.load(); }
  bool enabled() const { return (snapshot() & 1) != 0; }
  void set(bool enabled) {
    auto previous = value_.load();
    while (!value_.compare_exchange_weak(previous,
        ((previous >> 1) + 1) * 2 + (enabled ? 1 : 0))) {}
  }
  bool complete(uint64_t expected, bool active) {
    return value_.compare_exchange_strong(expected,
        (expected & ~uint64_t(1)) | (active ? 1 : 0));
  }
};

// This object is used only on the game's existing update callback.
class Controller {
  uint64_t seen_ = 0;
public:
  Requests requests;
  KeyboardMouse::Session session;
  KeyboardMouse::CursorSession cursor;
  bool pendingRequest() const { return requests.snapshot() != seen_; }
  template<class Api> int update(Api& api, bool showCursor) {
    const auto command = requests.snapshot();
    const bool waiting = (command & 1) && !session.hasWork() &&
        session.status() == KeyboardMouse::Status::NotReady;
    if (command != seen_ || waiting) {
      seen_ = command;
      if (command & 1) {
        if (!session.hasWork() && api.inspect().ready) cursor.capture(api);
        session.enable(api, true);
      } else {
        session.disable(api);
      }
    } else {
      session.tick(api, true);
    }
    // A saved module preference can arrive before login/world initialization.
    // Keep that request pending without forcing readiness or changing partial state.
    const bool notReady = (command & 1) && !session.hasWork() &&
        session.status() == KeyboardMouse::Status::NotReady;
    if (!notReady && requests.complete(command, session.active()))
      seen_ = (command & ~uint64_t(1)) | (session.active() ? 1 : 0);
    return cursor.tick(api, session.active(), session.pending(), showCursor);
  }
};
}
