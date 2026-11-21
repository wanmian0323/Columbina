package Columbina.Hyposelenia;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.util.ArrayDeque;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Input transport and lifecycle of the in-game ImGui menu. */
final class GameInput {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String UNITY = "com.unity3d.player.UnityPlayerActivity";
    private static GameInput current;
    private static boolean installed;

    /** Visible functional cursor for the captured, virtual map pointer. */
    private static final class MapCursor extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();

        MapCursor(Context context) {
            super(context);
            fill.setColor(Color.WHITE);
            fill.setStyle(Paint.Style.FILL);
            stroke.setColor(Color.BLACK);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(2f,
                    context.getResources().getDisplayMetrics().density * 1.5f));
            stroke.setStrokeJoin(Paint.Join.ROUND);
            setVisibility(GONE);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            arrow.reset();
            float scale = Math.min(width / 24f, height / 30f);
            arrow.moveTo(2 * scale, 2 * scale);
            arrow.lineTo(2 * scale, 22 * scale);
            arrow.lineTo(7 * scale, 17 * scale);
            arrow.lineTo(12 * scale, 28 * scale);
            arrow.lineTo(17 * scale, 25.5f * scale);
            arrow.lineTo(12 * scale, 15 * scale);
            arrow.lineTo(21 * scale, 15 * scale);
            arrow.close();
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawPath(arrow, fill);
            canvas.drawPath(arrow, stroke);
        }

        void showAt(View game, View parent, float x, float y) {
            int[] gameLocation = new int[2], parentLocation = new int[2];
            game.getLocationInWindow(gameLocation);
            parent.getLocationInWindow(parentLocation);
            setX(gameLocation[0] - parentLocation[0] + x - 2);
            setY(gameLocation[1] - parentLocation[1] + y - 2);
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        }

        void hide() {
            if (getVisibility() != GONE) setVisibility(GONE);
        }
    }

    private final Activity activity;
    private final FrameLayout decor;
    private final KeyboardMousePointer pointer;
    private final MapCursor mapCursor;
    private final GameMenu menu;
    private final GameKeys keys = new GameKeys(InputNative::keys);
    private final WheelPointer wheel = new WheelPointer();
    private final ViewTreeObserver.OnWindowFocusChangeListener focusListener;
    private boolean resumed, disposed;
    private boolean mapPointer, mapTouchActive, touchFailureLogged;
    private int virtualButtons;
    private SurfaceView game;
    private float multiplier = 1f;
    private long nextSurfaceScan, nextDiagnosticLog;
    private long mapKeyObserved, mapPointerStarted;
    private long mapTouchDownTime, touchDown, touchMove, touchUp, touchCancel;
    private float mapTouchX, mapTouchY;
    private String lastFailure;
    private final Runnable pump = new Runnable() {
        @Override public void run() {
            if (disposed || !resumed || activity.isFinishing() || activity.isDestroyed()) return;
            try {
                updatePointer();
                long now = SystemClock.uptimeMillis();
                menu.status(InputNative.currentText());
                String failure = InputNative.failureText();
                if (failure != null && !failure.equals(lastFailure)) {
                    lastFailure = failure;
                    Toast.makeText(activity, failure, Toast.LENGTH_LONG).show();
                }
                if (now >= nextDiagnosticLog) {
                    nextDiagnosticLog = now + 8000;
                    String diagnostic = InputNative.diagnostics();
                    if (diagnostic != null) XposedBridge.log("Mihayou input: " + diagnostic +
                            "; java mapM=" + mapKeyObserved +
                            " mapStart=" + mapPointerStarted +
                            " mapActive=" + (mapPointer ? 1 : 0) +
                            " touch=" + touchDown + "/" + touchMove + "/" +
                            touchUp + "/" + touchCancel);
                }
            } catch (Throwable error) {
                releaseInput();
                InputNative.stop(activity);
                XposedBridge.log("Mihayou input: transport stopped " + error.getClass().getSimpleName());
                return;
            }
            MAIN.postDelayed(this, 50);
        }
    };

    static void install(Context context) {
        if (installed) return;
        GamePointerCapture.install();
        try {
            XposedHelpers.findAndHookMethod(UNITY, context.getClassLoader(),
                    "dispatchKeyEvent", KeyEvent.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam hook) {
                    GameInput owner = current;
                    if (owner != null && owner.activity == hook.thisObject && owner.resumed &&
                            owner.key((KeyEvent) hook.args[0])) hook.setResult(true);
                }
            });
        } catch (Throwable error) {
            XposedBridge.log("Mihayou input: keys unavailable " + error.getClass().getSimpleName());
        }
        installed = true;
    }

    static void prepare(Activity activity) {
        if (!installed || activity.isFinishing() || activity.isDestroyed() || !isGame(activity))
            return;
        if (current != null && current.activity != activity) {
            InputNative.stop(current.activity);
            current.dispose();
            current = null;
        }
        if (current == null) {
            View view = activity.getWindow().getDecorView();
            if (!(view instanceof FrameLayout)) return;
            current = new GameInput(activity, (FrameLayout) view);
        }
        GamePointerCapture.prepare(activity);
        current.resumed = true;
        current.menu.resumeMenu();
        MAIN.removeCallbacks(current.pump);
        MAIN.post(current.pump);
    }

    static void paused(Activity activity) {
        if (current == null || current.activity != activity) return;
        current.resumed = false;
        MAIN.removeCallbacks(current.pump);
        current.releaseInput();
        current.menu.pauseMenu();
    }

    static void destroyed(Activity activity) {
        if (current == null || current.activity != activity) return;
        InputNative.stop(activity);
        current.dispose();
        current = null;
    }

    private static boolean isGame(Activity activity) {
        for (Class<?> type = activity.getClass(); type != null; type = type.getSuperclass())
            if (UNITY.equals(type.getName())) return true;
        return false;
    }

    private GameInput(Activity activity, FrameLayout decor) {
        this.activity = activity;
        this.decor = decor;
        mapCursor = new MapCursor(activity);
        int cursorWidth = Math.round(24 * activity.getResources().getDisplayMetrics().density);
        int cursorHeight = Math.round(30 * activity.getResources().getDisplayMetrics().density);
        decor.addView(mapCursor, new FrameLayout.LayoutParams(cursorWidth, cursorHeight));
        pointer = new KeyboardMousePointer(activity, new KeyboardMousePointer.Sink() {
            @Override public int mode() {
                return InputNative.mode(focused(), editor(), mapPointer);
            }
            @Override public void capture(boolean active, int status) { InputNative.capture(active, status); }
            @Override public void motion(float x, float y, float v, float h, int buttons) {
                int mode = InputNative.mode(focused(), editor(), mapPointer);
                if (mode == 3 && mapPointer) {
                    // The map is a mobile touch UI. Keep relative X/Y out of the
                    // gameplay camera and turn the captured mouse into one finger.
                    InputNative.motion(0, 0, v, h, 0);
                    if (startWheel()) {
                        boolean moved = wheel.move(x, y, multiplier);
                        if (moved || buttons != virtualButtons)
                            sendMapPosition(buttons, moved);
                    }
                    return;
                }
                InputNative.motion(x, y, v, h, buttons);
                if (mode == 3 && startWheel() && wheel.move(x, y, multiplier))
                    sendWheelPosition();
            }
            @Override public void cancel() {
                cancelMapTouch();
                if (mapPointer && wheel.active && game != null)
                    InputNative.mapPointer(wheel.x, game.getHeight() - wheel.y, 0);
                virtualButtons = 0;
            }
        });
        menu = new GameMenu(activity, new GameMenu.Listener() {
            @Override public void options(InputSettings value) { applySettings(value); }
            @Override public void interaction() { releaseInput(); }
        });
        decor.addView(menu, new FrameLayout.LayoutParams(-1, -1));
        GameSettings.read(activity, value -> {
            if (disposed || current != this) return;
            applySettings(value);
            menu.options(value);
        });
        InputNative.ensure(activity);
        focusListener = focused -> { if (!focused) releaseInput(); };
        decor.getViewTreeObserver().addOnWindowFocusChangeListener(focusListener);
    }

    private boolean focused() {
        return resumed && !disposed && !activity.isFinishing() && !activity.isDestroyed() &&
                decor.isAttachedToWindow() && decor.hasWindowFocus() &&
                game != null && game.isAttachedToWindow() && game.getHolder().getSurface().isValid();
    }
    private boolean editor() {
        if (menu.isOpen()) return true;
        View focus = decor.findFocus();
        return focus != null && focus.onCheckIsTextEditor();
    }

    private void applySettings(InputSettings value) {
        multiplier = value.sensitivity;
        releaseInput();
        InputNative.apply(activity, value);
    }

    private void updatePointer() {
        long now = SystemClock.uptimeMillis();
        if ((game == null || !game.isAttachedToWindow() || !game.getHolder().getSurface().isValid())
                && now >= nextSurfaceScan) {
            game = findSurface(decor);
            nextSurfaceScan = now + 500;
        }
        int flags = InputNative.currentFlags();
        // Opening a mobile menu can temporarily suspend the gameplay input
        // session. Only an explicit map-close notice or the master switch ends
        // this physical-M map session.
        if (mapPointer && ((flags & 256) != 0 || (flags & 1) == 0))
            clearMapPointer(true);
        if (!focused() || editor()) keys.clear();
        int mode = InputNative.mode(focused(), editor(), mapPointer);
        if (mode == 3) {
            if (!wheel.active && startWheel()) {
                if (mapPointer) sendMapPosition(virtualButtons, false);
                else sendWheelPosition();
            }
        } else wheel.clear();
        pointer.update(game, null, mode);
    }

    private boolean startWheel() {
        return game != null && wheel.start(game.getWidth(), game.getHeight());
    }
    private void sendWheelPosition() {
        sendPointerPosition(MotionEvent.ACTION_HOVER_MOVE, 0, SystemClock.uptimeMillis());
    }
    private void sendMapPosition(int buttons, boolean moved) {
        if (!focused() || !wheel.active || game == null) return;
        // Keep the native mouse bridge as a compatibility path, but also send
        // the genuine finger stream consumed by the Android/mobile map.
        InputNative.mapPointer(wheel.x, game.getHeight() - wheel.y, buttons);
        mapCursor.showAt(game, decor, wheel.x, wheel.y);
        boolean primary = (buttons & 1) != 0;
        if (primary && !mapTouchActive) {
            if (dispatchMapTouch(MotionEvent.ACTION_DOWN)) mapTouchActive = true;
        } else if (primary && moved && mapTouchActive) {
            dispatchMapTouch(MotionEvent.ACTION_MOVE);
        } else if (!primary && mapTouchActive) {
            dispatchMapTouch(MotionEvent.ACTION_UP);
            mapTouchActive = false;
            mapTouchDownTime = 0;
        }
        virtualButtons = buttons;
    }
    private boolean dispatchMapTouch(int action) {
        float x, y;
        if (game != null && wheel.active && game.isAttachedToWindow()) {
            int[] location = new int[2];
            game.getLocationInWindow(location);
            x = wheel.x + location[0];
            y = wheel.y + location[1];
        } else if (mapTouchActive) {
            x = mapTouchX;
            y = mapTouchY;
        } else {
            return false;
        }
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) mapTouchDownTime = now;
        long downTime = mapTouchDownTime != 0 ? mapTouchDownTime : now;
        MotionEvent.PointerProperties properties = new MotionEvent.PointerProperties();
        properties.id = 0;
        properties.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords coordinates = new MotionEvent.PointerCoords();
        coordinates.x = x;
        coordinates.y = y;
        coordinates.pressure = action == MotionEvent.ACTION_DOWN ||
                action == MotionEvent.ACTION_MOVE ? 1f : 0f;
        coordinates.size = 1f;
        MotionEvent event = MotionEvent.obtain(downTime, now, action, 1,
                new MotionEvent.PointerProperties[]{properties},
                new MotionEvent.PointerCoords[]{coordinates}, 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            // Window coordinates are required by Activity.dispatchTouchEvent.
            // UnityPlayerActivity forwards this stream to UnityPlayer.injectEvent.
            activity.dispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_DOWN) touchDown++;
            else if (action == MotionEvent.ACTION_MOVE) touchMove++;
            else if (action == MotionEvent.ACTION_UP) touchUp++;
            else if (action == MotionEvent.ACTION_CANCEL) touchCancel++;
            mapTouchX = x;
            mapTouchY = y;
            return true;
        } catch (Throwable error) {
            if (!touchFailureLogged) {
                touchFailureLogged = true;
                XposedBridge.log("Mihayou input: map touch unavailable " +
                        error.getClass().getSimpleName());
            }
            return false;
        } finally {
            event.recycle();
        }
    }
    private void cancelMapTouch() {
        if (!mapTouchActive) return;
        dispatchMapTouch(MotionEvent.ACTION_CANCEL);
        mapTouchActive = false;
        mapTouchDownTime = 0;
    }
    private void sendPointerPosition(int action, int buttons, long downTime) {
        if (!focused() || !wheel.active) return;
        int[] location = new int[2];
        game.getLocationInWindow(location);
        MotionEvent.PointerProperties properties = new MotionEvent.PointerProperties();
        properties.id = 0;
        properties.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords coordinates = new MotionEvent.PointerCoords();
        coordinates.x = wheel.x + location[0];
        coordinates.y = wheel.y + location[1];
        coordinates.pressure = (buttons & 1) != 0 ? 1f : 0f;
        coordinates.size = 1f;
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(downTime, now, action, 1,
                new MotionEvent.PointerProperties[]{properties},
                new MotionEvent.PointerCoords[]{coordinates}, 0, buttons, 1f, 1f, 0, 0,
                InputDevice.SOURCE_MOUSE, 0);
        try {
            // This game's UnityPlayerActivity forwards directly to UnityPlayer.injectEvent.
            // These local absolute events never move the Android/system cursor.
            activity.onGenericMotionEvent(event);
        } finally { event.recycle(); }
    }
    private void clearMapPointer(boolean cancel) {
        if (cancel) {
            cancelMapTouch();
            if (mapPointer && wheel.active && game != null)
                InputNative.mapPointer(wheel.x, game.getHeight() - wheel.y, 0);
        }
        mapPointer = false;
        virtualButtons = 0;
        wheel.clear();
        mapCursor.hide();
    }

    private static SurfaceView findSurface(View root) {
        ArrayDeque<View> queue = new ArrayDeque<>();
        queue.add(root);
        int seen = 0;
        while (!queue.isEmpty() && seen++ < 512) {
            View view = queue.removeFirst();
            // The injected menu owns another SurfaceView. Never treat it as Unity.
            if (view instanceof GameMenu) continue;
            if (view instanceof SurfaceView && view.isShown() && view.isAttachedToWindow() &&
                    ((SurfaceView) view).getHolder().getSurface().isValid()) return (SurfaceView) view;
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount() && queue.size() < 512; i++)
                    queue.addLast(group.getChildAt(i));
            }
        }
        return null;
    }

    private void releaseInput() {
        clearMapPointer(true);
        keys.clear();
        wheel.clear();
        InputNative.mode(false, false, false);
        pointer.clear();
    }

    private boolean key(KeyEvent event) {
        if (event == null) return false;
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_F9 || code == KeyEvent.KEYCODE_INSERT) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                menu.open(!menu.isOpen());
            return true;
        }
        if (menu.isOpen()) {
            if (code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP) menu.open(false);
                return true;
            }
            // Let pre-existing gameplay holds release, while blocking new presses.
            return event.getAction() != KeyEvent.ACTION_UP;
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_F8 && !editor()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                boolean enable = (InputNative.currentFlags() & 1) == 0;
                releaseInput();
                InputNative.toggleInput(activity, enable);
                Toast.makeText(activity, enable ? "本次游戏开启键鼠" : "本次游戏关闭键鼠",
                        Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        observeMapKey(event);
        boolean accepts = focused() && !editor() && (InputNative.currentFlags() & 2) != 0;
        if (GameKeys.bit(event.getKeyCode()) == 1) {
            int mode = InputNative.mode(focused(), editor(), mapPointer);
            // In maps and ordinary menus the game's original Back path owns
            // Escape. Only captured gameplay queues an OpenPaimon action.
            if (mapPointer || mode != 2) {
                boolean ownedRelease = keys.event(event, false);
                if (mapPointer && event.getAction() == KeyEvent.ACTION_DOWN &&
                        event.getRepeatCount() == 0) {
                    clearMapPointer(true);
                    InputNative.mode(focused(), editor(), false);
                }
                return ownedRelease;
            }
            return keys.event(event, accepts);
        }
        return keys.event(event, accepts);
    }
    private void observeMapKey(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_M ||
                event.getAction() != KeyEvent.ACTION_DOWN ||
                event.getRepeatCount() != 0 ||
                (event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) != 0)
            return;
        mapKeyObserved++;
        int flags = InputNative.currentFlags();
        if ((flags & 256) != 0) {
            clearMapPointer(true);
            InputNative.mode(focused(), editor(), false);
        }
        if (!focused() || editor() || (flags & 2) == 0) return;
        if (mapPointer) {
            clearMapPointer(true);
            InputNative.mode(true, false, false);
        } else {
            mapPointer = true;
            mapPointerStarted++;
            InputNative.mode(true, false, true);
        }
    }

    private void dispose() {
        disposed = true;
        resumed = false;
        MAIN.removeCallbacks(pump);
        releaseInput();
        menu.disposeMenu();
        if (decor.getViewTreeObserver().isAlive())
            decor.getViewTreeObserver().removeOnWindowFocusChangeListener(focusListener);
        if (mapCursor.getParent() == decor) decor.removeView(mapCursor);
        game = null;
    }
}
