# In-game Dear ImGui controls in 1.4.0

The fixed module label is 手游优化助手. Package, signing identity and official
CN scope remain the same. Version 1.4.0 uses versionCode 10.

## User flow

Enable the module in LSPosed and restart the game. Tap the in-game 助手 button,
or press F9 / Insert. The injected Dear ImGui panel has four pages:

- 输入: keyboard/mouse mode and 0–100 sensitivity.
- 画面: FOV 30–120, FPS 30–165, fog and event-camera switches.
- 其他: Paimon follow and the two separate UID switches.
- 状态: adapter status and usage instructions.

The close button, F9 / Insert or Escape dismisses the panel. The external
MainActivity only displays information. It has no feature checkboxes/sliders.
QR login continues to use its existing in-game login-page entry.

## Rendering and input ownership

GameInput attaches GameMenu, a transparent GLSurfaceView, to the resumed Unity
Activity's decor. It runs the pinned, unmodified Dear ImGui v1.91.9b core and
OpenGL ES 3 backend inside the module's existing native library. Its EGL
context and rendering thread belong to the injected surface; the Android
compositor combines it with the game surface.

Menu touch ownership is decided from the real ImGui window bounds on down.
One tracked finger retains that gesture until up/cancel, including dragging
outside the panel. Secondary pointers cannot become a stuck primary hold.
Outside the launcher/panel rectangle, events pass to the existing view tree.
Mouse hover, wheel and primary clicks use the same ImGui IO stream.

Opening the panel clears the module's map, keyboard and relative-mouse state.
The panel-open flag feeds the existing native overlay policy, which releases
pointer capture. New game key presses are consumed while the panel is open;
releases pass through so keys held before opening can still release.
Menu SurfaceViews are explicitly excluded from Unity surface detection.

On pause, queued ImGui pointer input is cancelled, the panel is closed, pending
settings are saved and the GL thread is paused. On disposal, the private
renderer is shut down. EGL recreation or density/orientation changes rebuild
the native menu and font at the new scale. Native handles and ImGui context
selection are protected by a mutex across Activity render-thread transitions.

The renderer clears a transparent framebuffer, checks shader/device-object
creation, embeds a licensed Chinese font and disables ImGui ini/log file
creation. Closed menus redraw at a lower frequency; open panels use a 16 ms
redraw timer.

## Settings and feature runtime

All eleven option values cross one validated array interface. Java validates
booleans, finite numbers and range limits again before publishing the existing
native configuration call. Game hooks still apply on their existing game
thread; rendering does not call game methods.

The authoritative preferences are now the game-private mihayou-helper-imgui
file. A single background queue reads and writes it. Changed options take
effect immediately, while writes are coalesced for 400 ms. Failed commits
show a message; the current session's choices remain active.
Cross-app XSharedPreferences polling and its manifest opt-in were removed,
so an old APK-page snapshot cannot overwrite an in-game choice.

This is a new preference namespace. First use starts disabled, and old APK UI
choices must be selected again inside the game. Existing F8 behavior remains
a session-only input toggle.

## Dependencies and verification

third_party/imgui contains unmodified upstream v1.91.9b source, its MIT
license and archive provenance. third_party/fonts contains the renamed OFL
Chinese font subset, Unicode ranges and license. Normal builds need no
external font path or fontTools package; build_native.py embeds the checked-in
font and links GLESv3 into the existing ARM64 library.

The headless test compiles the actual ImGui core and menu code. Test hooks
locate real widget bounds, then actual mouse down/up events open the panel,
toggle all feature checkboxes and drag the sensitivity slider. It also checks
option round trips/sanitization, Chinese atlas construction, menu bounds and
orientation changes. The broader input, graphics, QR and game ELF guard
checks remain active.

Host interaction tests and successful Android compilation do not verify a
physical device's surface composition, driver or gameplay effects.
in_game_menu_device_verified remains false until tested on a matching device.
