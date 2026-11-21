# Input and graphics controls in 1.3.0

Version 1.3.0 keeps all persistent controls in the application named
`手游优化助手`. The game receives no optimization panel or floating window.
QR authentication sources and behavior are unchanged.

## Shared settings

`InputSettings` stores only local optimization preferences:

- `enabled` and `sensitivity`
- `fov_enabled` and `fov`
- `fps_enabled` and `fps`
- `revision`

Keyboard/mouse, FOV and FPS default to disabled. Values are independently
validated when read so one damaged preference does not reset unrelated fields.
Sensitivity is clamped to 0.1–10, FOV to 30–120 and FPS to 30–165.
`GameSettings` reads the LSPosed API 93 shared preferences on a worker and
publishes the complete snapshot on the Activity thread.

F8 changes only the current keyboard/mouse session. A later persistent
revision, a new Activity, or session teardown replaces that temporary choice.
F8 never changes FOV or FPS.

## Escape handling

Return and Tab continue through the targeted Rewired keyCode-to-slot feed.
Escape no longer writes the Rewired array.

A physical Escape press creates a separate edge with a 250 ms lifetime.
The supported game return/menu handler (`OJBPECANOKI`) establishes a
thread-local probe around its original call. The hooked Unity
`GetKeyDown` thunk can consume one Escape edge only when all of these hold:

- the probe is active;
- the requested key is code 27;
- keyboard/mouse is active and still requested;
- the game world is active and the window/panel focus heartbeat is valid.

The game's original `GetKeyDown` result is always preserved. Ordinary keyboard
polling cannot consume an Escape edge. Focus loss, feature disablement and
expiration discard pending edges. Seven instruction guards cover the handler
and Unity thunk in the supported ELF.

## FOV ownership and restoration

The main-thread controller reads the current main camera and validates both
the managed object and its native identity before recording ownership.
It captures the original FOV, applies the selected value, and records the last
value it successfully wrote.

When the camera changes, the controller first tries to restore the old camera.
Destroyed or invalid cameras are forgotten safely. On disable or teardown,
the original value is restored only if the current value still equals the
module's last applied value. If the game or another owner wrote a different
value later, the module abandons its old snapshot instead of overwriting the
newer setting.

## FPS ownership and restoration

The controller captures Unity's original target frame rate and applies the
selected 30–165 FPS through the game's own setter. It restores only while the
current value is still the last value written by the module.

The game's setter clamps non-positive values. Therefore an original value of
`-1` or `0` is restored by calling the game setter first to synchronize its
cache, followed by Unity's setter to reproduce the exact original value.
Positive original values use the game setter alone.

FOV and FPS share one seqlock-style atomic configuration snapshot. All engine
objects and restoration state stay on the game callback thread. After every
feature is disabled and any owned values are restored, the periodic callback
becomes a fast pass-through. Twelve instruction guards cover the camera and
frame-rate entry points in the supported ELF.

## Validation

- 564 keyboard/mouse lifecycle, readiness and restoration assertions.
- 45 Java pointer-capture and transport assertions.
- 29 relative-mouse assertions.
- 79 physical-key, settings and wheel assertions.
- 33 FOV/FPS ownership, camera replacement and restoration assertions.
- 49 keyboard/mouse, 15 relative-mouse, 13 Return/Tab bridge, 7 Escape probe,
  and 12 graphics instruction guards checked against game Build ID
  `6d85e3141bcd6b508f3e853bab508cc407278eac`.
- 126 QR protocol assertions and the existing SDK/Unity declaration contract.

These checks validate source behavior, the host-side state machines, the
supported game ELF, signing and APK contents. Escape, FOV and FPS still require
installation and actual in-game testing by the user; this release process does
not install the APK or operate a device.
