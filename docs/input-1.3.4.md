# Real map touch and lower-level event-camera interception in 1.3.4

Version 1.3.4 keeps package `wanmian.hook.mihayou`, fixed module label
`手游优化助手`, the single `arm64-v8a/libmihayou_input.so`, and the existing
certificate chain. Its versionCode is 9.

## M-map touch transport

The previous implementation published a virtual mouse position and
`GetMouseButtonDown/Up` edges to `MihoyoHybridInput`. The mobile map did not
consistently consume that desktop-style path, and opening a menu could
temporarily clear the gameplay `active` flag before Android pointer capture
was established.

The physical-M session now remains active until one of these explicit events:

- the hooked map close method reports that the page closed;
- the keyboard/mouse master switch is disabled;
- M or Escape explicitly ends the Java session;
- focus, Activity lifetime, or input ownership is lost.

While the request remains active, native `pointerMode()` returns map mode 3
after the exact game adapter has started, even if the gameplay input session
is temporarily inactive. This keeps Android pointer capture and the visible
virtual arrow alive during the mobile-page transition.

Captured primary-button input is converted to one Android finger:

- press: `MotionEvent.ACTION_DOWN`;
- held relative movement: `MotionEvent.ACTION_MOVE`;
- release: `MotionEvent.ACTION_UP`;
- map exit or capture cancellation: `MotionEvent.ACTION_CANCEL`.

The event uses `MotionEvent.TOOL_TYPE_FINGER`,
`InputDevice.SOURCE_TOUCHSCREEN`, window coordinates, one pointer ID, and the
original down time. It is delivered through
`UnityPlayerActivity.dispatchTouchEvent`, which forwards the stream to Unity.
The existing `MihoyoHybridInput` absolute-position and button hooks remain as
a compatibility path.

`KeyboardMousePointer` now tracks held mouse buttons independently.
`ACTION_BUTTON_PRESS` and `ACTION_BUTTON_RELEASE` explicitly apply
`getActionButton()` because some captured-pointer events expose an empty or
stale `getButtonState()` snapshot. Capture loss clears the held state and
cancels any active synthetic finger.

Relative X/Y is not published to the gameplay mouse feed while the map owns
the pointer. Wheel axes can still use the existing native feed, while map
movement is handled by the virtual cursor and touch stream.

## Lower-level event-camera handler

The three public scene-look methods retained from 1.3.3 remain as fallback
hooks, but the matching Fufu behavior occurs at the lower-level event handler:

```text
BGMCJLBBGJF.MLAMOOHDKPL(FDHKGLIGGDE)
Android CN RVA: 0xa090d1c
return type: bool
```

When `禁用剧情／事件镜头移动` is enabled, this handler returns `true` without
starting the scripted camera movement. When disabled, the original function
is called with the original object, event object, and IL2CPP method pointer.

The exact game ELF has GNU Build ID
`6d85e3141bcd6b508f3e853bab508cc407278eac`. In addition to that Build-ID
check, the hook entry is protected by these verified ARM64 words:

```text
0xa090d1c  0xf81c0ffe
0xa090d20  0xa9015ff8
0xa090d24  0xa90257f6
0xa090d28  0xa9034ff4
```

Diagnostics distinguish lower-level exact calls/blocks from the three legacy
fallback calls/blocks.

## Validation limits

Host tests cover pointer-button edges, capture cancellation, persistent map
state, native map queues, visual configuration snapshots, the exact camera
RVA, and all 29 visual-feature instruction guards. APK verification also
requires the packaged DEX to contain `dispatchTouchEvent` and
`getActionButton`.

These checks prove compilation, transport construction, ABI matching,
signing, and packaging. Actual map drag behavior and event-camera suppression
still require user retesting on the matching game build.
