#pragma once
#include "current_keyboard_mouse.h"

namespace KeyboardMouse {
// Called on the game callback only. Actual Android capture follows this policy
// on the Activity thread and feeds relative mouse events into Rewired.
class CursorSession {
  Cursor saved_{}, last_{};
public:
  bool pending() const { return saved_.valid; }
  template<class Api> void capture(Api& api) {
    if (!saved_.valid) saved_ = api.cursor();
  }
  template<class Api> int tick(Api& api, bool active, bool restoring, bool showForOverlay) {
    if (!saved_.valid) return 0;
    auto current = api.cursor();
    if (!current.valid) return 0;
    if (!sameCursorOwner(current, saved_)) { saved_ = {}; last_ = {}; return 0; }
    if (!active && !restoring) {
      // Do not restore into another profile chosen by the game or the user.
      if (current.profile.value == saved_.profile.value &&
          (saved_.profile.value != desktopProfile || !last_.valid ||
           (current.lock == last_.lock && current.visible == last_.visible))) {
        if (!api.cursorWrite(current, saved_.lock, saved_.visible)) return 0;
      }
      saved_ = {}; last_ = {};
      return 0;
    }
    if (current.profile.value != desktopProfile) return 0;
    bool hide = active && !showForOverlay && current.gameHidden;
    // Follow the game's current menu/Alt policy, never modify its request field.
    // Also unlock while our own menu, editor or an unfocused window needs a cursor.
    api.cursorWrite(current, hide ? 1 : 0, hide ? 0 : 1);
    last_ = api.cursor();
    return active ? (hide ? 2 : 1) : 0;
  }
};
}
