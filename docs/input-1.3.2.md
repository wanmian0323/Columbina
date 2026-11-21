# Real input and camera pipeline corrections in 1.3.2

Version 1.3.2 keeps package `wanmian.hook.mihayou` and the fixed module label
`手游优化助手`. It replaces the three ineffective 1.3.1 paths identified by
real-device feedback. QR login, FPS control, package scope and the 0–100 mouse
sensitivity range remain unchanged.

## FOV final-write interception

The gameplay camera does not normally call Unity
`Camera.set_fieldOfView`. `miHoYoCamera.CameraStateMgr.FlushStateData` at RVA
`0x7d7dae0` reads the unboxed `CameraStateData.Fov` double at offset zero and
writes it directly to the native Camera.

The new hook temporarily replaces that double with the configured 30–120 FOV,
calls the original flush, and restores the caller-owned structure immediately
afterward. Disabling fixed FOV therefore lets the next game flush restore its
own current value without retaining a stale module snapshot. The old setter
hook remains as a compatibility fallback.

## Map EventSystem pointer

Android generic-motion events do not supply the pointer state consumed by this
map. Java now publishes the confined virtual X coordinate, bottom-origin Unity
Y coordinate and primary-button state through JNI.

The native bridge hooks:

- `MihoyoStandaloneInputModule.Process` at RVA `0xe3b57fc`;
- `MihoyoHybridInput.get_mousePosition` at RVA `0x9d1ab20`;
- `MihoyoHybridInput.GetMouseButtonDown` at RVA `0x9d1acc8`;
- `MihoyoHybridInput.GetMouseButtonUp` at RVA `0x9d1a1b0`.

Each Process call consumes at most one queued button edge, preserving a quick
down/up across two Process frames. Closing the map or input session queues a
final release if the injected primary button was still held. Tab-wheel hover
continues to use the existing Android path; map dragging no longer depends on
that path.

## Escape forwarding and menu query

A real Android `KEYCODE_ESCAPE` is recorded by the bounded native edge queue
but is no longer consumed by the Java `dispatchKeyEvent` hook. The original
UnityPlayerActivity receives the same physical down/up events.

While `OJBPECANOKI` processes a pending Escape edge, its RuntimePlatform field
at object offset `0x144` is temporarily set to Android value 11 so the function
executes its `GetKeyDown(27)` branch. The field is restored before returning.
Escape permission requires a ready, active, user-enabled keyboard/mouse
session and no longer depends on the narrower world-scene flag. The existing
one-frame delayed Rewired fallback and physical Back compatibility remain.

## Diagnostics and validation

The game-side LSPosed log emits bounded counters every eight seconds for FOV
flush/setter hits, map JNI/Process/getter/button hits, Escape edges/menu
queries/injections and current startup/scene/input state.

- 797 host input and graphics assertions passed.
- 126 QR protocol, SDK and lifecycle assertions passed.
- The SDK declaration contract passed: 34 public methods, 1 private verifier,
  7 fields and 3 Unity input methods.
- Real game Build ID
  `6d85e3141bcd6b508f3e853bab508cc407278eac` passed 16 graphics and 16 map
  pointer instruction guards in addition to the existing input guards.
- The signed APK contains one stored ARM64 library, requests no Android
  permissions and passes 16 KiB ZIP/ELF alignment checks.

These checks verify the new real game call paths statically and on host state
machines. FOV, map dragging and Paimon-menu behavior remain explicitly marked
as requiring user real-device retesting; the release workflow did not install
or operate a device.
