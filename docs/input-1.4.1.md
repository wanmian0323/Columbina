# FOV value-type argument correction in 1.4.1

The fixed module label is 手游优化助手. Version 1.4.1 / versionCode 11 retains
the in-game ImGui menu and game-private settings from 1.4.0.

## Confirmed cause

The previous FlushStateData hook interpreted x1 as a boxed CameraStateData
object and modified the double at x1 + 0x10. That interpretation was wrong.
CameraStateData is a 0x168-byte value type passed indirectly under the ARM64
ABI. Its actual fields start at the address in x1:

| Field | Argument offset |
| --- | --- |
| Fov | 0x00 |
| NearClipPlane | 0x08 |
| Dutch | 0x10 |

The previous hook therefore validated/modified Dutch, not Fov. The common
Dutch value zero failed its 1–179 range check, so the intended FOV override
was skipped. A nonzero Dutch could instead have been modified as if it were
a FOV. The earlier historical docs had carried the same incorrect inference.

The exact matching game ELF proves the distinction:

- 0x7d7dbe0: LDR D12,[X19,#0x10] reads Dutch for camera rotation.
- 0x7d7de80: LDR D0,[X19,#8] reads NearClipPlane.
- 0x7d7de9c: STR S0,[X8,#0x8a8] stores the native near clip.
- 0x7d7dea0: LDR D0,[X19] reads Fov.
- 0x7d7debc: STR S0,[X8,#0x570] stores the native FOV.
- 0xc805600: LDR S0,[X8,#0x570] is Camera.get_fieldOfView.
- 0x7d7df0c: MOV W2,#0x168 specifies the argument copy size on the dispatch path.

The validator now decodes these operand offsets as well as comparing the
instruction words against the ELF. Graphics guards increase from 17 to 23.

## Correction

camera_state_override.h copies the entire 360-byte argument, substitutes only
the double FOV at offset zero, and passes the copy into the original function.
Near clipping, tilt, transforms and every remaining byte are preserved.
The caller's input is never temporarily overwritten.

Disabled, null, sentinel or invalid source FOVs use the original argument.
The next unmodified game flush naturally resumes the original scene FOV after
the switch is disabled. The existing setter/controller ownership mechanisms
remain in place for other camera paths.

After an overridden flush, the game thread samples the actual bound camera's
FOV through the validated Unity getter, at most four times per second.
The cached target/readback text appears on the in-game display and status
pages. The render thread never calls game APIs. An unavailable/recently unseen
camera shows a waiting message rather than claiming a successful write.

## Validation

The new argument regression explicitly covers zero/nonzero Dutch, exact FOV
substitution, unchanged near clipping, byte-for-byte preservation of the
remaining 352 bytes, untouched caller state, disable, invalid values and
target clamping. The actual ImGui FOV slider is exercised too.

The game ABI remains GNU Build ID
6d85e3141bcd6b508f3e853bab508cc407278eac.
There was no attached ADB device during this correction. Build, host tests,
ELF verification and packaging are verified locally; physical-device FOV
behavior remains unverified.
