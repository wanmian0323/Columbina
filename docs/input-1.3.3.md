# Input, FOV and visual-feature corrections in 1.3.3

Version 1.3.3 keeps package `wanmian.hook.mihayou`, fixed module label
`手游优化助手`, the single `arm64-v8a/libmihayou_input.so`, and the existing
certificate chain. Its versionCode is 8.

## M-map pointer

The Java M observer no longer rejects a physical key solely because Android
reports `deviceId <= 0`, and it no longer requires the previous pointer mode to
equal exactly 2 before starting the map session. A focused, non-editor,
active keyboard/mouse session now publishes the map request immediately.

Native `captureMode()` gives an active map request priority over the game's
visible-cursor policy. This matters because the map itself asks for a visible
cursor, which made the old `!needsCursor()` condition suppress Android pointer
capture and therefore all relative movement.

The existing direct hooks remain:

- `MihoyoStandaloneInputModule.Process`: `0xe3b57fc`;
- `MihoyoHybridInput.get_mousePosition`: `0x9d1ab20`;
- `MihoyoHybridInput.GetMouseButtonDown`: `0x9d1acc8`;
- `MihoyoHybridInput.GetMouseButtonUp`: `0x9d1a1b0`;
- map close notification: `0xe635ac4`.

Java also draws a small non-interactive arrow at the confined virtual pointer
position while the map session is active. It is removed on M toggle, Escape,
native page close, focus loss, input disable, or Activity destruction.

## Escape to OpenPaimon

The previous `OJBPECANOKI` RuntimePlatform override was a generic Android Back
path and is removed. The module now hooks
`MHCNPJOGAGH.JDPIIHNAMLO(OFGKAILMOFA)` at `0xe1d4974`.

`OFGKAILMOFA.OpenPaimon` is action 16. A fresh physical Escape edge can make
only that action query return true once. Rewired no longer receives a delayed
generic Escape frame, so it cannot reinterpret the injected key as MenuBack or
another settings action.

Java consumes the physical Escape down/up only while the captured gameplay
mode is 2. Maps and ordinary menus pass Escape to the game's original Android
return handling. A release belonging to an already-owned gameplay press is
still consumed so no held state can leak across the transition.

## FOV boxed argument correction

Historical correction (1.4.1): the boxed-argument interpretation below was
incorrect. +0x10 is Dutch tilt, while the final FOV write reads from +0x00 of
an unboxed argument. See input-1.4.1.md for the verified instruction chain and
replacement implementation. This section records the superseded 1.3.3 code.

`miHoYoCamera.CameraStateMgr.FlushStateData` remains hooked at `0x7d7dae0`,
but its ABI interpretation is corrected. `CameraStateData.Fov` has unboxed
offset zero; this method receives a boxed value object and the real ARM64 code
loads Fov from `[x1 + 0x10]` at `0x7d7dbe0`.

The hook now temporarily replaces the double at `data + 0x10`, calls the
original function, and restores the caller-owned value. A new instruction
guard verifies the exact `[x19 + 0x10]` load.

## FufuLauncher-derived feature semantics

The behavior was reviewed against FufuLauncher UnlockerIsland. Its Windows
x64 offsets and 404-byte fog structure are not reused. The Android
implementation uses the current CN 7.2 ARM64 Build ID and managed method
entries from the matching dump.

### Paimon follow

Once per second, on the existing game-thread tick, the module validates and
caches these `GameObject` paths:

- `/EntityRoot/OtherGadgetRoot/NPC_Guide_Paimon(Clone)`;
- `/EntityRoot/OtherGadgetRoot/NPC_Guide_Paimon_Dive(Clone)`;
- `/EntityRoot/OtherGadgetRoot/Beyd_NPC_Kanban_Paimon(Clone)`.

When all three cached objects are valid and none has `activeSelf`, the module
calls `BaseActor.AvatarPaimonAppear(Action,bool)` at `0xabce594` on the current
validated avatar, with a three-second resummon cooldown.

### Disable fog

`UnityEngine.RenderSettings.set_fog(bool)` at `0xc538430` is the final write
guard. While enabled, game requests are recorded but the actual value is
forced false. The controller also reapplies false periodically in case another
native path writes the render state directly.

When disabled, the module restores the last value requested by the game during
ownership, or the value captured from `RenderSettings.get_fog()` if no request
arrived. Restoration is skipped if the current value has already changed away
from the module-owned false state.

### Disable event-camera movement

The following public `BaseActor` entries are hooked:

- `EnterSceneLookCameraByAlias`: `0xabcc9c0`;
- `EnterSceneLookCamera`: `0xabcce70`;
- `EnterSceneLookCameraByParam`: `0xabcd5bc`.

When enabled they return without scheduling the scene-look camera. Their
original ABI, including the ARM64 homogeneous `Vector3` float aggregate, is
preserved when the switch is off. `ExitSceneLookCamera` is deliberately not
blocked.

### UID visibility

The module constructs IL2CPP strings, calls `GameObject.Find`, validates the
returned class and native identity, and uses `GameObject.SetActive(false)` for:

- `/BetaWatermarkCanvas(Clone)/Panel/TxtUID`;
- `/Canvas/Pages/PlayerProfilePage/GrpProfile/Right/GrpPlayerCard/UID`.

Up to four live instances per path are tracked across page recreation. Turning
a switch off restores only objects that this module changed from active to
inactive and whose managed/native identity still matches.

## Settings and validation

Five new `XSharedPreferences` booleans default to false:

- `paimon_follow`;
- `disable_fog`;
- `disable_event_camera`;
- `hide_uid`;
- `hide_profile_uid`.

JNI publishes input, graphics, and all visual switches as one complete
configuration call. The native visual switches are stored in one atomic,
versioned snapshot.

The release verification requires:

- four OpenPaimon instruction guards;
- seventeen graphics/FOV/FPS guards;
- sixteen map-pointer guards;
- twenty-five visual-feature guards;
- one stored ARM64 library with 16 KiB ELF/ZIP alignment;
- the original signing certificate and no Android permissions.

All checks are static or host-side. Real-device behavior for map dragging,
OpenPaimon, FOV, Paimon follow, fog, event-camera suppression and both UID
paths still requires user retesting.
