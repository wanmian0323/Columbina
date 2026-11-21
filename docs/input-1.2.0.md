# Module settings and targeted input fixes

The user requested persistent module-side checkboxes, no in-game input button,
Escape/Return bindings and mouse selection in the Tab wheel.

## Settings

`InputSettings` uses the LSPosed API 93 shared-preferences mechanism.
Only `enabled`, `sensitivity` and `revision` are shared. The module requests
MODE_WORLD_READABLE on this dedicated file; unsupported/inactive LSPosed
produces a visible setup message instead of a falsely successful save.
`GameSettings` reads the package/name-based XSharedPreferences on a worker,
then posts the snapshot to the Activity thread. Revision checks preserve an
F8 override until settings change or a new game Activity/session is created.
Failure to read previously available preferences disables input.

The native controller retains NotReady requests until initialization and the
world avatar become ready. Unchecking cancels the pending request.
Unsupported ABI, failed writes and game-owned profile changes are not forced.

Primary implementation reference retrieved on 2026-11-15:
`https://github.com/LSPosed/LSPosed/wiki/New-XSharedPreferences`
Local copy: `.build/reference/new-shared-preferences.md`.

## Physical keys

Only Escape, main Return, keypad Return and Tab are intercepted. Android
text editors, soft-keyboard events, other keys and unavailable native input
remain on their original path. Main/keypad Return and separate devices have
independent ownership; releasing one does not release another held Return.

In the exact supported game build, original
`Rewired.ThreadSafeUnityInput.Keyboard.Update` runs at `0xd39bc18`.
The current singleton is at `globals + 0x60d0`. Its keyCode-to-slot mapping
is at instance `+0x10`; boolean values are at `+0x18` and have 132 entries.
Unity key codes 27, 13 and 9 are looked up in the live mapping. No slot
indexes are assumed. Thirteen guards verify update instructions, array
access and singleton access before hook installation.

The hook runs the original poll first and modifies only owned target slots.
Focus/lifetime checks, a bounded edge queue, stale-event dropping and a
single release update protect against delayed or stuck keys.

## Tab wheel

Ordinary captured events supplied relative axes, but did not update the
absolute mouse position used by game UI. A Tab hold that begins in camera
mode now keeps capture while the game opens its wheel. Mouse deltas update
a confined point starting at the Unity surface center. Local SOURCE_MOUSE
hover events are passed to the existing public
`UnityPlayerActivity.onGenericMotionEvent`, which the supplied official DEX
forwards to `UnityPlayer.injectEvent`. No system-wide input injection or
cursor repositioning is performed.

Tab pressed within an already-open ordinary menu does not start wheel capture.
Tab release, a text editor, focus loss, disabling and stale game callbacks
restore the regular capture policy. Actual game UI reactions need user testing.

## Validation

- 564 native lifecycle/readiness/cursor/control assertions.
- 45 Java capture/transport/ownership assertions, including no-overlay and wheel modes.
- 29 relative mouse assertions.
- 64 settings/key/wheel assertions across production Java and C++ classes.
- 49 existing keyboard guards, 15 mouse guards, 13 new keyboard bridge guards,
  and four native cursor slots checked against the supported game ELF.
- 34 QR SDK public methods, one verifier, seven fields and three Unity input methods.
- Production signature, package, version, native hash, scope and 16 KiB alignment.

The QR page and authentication sources are unchanged from 1.1.1. Its existing
126-assertion report is accepted only after verifying the matching source hashes.

ADB detected the user's tablet and installed module 1.1.1, but no running game
or attached external keyboard/mouse at the time of inspection. No APK was
installed, no game state was changed and no live keys were injected.
