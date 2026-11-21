# Input and FOV corrections in 1.3.1

Version 1.3.1 keeps the package `wanmian.hook.mihayou` and the fixed module
label `手游优化助手`. It is a corrective release for three issues observed
on a real device with 1.3.0: fixed FOV was overwritten, the M map could not be
dragged, and Escape did not open the Paimon menu. QR login and FPS behavior are
unchanged.

## Fixed FOV setter interception

The old controller wrote `Camera.main.fieldOfView` from its periodic callback.
The game could call Unity's real camera setter later in the same rendered frame
and replace that value.

The supported build now hooks `Camera.set_fieldOfView` at RVA `0xc805610`.
The hook validates the current main camera's managed object and native identity.
Only a setter call for that camera is replaced with the configured FOV. Calls
for another camera, invalid objects, nonfinite values, disabled settings, and
non-world scenes pass through unchanged.

Module-originated writes use Dobby's saved original setter and therefore do not
re-enter the hook. Every intercepted game request is retained as the latest
restore value, including a request numerically equal to the previous fixed
value. Disabling the setting or leaving the world restores that value only
while the validated camera still contains the module's last applied value.

## M map virtual pointer

The game map needs an absolute pointer position as well as relative mouse axes.
GameInput observes a non-repeating M press from a physical keyboard but never
consumes it, so the game's original M handling remains responsible for opening
and closing the page.

An M press that starts in captured gameplay enables native pointer mode 3.
Captured deltas move a confined virtual point beginning at the Unity surface
center. Local mouse events are then sent through the existing public
`UnityPlayerActivity.onGenericMotionEvent` path:

- no primary button: `ACTION_HOVER_MOVE`;
- primary press: `ACTION_DOWN`;
- held primary movement: `ACTION_MOVE`;
- primary release: `ACTION_UP`;
- page/session teardown with a held button: `ACTION_CANCEL`.

The native relative-axis and button feed continues in parallel. These events
are window-local, do not reposition the Android cursor, and require no overlay
or system-wide injection.

The supported map class `IKCMEMLPOEA.ClosePage` is hooked at RVA `0xe635ac4`.
Closing by M, Escape, an on-screen control, focus loss, Activity teardown, F8,
or disabling keyboard/mouse clears the virtual pointer. A native close
notification prevents a stale Java `true` heartbeat from reopening mode 3
before Java acknowledges the close. Four instruction guards verify this map
entry in the real game ELF.

Tab retains its previous behavior: it uses the same confined position but sends
hover movement only, and it stops when Tab is released.

## Escape compatibility fallback

The 1.3.0 direct path remains preferred. `OJBPECANOKI` establishes a
thread-local probe, and the hooked Unity `GetKeyDown(27)` consumes one physical
Escape edge only inside that handler.

If no direct query consumes the edge within 80 ms, the keyboard bridge writes
Escape to its live Rewired slot for exactly one poll and releases it on the
next poll. A direct probe consumption removes the edge and prevents the
fallback, so the two paths do not double-trigger. The original Unity result is
still preserved, and the existing focus, world, session, array-ownership,
250 ms expiry, and bounded-queue checks remain active.

Some external keyboard firmware reports the physical Escape key as Android
`KEYCODE_BACK`. A Back event with a positive physical device ID is accepted as
Escape. Virtual/system Back and soft-keyboard events remain untouched.

## Sensitivity range

The persistent mouse sensitivity range is now 0–100 in 0.1 steps, with the
existing default of 1. Existing saved values remain valid. Values outside the
range are clamped independently; nonfinite values return to 1.

The Java virtual pointer uses the published 0–100 value. The native relative
axis scale retains the established conversion of setting value × 0.1, so the
new maximum is ten times the former maximum. At 0, movement is suppressed
while mouse button state continues to function.

## Validation

- 564 native keyboard/mouse lifecycle, readiness and restoration assertions.
- 45 Java pointer-capture and transport assertions.
- 31 relative-mouse assertions, including zero and maximum sensitivity.
- 99 physical-key, settings, wheel, Escape fallback and map-state assertions.
- 46 FOV/FPS assertions, including same-call setter replacement, same-revision
  world entry/exit, and restoration of the game's latest requested FOV.
- 49 keyboard/mouse, 15 relative-mouse, 13 Return/Tab/Escape bridge, 7 Escape
  probe, 12 graphics, and 4 map-page instruction guards checked against game
  Build ID `6d85e3141bcd6b508f3e853bab508cc407278eac`.
- 126 QR protocol assertions and the unchanged SDK/Unity declaration contract.

These checks cover source behavior, host state machines, the supported real
game ELF, release signing and APK contents. The corrected FOV, M map dragging,
and Escape/Paimon behavior still require a second real-device test by the user.
The release workflow does not install the APK or operate a device.
